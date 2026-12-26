package com.dd3boh.outertune.desktop.stats

import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Listen(val track: DesktopPlayer.Track, val startedAt: Long, val seconds: Double)

data class SongStat(val track: DesktopPlayer.Track, val plays: Int, val seconds: Double)
data class ArtistStat(val name: String, val plays: Int, val seconds: Double, val thumbnail: String?)

enum class Period(val label: String) { WEEK("This week"), MONTH("This month"), YEAR("This year"), ALL("All time") }

data class Summary(
    val plays: Int,
    val seconds: Double,
    val songCount: Int,
    val artistCount: Int,
    val songs: List<SongStat>,
    val artists: List<ArtistStat>,
    /** Longest run of days in a row with music. */
    val streakDays: Int,
    val busiestDay: LocalDate?,
    val busiestDaySeconds: Double,
    /** "in the evening" and so on. */
    val favouriteTime: String?,
    val firstDay: LocalDate?,
)

/** The first day a period covers. */
fun Period.from(today: LocalDate): LocalDate = when (this) {
    Period.WEEK -> today.minusDays(6)
    Period.MONTH -> today.withDayOfMonth(1)
    Period.YEAR -> today.withDayOfYear(1)
    Period.ALL -> LocalDate.of(1970, 1, 1)
}

fun summarize(all: List<Listen>, period: Period, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Summary {
    fun time(l: Listen) = Instant.ofEpochMilli(l.startedAt).atZone(zone)
    val from = period.from(today)
    val listens = all.filter { !time(it).toLocalDate().isBefore(from) }

    val songs = listens.groupBy { it.track.videoId }.values.map { group ->
        SongStat(group.maxBy { it.startedAt }.track, group.size, group.sumOf { it.seconds })
    }.sortedWith(compareByDescending<SongStat> { it.plays }.thenByDescending { it.seconds })

    val artists = listens.flatMap { l ->
        l.track.artist.orEmpty().split(", ").filter { it.isNotBlank() }.map { it to l }
    }.groupBy({ it.first }, { it.second }).map { (name, group) ->
        ArtistStat(name, group.size, group.sumOf { it.seconds }, group.maxBy { it.startedAt }.track.thumbnail)
    }.sortedWith(compareByDescending<ArtistStat> { it.plays }.thenByDescending { it.seconds })

    val days = listens.groupBy { time(it).toLocalDate() }
    var streak = 0
    var run = 0
    var previous: LocalDate? = null
    for (day in days.keys.sorted()) {
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        streak = maxOf(streak, run)
        previous = day
    }
    // songs carried over from the old history have no length, so count plays then
    val busiest = days.entries.maxWithOrNull(
        compareBy<Map.Entry<LocalDate, List<Listen>>> { e -> e.value.sumOf { it.seconds } }.thenBy { it.value.size }
    )
    val favourite = listens.groupingBy {
        when (time(it).hour) {
            in 5..11 -> "in the morning"
            in 12..16 -> "in the afternoon"
            in 17..21 -> "in the evening"
            else -> "late at night"
        }
    }.eachCount().maxByOrNull { it.value }?.key

    return Summary(
        plays = listens.size,
        seconds = listens.sumOf { it.seconds },
        songCount = songs.size,
        artistCount = artists.size,
        songs = songs,
        artists = artists,
        streakDays = streak,
        busiestDay = busiest?.key,
        busiestDaySeconds = busiest?.value?.sumOf { it.seconds } ?: 0.0,
        favouriteTime = favourite,
        firstDay = days.keys.minOrNull(),
    )
}
