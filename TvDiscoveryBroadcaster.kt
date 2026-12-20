package com.karen.karaoke.tv

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class TvDiscoveryBroadcaster(
    private val getIpAddress: () -> String,
    private val httpPort: Int = 8080,
    private val audioPort: Int = 55555
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        if (running.getAndSet(true)) return
        thread = Thread({
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                }
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                while (running.get()) {
                    val ip = getIpAddress()
                    if (ip.isNotEmpty() && ip != "0.0.0.0") {
                        val payload = "KAREN_KARAOKE_TV|$ip|$httpPort|$audioPort".toByteArray(Charsets.UTF_8)
                        val packet = DatagramPacket(payload, payload.size, broadcastAddr, 55556)
                        try {
                            socket.send(packet)
                        } catch (_: Exception) {
                        }
                    }
                    Thread.sleep(1500)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }, "KaraOKTvBeacon").apply { start() }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
    }
}
