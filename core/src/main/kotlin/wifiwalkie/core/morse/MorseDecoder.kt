package wifiwalkie.core.morse

/**
 * Decodes on/off transitions using standard Morse timing and a fixed dit length.
 *
 * Standard timing in units: a dot is 1, a dash 3, the gap inside a letter 1,
 * between letters 3, and between words 7. Call [update] whenever the key changes
 * and also regularly while it's quiet, since letters and spaces are only
 * finished once enough quiet time has passed.
 */
class MorseDecoder(private val unitMs: Long = DEFAULT_UNIT_MS) {
    private var on = false              // whether the key is down right now
    private var changedAt = 0L          // when the key last went down or up
    private var lastMarkAt = 0L         // when the last dot or dash ended
    private var pattern = StringBuilder()   // dots and dashes of the letter in progress
    private var letterEmitted = false   // the current gap has already ended a letter
    private var wordEmitted = false     // the current gap has already ended a word

    /** Returns newly decoded characters, including a space when a word gap completes. */
    @Synchronized
    fun update(signalOn: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        val result = StringBuilder()
        if (signalOn != on) {
            val duration = (nowMs - changedAt).coerceAtLeast(0)
            if (on) {
                // The key just came up: how long it was held makes a dot or a dash.
                pattern.append(if (duration < unitMs * DASH_THRESHOLD_UNITS) '.' else '-')
                lastMarkAt = nowMs
                letterEmitted = false
                wordEmitted = false
            } else {
                flushGaps(nowMs, result)
            }
            on = signalOn
            changedAt = nowMs
        } else if (!on) {
            flushGaps(nowMs, result)
        }
        return result.toString()
    }

    /** Forgets any letter in progress and starts fresh, with the key up. */
    @Synchronized
    fun reset() {
        on = false
        changedAt = System.currentTimeMillis()
        lastMarkAt = changedAt
        pattern = StringBuilder()
        letterEmitted = false
        wordEmitted = false
    }

    /** While the key is up, ends the letter after 3 quiet units and the word after 7, once each. */
    private fun flushGaps(nowMs: Long, output: StringBuilder) {
        val quiet = nowMs - lastMarkAt
        if (pattern.isNotEmpty() && quiet >= unitMs * 3 && !letterEmitted) {
            output.append(decode(pattern.toString()) ?: UNKNOWN)
            pattern = StringBuilder()
            letterEmitted = true
        }
        if (quiet >= unitMs * 7 && !wordEmitted) {
            output.append(' ')
            wordEmitted = true
        }
    }

    private fun decode(code: String): Char? = MORSE[code]

    companion object {
        const val DEFAULT_UNIT_MS = 180L
        /** A press this many units or longer is a dash; anything shorter is a dot. */
        const val DASH_THRESHOLD_UNITS = 2

        /** Shown for a pattern that isn't a letter. Morse has no tilde, so it can't be mistaken for one. */
        const val UNKNOWN = '~'
        private val MORSE = mapOf(
            ".-" to 'A', "-..." to 'B', "-.-." to 'C', "-.." to 'D', "." to 'E', "..-." to 'F',
            "--." to 'G', "...." to 'H', ".." to 'I', ".---" to 'J', "-.-" to 'K', ".-.." to 'L',
            "--" to 'M', "-." to 'N', "---" to 'O', ".--." to 'P', "--.-" to 'Q', ".-." to 'R',
            "..." to 'S', "-" to 'T', "..-" to 'U', "...-" to 'V', ".--" to 'W', "-..-" to 'X',
            "-.--" to 'Y', "--.." to 'Z', "-----" to '0', ".----" to '1', "..---" to '2',
            "...--" to '3', "....-" to '4', "....." to '5', "-...." to '6', "--..." to '7',
            "---.." to '8', "----." to '9'
        )
    }
}
