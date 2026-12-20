package com.karen.karaoke.mic

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.regex.Pattern

data class KaraokeSongItem(
    val videoId: String,
    val title: String,
    val channel: String,
    val duration: String
)

object KaraokeSearchRepository {

    private val pipedMirrors = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.yt"
    )

    private val invidiousMirrors = listOf(
        "https://inv.nadeko.net",
        "https://iv.datura.network"
    )

    fun searchSongs(rawQuery: String, appendKaraoke: Boolean): List<KaraokeSongItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()

        extractYoutubeId(trimmed)?.let { vid ->
            return listOf(
                KaraokeSongItem(
                    videoId = vid,
                    title = "Video YouTube ($vid)",
                    channel = "Tautan Langsung",
                    duration = "YouTube"
                )
            )
        }

        val finalQuery = if (appendKaraoke && !trimmed.contains("karaoke", ignoreCase = true)) {
            "$trimmed karaoke"
        } else {
            trimmed
        }

        val ytResults = searchViaInnerTube(finalQuery)
        if (ytResults.isNotEmpty()) return ytResults

        for (mirror in pipedMirrors) {
            val res = searchViaPiped(mirror, finalQuery)
            if (res.isNotEmpty()) return res
        }

        for (mirror in invidiousMirrors) {
            val res = searchViaInvidious(mirror, finalQuery)
            if (res.isNotEmpty()) return res
        }

        return emptyList()
    }

    private fun extractYoutubeId(input: String): String? {
        val patterns = listOf(
            "(?:youtube\.com/watch\?v=|youtu\.be/|youtube\.com/embed/|youtube\.com/shorts/)([a-zA-Z0-9_-]{11})"
        )
        for (p in patterns) {
            val matcher = Pattern.compile(p).matcher(input)
            if (matcher.find()) return matcher.group(1)
        }
        return null
    }

    private fun searchViaInnerTube(query: String): List<KaraokeSongItem> {
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20241126.01.00")
                        put("hl", "id")
                        put("gl", "ID")
                    })
                })
                put("query", query)
            }

            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return emptyList()

            val responseText = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(responseText)
            val results = mutableListOf<KaraokeSongItem>()
            collectVideoRenderers(root, results)
            results.take(25)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<KaraokeSongItem>) {
        if (out.size >= 25 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val vr = node.getJSONObject("videoRenderer")
                    val videoId = vr.optString("videoId")
                    val title = vr.optJSONObject("title")
                        ?.optJSONArray("runs")
                        ?.optJSONObject(0)
                        ?.optString("text") ?: ""
                    val channel = vr.optJSONObject("ownerText")
                        ?.optJSONArray("runs")
                        ?.optJSONObject(0)
                        ?.optString("text") ?: "YouTube"
                    val duration = vr.optJSONObject("lengthText")
                        ?.optString("simpleText") ?: ""

                    if (videoId.isNotEmpty() && title.isNotEmpty()) {
                        out.add(KaraokeSongItem(videoId, title, channel, duration))
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        collectVideoRenderers(node.get(keys.next()), out)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectVideoRenderers(node.get(i), out)
                }
            }
        }
    }

    private fun searchViaPiped(baseUrl: String, query: String): List<KaraokeSongItem> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("$baseUrl/search?q=$encoded&filter=videos")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            if (conn.responseCode != 200) return emptyList()
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val items = json.optJSONArray("items") ?: return emptyList()
            val list = mutableListOf<KaraokeSongItem>()
            for (i in 0 until items.length()) {
                val obj = items.getJSONObject(i)
                val urlPart = obj.optString("url")
                val vid = urlPart.substringAfter("v=", "")
                if (vid.isNotEmpty()) {
                    val sec = obj.optInt("duration", 0)
                    val durText = if (sec > 0) String.format("%02d:%02d", sec / 60, sec % 60) else ""
                    list.add(
                        KaraokeSongItem(
                            videoId = vid,
                            title = obj.optString("title", "Karaoke"),
                            channel = obj.optString("uploaderName", "YouTube"),
                            duration = durText
                        )
                    )
                }
            }
            list.take(25)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchViaInvidious(baseUrl: String, query: String): List<KaraokeSongItem> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("$baseUrl/api/v1/search?q=$encoded&type=video")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
            }
            if (conn.responseCode != 200) return emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val list = mutableListOf<KaraokeSongItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val vid = obj.optString("videoId")
                if (vid.isNotEmpty()) {
                    val sec = obj.optInt("lengthSeconds", 0)
                    val durText = if (sec > 0) String.format("%02d:%02d", sec / 60, sec % 60) else ""
                    list.add(
                        KaraokeSongItem(
                            videoId = vid,
                            title = obj.optString("title", "Karaoke"),
                            channel = obj.optString("author", "YouTube"),
                            duration = durText
                        )
                    )
                }
            }
            list.take(25)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
