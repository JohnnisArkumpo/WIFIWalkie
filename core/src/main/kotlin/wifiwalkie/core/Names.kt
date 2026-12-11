package wifiwalkie.core

/** The display names people pick. */
object Names {
    /** Longest name, in characters, that the apps accept. */
    const val MAX_LENGTH = 24

    /**
     * [raw] made fit to send: trimmed, at most [MAX_LENGTH] characters, and never
     * more than [Message.MAX_NAME_BYTES] bytes of UTF-8 (which matters for emoji).
     */
    fun clean(raw: String): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        val codePoints = trimmed.codePoints().limit(MAX_LENGTH.toLong()).toArray().toMutableList()
        while (String(codePoints.toIntArray(), 0, codePoints.size).toByteArray(Charsets.UTF_8).size > Message.MAX_NAME_BYTES) {
            codePoints.removeAt(codePoints.size - 1)
        }
        return String(codePoints.toIntArray(), 0, codePoints.size).trim()
    }
}
