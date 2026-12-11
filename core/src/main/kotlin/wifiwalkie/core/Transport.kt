package wifiwalkie.core

import java.io.Closeable
import java.net.InetSocketAddress

/** Carries [Message]s between this device and the others on its channel. */
interface Transport : Closeable {
    /** Starts receiving. [onMessage] is called on a background thread with each message and the address it came from. */
    fun start(onMessage: (message: Message, from: InetSocketAddress) -> Unit)

    /**
     * Sends [message] to each address in [to], or drops it where that can't be
     * done right now. Safe from any thread; must not block for long.
     */
    fun send(message: Message, to: Collection<InetSocketAddress>)

    /** Sends [message] to every device on the local network that's listening for the app, if the network allows it. */
    fun announce(message: Message)
}
