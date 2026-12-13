package wifiwalkie.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Sends each message as one encrypted UDP packet (see [ChannelCipher]) and
 * receives on [port]. Packets that don't decrypt are from another channel and
 * are dropped.
 *
 * With [discovery] on, [announce] reaches every device on the local networks
 * this device is on, two ways, because networks differ in what they allow:
 * - **multicast** to the app's group, which the socket joins on each network;
 * - **broadcast** to each network's broadcast address.
 *
 * Networks come and go (a phone's Wi-Fi drops, roams between access points, or
 * reconnects), so they're looked up again every [RECHECK_MS] and the group is
 * rejoined where needed. If a network blocks both, join codes and gossip still work.
 *
 * There's no connection to set up: packets either arrive or they don't, and
 * they can arrive out of order. [Session] handles both.
 */
class UdpTransport(channel: Int, port: Int = Channels.PORT, private val discovery: Boolean = true) : Transport {
    private val cipher = ChannelCipher(channel)

    // Address reuse off, so a second copy on the same device fails clearly instead of sharing the port.
    private val socket = MulticastSocket(null).apply {
        reuseAddress = false
        bind(InetSocketAddress(port))
        broadcast = true
        timeToLive = 1   // stay on the local network
    }

    /** The port actually bound: [port], or one the system picked if [port] was 0 (for tests). */
    val localPort: Int get() = socket.localPort

    private val group = InetSocketAddress(MULTICAST_GROUP, socket.localPort)

    // Only touched by announce(), which the session calls from one thread.
    private var networks: List<NetworkInterface> = emptyList()
    private var broadcasts: List<InetSocketAddress> = emptyList()
    private var checkedAtNanos = 0L

    // Part of every packet's nonce, so it must never repeat while this transport is open.
    private val counter = AtomicLong()

    init {
        if (discovery) recheckNetworks()
    }

    override fun start(onMessage: (Message, InetSocketAddress) -> Unit) {
        thread(name = "udp-receive", isDaemon = true) {
            // One byte bigger than the largest packet, so an oversized packet shows up as too long and is rejected.
            val buffer = ByteArray(ChannelCipher.MAX_PACKET_SIZE + 1)
            val packet = DatagramPacket(buffer, buffer.size)
            while (!socket.isClosed) {
                try {
                    packet.length = buffer.size
                    socket.receive(packet)
                    val plain = cipher.open(buffer, packet.length) ?: continue
                    val message = Message.decode(plain) ?: continue
                    onMessage(message, packet.socketAddress as InetSocketAddress)
                } catch (e: IOException) {
                    if (!socket.isClosed) System.err.println("UDP receive failed: ${e.message}")
                }
            }
        }
    }

    override fun send(message: Message, to: Collection<InetSocketAddress>) {
        if (to.isEmpty()) return
        // Encrypted once; the same bytes go to everyone.
        val bytes = seal(message)
        for (address in to) {
            try {
                socket.send(DatagramPacket(bytes, bytes.size, address))
            } catch (e: IOException) {
                // Usually means this device has no network right now. The next heartbeat tries again.
            }
        }
    }

    /** Multicast once on each network, plus a broadcast on each. Only called from the session's one worker thread. */
    override fun announce(message: Message) {
        if (!discovery) return
        if (System.nanoTime() - checkedAtNanos > RECHECK_MS * 1_000_000) recheckNetworks()
        val bytes = seal(message)
        for (network in networks) {
            try {
                socket.networkInterface = network
                socket.send(DatagramPacket(bytes, bytes.size, group))
            } catch (e: IOException) {
                // That network went away, or doesn't allow multicast right now; the next recheck sorts it out.
            }
        }
        for (address in broadcasts) {
            try {
                socket.send(DatagramPacket(bytes, bytes.size, address))
            } catch (e: IOException) {
                // Not allowed on this network right now.
            }
        }
    }

    override fun close() = socket.close()

    private fun seal(message: Message) = cipher.seal(message.encode(), message.sessionId, counter.incrementAndGet())

    /**
     * Looks up the networks again and joins the group on each. Joining where it's
     * already joined just fails quietly, so this is safe to repeat; a network that
     * was dropped and came back gets joined afresh.
     */
    private fun recheckNetworks() {
        checkedAtNanos = System.nanoTime()
        val current = localNetworks()
        for (network in current) {
            try {
                socket.joinGroup(group, network)
            } catch (e: IOException) {
                // Already joined on this network, or it doesn't allow it.
            }
        }
        networks = current
        broadcasts = current.flatMap { network ->
            network.interfaceAddresses.mapNotNull { it.broadcast }.map { InetSocketAddress(it, socket.localPort) }
        }.distinct()
    }

    companion object {
        /** In 239.0.0.0/8, which is set aside for private use on a local network. */
        val MULTICAST_GROUP: InetAddress = InetAddress.getByName("239.255.77.77")

        /** How often the device's networks are looked up again. */
        const val RECHECK_MS = 5000L

        private fun localNetworks(): List<NetworkInterface> = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { network ->
                network.isUp && !network.isLoopback && network.supportsMulticast() &&
                    network.inetAddresses.toList().any { it is Inet4Address }
            }
        } catch (e: IOException) {
            emptyList()
        }
    }
}
