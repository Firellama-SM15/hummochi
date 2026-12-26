package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.account.BrowserCookieReader
import java.nio.file.Files
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

class BrowserBlockedTest {
    @Test
    fun aFolderThatOpensHasNoProblem() {
        val dir = Files.createTempDirectory("openable").toFile()
        try {
            assertNull(BrowserCookieReader.listProblem(dir))
        } finally {
            dir.delete()
        }
    }

    @Test
    fun aFolderThatRefusesToOpenIsReported() {
        val dir = Files.createTempDirectory("locked").toFile()
        try {
            dir.setReadable(false, false)
            // a process that can open it anyway (such as root) cannot show this
            assumeTrue(!dir.canRead() || BrowserCookieReader.listProblem(dir) != null)
            assertNotNull(BrowserCookieReader.listProblem(dir))
        } finally {
            dir.setReadable(true, false)
            dir.delete()
        }
    }
}
