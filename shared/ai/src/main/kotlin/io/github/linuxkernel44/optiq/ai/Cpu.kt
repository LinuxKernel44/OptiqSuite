package io.github.linuxkernel44.optiq.ai

/** Efficiency cores top out well below this, even the newest ones. In kHz. */
private const val EFFICIENCY_CEILING = 2_800_000

/**
 * As many threads as there are cores worth waiting for, given the top speed of each. Efficiency
 * cores would hold the others back; a slowest group that is still fast, as on chips made only of
 * performance cores, counts.
 */
fun threadCount(topSpeeds: List<Int>): Int {
    val slowest = topSpeeds.minOrNull() ?: return 4
    val fast = if (slowest >= EFFICIENCY_CEILING) topSpeeds.size else topSpeeds.count { it > slowest }
    return if (fast >= 2) fast.coerceAtMost(6) else 4
}
