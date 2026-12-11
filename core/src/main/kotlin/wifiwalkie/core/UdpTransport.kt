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
 * With [multicast] on, the socket also joins the app's multicast group on every
 * network this device is on, and [announce] sends there, so devices on the same
 * network find each other without typing anything. If a network blocks
 * multicast, join codes and gossip still work.
 *
 * There's no connection to set up: packets either arrive or they don't, and
 * they can arrive out of order. [Session] handles both.
 */
class UdpTransport(channel: Int, port: Int = Channels.PORT, multicast: Boolean = true) : Transport {
    private val cipher = ChannelCipher(channel)

    // Address reuse off, so a second copy on the same device fails clearly instead of sharing the port.
    private val socket = MulticastSocket(null).apply {
        reuseAddress = false
        bind(InetSocketAddress(port))
    }
    /** The port actually bound: [port], or one the system picked if [port] was 0 (for tests). */
    val localPort: Int get() = socket.localPort

    private val group = InetSocketAddress(MULTICAST_GROUP, socket.localPort)
    private val multicastInterfaces: List<NetworkInterface> = if (multicast) joinGroup() else emptyList()

    // Part of every packet's nonce, so it must never repeat while this transport is open.
    private val counter = AtomicLong()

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

    /** Sends to the multicast group once on each network. Only called from the session's one worker thread. */
    override fun announce(message: Message) {
        if (multicastInterfaces.isEmpty()) return
        val bytes = seal(message)
        for (network in multicastInterfaces) {
            try {
                socket.networkInterface = network
                socket.send(DatagramPacket(bytes, bytes.size, group))
            } catch (e: IOException) {
                // That network went away, or doesn't allow multicast right now.
            }
        }
    }

    override fun close() = socket.close()

    private fun seal(message: Message) = cipher.seal(message.encode(), message.sessionId, counter.incrementAndGet())

    /** Joins the group on every network that can carry it, and returns those networks. */
    private fun joinGroup(): List<NetworkInterface> {
        socket.timeToLive = 1   // stay on the local network
        val joined = ArrayList<NetworkInterface>()
        for (network in multicastCapableNetworks()) {
            try {
                socket.joinGroup(group, network)
                joined.add(network)
            } catch (e: IOException) {
                System.err.println("Couldn't join multicast on ${network.displayName}: ${e.message}")
            }
        }
        if (joined.isEmpty()) System.err.println("Multicast discovery is off (no network allows it). Join codes still work.")
        return joined
    }

    companion object {
        /** In 239.0.0.0/8, which is set aside for private use on a local network. */
        val MULTICAST_GROUP: InetAddress = InetAddress.getByName("239.255.77.77")

        private fun multicastCapableNetworks(): List<NetworkInterface> = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { network ->
                network.isUp && !network.isLoopback && network.supportsMulticast() &&
                    network.inetAddresses.toList().any { it is Inet4Address }
            }
        } catch (e: IOException) {
            emptyList()
        }
    }
}
