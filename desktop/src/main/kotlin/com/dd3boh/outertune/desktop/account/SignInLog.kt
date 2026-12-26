package com.dd3boh.outertune.desktop.account

import java.io.File
import java.time.LocalTime

/**
 * ~/.outertune/signin.log: the steps of a sign-in, for troubleshooting.
 * NEVER pass cookie values, account names or emails here.
 */
object SignInLog {
    private val file = File(System.getProperty("user.home"), ".outertune/signin.log")

    @Synchronized
    fun log(message: String) {
        runCatching {
            file.parentFile?.mkdirs()
            if (file.length() > 50_000) file.delete()
            file.appendText("${LocalTime.now().withNano(0)}  $message\n")
        }
    }

    /** Error type plus the first line of its message, without any response body. */
    fun describe(t: Throwable) =
        "${t::class.simpleName}: ${t.message?.substringBefore("Text:")?.substringBefore("JSON input")?.lineSequence()?.firstOrNull()?.take(160)}"
}
