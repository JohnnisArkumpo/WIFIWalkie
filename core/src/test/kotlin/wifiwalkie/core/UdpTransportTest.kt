package wifiwalkie.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UdpTransportTest {

    @Test
    fun `sends to a list of addresses and reports the sender`() {
        val received = LinkedBlockingQueue<Pair<Message, InetSocketAddress>>()
        UdpTransport(1, 0, multicast = false).use { b ->
            b.start { message, from -> received.add(message to from) }
            UdpTransport(1, 0, multicast = false).use { a ->
                a.send(Message.Bye(7), listOf(InetSocketAddress(InetAddress.getLoopbackAddress(), b.localPort)))
                val (message, from) = received.poll(3, TimeUnit.SECONDS) ?: error("nothing arrived")
                assertEquals(Message.Bye(7), message)
                assertEquals(a.localPort, from.port)
            }
        }
    }

    @Test
    fun `a second copy on the same port fails instead of sharing it`() {
        UdpTransport(1, 0, multicast = false).use { first ->
            assertFailsWith<SocketException> { UdpTransport(1, first.localPort, multicast = false) }
        }
    }

    @Test
    fun `an announcement comes back through the multicast group`() {
        // Needs a network that carries multicast; skip quietly on machines with none.
        val hasNetwork = NetworkInterface.getNetworkInterfaces().toList().any { network ->
            network.isUp && !network.isLoopback && network.supportsMulticast() && network.inetAddresses.toList().any { it is Inet4Address }
        }
        if (!hasNetwork) return

        val received = LinkedBlockingQueue<Message>()
        UdpTransport(1, 0).use { transport ->
            transport.start { message, _ -> received.add(message) }
            transport.announce(Message.Hello(99, "Me"))
            assertEquals(Message.Hello(99, "Me"), received.poll(3, TimeUnit.SECONDS))
        }
    }
}
