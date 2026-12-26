package com.dd3boh.outertune.desktop.ui

/**
 * YouTube's image servers size thumbnails via the `=wNNN-hNNN` URL suffix —
 * the API hands out tiny ones (w120-h120) that look blurry when displayed large.
 * Rewrite the suffix to request a display-appropriate size instead.
 */
fun hqThumbnail(url: String?, px: Int = 640): String? {
    if (url == null) return null
    return SIZE_SUFFIX.replace(url, "=w$px-h$px-l90-rj")
}

/** Card art (about 150 points, sharp on Retina). Decoded images cost memory: 640px is 1.6 MB each. */
fun cardThumbnail(url: String?) = hqThumbnail(url, 300)

/** Small list art (48 points). */
fun rowThumbnail(url: String?) = hqThumbnail(url, 120)

// matches "=w120-h120-l90-rj" style suffixes (optionally with other flags)
private val SIZE_SUFFIX = Regex("=w\\d+-h\\d+(-[a-z0-9]+)*$")
