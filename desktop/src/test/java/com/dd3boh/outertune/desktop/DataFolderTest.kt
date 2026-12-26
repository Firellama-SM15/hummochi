package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.db.DataFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataFolderTest {
    private val oldLogin = "PRETEND-OLD-LOGIN-" + "x".repeat(300)

    private fun inTempFolder(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("datafolder").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    private fun open(file: File): Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")

    private fun Connection.run(sql: String) = createStatement().use { it.execute(sql) }

    private fun signInThenOut(c: Connection) {
        c.run("CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT)")
        c.run("INSERT OR REPLACE INTO settings VALUES('login', '$oldLogin')")
        c.run("INSERT OR REPLACE INTO settings VALUES('login', '')")
    }

    private fun holdsOldLogin(file: File) = String(file.readBytes(), Charsets.ISO_8859_1).contains("PRETEND-OLD-LOGIN")

    @Test
    fun anOpenFolderIsLockedToThisUser() = inTempFolder { dir ->
        val data = File(dir, "data").apply { mkdirs() }
        Files.setPosixFilePermissions(data.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        DataFolder.lock(data)
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(data.toPath())))
    }

    @Test
    fun signingOutLeavesNoLoginInTheFile() = inTempFolder { dir ->
        val file = File(dir, "a.db")
        open(file).use { DataFolder.wipeOldData(it); signInThenOut(it) }
        assertFalse(holdsOldLogin(file))
    }

    @Test
    fun aLoginLeftByAnEarlierVersionIsClearedAndTheRestKept() = inTempFolder { dir ->
        val file = File(dir, "b.db")
        open(file).use {
            it.run("PRAGMA secure_delete = OFF")
            signInThenOut(it)
            it.run("INSERT INTO settings VALUES('theme', 'keep me')")
        }
        assertTrue("this test needs a leftover to clear", holdsOldLogin(file))
        open(file).use { c ->
            DataFolder.wipeOldData(c)
            c.createStatement().use { st ->
                st.executeQuery("SELECT value FROM settings WHERE key='theme'").use { it.next(); assertEquals("keep me", it.getString(1)) }
            }
        }
        assertFalse(holdsOldLogin(file))
    }
}
