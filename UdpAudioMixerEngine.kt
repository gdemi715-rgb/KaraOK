package com.karen.karaoke.tv

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Ultra-Low Latency Dual-Channel UDP PCM Audio Receiver & Mixer.
 * Tuned for both HDMI/wired output and Bluetooth A2DP speakers:
 * - Continuous 5ms zero-PCM keep-alive prevents Bluetooth A2DP sniff/sleep wake-up delay.
 * - Automatic AudioDeviceCallback detects Bluetooth speaker connect/disconnect and tunes AudioTrack.
 * - Stale-frame shedding keeps wireless jitter buffer <= 10ms so vocals stay tightly synced.
 */
class UdpAudioMixerEngine(
    private val context: Context,
    private val udpPort: Int = 55555,
    private val onStatusUpdate: (mic1Active: Boolean, mic1Level: Int, mic2Active: Boolean, mic2Level: Int) -> Unit
) {
    companion object {
        const val SAMPLE_RATE = 48000
        const val SAMPLES_PER_FRAME = 240 // 5ms at 48kHz
        const val AUDIO_BYTES_PER_FRAME = SAMPLES_PER_FRAME * 2 // 480 bytes
        const val HEADER_BYTES = 8
        const val PACKET_SIZE = HEADER_BYTES + AUDIO_BYTES_PER_FRAME // 488 bytes
    }

    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var rxThread: Thread? = null
    private var mixThread: Thread? = null

    // Tight 4-slot queue (20ms max) with stale-frame shedding for minimal Bluetooth + Wi-Fi latency
    private val mic1Queue = ArrayBlockingQueue<ShortArray>(4)
    private val mic2Queue = ArrayBlockingQueue<ShortArray>(4)

    private val lastMic1Seen = AtomicLong(0L)
    private val lastMic2Seen = AtomicLong(0L)
    private val mic1Level = AtomicInteger(0)
    private val mic2Level = AtomicInteger(0)

    @Volatile
    private var activeSfxBuffer: ShortArray? = null
    @Volatile
    private var activeSfxOffset: Int = 0

    @Volatile
    private var isBluetoothA2dp: Boolean = false
    @Volatile
    private var rebuildTrackRequested: Boolean = false

    private var deviceCallback: AudioDeviceCallback? = null

    fun start() {
        if (running.getAndSet(true)) return

        isBluetoothA2dp = detectBluetoothA2dp()
        registerAudioDeviceMonitor()

        rxThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                val ds = DatagramSocket(udpPort).apply {
                    reuseAddress = true
                    receiveBufferSize = 32 * 1024
                }
                socket = ds
                val buf = ByteArray(1024)
                val packet = DatagramPacket(buf, buf.size)

                while (running.get()) {
                    ds.receive(packet)
                    if (packet.length >= PACKET_SIZE && buf[0] == 0x4B.toByte() && buf[1] == 0x4B.toByte()) {
                        val channelId = buf[2].toInt() and 0xFF
                        val samples = ShortArray(SAMPLES_PER_FRAME)
                        ByteBuffer.wrap(buf, HEADER_BYTES, AUDIO_BYTES_PER_FRAME)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                            .get(samples)

                        val rms = computeRmsPercent(samples)
                        val now = System.currentTimeMillis()

                        if (channelId == 1) {
                            lastMic1Seen.set(now)
                            mic1Level.set(rms)
                            // Shed stale frames if > 2 frames (10ms) piled up
                            while (mic1Queue.size >= 2) {
                                mic1Queue.poll()
                            }
                            mic1Queue.offer(samples)
                        } else if (channelId == 2) {
                            lastMic2Seen.set(now)
                            mic2Level.set(rms)
                            while (mic2Queue.size >= 2) {
                                mic2Queue.poll()
                            }
                            mic2Queue.offer(samples)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }, "KaraOKAudioRx").apply { start() }

        mixThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

            var audioTrack = buildOptimalAudioTrack(isBluetoothA2dp)
            audioTrack.play()

            val mixedFrame = ShortArray(SAMPLES_PER_FRAME)
            val silenceFrame = ShortArray(SAMPLES_PER_FRAME)
            var uiTick = 0

            try {
                while (running.get()) {
                    if (rebuildTrackRequested) {
                        rebuildTrackRequested = false
                        try {
                            audioTrack.stop()
                            audioTrack.release()
                        } catch (_: Exception) {
                        }
                        audioTrack = buildOptimalAudioTrack(isBluetoothA2dp)
                        audioTrack.play()
                    }

                    val f1 = mic1Queue.poll()
                    val f2 = mic2Queue.poll()
                    val sfx = activeSfxBuffer
                    var sfxPos = activeSfxOffset

                    val hasAudio = (f1 != null || f2 != null || sfx != null)

                    if (hasAudio) {
                        for (i in 0 until SAMPLES_PER_FRAME) {
                            var sampleSum = 0
                            if (f1 != null) sampleSum += f1[i].toInt()
                            if (f2 != null) sampleSum += f2[i].toInt()
                            if (sfx != null && sfxPos < sfx.size) {
                                sampleSum += sfx[sfxPos].toInt()
                                sfxPos++
                            }
                            if (sampleSum > 32767) sampleSum = 32767
                            else if (sampleSum < -32768) sampleSum = -32768
                            mixedFrame[i] = sampleSum.toShort()
                        }

                        if (sfx != null) {
                            if (sfxPos >= sfx.size) {
                                activeSfxBuffer = null
                                activeSfxOffset = 0
                            } else {
                                activeSfxOffset = sfxPos
                            }
                        }

                        audioTrack.write(mixedFrame, 0, SAMPLES_PER_FRAME, AudioTrack.WRITE_BLOCKING)
                    } else {
                        // Continuous 5ms zero-PCM write keeps Bluetooth A2DP active & awake
                        // so there is zero wake-up lag when the singer starts singing!
                        audioTrack.write(silenceFrame, 0, SAMPLES_PER_FRAME, AudioTrack.WRITE_BLOCKING)
                    }

                    uiTick++
                    if (uiTick >= 25) {
                        uiTick = 0
                        val now = System.currentTimeMillis()
                        val m1On = (now - lastMic1Seen.get()) < 1000L
                        val m2On = (now - lastMic2Seen.get()) < 1000L
                        onStatusUpdate(
                            m1On,
                            if (m1On) mic1Level.get() else 0,
                            m2On,
                            if (m2On) mic2Level.get() else 0
                        )
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    audioTrack.stop()
                    audioTrack.release()
                } catch (_: Exception) {
                }
            }
        }, "KaraOKAudioMix").apply { start() }
    }

    private fun buildOptimalAudioTrack(bluetoothMode: Boolean): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        // For Bluetooth A2DP: 30ms buffer prevents SBC/AAC packet underruns while keeping latency tight.
        // For Wired/HDMI: 20ms buffer for fastest FastMixer path.
        val targetBuf = if (bluetoothMode) {
            max(minBuf, AUDIO_BYTES_PER_FRAME * 6)
        } else {
            max(minBuf, AUDIO_BYTES_PER_FRAME * 4)
        }

        // USAGE_MEDIA routes directly through A2DP media mixer without sample-rate conversion stalls
        val attrBuilder = if (bluetoothMode) {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        } else {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        }

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val trackBuilder = AudioTrack.Builder()
            .setAudioAttributes(attrBuilder.build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(targetBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (!bluetoothMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        return trackBuilder.build()
    }

    private fun detectBluetoothA2dp(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            for (dev in outputs) {
                if (dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                    return true
                }
            }
        }
        @Suppress("DEPRECATION")
        return am.isBluetoothA2dpOn
    }

    private fun registerAudioDeviceMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refreshBluetoothState()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refreshBluetoothState()
                }
            }
            deviceCallback = cb
            am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
        }
    }

    private fun refreshBluetoothState() {
        val nowBt = detectBluetoothA2dp()
        if (nowBt != isBluetoothA2dp) {
            isBluetoothA2dp = nowBt
            rebuildTrackRequested = true
        }
    }

    fun triggerSfx(type: String) {
        activeSfxBuffer = SoundboardSynth.generateSfx(type)
        activeSfxOffset = 0
    }

    fun stop() {
        running.set(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            deviceCallback?.let { cb ->
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.unregisterAudioDeviceCallback(cb)
            }
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        rxThread?.interrupt()
        mixThread?.interrupt()
    }

    private fun computeRmsPercent(samples: ShortArray): Int {
        var sumSq = 0.0
        for (s in samples) {
            val v = s.toDouble()
            sumSq += v * v
        }
        val rms = sqrt(sumSq / samples.size)
        return ((rms / 12000.0) * 100.0).toInt().coerceIn(0, 100)
    }
}
