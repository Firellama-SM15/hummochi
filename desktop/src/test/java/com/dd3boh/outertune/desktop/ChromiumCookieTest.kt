package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.account.BrowserCookieReader
import com.dd3boh.outertune.desktop.account.BrowserCookieReader.Source
import java.io.File
import java.security.MessageDigest
import java.sql.DriverManager
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the Chrome-family sign-in reader against cookie files made here, using the
 * documented macOS scheme: "v10" + AES-128-CBC, key from PBKDF2 over the Keychain password.
 * This proves the reader follows that scheme. It is NOT a real Chrome or Brave, so it
 * cannot show that a real browser still writes cookies this way.
 */
class ChromiumCookieTest {
    private val password = "fake-keychain-password"
    private val files = mutableListOf<File>()

    @After
    fun cleanUp() {
        BrowserCookieReader.keychainRefused = false
        files.forEach { it.delete() }
    }

    private fun key(): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), "saltysalt".toByteArray(), 1003, 128)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded, "AES")
    }

    /** What a browser stores: "v10" + AES-CBC of the value, optionally after SHA-256(host). */
    private fun encrypt(value: String, host: String, withHostHash: Boolean): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), IvParameterSpec(ByteArray(16) { 0x20 }))
        val plain = (if (withHostHash) MessageDigest.getInstance("SHA-256").digest(host.toByteArray()) else ByteArray(0)) +
            value.toByteArray()
        return "v10".toByteArray() + cipher.doFinal(plain)
    }

    private fun cookieFile(rows: List<Triple<String, String, ByteArray>>): File {
        val f = File.createTempFile("fake-chrome-cookies", ".db").also { files += it }
        DriverManager.getConnection("jdbc:sqlite:${f.absolutePath}").use { c ->
            c.createStatement().use {
                it.execute("CREATE TABLE cookies (host_key TEXT, name TEXT, value TEXT, encrypted_value BLOB)")
            }
            c.prepareStatement("INSERT INTO cookies VALUES (?, ?, '', ?)").use { st ->
                for ((host, name, enc) in rows) {
                    st.setString(1, host); st.setString(2, name); st.setBytes(3, enc); st.executeUpdate()
                }
            }
        }
        return f
    }

    private fun source(db: File, service: String) =
        Source("chrome", "Chrome", Source.Kind.CHROMIUM, db.absolutePath, service, "Chrome")

    @Test
    fun readsEncryptedCookiesWithAndWithoutTheNewerHostPrefix() {
        val h = ".youtube.com"
        val db = cookieFile(listOf(
            Triple(h, "SAPISID", encrypt("old-style-value", h, withHostHash = false)),
            Triple(h, "SID", encrypt("new-style-value", h, withHostHash = true)),
        ))
        BrowserCookieReader.passwordLookup = { password }
        val cookie = BrowserCookieReader.extract(source(db, "Test Safe Storage A"))!!
        assertTrue(cookie, "SAPISID=old-style-value" in cookie)
        assertTrue(cookie, "SID=new-style-value" in cookie)
    }

    @Test
    fun onlyYouTubeCookiesAreTaken() {
        val db = cookieFile(listOf(
            Triple(".youtube.com", "SAPISID", encrypt("yt", ".youtube.com", true)),
            Triple(".google.com", "SID", encrypt("google", ".google.com", true)),
            Triple(".youtube.com", "some_tracker", encrypt("nope", ".youtube.com", true)),
        ))
        BrowserCookieReader.passwordLookup = { password }
        val cookie = BrowserCookieReader.extract(source(db, "Test Safe Storage B"))!!
        assertEquals("SAPISID=yt", cookie)
    }

    @Test
    fun refusingTheKeychainPromptGivesNothingAndIsNotAskedAgain() {
        val db = cookieFile(listOf(Triple(".youtube.com", "SAPISID", encrypt("x", ".youtube.com", true))))
        var asked = 0
        BrowserCookieReader.passwordLookup = { asked++; null }
        val src = source(db, "Test Safe Storage C")
        assertNull(BrowserCookieReader.extract(src))
        assertNull(BrowserCookieReader.extract(src))
        assertEquals(1, asked)
        assertTrue(BrowserCookieReader.keychainRefused)
    }

    @Test
    fun aWrongKeyOrUnknownFormatGivesNothingInsteadOfCrashing() {
        val bad = "v11".toByteArray() + ByteArray(32) { 7 }
        val db = cookieFile(listOf(Triple(".youtube.com", "SAPISID", bad)))
        BrowserCookieReader.passwordLookup = { "some other password" }
        assertNull(BrowserCookieReader.extract(source(db, "Test Safe Storage D")))
        assertFalse(BrowserCookieReader.keychainRefused)
    }
}
