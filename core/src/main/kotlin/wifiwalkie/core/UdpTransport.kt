package wifiwalkie.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Sends each message as one encrypted UDP packet (see [ChannelCipher]) and
 * receives on [port]. Packets that don't decrypt are from another channel and
 * are dropped.
 *
 * There's no connection to set up: packets either arrive or they don't, and
 * they can arrive out of order. [Session] handles both.
 */
class UdpTransport(channel: Int, port: Int = Channels.PORT) : Transport {
    private val cipher = ChannelCipher(channel)
    private val socket = DatagramSocket(port)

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
        val bytes = cipher.seal(message.encode(), message.sessionId, counter.incrementAndGet())
        for (address in to) {
            try {
                socket.send(DatagramPacket(bytes, bytes.size, address))
            } catch (e: IOException) {
                // Usually means this device has no network right now. The next heartbeat tries again.
            }
        }
    }

    override fun announce(message: Message) {
        // Multicast discovery comes in Task G's sprint G7.
    }

    override fun close() = socket.close()
}
