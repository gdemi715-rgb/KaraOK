package com.karen.karaoke.tv

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var youtubeWebView: WebView
    private lateinit var idleOverlay: View
    private lateinit var tvIpAddressLarge: TextView
    private lateinit var tvHudIp: TextView
    private lateinit var tvMic1Status: TextView
    private lateinit var tvMic2Status: TextView
    private lateinit var pbMic1: ProgressBar
    private lateinit var pbMic2: ProgressBar
    private lateinit var tvQueueCount: TextView
    private lateinit var tvBannerNotify: TextView

    private lateinit var audioMixer: UdpAudioMixerEngine
    private lateinit var controlServer: LocalControlServer
    private lateinit var discoveryBroadcaster: TvDiscoveryBroadcaster

    private val uiHandler = Handler(Looper.getMainLooper())
    private var playerReady = false
    private var pendingVideoId: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        youtubeWebView = findViewById(R.id.youtubeWebView)
        idleOverlay = findViewById(R.id.idleOverlay)
        tvIpAddressLarge = findViewById(R.id.tvIpAddressLarge)
        tvHudIp = findViewById(R.id.tvHudIp)
        tvMic1Status = findViewById(R.id.tvMic1Status)
        tvMic2Status = findViewById(R.id.tvMic2Status)
        pbMic1 = findViewById(R.id.pbMic1)
        pbMic2 = findViewById(R.id.pbMic2)
        tvQueueCount = findViewById(R.id.tvQueueCount)
        tvBannerNotify = findViewById(R.id.tvBannerNotify)

        setupYoutubePlayer()

        val ip = getLocalWifiIp()
        tvIpAddressLarge.text = "IP TV: $ip"
        tvHudIp.text = "IP: $ip"

        audioMixer = UdpAudioMixerEngine(this, 55555) { m1On, m1Lvl, m2On, m2Lvl ->
            uiHandler.post {
                tvMic1Status.text = if (m1On) "MIC 1: ON" else "MIC 1: OFF"
                tvMic1Status.setTextColor(if (m1On) Color.parseColor("#38BDF8") else Color.parseColor("#64748B"))
                pbMic1.progress = m1Lvl

                tvMic2Status.text = if (m2On) "MIC 2: ON" else "MIC 2: OFF"
                tvMic2Status.setTextColor(if (m2On) Color.parseColor("#F43F5E") else Color.parseColor("#64748B"))
                pbMic2.progress = m2Lvl
            }
        }

        controlServer = LocalControlServer(
            port = 8080,
            onPlayVideo = { song ->
                uiHandler.post {
                    idleOverlay.visibility = View.GONE
                    showBanner("Memutar: ${song.title} (${song.addedBy})")
                    loadYoutubeVideo(song.videoId)
                }
            },
            onPlayerCommand = { cmd ->
                uiHandler.post {
                    when {
                        cmd == "toggle" -> youtubeWebView.evaluateJavascript("togglePlayPause();", null)
                        cmd == "restart" -> youtubeWebView.evaluateJavascript("restartVideo();", null)
                        cmd == "idle" -> {
                            idleOverlay.visibility = View.VISIBLE
                            youtubeWebView.evaluateJavascript("stopVideo();", null)
                        }
                        cmd.startsWith("vol:") -> {
                            val vol = cmd.removePrefix("vol:").toIntOrNull() ?: 85
                            youtubeWebView.evaluateJavascript("setPlayerVolume($vol);", null)
                            showBanner("Volume Musik: $vol%")
                        }
                    }
                }
            },
            onSfxCommand = { type ->
                audioMixer.triggerSfx(type)
                uiHandler.post {
                    val label = when (type) {
                        "applause" -> "TEPUK TANGAN!"
                        "cheer" -> "SORAK MERIAH!"
                        "airhorn" -> "TEROMPET PESTA!"
                        "drumroll" -> "DRUM ROLL!"
                        else -> "EFEK SUARA!"
                    }
                    showBanner(label)
                }
            },
            onQueueChanged = { count ->
                uiHandler.post {
                    tvQueueCount.text = "Antrean: $count lagu"
                }
            }
        )

        discoveryBroadcaster = TvDiscoveryBroadcaster(
            getIpAddress = { getLocalWifiIp() },
            httpPort = 8080,
            audioPort = 55555
        )

        audioMixer.start()
        controlServer.start()
        discoveryBroadcaster.start()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupYoutubePlayer() {
        youtubeWebView.setBackgroundColor(Color.BLACK)
        val settings = youtubeWebView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 9; MiTV-MSSP2) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        youtubeWebView.webChromeClient = WebChromeClient()
        youtubeWebView.webViewClient = WebViewClient()
        youtubeWebView.addJavascriptInterface(TvJsBridge(), "AndroidTvBridge")

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <style>
                html, body { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
                #player { width:100%; height:100%; }
              </style>
            </head>
            <body>
              <div id="player"></div>
              <script src="https://www.youtube.com/iframe_api"></script>
              <script>
                var player = null;
                function onYouTubeIframeAPIReady() {
                  player = new YT.Player('player', {
                    width: '100%',
                    height: '100%',
                    playerVars: {
                      autoplay: 1,
                      controls: 0,
                      rel: 0,
                      modestbranding: 1,
                      playsinline: 1,
                      iv_load_policy: 3
                    },
                    events: {
                      onReady: function() { AndroidTvBridge.onPlayerReady(); },
                      onStateChange: function(e) {
                        if (e.data === 0) { AndroidTvBridge.onVideoEnded(); }
                      },
                      onError: function() { AndroidTvBridge.onVideoEnded(); }
                    }
                  });
                }
                function playVideoById(vid) {
                  if (player && player.loadVideoById) {
                    player.loadVideoById(vid);
                    player.playVideo();
                  }
                }
                function togglePlayPause() {
                  if (!player || !player.getPlayerState) return;
                  if (player.getPlayerState() === 1) player.pauseVideo();
                  else player.playVideo();
                }
                function restartVideo() {
                  if (player && player.seekTo) { player.seekTo(0); player.playVideo(); }
                }
                function stopVideo() {
                  if (player && player.stopVideo) player.stopVideo();
                }
                function setPlayerVolume(v) {
                  if (player && player.setVolume) player.setVolume(v);
                }
              </script>
            </body>
            </html>
        """.trimIndent()

        youtubeWebView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
    }

    private fun loadYoutubeVideo(videoId: String) {
        if (playerReady) {
            youtubeWebView.evaluateJavascript("playVideoById('$videoId');", null)
        } else {
            pendingVideoId = videoId
        }
    }

    inner class TvJsBridge {
        @JavascriptInterface
        fun onPlayerReady() {
            uiHandler.post {
                playerReady = true
                pendingVideoId?.let { vid ->
                    pendingVideoId = null
                    youtubeWebView.evaluateJavascript("playVideoById('$vid');", null)
                }
            }
        }

        @JavascriptInterface
        fun onVideoEnded() {
            controlServer.onSongEnded()
        }
    }

    private fun showBanner(msg: String) {
        tvBannerNotify.text = msg
        tvBannerNotify.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideBannerRunnable)
        uiHandler.postDelayed(hideBannerRunnable, 3000)
    }

    private val hideBannerRunnable = Runnable {
        tvBannerNotify.visibility = View.GONE
    }

    private fun getLocalWifiIp(): String {
        try {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
            val ipInt = wm?.connectionInfo?.ipAddress ?: 0
            if (ipInt != 0) {
                return String.format(
                    Locale.US,
                    "%d.%d.%d.%d",
                    ipInt and 0xff,
                    ipInt shr 8 and 0xff,
                    ipInt shr 16 and 0xff,
                    ipInt shr 24 and 0xff
                )
            }
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: ""
                    }
                }
            }
        } catch (_: Exception) {
        }
        return "0.0.0.0"
    }

    override fun onDestroy() {
        super.onDestroy()
        discoveryBroadcaster.stop()
        controlServer.stop()
        audioMixer.stop()
        youtubeWebView.destroy()
    }
}
