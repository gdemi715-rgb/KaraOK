package com.karen.karaoke.mic

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

data class TvQueueEntry(
    val videoId: String,
    val title: String,
    val addedBy: String
)

data class TvRemoteState(
    val connected: Boolean,
    val tvIp: String,
    val currentTitle: String,
    val queue: List<TvQueueEntry>
)

class TvClientController(
    private val onTvDiscovered: (ip: String, httpPort: Int, audioPort: Int) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var listenerThread: Thread? = null

    @Volatile
    var tvIp: String = ""
    @Volatile
    var httpPort: Int = 8080
    @Volatile
    var audioPort: Int = 55555

    fun startDiscovery() {
        if (running.getAndSet(true)) return
        listenerThread = Thread({
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(55556).apply {
                    reuseAddress = true
                    broadcast = true
                }
                val buf = ByteArray(256)
                val pkt = DatagramPacket(buf, buf.size)
                while (running.get()) {
                    socket.receive(pkt)
                    val msg = String(buf, 0, pkt.length, Charsets.UTF_8)
                    if (msg.startsWith("KAREN_KARAOKE_TV|")) {
                        val parts = msg.split("|")
                        val ip = parts.getOrNull(1) ?: ""
                        val hPort = parts.getOrNull(2)?.toIntOrNull() ?: 8080
                        val aPort = parts.getOrNull(3)?.toIntOrNull() ?: 55555
                        if (ip.isNotEmpty() && ip != "0.0.0.0") {
                            tvIp = ip
                            httpPort = hPort
                            audioPort = aPort
                            onTvDiscovered(ip, hPort, aPort)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }, "KaraOKTvDiscovery").apply { start() }
    }

    fun stopDiscovery() {
        running.set(false)
        listenerThread?.interrupt()
    }

    fun addSongToQueue(song: KaraokeSongItem, addedBy: String): TvRemoteState? {
        val body = JSONObject().apply {
            put("videoId", song.videoId)
            put("title", song.title)
            put("channel", song.channel)
            put("duration", song.duration)
            put("addedBy", addedBy)
        }
        return postJson("/queue/add", body)
    }

    fun removeQueueAt(index: Int): TvRemoteState? {
        return postJson("/queue/remove", JSONObject().put("index", index))
    }

    fun sendControl(action: String): TvRemoteState? {
        return postJson("/control", JSONObject().put("action", action))
    }

    fun sendSfx(type: String): TvRemoteState? {
        return postJson("/sfx", JSONObject().put("type", type))
    }

    fun fetchState(): TvRemoteState? {
        val ip = tvIp
        if (ip.isEmpty()) return null
        return try {
            val url = URL("http://$ip:$httpPort/state")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            if (conn.responseCode != 200) return null
            parseState(ip, conn.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(path: String, payload: JSONObject): TvRemoteState? {
        val ip = tvIp
        if (ip.isEmpty()) return null
        return try {
            val url = URL("http://$ip:$httpPort$path")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 2500
                readTimeout = 2500
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return null
            parseState(ip, conn.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        }
    }

    private fun parseState(ip: String, text: String): TvRemoteState {
        val json = JSONObject(text)
        val curr = json.optJSONObject("currentSong")
        val currentTitle = curr?.optString("title", "Tidak ada") ?: "Tidak ada"
        val qArr = json.optJSONArray("queue")
        val qList = mutableListOf<TvQueueEntry>()
        if (qArr != null) {
            for (i in 0 until qArr.length()) {
                val obj = qArr.getJSONObject(i)
                qList.add(
                    TvQueueEntry(
                        videoId = obj.optString("videoId"),
                        title = obj.optString("title"),
                        addedBy = obj.optString("addedBy")
                    )
                )
            }
        }
        return TvRemoteState(true, ip, currentTitle, qList)
    }
}
