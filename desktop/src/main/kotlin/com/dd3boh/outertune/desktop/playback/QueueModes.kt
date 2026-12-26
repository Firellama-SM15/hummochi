package com.dd3boh.outertune.desktop.playback

/** Queue rules for shuffle and repeat, kept free of player state so they can be tested. */

enum class RepeatMode { OFF, ALL, ONE }

/** [queue] with everything after [index] in random order; played songs stay put. */
fun <T> shuffleUpcoming(queue: List<T>, index: Int): List<T> =
    queue.take(index + 1) + queue.drop(index + 1).shuffled()

/** Where to go when a song ends by itself; null = stop. */
fun indexAfterSongEnds(index: Int, size: Int, repeat: RepeatMode): Int? = when {
    index !in 0 until size -> null
    repeat == RepeatMode.ONE -> index
    index + 1 < size -> index + 1
    repeat == RepeatMode.ALL -> 0
    else -> null
}

/** The queue is nearly used up and nothing else (repeat) would keep the music going. */
fun needsMoreSongs(index: Int, size: Int, repeat: RepeatMode): Boolean =
    repeat == RepeatMode.OFF && index in 0 until size && size - 1 - index <= 1

/** [suggested] without repeats and without anything already in [queue]. */
fun <T> freshSongs(queue: List<T>, suggested: List<T>, id: (T) -> String): List<T> {
    val seen = queue.mapTo(HashSet(), id)
    return suggested.filter { seen.add(id(it)) }
}

/** An edited queue, and where the current song ended up in it. */
data class Edited<T>(val queue: List<T>, val index: Int)

fun <T> insertedNext(queue: List<T>, index: Int, item: T): Edited<T> =
    Edited(queue.toMutableList().apply { add(index + 1, item) }, index)

/** The song at [from] dragged to [to]. */
fun <T> moved(queue: List<T>, index: Int, from: Int, to: Int): Edited<T> {
    if (from !in queue.indices || to !in queue.indices || from == to) return Edited(queue, index)
    val list = queue.toMutableList()
    list.add(to, list.removeAt(from))
    val now = when {
        index == from -> to
        index in (from + 1)..to -> index - 1
        index in to until from -> index + 1
        else -> index
    }
    return Edited(list, now)
}

/** Without the song at [at]. Removing the current one leaves its successor (or the last song) current. */
fun <T> removed(queue: List<T>, index: Int, at: Int): Edited<T> {
    if (at !in queue.indices) return Edited(queue, index)
    val list = queue.toMutableList().apply { removeAt(at) }
    val now = if (at < index) index - 1 else index.coerceAtMost(list.lastIndex)
    return Edited(list, now)
}
