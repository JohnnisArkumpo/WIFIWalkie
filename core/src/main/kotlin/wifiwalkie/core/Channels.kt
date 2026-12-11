package wifiwalkie.core

/**
 * Walkie-style channels. Everyone on the same channel hears each other; packets
 * from other channels can't be decrypted and are ignored (see [ChannelCipher]).
 */
object Channels {
    const val FIRST = 1
    const val LAST = 48
    const val COUNT = LAST - FIRST + 1

    /** The one port every copy of the program uses. */
    const val PORT = 31771

    fun isValid(channel: Int) = channel in FIRST..LAST
}
