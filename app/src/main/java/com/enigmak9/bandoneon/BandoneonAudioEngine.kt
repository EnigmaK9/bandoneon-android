package com.enigmak9.bandoneon

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Low-latency native Kotlin polyphonic Doble A Bandoneon engine.
 * Renders real Anibal Troilo Doble A WAV multi-samples with zero-click sustain looping,
 * bellows expression dynamics, Fila D'Arienzo 1940 (4-bandoneon ensemble) mode,
 * air-valve breath synthesis, and warm stereo chamber reverb.
 */
class BandoneonAudioEngine(private val assets: AssetManager) {

    enum class EngineMode(val label: String) {
        FILA_DARIENZO("Fila D'Arienzo 1940 (4x)"),
        TROILO_SOLO("Troilo Solista (Doble A)"),
    }

    private class LoadedZone(
        val zone: TroiloZone,
        val samples: FloatArray,
        val sampleRate: Int,
        val loopStart: Int,
        val loopEnd: Int,
    )

    private class Voice {
        var active = false
        var channel = 0
        var midi = 60
        var zone: LoadedZone? = null
        var pos = 0.0
        var step = 1.0
        var env = 0f
        var released = false
        var velocity = 0.85f
        var panL = 0.7f
        var panR = 0.7f
    }

    private val sampleRate = 44100
    private val maxVoices = 48
    private val voices = Array(maxVoices) { Voice() }
    private val voiceLock = Any()

    @Volatile private var zones: List<LoadedZone> = emptyList()
    @Volatile private var running = false
    @Volatile var mode: EngineMode = EngineMode.FILA_DARIENZO
    @Volatile var bellowsPressure: Float = 0.82f
    @Volatile var airValveOpen: Boolean = false
    @Volatile var masterGain: Float = 1.05f

    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    // Lightweight stereo comb/delay reverb buffers
    private val delayL1 = FloatArray(1553)
    private val delayL2 = FloatArray(2111)
    private val delayR1 = FloatArray(1667)
    private val delayR2 = FloatArray(2237)
    private var idxL1 = 0
    private var idxL2 = 0
    private var idxR1 = 0
    private var idxR2 = 0
    private var airState = 0f
    private var rng = 0x12345678L

    fun loadSamples(): Int {
        val loaded = mutableListOf<LoadedZone>()
        for (z in BandoneonLayout.TROILO_ZONES) {
            try {
                assets.open(z.assetPath).use { input ->
                    val raw = input.readBytes()
                    val parsed = decodeWavMono(raw)
                    if (parsed != null) {
                        val (pcm, sr) = parsed
                        val ls = (pcm.size * 0.25).toInt().coerceAtLeast(64)
                        val le = (pcm.size * 0.76).toInt().coerceAtLeast(ls + 128)
                        loaded.add(LoadedZone(z, pcm, sr, ls, min(le, pcm.size - 2)))
                    }
                }
            } catch (_: Exception) {
                // Skip unreadable asset gracefully
            }
        }
        zones = loaded
        return loaded.size
    }

    private fun decodeWavMono(bytes: ByteArray): Pair<FloatArray, Int>? {
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte()) return null
        var pos = 12
        var channels = 1
        var sr = 44100
        var bits = 16
        var audioFmt = 1
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val sz = bb.getInt(pos + 4)
            val next = pos + 8 + sz + (sz and 1)
            if (id == "fmt " && pos + 24 <= bytes.size) {
                audioFmt = bb.getShort(pos + 8).toInt() and 0xFFFF
                channels = bb.getShort(pos + 10).toInt() and 0xFFFF
                sr = bb.getInt(pos + 12)
                bits = bb.getShort(pos + 22).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = pos + 8
                dataSize = min(sz, bytes.size - dataOffset)
                break
            }
            if (next <= pos) break
            pos = next
        }
        if (dataOffset < 0 || dataSize <= 0 || channels <= 0) return null

        val bytesPerSample = max(1, bits / 8)
        val frameSize = bytesPerSample * channels
        val numFrames = dataSize / frameSize
        val out = FloatArray(numFrames)
        var peak = 1e-6f

        if (audioFmt == 3 && bits == 32) {
            for (i in 0 until numFrames) {
                var sum = 0f
                val base = dataOffset + i * frameSize
                for (c in 0 until channels) sum += bb.getFloat(base + c * 4)
                val v = sum / channels
                out[i] = v
                val a = abs(v)
                if (a > peak) peak = a
            }
        } else if (bits == 24) {
            for (i in 0 until numFrames) {
                var sum = 0f
                val base = dataOffset + i * frameSize
                for (c in 0 until channels) {
                    val o = base + c * 3
                    var s = (bytes[o].toInt() and 0xFF) or
                        ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                        (bytes[o + 2].toInt() shl 16)
                    if (s and 0x800000 != 0) s = s or -0x1000000
                    sum += s / 8388608f
                }
                val v = sum / channels
                out[i] = v
                val a = abs(v)
                if (a > peak) peak = a
            }
        } else {
            for (i in 0 until numFrames) {
                var sum = 0f
                val base = dataOffset + i * frameSize
                for (c in 0 until channels) {
                    sum += bb.getShort(base + c * 2) / 32768f
                }
                val v = sum / channels
                out[i] = v
                val a = abs(v)
                if (a > peak) peak = a
            }
        }

        val norm = 0.92f / peak
        for (i in out.indices) out[i] *= norm
        return Pair(out, sr)
    }

    fun start() {
        if (running) return
        running = true
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufBytes = max(minBuf, 2048)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        audioTrack = track
        track.play()

        audioThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val frames = 256
            val pcm = ShortArray(frames * 2)
            while (running) {
                renderBlock(pcm, frames)
                try {
                    track.write(pcm, 0, pcm.size)
                } catch (_: Exception) {
                    break
                }
            }
        }, "BandoneonAudioThread").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        audioThread?.join(400)
        audioThread = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    fun noteOn(channel: Int, midi: Int, velocity: Float = 0.88f) {
        val loaded = zones
        if (loaded.isEmpty()) return
        val z = loaded.firstOrNull { midi in it.zone.keyLo..it.zone.keyHi }
            ?: loaded.minByOrNull { abs(it.zone.rootMidi - midi) } ?: return

        val isFila = (mode == EngineMode.FILA_DARIENZO)
        // Fila D'Arienzo layers 2 subtly detuned voices per note for authentic 4-bandoneon orchestra sheen
        val detunes = if (isFila) doubleArrayOf(-5.5, 6.2) else doubleArrayOf(0.0)
        val pans = if (isFila) {
            if (channel == 0) floatArrayOf(-0.42f, -0.14f) else floatArrayOf(0.16f, 0.46f)
        } else {
            if (channel == 0) floatArrayOf(-0.28f) else floatArrayOf(0.28f)
        }
        val velScale = if (isFila) 0.62f else 0.92f

        synchronized(voiceLock) {
            for (k in detunes.indices) {
                val v = allocVoice()
                val semi = (midi - z.zone.rootMidi) + (z.zone.fineCents + detunes[k]) / 100.0
                v.active = true
                v.channel = channel
                v.midi = midi
                v.zone = z
                v.pos = if (k == 0) 0.0 else 180.0
                v.step = 2.0.pow(semi / 12.0) * (z.sampleRate.toDouble() / sampleRate.toDouble())
                v.env = 0f
                v.released = false
                v.velocity = velocity.coerceIn(0.15f, 1.0f) * velScale * (if (channel == 0) 0.80f else 1.0f)
                val p = pans[k]
                v.panL = ((1f - p) * 0.68f).coerceIn(0.2f, 1.0f)
                v.panR = ((1f + p) * 0.68f).coerceIn(0.2f, 1.0f)
            }
        }
    }

    fun noteOff(channel: Int, midi: Int) {
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active && !v.released && v.channel == channel && v.midi == midi) {
                    v.released = true
                }
            }
        }
    }

    fun allNotesOff() {
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active) v.released = true
            }
        }
    }

    private fun allocVoice(): Voice {
        for (v in voices) if (!v.active) return v
        // Steal oldest released or quietest voice
        var best = voices[0]
        for (v in voices) {
            if (v.released && (!best.released || v.env < best.env)) best = v
            else if (!best.released && v.env < best.env) best = v
        }
        return best
    }

    private fun nextNoise(): Float {
        rng = rng * 6364136223846793005L + 1442695040888963407L
        return ((rng ushr 33).toInt() / 2147483648.0f) * 2f - 1f
    }

    private fun renderBlock(out: ShortArray, frames: Int) {
        val pressGain = (0.28f + bellowsPressure.coerceIn(0.05f, 1.0f) * 0.86f) * masterGain
        val attackStep = 1f / (0.009f * sampleRate)
        val releaseFactor = 0.9990f // ~35ms smooth release
        val airOn = airValveOpen
        val revMix = if (mode == EngineMode.FILA_DARIENZO) 0.24f else 0.19f

        synchronized(voiceLock) {
            for (i in 0 until frames) {
                var sumL = 0f
                var sumR = 0f

                for (v in voices) {
                    if (!v.active) continue
                    val z = v.zone
                    if (z == null) {
                        v.active = false
                        continue
                    }
                    val smp = z.samples
                    val p = v.pos
                    val i0 = p.toInt()
                    val frac = (p - i0).toFloat()
                    val raw = if (i0 + 1 < smp.size) {
                        smp[i0] + (smp[i0 + 1] - smp[i0]) * frac
                    } else 0f

                    if (!v.released) {
                        v.env = min(1f, v.env + attackStep)
                    } else {
                        v.env *= releaseFactor
                        if (v.env < 0.0008f) {
                            v.active = false
                            continue
                        }
                    }

                    var nextPos = p + v.step
                    if (nextPos >= z.loopEnd) {
                        nextPos = z.loopStart + ((nextPos - z.loopStart) % (z.loopEnd - z.loopStart))
                    }
                    v.pos = nextPos

                    val gain = raw * v.env * v.velocity * 0.26f
                    sumL += gain * v.panL
                    sumR += gain * v.panR
                }

                // Air valve breath whisper
                if (airOn) {
                    val white = nextNoise()
                    airState = airState * 0.86f + white * 0.14f
                    val airSample = airState * 0.09f * bellowsPressure
                    sumL += airSample
                    sumR += airSample
                }

                sumL *= pressGain
                sumR *= pressGain

                // Warm stereo hall reverb
                val rL1 = delayL1[idxL1]
                val rL2 = delayL2[idxL2]
                val rR1 = delayR1[idxR1]
                val rR2 = delayR2[idxR2]
                delayL1[idxL1] = sumL + rR1 * 0.34f
                delayL2[idxL2] = sumL + rL2 * 0.28f
                delayR1[idxR1] = sumR + rL1 * 0.34f
                delayR2[idxR2] = sumR + rR2 * 0.28f
                idxL1 = (idxL1 + 1) % delayL1.size
                idxL2 = (idxL2 + 1) % delayL2.size
                idxR1 = (idxR1 + 1) % delayR1.size
                idxR2 = (idxR2 + 1) % delayR2.size

                val mixL = tanh((sumL + (rL1 + rL2) * revMix).toDouble()).toFloat() * 0.94f
                val mixR = tanh((sumR + (rR1 + rR2) * revMix).toDouble()).toFloat() * 0.94f

                out[i * 2] = (mixL * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                out[i * 2 + 1] = (mixR * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }
}
