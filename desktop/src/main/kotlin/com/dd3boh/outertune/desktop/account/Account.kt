package com.dd3boh.outertune.desktop.account

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.dd3boh.outertune.desktop.db.AppDb
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Account / cookie login — the same mechanism OuterTune Android uses:
 * paste the youtube.com cookie string, innertube signs requests with SAPISIDHASH,
 * and YouTube Music returns personalized data (your mixes, library, liked songs).
 *
 * Login ALSO makes Google treat stream resolution politely (less bot-checking).
 */
object Account {
    data class Session(
        val name: String,
        val channelHandle: String?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _session = MutableStateFlow<Session?>(null)
    val session = _session.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private const val COOKIE_KEY = "ytm_cookie"
    /** The browser last chosen for sign-in (saved by the sign-in screen). */
    internal const val BROWSER_KEY = "sign_in_browser"

    /** What YouTube said about a login. */
    internal enum class Check { OK, REJECTED, UNREACHABLE }

    private val _expired = MutableStateFlow(false)
    /** YouTube stopped accepting the saved login and a fresh one couldn't be had. */
    val expired = _expired.asStateFlow()

    private val checking = Mutex()

    // replaced in tests, so they need neither YouTube nor a browser
    internal var verify: suspend () -> Check = { fetchProfile() }
    internal var browserLogin: (browserId: String) -> String? = { id ->
        BrowserCookieReader.discover(onlyId = id)
            .firstNotNullOfOrNull { BrowserCookieReader.extract(it) }
            ?.takeIf { it.contains("SAPISID") }
    }

    /**
     * Write the yt-dlp cookie jar BEFORE anything may spawn mpv (session restore
     * preloads at startup, and mpv keeps its startup flags for its whole lifetime).
     * Call this first thing in Main — see YtdlCookieJar for why resolution must
     * carry the login, not just the API.
     */
    fun ensureCookieJar() {
        runCatching {
            AppDb.init()
            YtdlCookieJar.write(AppDb.getSetting(COOKIE_KEY))
        }
    }

    /** Restore a saved login at startup (called once from Main). */
    fun restore() {
        scope.launch { restoreUntilAnswered() }
    }

    // shortened in tests
    internal var firstRetryMs = 5_000L

    /** Keeps trying while YouTube can't be reached (e.g. the Wi-Fi isn't up yet). */
    internal suspend fun restoreUntilAnswered() {
        var wait = firstRetryMs
        // a sign-in the user starts meanwhile takes over, so wait for that to finish
        while (_busy.value || runCatching { restoreNow() }.getOrDefault(false)) {
            delay(wait)
            wait = minOf(wait * 2, 60_000L)
        }
    }

    /** True if YouTube couldn't be reached, so it is worth trying again. */
    internal suspend fun restoreNow(): Boolean = checking.withLock {
        if (_session.value != null) return@withLock false
        AppDb.init()
        // signing out saves "" — that means signed out, not an empty login
        val saved = AppDb.getSetting(COOKIE_KEY)?.takeIf { it.isNotBlank() } ?: return@withLock false
        applyCookie(saved, persist = false)
        when (verify()) {
            Check.OK -> _expired.value = false
            // no internet, most likely: browse signed out this run, keep the saved login
            Check.UNREACHABLE -> {
                if (!_busy.value) applyCookie(null, persist = false)
                return@withLock true
            }
            Check.REJECTED -> borrowFreshLogin()
        }
        false
    }

    // ---- YouTube refused the login on a search or a page ----
    @Volatile private var refresh: Deferred<Boolean>? = null
    @Volatile private var refreshedAt = 0L

    /** Hooked to every YouTube request: a 401 means the saved login has gone stale. */
    fun watchForRefusals() {
        YouTube.onLoginRefused = { loginRefused() }
    }

    internal fun loginRefused(): Deferred<Boolean>? {
        val now = System.currentTimeMillis()
        // at most once a minute, so a failing screen can't keep it busy
        synchronized(this) {
            if (refresh?.isActive != true && now - refreshedAt > 60_000) {
                refreshedAt = now
                refresh = scope.async { runCatching { refreshNow() }.getOrDefault(false) }
            }
            return refresh
        }
    }

    /** Waits for a check started by a refusal; true if a newer login was taken. */
    suspend fun awaitRefresh(): Boolean = refresh?.await() ?: false

    /**
     * The saved login was refused, though YouTube's account check may still pass.
     * The browser usually holds a newer one: use it when it works.
     */
    internal suspend fun refreshNow(): Boolean = checking.withLock {
        val current = YouTube.cookie ?: return@withLock false
        if (_busy.value) return@withLock false
        val browser = AppDb.getSetting(BROWSER_KEY)
        val fresh = browser?.let { runCatching { browserLogin(it) }.getOrNull() }
        if (fresh != null && fresh != current) {
            applyCookie(fresh, persist = false)
            if (verify() == Check.OK) {
                applyCookie(fresh, persist = true)
                SignInLog.log("YouTube refused the saved login; took a newer one from $browser")
                return@withLock true
            }
            applyCookie(current, persist = false)
        }
        SignInLog.log("YouTube refused the saved login; no newer one in ${browser ?: "any chosen browser"}")
        if (verify() == Check.REJECTED) borrowFreshLogin()
        false
    }

    /** Something that needs the login failed: see whether it has expired. */
    fun recheck() {
        scope.launch { runCatching { recheckNow() } }
    }

    internal suspend fun recheckNow() = checking.withLock {
        if (_session.value != null && !_busy.value && verify() == Check.REJECTED) borrowFreshLogin()
    }

    /** YouTube expires logins now and then; the browser usually has a newer one. */
    private suspend fun borrowFreshLogin() {
        val browser = AppDb.getSetting(BROWSER_KEY)
        val fresh = browser?.let { runCatching { browserLogin(it) }.getOrNull() }
        if (fresh != null) {
            applyCookie(fresh, persist = false)
            if (verify() == Check.OK) {
                applyCookie(fresh, persist = true)
                SignInLog.log("saved login had expired; took a fresh one from $browser")
                return
            }
        }
        SignInLog.log("saved login had expired; no usable one in ${browser ?: "any chosen browser"}")
        applyCookie(null, persist = false)
        _session.value = null
        _error.value = "YouTube signed you out. Choose your browser to sign in again."
        _expired.value = true
    }

    /** A browser the app can borrow a login from. [appName] is the macOS app. */
    data class Browser(val id: String, val label: String, val appName: String)

    /** The supported browsers installed on this Mac. (Safari locks its cookies away.) */
    val browsers: List<Browser> = listOf(
        Browser("zen", "Zen", "Zen"),
        Browser("firefox", "Firefox", "Firefox"),
        Browser("chrome", "Chrome", "Google Chrome"),
        Browser("brave", "Brave", "Brave Browser"),
        Browser("edge", "Edge", "Microsoft Edge"),
        Browser("vivaldi", "Vivaldi", "Vivaldi"),
        Browser("chromium", "Chromium", "Chromium"),
        Browser("librewolf", "LibreWolf", "LibreWolf"),
        Browser("floorp", "Floorp", "Floorp"),
    ).filter { b ->
        listOf("", System.getProperty("user.home"))
            .any { java.io.File("$it/Applications/${b.appName}.app").exists() }
    }

    /** Name of the browser we are waiting on, or null. */
    private val _waitingFor = MutableStateFlow<String?>(null)
    val waitingFor = _waitingFor.asStateFlow()

    private var signInJob: Job? = null
    private const val SIGN_IN_WAIT_MS = 5 * 60_000L

    /**
     * One button: use the YouTube login already in [browser]. If there is none, open
     * YouTube Music there, wait for the user to sign in, pick the login up and
     * bring the app back to the front.
     */
    fun signInWith(browser: Browser) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        BrowserCookieReader.keychainRefused = false
        signInJob = scope.launch {
            var openedBrowser = false
            var tried: String? = null
            var triedAt = 0L
            SignInLog.log("sign-in started with ${browser.label}")
            try {
                val deadline = System.currentTimeMillis() + SIGN_IN_WAIT_MS
                var lastState = ""
                while (System.currentTimeMillis() < deadline) {
                    val sources = BrowserCookieReader.discover(onlyId = browser.id)
                    val cookie = sources
                        .firstNotNullOfOrNull { BrowserCookieReader.extract(it) }
                        ?.takeIf { it.contains("SAPISID") }
                    // logged only when it changes, so a stuck sign-in says where it is stuck
                    val state = "profiles with a YouTube login: ${sources.size}; " +
                        BrowserCookieReader.lastDiscoverNote +
                        (if (sources.isNotEmpty()) "; ${BrowserCookieReader.lastNote}" else "")
                    if (state != lastState) { lastState = state; SignInLog.log(state) }
                    if (sources.isEmpty() && BrowserCookieReader.lastBlocked) {
                        // waiting would never help: macOS says no to opening this browser's data
                        _error.value = "macOS is blocking Hummochi from reading ${browser.label}'s data. " +
                            "To use ${browser.label}, turn on Hummochi in System Settings > Privacy & Security > " +
                            "Full Disk Access, reopen Hummochi and try again (press Allow if macOS asks). " +
                            "Or use Zen, or Paste cookie under Other options."
                        return@launch
                    }
                    ensureActive()
                    if (BrowserCookieReader.keychainRefused) {
                        _error.value = "macOS didn't allow reading ${browser.label}'s login. " +
                            "Try again and choose Allow."
                        return@launch
                    }
                    // retry when the login changed, and every 15s in case it was a blip
                    val identity = cookie?.split("; ")?.firstOrNull { it.startsWith("SAPISID=") }
                    val now = System.currentTimeMillis()
                    if (cookie != null && (identity != tried || now - triedAt > 15_000)) {
                        tried = identity
                        triedAt = now
                        SignInLog.log("login found, cookie names: " +
                            cookie.split("; ").joinToString(" ") { it.substringBefore('=') })
                        applyCookie(cookie, persist = false)
                        val accepted = verify() == Check.OK
                        ensureActive()
                        if (accepted) {
                            applyCookie(cookie, persist = true)
                            if (openedBrowser) runMac("open", "-b", "com.hummochi.desktop")
                            return@launch
                        }
                        applyCookie(null, persist = false)
                        // say so instead of waiting in silence; keeps trying
                        _error.value = "Found a login in ${browser.label}, but YouTube didn't accept it. " +
                            "Still trying: make sure music.youtube.com shows you signed in there."
                    }
                    if (!openedBrowser) {
                        openedBrowser = true
                        _waitingFor.value = browser.label
                        runMac("open", "-a", browser.appName, "https://music.youtube.com/")
                    }
                    delay(3_000)
                }
                SignInLog.log("gave up after timeout (login found: ${tried != null})")
                if (tried == null) _error.value = "No sign-in found in ${browser.label} after 5 minutes. Try again."
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                SignInLog.log("failed: " + SignInLog.describe(t))
                _error.value = "Sign-in failed: ${t.message}"
            } finally {
                _waitingFor.value = null
                _busy.value = false
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
    }

    private fun runMac(vararg command: String) {
        runCatching { ProcessBuilder(*command).start() }
    }

    /** Log in with a pasted cookie string. Verifies before accepting. */
    fun login(cookie: String) {
        val trimmed = cookie.trim()
        if (trimmed.isEmpty()) {
            _error.value = "Paste your cookie string first"
            return
        }
        if (!trimmed.contains("SAPISID") && !trimmed.contains("SSID")) {
            _error.value = "That doesn't look like a youtube.com cookie (missing SAPISID/SSID)"
            return
        }
        _busy.value = true
        _error.value = null
        scope.launch {
            try {
                applyCookie(trimmed, persist = true)
                val ok = verify() == Check.OK
                if (!ok) {
                    // cookie rejected — roll back
                    applyCookie(null, persist = true)
                    _session.value = null
                    _error.value = "Login failed — cookie rejected. Copy it again from youtube.com (be sure to be logged in)."
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun logout() {
        scope.launch {
            // wait for a running check, which could otherwise sign back in
            checking.withLock {
                applyCookie(null, persist = true)
                _session.value = null
                _error.value = null
            }
        }
    }

    private suspend fun applyCookie(cookie: String?, persist: Boolean) {
        YouTube.cookie = cookie
        YouTube.useLoginForBrowse = cookie != null
        // a leftover account id without a login makes YouTube answer 401
        if (cookie == null) YouTube.dataSyncId = null
        // yt-dlp signs stream resolution with the same login (bot-check fix)
        YtdlCookieJar.write(cookie)
        if (persist) {
            if (cookie == null) AppDb.putSetting(COOKIE_KEY, "") else AppDb.putSetting(COOKIE_KEY, cookie)
            _expired.value = false // a new sign-in, or a deliberate sign-out
        }
    }

    /** Ask YouTube who we are. */
    private suspend fun fetchProfile(): Check {
        // YouTube Music's page config carries DATASYNC_ID + VISITOR_DATA — required
        // for logged-in API calls (the Android app reads these from its WebView).
        fetchPageConfig()?.let { (dataSync, visitor) ->
            if (dataSync != null) YouTube.dataSyncId = dataSync
            if (visitor != null) YouTube.visitorData = visitor
        }
        val result = YouTube.accountInfo()
        SignInLog.log(result.fold({ "account lookup ok" }, { "account lookup failed: " + SignInLog.describe(it) }))
        val info = result.getOrNull()
        if (info != null && info.name.isNotEmpty()) {
            _session.value = Session(name = info.name, channelHandle = info.channelHandle)
            _error.value = null
            return Check.OK
        }
        val refused = result.exceptionOrNull()?.message.orEmpty().let { "invalid: 401" in it || "invalid: 403" in it }
        return if (info != null || refused) Check.REJECTED else Check.UNREACHABLE
    }

    /**
     * Fetch music.youtube.com with our cookie and parse the ytcfg values the
     * logged-in API needs. (Same fields the Android WebView extracts.)
     */
    private fun fetchPageConfig(): Pair<String?, String?>? = try {
        val cookie = YouTube.cookie ?: return null
        val conn = (java.net.URL("https://music.youtube.com/").openConnection() as java.net.HttpURLConnection).apply {
            setRequestProperty("cookie", cookie)
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        val html = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        // same parsing the Android WebView does (LoginScreen.kt)
        val dataSync = Regex("\"DATASYNC_ID\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?.substringBefore("||")
        val visitor = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        SignInLog.log(
            "music page: signedIn=${"\"LOGGED_IN\":true" in html} " +
                "accountId=${dataSync != null} visitor=${visitor != null}"
        )
        dataSync to visitor
    } catch (t: Throwable) {
        SignInLog.log("music page failed: " + SignInLog.describe(t))
        null
    }
}
