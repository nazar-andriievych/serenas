package app.serenas.core

/**
 * Whole minutes for each part, adding up to the whole minutes of their sum.
 *
 * Rounding every part down on its own loses up to a minute per part, so a list of parts
 * could show 7 h 30 min under a headline of 7 h 31 min. Here each part is rounded down
 * and the minutes lost go to the parts with the largest remainders (largest remainder method).
 */
fun minuteShares(parts: List<Long>): List<Long> {
    val minute = 60_000L
    val floors = parts.map { it.coerceAtLeast(0) / minute }
    var missing = parts.sumOf { it.coerceAtLeast(0) } / minute - floors.sum()
    val result = floors.toMutableList()
    for (i in parts.indices.sortedByDescending { parts[it].coerceAtLeast(0) % minute }) {
        if (missing <= 0) break
        result[i]++
        missing--
    }
    return result
}
