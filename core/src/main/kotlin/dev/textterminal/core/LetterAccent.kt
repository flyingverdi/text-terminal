package dev.textterminal.core

import java.text.Normalizer

/**
 * Picks accent colour slots for the app list by letter group.
 *
 * Each time the first letter changes going down the list, the next slot is
 * used, wrapping around at the end. So the colours step through the palette
 * in order (A, B, D, G get slots 0, 1, 2, 3 even when C, E and F have no apps),
 * and neighbouring groups never share a colour.
 */
object LetterAccent {
    fun groupSlots(labels: List<String>, slots: Int): List<Int> {
        require(slots > 0) { "slots must be positive" }
        var group = -1
        var previous: Char? = null
        return labels.map { label ->
            val key = groupKey(label)
            if (group < 0 || key != previous) {
                group++
                previous = key
            }
            group % slots
        }
    }

    /** The upper-case base letter of a label; digits and symbols all share '#'. */
    fun groupKey(label: String): Char {
        val first = label.trimStart().firstOrNull() ?: return '#'
        val base = Character.toUpperCase(Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first())
        return if (base in 'A'..'Z') base else '#'
    }
}
