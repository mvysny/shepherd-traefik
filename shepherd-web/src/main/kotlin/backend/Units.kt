package com.github.mvysny.shepherd.web.backend

import java.util.Locale
import kotlin.math.roundToLong

/**
 * [mb] megabytes for a human: `256 MB`, `1.5 GB`, `3 GB`, `75 GB`, `1.2 TB`. Binary, as
 * `docker run -m` and `df -h` count: 1024 MB reads `1 GB`.
 */
fun formatMb(mb: Long): String {
    if (mb < 1024) return "$mb MB"
    val gb = mb / 1024.0
    return if (gb < 1024) "${roundForHumans(gb)} GB" else "${roundForHumans(gb / 1024)} TB"
}

fun formatMb(mb: Int): String = formatMb(mb.toLong())

/**
 * [used] of [limit] megabytes, the unit said once when both share it: `128 of 256 MB`,
 * `3.2 of 7.5 GB`, `768 MB of 6 GB`.
 */
fun formatMbOf(used: Int, limit: Int): String {
    val u = formatMb(used)
    val l = formatMb(limit)
    return if (u.substringAfter(' ') == l.substringAfter(' ')) "${u.substringBefore(' ')} of $l" else "$u of $l"
}

/** [cores] CPU cores, rounded as [formatMb] rounds: `1 core`, `4 cores`, `0.5 cores`, `0 cores`. */
fun formatCores(cores: Float): String {
    val n = formatCoresNumber(cores)
    return if (n == "1") "1 core" else "$n cores"
}

/** [used] of [limit] CPU cores: `0.03 of 1 core`, `1.5 of 2 cores`. */
fun formatCoresOf(used: Float, limit: Float): String = "${formatCoresNumber(used)} of ${formatCores(limit)}"

private fun formatCoresNumber(cores: Float): String = roundForHumans(cores.toDouble())

/** One decimal below 10, none from 10 on, never a trailing `.0`: `0`, `1.5`, `3`, `75`. */
private fun roundForHumans(value: Double): String =
    if (value < 10) "%.1f".format(Locale.ROOT, value).removeSuffix(".0") else value.roundToLong().toString()
