package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.account.YtdlCookieJar
import com.dd3boh.outertune.desktop.db.AppDb
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInRetryTest {
    // one pretend home for the whole class: the app reads it once and keeps it
    companion object {
        val testHome: String by lazy { java.nio.file.Files.createTempDirectory("othome").toString() }
    }

    @Test
    fun aStartWithoutInternetKeepsTrying() = runBlocking {
        val realHome = System.getProperty("user.home")
        val home = testHome
        System.setProperty("user.home", home)
        try {
            // never go on if this could touch the real saved sign-in
            assertTrue(YtdlCookieJar.file.path.startsWith(home))
            AppDb.init()
            AppDb.putSetting("ytm_cookie", "SAPISID=pretend")
            val answers = ArrayDeque(listOf(Account.Check.UNREACHABLE, Account.Check.UNREACHABLE, Account.Check.OK))
            var tries = 0
            Account.verify = { tries++; answers.removeFirst() }
            Account.firstRetryMs = 1

            Account.restoreUntilAnswered()

            assertEquals(3, tries)
            assertEquals("SAPISID=pretend", YouTube.cookie)
            assertNull(Account.error.value)
            assertEquals("SAPISID=pretend", AppDb.getSetting("ytm_cookie"))
        } finally {
            System.setProperty("user.home", realHome)
        }
    }

    @Test
    fun aRefusedLoginIsSwappedForTheBrowsersNewerOne() = runBlocking {
        val realHome = System.getProperty("user.home")
        val home = testHome
        System.setProperty("user.home", home)
        try {
            assertTrue(YtdlCookieJar.file.path.startsWith(home))
            AppDb.init()
            AppDb.putSetting("ytm_cookie", "SAPISID=old")
            AppDb.putSetting("sign_in_browser", "zen")
            YouTube.cookie = "SAPISID=old"
            Account.browserLogin = { "SAPISID=new" }
            Account.verify = { if (YouTube.cookie == "SAPISID=new") Account.Check.OK else Account.Check.REJECTED }

            assertTrue(Account.refreshNow())
            assertEquals("SAPISID=new", YouTube.cookie)
            assertEquals("SAPISID=new", AppDb.getSetting("ytm_cookie"))

            // nothing newer in the browser and the old one still passes: keep it
            Account.browserLogin = { "SAPISID=new" }
            Account.verify = { Account.Check.OK }
            assertTrue(!Account.refreshNow())
            assertEquals("SAPISID=new", YouTube.cookie)
        } finally {
            YouTube.cookie = null
            System.setProperty("user.home", realHome)
        }
    }
}
