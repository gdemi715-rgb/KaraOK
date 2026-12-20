package com.karen.karaoke.mic

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

class UdpMicStreamer(
    private val onLevelUpdate: (Int) -> Unit
) {
    companion object {
        const val SAMPLE_RATE = 48000
        const val SAMPLES_PER_FRAME = 240
        const val AUDIO_BYTES = SAMPLES_PER_FRAME * 2
        const val HEADER_BYTES = 8
        const val PACKET_BYTES = HEADER_BYTES + AUDIO_BYTES
    }

    val dsp = VocalDspProcessor(SAMPLE_RATE)
    private val streaming = AtomicBoolean(false)
    private var captureThread: Thread? = null

    @Volatile
    var targetIp: String = ""

    @Volatile
    var targetPort: Int = 55555

    @Volatile
    var channelId: Int = 1

    fun isRunning(): Boolean = streaming.get()

    @SuppressLint("MissingPermission")
    fun start() {
        if (streaming.getAndSet(true)) return

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = max(minBuf, AUDIO_BYTES * 4)

            val audioSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                MediaRecorder.AudioSource.UNPROCESSED
            } else {
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            }

            var recorder = AudioRecord(
                audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }

            val socket = DatagramSocket()
            val frameSamples = ShortArray(SAMPLES_PER_FRAME)
            val packetBytes = ByteArray(PACKET_BYTES)
            val byteBuf = ByteBuffer.wrap(packetBytes).order(ByteOrder.LITTLE_ENDIAN)
            var seq = 0
            var uiTick = 0

            try {
                recorder.startRecording()
                while (streaming.get()) {
                    val read = recorder.read(frameSamples, 0, SAMPLES_PER_FRAME)
                    if (read == SAMPLES_PER_FRAME) {
                        dsp.processInPlace(frameSamples)

                        val ip = targetIp
                        if (ip.isNotEmpty() && ip != "0.0.0.0") {
                            packetBytes[0] = 0x4B
                            packetBytes[1] = 0x4B
                            packetBytes[2] = channelId.toByte()
                            packetBytes[3] = 0x01
                            packetBytes[4] = (seq shr 24).toByte()
                            packetBytes[5] = (seq shr 16).toByte()
                            packetBytes[6] = (seq shr 8).toByte()
                            packetBytes[7] = seq.toByte()
                            seq++

                            byteBuf.position(HEADER_BYTES)
                            byteBuf.asShortBuffer().put(frameSamples)

                            try {
                                val addr = InetAddress.getByName(ip)
                                val pkt = DatagramPacket(packetBytes, PACKET_BYTES, addr, targetPort)
                                socket.send(pkt)
                            } catch (_: Exception) {
                            }
                        }

                        uiTick++
                        if (uiTick >= 16) {
                            uiTick = 0
                            onLevelUpdate(computeRms(frameSamples))
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder.stop()
                    recorder.release()
                } catch (_: Exception) {
                }
                try {
                    socket.close()
                } catch (_: Exception) {
                }
                onLevelUpdate(0)
            }
        }, "KaraOKMicCapture").apply { start() }
    }

    fun stop() {
        streaming.set(false)
        captureThread?.interrupt()
    }

    private fun computeRms(samples: ShortArray): Int {
        var sum = 0.0
        for (s in samples) {
            val v = s.toDouble()
            sum += v * v
        }
        return ((sqrt(sum / samples.size) / 12000.0) * 100.0).toInt().coerceIn(0, 100)
    }
}
