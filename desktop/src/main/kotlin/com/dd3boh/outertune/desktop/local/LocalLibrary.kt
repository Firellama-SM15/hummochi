package com.dd3boh.outertune.desktop.local

import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

private const val PREFIX = "local:"

/** A song that is a file on this Mac, not something on YouTube. */
val String.isLocalId: Boolean get() = startsWith(PREFIX)
fun localFile(videoId: String): File = File(videoId.removePrefix(PREFIX))

/** Music files in a folder the user picked. Tags and cover art are read with ffmpeg's tools. */
object LocalLibrary {
    private const val FOLDER_KEY = "local_folder"
    private val AUDIO = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "aiff")
    private val cache = HashMap<String, Pair<Long, DesktopPlayer.Track>>()

    var folder: File?
        get() = runCatching { AppDb.init(); AppDb.getSetting(FOLDER_KEY) }.getOrNull()?.takeIf { it.isNotBlank() }?.let(::File)
        set(value) {
            runCatching { AppDb.init(); AppDb.putSetting(FOLDER_KEY, value?.absolutePath ?: "") }
        }

    private fun tool(name: String): String? = (listOf("/opt/homebrew/bin/$name", "/usr/local/bin/$name") +
        System.getenv("PATH").orEmpty().split(File.pathSeparator).map { "$it/$name" }).firstOrNull { File(it).canExecute() }

    /** Every song under [root], by artist then title. Slow the first time; call off the UI thread. */
    @Synchronized
    fun scan(root: File): List<DesktopPlayer.Track> {
        val ffprobe = tool("ffprobe")
        return root.walkTopDown()
            .onEnter { !it.name.startsWith(".") || it == root }
            .maxDepth(8)
            .filter { it.isFile && it.extension.lowercase() in AUDIO && !it.name.startsWith(".") }
            .take(5000)
            .map { file ->
                cache[file.path]?.takeIf { it.first == file.lastModified() }?.second
                    ?: read(file, ffprobe).also { cache[file.path] = file.lastModified() to it }
            }
            .toList()
            .sortedWith(compareBy({ it.artist.orEmpty().lowercase() }, { it.title.lowercase() }))
    }

    private fun run(vararg command: String): String? = runCatching {
        val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = process.inputStream.bufferedReader().readText()
        if (process.waitFor() == 0) out else null
    }.getOrNull()

    private fun read(file: File, ffprobe: String?): DesktopPlayer.Track {
        val info: JsonObject? = ffprobe?.let {
            run(it, "-v", "quiet", "-print_format", "json", "-show_format", "-show_streams", file.absolutePath)
        }?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val streams = info?.get("streams")?.jsonArray?.map { it.jsonObject }.orEmpty()
        // most formats tag the file; ogg and opus tag the audio stream instead
        val tags = (streams.map { it["tags"] } + info?.get("format")?.jsonObject?.get("tags"))
            .filterIsInstance<JsonObject>()
            .flatMap { it.entries }
            .associate { it.key.lowercase() to it.value.jsonPrimitive.content }
        val hasCover = streams.any { it["codec_type"]?.jsonPrimitive?.content == "video" }
        return DesktopPlayer.Track(
            videoId = PREFIX + file.absolutePath,
            title = tags["title"]?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension,
            artist = (tags["artist"] ?: tags["album_artist"])?.takeIf { it.isNotBlank() },
            thumbnail = if (hasCover) cover(file) else null,
        )
    }

    private fun cover(file: File): String? {
        val ffmpeg = tool("ffmpeg") ?: return null
        val key = MessageDigest.getInstance("SHA-1").digest("${file.path}:${file.lastModified()}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val art = File(System.getProperty("user.home"), ".outertune/local-art/$key.jpg")
        if (!art.isFile) {
            art.parentFile.mkdirs()
            run(ffmpeg, "-v", "quiet", "-y", "-i", file.absolutePath, "-an", "-frames:v", "1", "-vf", "scale='min(600,iw)':-2", art.absolutePath)
        }
        return art.takeIf { it.isFile }?.toURI()?.toString()
    }
}
