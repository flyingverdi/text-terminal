package dev.textterminal.core

/**
 * Picks an accent colour slot for an app from the first letter of its label,
 * so every app under the same letter shares a colour and neighbouring letters
 * differ. Digits and symbols share one slot.
 */
object LetterAccent {
    fun slot(label: String, slots: Int): Int {
        require(slots > 0) { "slots must be positive" }
        val first = label.trimStart().firstOrNull()?.let { Character.toUpperCase(stripAccent(it)) }
        if (first == null || first !in 'A'..'Z') return 0
        return (first - 'A') % slots
    }

    private fun stripAccent(c: Char): Char =
        java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).first()
}
