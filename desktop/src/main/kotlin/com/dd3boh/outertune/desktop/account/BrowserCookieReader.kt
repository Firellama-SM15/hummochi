package com.dd3boh.outertune.desktop.account

import java.io.File
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.sql.DriverManager
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Reads YouTube login cookies straight from the user's own browser stores.
 *
 * - Firefox-family (Zen, Firefox, ...): cookies.sqlite is PLAINTEXT — no permissions.
 * - Chromium-family (Brave, Chrome, Edge, ...): AES-encrypted, key from the macOS
 *   Keychain via `security` (standard "Allow" prompt, same as yt-dlp).
 *
 * This replaces mobile-style embedded sign-in: the user is already signed in to
 * music.youtube.com in their browser; one click borrows that session.
 */
object BrowserCookieReader {

    data class Source(
        val id: String,
        val label: String,
        val kind: Kind,
        val dbPath: String,
        val keychainService: String?,
        val keychainAccount: String?,
    ) {
        enum class Kind { FIREFOX, CHROMIUM }
    }

    private val home = System.getProperty("user.home")
    private val isWindows = System.getProperty("os.name").lowercase().contains("win")
    private val isMac = System.getProperty("os.name").lowercase().contains("mac")

    /** App-data roots per OS — browsers live in different places on each. */
    private fun appDataRoots(): List<String> = when {
        isWindows -> listOfNotNull(
            System.getenv("APPDATA"),
            System.getenv("LOCALAPPDATA"),
        )
        isMac -> listOf("$home/Library/Application Support")
        else -> listOfNotNull("$home/.config", "$home/.var/app") // Linux (incl. flatpak roots)
    }

    /** Browsers we can read, with the profiles that actually hold a YouTube login. */
    fun discover(onlyId: String? = null): List<Source> {
        val found = mutableListOf<Source>()
        val diag = mutableListOf<String>()
        var blocked = false

        // --- Firefox family (plaintext sqlite) ---
        val firefoxFamily = listOf(
            Triple("zen", "Zen", "zen"),
            Triple("firefox", "Firefox", "Firefox"),
            Triple("librewolf", "LibreWolf", "librewolf"),
            Triple("floorp", "Floorp", "floorp"),
        )
        for ((id, label, dirName) in firefoxFamily) {
            if (onlyId != null && id != onlyId) continue
            val bases = appDataRoots().map { "$it/$dirName" } +
                if (!isWindows && !isMac) listOf("$home/.mozilla/firefox", "$home/.floorp") else emptyList()
            bases.forEach { base ->
                if (onlyId != null && File(base).exists()) {
                    listProblem(File(base))?.let { blocked = true; diag += "$label folder can't be listed: $it" }
                }
                File(base).walkTopDown()
                    .maxDepth(3)
                    .filter { it.name == "cookies.sqlite" && it.isFile }
                    .forEach { db ->
                        if (hasYouTubeLogin(db, Source.Kind.FIREFOX, null, null)) {
                            found += Source(id, label, Source.Kind.FIREFOX, db.absolutePath, null, null)
                        }
                    }
            }
        }

        // --- Chromium family (encrypted) ---
        val chromiumFamily = listOf(
            listOf("brave", "Brave", "BraveSoftware/Brave-Browser", "Brave Safe Storage", "Brave"),
            listOf("chrome", "Chrome", "Google/Chrome", "Chrome Safe Storage", "Chrome"),
            listOf("edge", "Edge", "Microsoft Edge", "Microsoft Edge Safe Storage", "Microsoft Edge"),
            listOf("chromium", "Chromium", "Chromium", "Chromium Safe Storage", "Chromium"),
            listOf("vivaldi", "Vivaldi", "Vivaldi", "Vivaldi Safe Storage", "Vivaldi"),
        )
        for ((id, label, dirName, service, account) in chromiumFamily) {
            if (onlyId != null && id != onlyId) continue
            val bases = appDataRoots().map { "$it/$dirName" }
            bases.forEach { base ->
                val folder = File(base)
                if (onlyId != null) {
                    val problem = if (folder.exists()) listProblem(folder) else null
                    if (problem != null) blocked = true
                    diag += "$label folder " + when {
                        !folder.exists() -> "missing"
                        else -> problem?.let { "can't be listed: $it" } ?: "ok"
                    }
                }
                val dbs = folder.walkTopDown()
                    .maxDepth(3) // newer versions: <profile>/Network/Cookies
                    .filter { it.name == "Cookies" && it.isFile }
                    .toList()
                if (onlyId != null) diag += "${dbs.size} cookie file(s)"
                dbs.forEach { db ->
                    val ok = hasYouTubeLogin(db, Source.Kind.CHROMIUM, service, account)
                    if (onlyId != null) diag += "file: $lastProbe"
                    if (ok) {
                        found += Source(id, label, Source.Kind.CHROMIUM, db.absolutePath, service, account)
                    }
                }
            }
        }
        if (onlyId != null) {
            lastDiscoverNote = diag.joinToString("; ")
            lastBlocked = blocked
        }
        // several profiles: most recently used first
        return found.distinctBy { it.dbPath }.sortedByDescending { File(it.dbPath).lastModified() }
    }

    /**
     * The cookies YouTube Music auth actually needs. Sending EVERYTHING (~450KB)
     * gets the connection killed mid-request ("Broken pipe") — HTTP headers must
     * stay small. These are the sign-in cookies Google's own clients send.
     */
    private val ESSENTIAL = setOf(
        "SAPISID", "APISID", "HSID", "SSID", "SID", "LOGIN_INFO",
        "__Secure-3PAPISID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-1PSID",
        "__Secure-1PSIDTS", "__Secure-3PSIDTS", "SIDCC",
        "VISITOR_INFO1_LIVE", "YSC", "PREF", "SOCS", "AEC",
    )

    /** Extract youtube/google cookies as a Cookie-header string (auth essentials only). */
    fun extract(source: Source): String? {
        val rows = readCookieRows(source) ?: return null
        return rows.entries
            .filter { (name, value) -> name in ESSENTIAL && value.length < 2048 }
            .joinToString("; ") { "${it.key}=${it.value}" }
            .ifEmpty { null }
    }

    private fun isYouTubeHost(host: String): Boolean {
        val h = host.removePrefix(".")
        return h == "youtube.com" || h.endsWith(".youtube.com") ||
            h == "google.com" || h.endsWith(".google.com") ||
            h == "youtu.be" || h.endsWith(".youtu.be")
    }

    /**
     * Does this store hold a YouTube login? Checks by cookie NAME only: no decryption,
     * so just listing browsers never touches the Keychain (it used to decrypt every
     * cookie of every browser each time Settings opened).
     */
    private fun hasYouTubeLogin(
        db: File,
        kind: Source.Kind,
        @Suppress("UNUSED_PARAMETER") keychainService: String?,
        @Suppress("UNUSED_PARAMETER") keychainAccount: String?,
    ): Boolean {
        lastError = ""
        val result = withCopy(db.absolutePath) { conn ->
            val (table, hostCol) = when (kind) {
                Source.Kind.FIREFOX -> "moz_cookies" to "host"
                Source.Kind.CHROMIUM -> "cookies" to "host_key"
            }
            conn.prepareStatement("SELECT $hostCol FROM $table WHERE name = 'SAPISID'").use { st ->
                st.executeQuery().use { rs ->
                    val hosts = mutableListOf<String>()
                    var found = false
                    while (rs.next()) {
                        val h = rs.getString(1) ?: ""
                        hosts += h
                        if (isYouTubeHost(h)) found = true
                    }
                    // host names only (like "youtube.com"), never any cookie value
                    lastProbe = "${hosts.size} SAPISID row(s), hosts: ${hosts.distinct().joinToString(",").ifEmpty { "none" }}"
                    found
                }
            }
        }
        if (result == null) lastProbe = "couldn't be read ($lastError)"
        return result ?: false
    }

    /** Why a folder can't be opened (the kind of error, no file contents), or null if it can. */
    internal fun listProblem(folder: File): String? = try {
        Files.newDirectoryStream(folder.toPath()).use { it.iterator().hasNext() }
        null
    } catch (t: Throwable) {
        t.javaClass.simpleName + (t.message?.let { ": " + it.replace(home, "~").take(80) } ?: "")
    }

    /** Counts and host names from the last look at a cookie file, for the sign-in log. */
    @Volatile
    var lastProbe: String = ""

    /** True when the last discover() for one browser found its data folder but macOS refused to open it. */
    @Volatile
    var lastBlocked: Boolean = false

    /** What the last discover() for one browser saw: folders, files, counts. */
    @Volatile
    var lastDiscoverNote: String = ""

    @Volatile
    private var lastError: String = ""

    /** Run [block] on a private copy of a browser cookie DB (browsers lock the live one). */
    private fun <T> withCopy(dbPath: String, block: (java.sql.Connection) -> T): T? {
        val tmp = Files.createTempFile("ot-cookies", ".db").toFile()
        val sidecars = listOf("-wal", "-shm").map { File(tmp.absolutePath + it) }
        return try {
            // Firefox-family stores recent writes in a WAL journal — copy it too or the
            // login cookies vanish
            tmp.writeBytes(File(dbPath).readBytes())
            listOf("-wal", "-shm").zip(sidecars).forEach { (suffix, dst) ->
                val src = File(dbPath + suffix)
                if (src.exists()) dst.writeBytes(src.readBytes())
            }
            DriverManager.getConnection("jdbc:sqlite:${tmp.absolutePath}").use(block)
        } catch (t: Throwable) {
            lastError = t.javaClass.simpleName + (t.message?.let { ": " + it.replace(home, "~").take(80) } ?: "")
            null
        } finally {
            // these are copies of login cookies: never leave them in the temp folder
            tmp.delete()
            sidecars.forEach { it.delete() }
        }
    }

    /** cookie name -> value, restricted to youtube/google hosts. Null on unreadable DB. */
    /**
     * The youtube.com sign-in cookies — only youtube.com, as a browser would send them
     * to music.youtube.com. google.com has cookies of the same names with different
     * values; mixing them in made YouTube reject the login. Firefox-family containers
     * are kept apart for the same reason (newest signed-in one wins).
     */
    private fun readCookieRows(source: Source): Map<String, String>? = withCopy(source.dbPath) { conn ->
        val groups = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val lastUsed = HashMap<String, Long>()
        var seen = 0
        var readable = 0
        val query = when (source.kind) {
            Source.Kind.FIREFOX ->
                "SELECT host, name, value, originAttributes, lastAccessed, NULL FROM moz_cookies"
            Source.Kind.CHROMIUM ->
                "SELECT host_key, name, value, '', 0, encrypted_value FROM cookies"
        }
        conn.createStatement().use { st ->
            st.executeQuery(query).use { rs ->
                while (rs.next()) {
                    val host = rs.getString(1) ?: continue
                    val name = rs.getString(2) ?: continue
                    if (host.removePrefix(".") !in YOUTUBE_HOSTS) continue
                    if (name !in ESSENTIAL) continue
                    seen++
                    val group = rs.getString(4) ?: ""
                    var value = rs.getString(3)
                    if (source.kind == Source.Kind.CHROMIUM && value.isNullOrEmpty()) {
                        val enc = rs.getBytes(6) ?: continue
                        value = decryptChromium(enc, host, source) ?: continue
                    }
                    if (value.isNullOrEmpty()) continue
                    readable++
                    groups.getOrPut(group) { LinkedHashMap() }[name] = value
                    if (name == "SAPISID") lastUsed[group] = rs.getLong(5)
                }
            }
        }
        // counts only, never values: for the sign-in log when a login can't be read
        lastNote = "${source.label}: $seen sign-in cookies in the file, $readable readable"
        lastUsed.entries.maxByOrNull { it.value }?.let { groups[it.key] }
    }

    /** What the last read of a cookie file found, as counts only. */
    @Volatile
    var lastNote: String = ""

    private val YOUTUBE_HOSTS = setOf("youtube.com", "music.youtube.com", "www.youtube.com")

    /**
     * Chromium on macOS: "v10" + AES-128-CBC (IV of 16 spaces), key derived from the
     * Keychain password. Newer versions put SHA-256(host) in front of the value.
     * (The previous code used the Windows scheme, so it never decrypted anything.)
     */
    private fun decryptChromium(enc: ByteArray, host: String, source: Source): String? {
        if (enc.size < 19 || String(enc, 0, 3, Charsets.US_ASCII) != "v10") return null
        val key = chromiumKey(source) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key, javax.crypto.spec.IvParameterSpec(ByteArray(16) { 0x20 }))
            var plain = cipher.doFinal(enc.copyOfRange(3, enc.size))
            val hostHash = java.security.MessageDigest.getInstance("SHA-256").digest(host.toByteArray())
            if (plain.size >= 32 && plain.copyOfRange(0, 32).contentEquals(hostHash)) {
                plain = plain.copyOfRange(32, plain.size)
            }
            String(plain, Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    /** Set when the user refuses the Keychain prompt, so it isn't shown again and again. */
    @Volatile
    var keychainRefused = false

    /** Overridden by tests; the real one asks the macOS Keychain. */
    internal var passwordLookup: (Source) -> String? = ::keychainPassword

    /** One Keychain lookup per browser, not one per cookie. */
    private fun chromiumKey(source: Source): SecretKeySpec? {
        val service = source.keychainService ?: return null
        keyCache[service]?.let { return it }
        if (keychainRefused) return null
        val password = passwordLookup(source)
        if (password == null) {
            keychainRefused = true
            return null
        }
        return pbkdf2Key(password)?.also { keyCache[service] = it }
    }

    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, SecretKeySpec>()

    private fun pbkdf2Key(password: String): SecretKeySpec? = try {
        val spec = PBEKeySpec(password.toCharArray(), "saltysalt".toByteArray(), 1003, 128)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        SecretKeySpec(bytes, "AES")
    } catch (_: Throwable) {
        null
    }

    /** Null when the Keychain has no entry or the user pressed Deny. */
    private fun keychainPassword(source: Source): String? = try {
        val proc = ProcessBuilder(
            "security", "find-generic-password", "-w",
            "-s", source.keychainService ?: "", "-a", source.keychainAccount ?: ""
        ).start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
        proc.destroy()
        out.ifEmpty { null }
    } catch (_: Throwable) {
        null
    }
}
