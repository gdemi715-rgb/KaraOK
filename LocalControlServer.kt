package com.karen.karaoke.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class QueueSong(
    val videoId: String,
    val title: String,
    val channel: String,
    val duration: String,
    val addedBy: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("videoId", videoId)
        put("title", title)
        put("channel", channel)
        put("duration", duration)
        put("addedBy", addedBy)
    }
}

class LocalControlServer(
    private val port: Int = 8080,
    private val onPlayVideo: (QueueSong) -> Unit,
    private val onPlayerCommand: (String) -> Unit,
    private val onSfxCommand: (String) -> Unit,
    private val onQueueChanged: (Int) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    val queue = CopyOnWriteArrayList<QueueSong>()
    @Volatile
    var currentSong: QueueSong? = null
    @Volatile
    var musicVolume: Int = 85

    fun start() {
        if (running.getAndSet(true)) return
        acceptThread = Thread({
            try {
                val ss = ServerSocket(port).apply { reuseAddress = true }
                serverSocket = ss
                while (running.get()) {
                    val client = ss.accept()
                    Thread { handleClient(client) }.start()
                }
            } catch (_: Exception) {
            }
        }, "KaraOKHttpControl").apply { start() }
    }

    fun onSongEnded() {
        if (queue.isNotEmpty()) {
            val next = queue.removeAt(0)
            currentSong = next
            onQueueChanged(queue.size)
            onPlayVideo(next)
        } else {
            currentSong = null
            onQueueChanged(0)
            onPlayerCommand("idle")
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 4000
            val input = BufferedInputStream(socket.getInputStream())
            val raw = ByteArray(16384)
            val read = input.read(raw)
            if (read <= 0) {
                socket.close()
                return
            }
            val requestText = String(raw, 0, read, Charsets.UTF_8)
            val lines = requestText.split("\r\n")
            val firstLine = lines.firstOrNull() ?: ""
            val parts = firstLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            val bodyIndex = requestText.indexOf("\r\n\r\n")
            val body = if (bodyIndex >= 0) requestText.substring(bodyIndex + 4) else ""

            val responseJson = routeRequest(method, path, body)
            sendJsonResponse(socket.getOutputStream(), responseJson)
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun routeRequest(method: String, path: String, body: String): JSONObject {
        if (method == "GET" && path == "/state") {
            return buildStateJson()
        }

        val json = try {
            if (body.isNotBlank()) JSONObject(body) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }

        when (path) {
            "/queue/add" -> {
                val song = QueueSong(
                    videoId = json.optString("videoId"),
                    title = json.optString("title", "Lagu Karaoke"),
                    channel = json.optString("channel", "YouTube"),
                    duration = json.optString("duration", ""),
                    addedBy = json.optString("addedBy", "Penyanyi")
                )
                if (song.videoId.isNotEmpty()) {
                    if (currentSong == null) {
                        currentSong = song
                        onPlayVideo(song)
                    } else {
                        queue.add(song)
                    }
                    onQueueChanged(queue.size)
                }
            }
            "/queue/play-now" -> {
                val song = QueueSong(
                    videoId = json.optString("videoId"),
                    title = json.optString("title", "Lagu Karaoke"),
                    channel = json.optString("channel", "YouTube"),
                    duration = json.optString("duration", ""),
                    addedBy = json.optString("addedBy", "Penyanyi")
                )
                if (song.videoId.isNotEmpty()) {
                    currentSong = song
                    onPlayVideo(song)
                    onQueueChanged(queue.size)
                }
            }
            "/queue/remove" -> {
                val idx = json.optInt("index", -1)
                if (idx in 0 until queue.size) {
                    queue.removeAt(idx)
                    onQueueChanged(queue.size)
                }
            }
            "/control" -> {
                val action = json.optString("action")
                when (action) {
                    "next" -> onSongEnded()
                    "vol_up" -> {
                        musicVolume = (musicVolume + 10).coerceIn(0, 100)
                        onPlayerCommand("vol:$musicVolume")
                    }
                    "vol_down" -> {
                        musicVolume = (musicVolume - 10).coerceIn(0, 100)
                        onPlayerCommand("vol:$musicVolume")
                    }
                    else -> onPlayerCommand(action)
                }
            }
            "/sfx" -> {
                val type = json.optString("type", "applause")
                onSfxCommand(type)
            }
        }
        return buildStateJson()
    }

    private fun buildStateJson(): JSONObject {
        val arr = JSONArray()
        for (item in queue) {
            arr.put(item.toJson())
        }
        return JSONObject().apply {
            put("ok", true)
            put("currentSong", currentSong?.toJson() ?: JSONObject.NULL)
            put("queue", arr)
            put("musicVolume", musicVolume)
        }
    }

    private fun sendJsonResponse(out: OutputStream, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        out.write(header)
        out.write(bytes)
        out.flush()
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        acceptThread?.interrupt()
    }
}
