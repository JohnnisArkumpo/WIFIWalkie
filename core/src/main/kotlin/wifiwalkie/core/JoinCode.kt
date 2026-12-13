package wifiwalkie.core

import java.net.Inet4Address
import java.net.InetAddress

/**
 * A short code such as `KQM-TRB-XAZ` that holds an IPv4 address and a channel, so
 * one person can read it out and another can type it in. It changes nothing about
 * how the network works; it's only an easier way to type an address and channel.
 *
 * The address and channel become one number, `ip × 48 + (channel − 1)`, written as
 * 8 base-26 letters (A = 0 … Z = 25), most significant first, then a check letter.
 * The port is always [Channels.PORT].
 */
object JoinCode {
    private const val DIGITS = 8
    private const val LENGTH = DIGITS + 1

    /** Each weight is coprime with 26, so any single wrong letter changes the check letter. */
    private val WEIGHTS = intArrayOf(1, 3, 5, 7, 9, 11, 15, 17)

    sealed class Result {
        data class Valid(val ipv4: Inet4Address, val channel: Int) : Result()

        /** The right shape, but the check letter doesn't match: a letter was misheard or mistyped. */
        object Typo : Result()

        /** Not a join code at all. */
        object Invalid : Result()
    }

    fun encode(ipv4: Inet4Address, channel: Int): String {
        require(Channels.isValid(channel)) { "No channel $channel" }
        var value = ipToLong(ipv4) * Channels.COUNT + (channel - Channels.FIRST)
        val digits = IntArray(DIGITS)
        for (i in DIGITS - 1 downTo 0) {
            digits[i] = (value % 26).toInt()
            value /= 26
        }
        val letters = (digits.toList() + checkDigit(digits)).map { 'A' + it }.joinToString("")
        return letters.chunked(3).joinToString("-")
    }

    /** How many letters a whole code has, check letter included. */
    const val LETTERS = LENGTH

    /** What someone has typed so far, kept to its letters: capitalized, nothing else, at most [LETTERS]. */
    fun lettersOf(typed: String): String = typed.uppercase().filter { it in 'A'..'Z' }.take(LENGTH)

    /** [letters] (from [lettersOf]) with a dash after every three, as it's typed: "KQ", "KQM-T", "KQM-TRB-XAZ". */
    fun formatTyped(letters: String): String = letters.chunked(3).joinToString("-")

    /** Reads a code typed by a person: case, spaces and dashes don't matter. */
    fun decode(text: String): Result {
        val letters = text.filterNot { it == '-' || it.isWhitespace() }.uppercase()
        if (letters.length != LENGTH || letters.any { it !in 'A'..'Z' }) return Result.Invalid
        val digits = IntArray(DIGITS) { letters[it] - 'A' }
        if (letters[DIGITS] - 'A' != checkDigit(digits)) return Result.Typo

        var value = 0L
        for (digit in digits) value = value * 26 + digit
        val ip = value / Channels.COUNT
        if (ip > 0xFFFF_FFFFL) return Result.Invalid
        val channel = (value % Channels.COUNT).toInt() + Channels.FIRST
        return Result.Valid(longToIp(ip), channel)
    }

    private fun checkDigit(digits: IntArray): Int =
        digits.indices.sumOf { digits[it] * WEIGHTS[it] } % 26

    private fun ipToLong(ip: Inet4Address): Long =
        ip.address.fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xFF) }

    private fun longToIp(value: Long): Inet4Address {
        val bytes = ByteArray(4) { (value shr (8 * (3 - it))).toByte() }
        return InetAddress.getByAddress(bytes) as Inet4Address
    }
}
