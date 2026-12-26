package com.dd3boh.outertune.desktop.db

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection

/** Keeps the app's data folder, which holds the YouTube login, private to this user. */
object DataFolder {
    /**
     * Makes [dir] and lets only this user open it. Other accounts on the same computer could
     * otherwise read the login in it. Runs at every start, so older folders are locked too.
     */
    fun lock(dir: File = File(System.getProperty("user.home"), ".outertune")) {
        runCatching {
            dir.mkdirs()
            Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
    }

    /**
     * SQLite leaves replaced and deleted text behind in its file, so an old login could stay
     * there after signing out. This overwrites such text from now on, and once clears out
     * what earlier versions left.
     */
    fun wipeOldData(conn: Connection) {
        conn.createStatement().use { st ->
            st.execute("PRAGMA secure_delete = ON")
            val cleaned = st.executeQuery("PRAGMA user_version").use { it.next() && it.getInt(1) >= 1 }
            if (!cleaned) {
                // a full disk, say, must not stop the app from starting: try again next time
                runCatching {
                    st.execute("VACUUM")
                    st.execute("PRAGMA user_version = 1")
                }
            }
        }
    }
}
