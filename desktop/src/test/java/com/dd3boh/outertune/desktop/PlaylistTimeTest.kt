package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.screens.PlaylistTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaylistTimeTest {
    private fun text(seconds: Long, unknown: Int = 0) = PlaylistTime.text(PlaylistTime.Total(seconds, unknown))

    @Test
    fun timesReadInPlainWords() {
        assertNull(text(0))
        assertEquals("47 min", text(47 * 60L))
        assertEquals("1 hr", text(3600))
        assertEquals("2 hr 5 min", text(2 * 3600L + 5 * 60))
        // seconds round to the nearest minute
        assertEquals("4 min", text(3 * 60L + 40))
        // a plus: some songs' lengths could not be found
        assertEquals("47+ min", text(47 * 60L, unknown = 2))
        assertEquals("2 hr 5+ min", text(2 * 3600L + 5 * 60, unknown = 1))
    }

    @Test
    fun songLengthsAreRememberedInTheDatabase() {
        val realHome = System.getProperty("user.home")
        val home = SignInRetryTest.testHome
        System.setProperty("user.home", home)
        try {
            AppDb.init()
            // never write if this could be the real database
            assertTrue(File(home, ".outertune/outertune.db").exists())
            AppDb.putDurations(mapOf("a" to 200, "b" to 61))
            assertEquals(mapOf("a" to 200, "b" to 61), AppDb.durations(listOf("a", "b", "c")))
            AppDb.putDurations(mapOf("a" to 201))
            assertEquals(201, AppDb.durations(listOf("a"))["a"])
            assertTrue(AppDb.durations(emptyList()).isEmpty())
        } finally {
            System.setProperty("user.home", realHome)
        }
    }
}
