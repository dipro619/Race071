package com.neonrush.racer.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Fully synthesised audio - no sound files. A background thread streams 16-bit PCM
 * to an [AudioTrack]: an engine tone whose pitch tracks speed, rain/wind noise, a
 * nitro roar, and one-shot coin / crash / click effects.
 */
class AudioEngine {
    /** Master switch (the Sound toggle). */
    @Volatile var enabled = true

    /** 0..~1.3, drives engine pitch and wind level. */
    @Volatile var engineLevel = 0f

    /** 0..1 engine loudness (0 in menus/pause). */
    @Volatile var engineGain = 0f

    /** 0..1 nitro roar. */
    @Volatile var nitro = 0f

    /** 0..1 rain ambience. */
    @Volatile var ambience = 1f

    private val coinTrigger = AtomicInteger()
    private val crashTrigger = AtomicInteger()
    private val clickTrigger = AtomicInteger()

    @Volatile private var running = false
    private var thread: Thread? = null

    fun playCoin() = coinTrigger.incrementAndGet()
    fun playCrash() = crashTrigger.incrementAndGet()
    fun playClick() = clickTrigger.incrementAndGet()

    fun start() {
        if (thread != null) return
        running = true
        thread = Thread({ loop() }, "neon-audio").apply {
            priority = Thread.MAX_PRIORITY - 1
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            thread?.join(400)
        } catch (_: InterruptedException) {
        }
        thread = null
    }

    private fun loop() {
        val minBuffer = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuffer, BLOCK * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (t: Throwable) {
            return   // no audio output available: the game simply runs silent
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return
        }
        track.play()

        val out = ShortArray(BLOCK)
        val dt = 1f / RATE
        var seed = 22222
        // oscillator / filter state
        var phase = 0f; var subPhase = 0f
        var engineLp = 0f; var noiseLp = 0f; var windLp = 0f; var nitroLp = 0f
        var level = 0f; var gain = 0f; var boost = 0f; var amb = 0f
        // one-shot timers (< 0 = idle)
        var coinT = -1f; var crashT = -1f; var clickT = -1f
        var coinSeen = coinTrigger.get(); var crashSeen = crashTrigger.get(); var clickSeen = clickTrigger.get()

        while (running) {
            // retrigger one-shots requested since the last block
            coinTrigger.get().let { if (it != coinSeen) { coinSeen = it; coinT = 0f } }
            crashTrigger.get().let { if (it != crashSeen) { crashSeen = it; crashT = 0f } }
            clickTrigger.get().let { if (it != clickSeen) { clickSeen = it; clickT = 0f } }

            val on = enabled
            val targetLevel = engineLevel
            val targetGain = if (on) engineGain else 0f
            val targetBoost = if (on) nitro else 0f
            val targetAmb = if (on) ambience else 0f

            for (i in 0 until BLOCK) {
                // smooth control values per sample to avoid zipper noise
                level += (targetLevel - level) * 0.0008f
                gain += (targetGain - gain) * 0.0008f
                boost += (targetBoost - boost) * 0.0012f
                amb += (targetAmb - amb) * 0.0005f

                seed = seed * 1664525 + 1013904223
                val white = ((seed ushr 9) and 0x7FFF) / 16383.5f - 1f

                // engine: saw + sub-octave square + second harmonic through a low-pass
                val freq = 42f + 150f * level + 25f * boost
                phase += freq * dt; if (phase >= 1f) phase -= 1f
                subPhase += freq * 0.5f * dt; if (subPhase >= 1f) subPhase -= 1f
                val saw = 2f * phase - 1f
                val sub = if (subPhase < 0.5f) 1f else -1f
                val harm = sin(TWO_PI * phase * 2f)
                val raw = saw * 0.45f + sub * 0.30f + harm * 0.25f
                engineLp += (raw - engineLp) * (0.06f + 0.22f * level)
                var s = engineLp * gain * (0.16f + 0.10f * level)

                // rain hiss (high-passed noise) and wind (low-passed noise, grows with speed)
                noiseLp += (white - noiseLp) * 0.25f
                windLp += (white - windLp) * 0.02f
                s += (white - noiseLp) * 0.035f * amb
                s += windLp * 0.55f * level * gain

                // nitro roar: band-limited noise plus a rising whine
                nitroLp += (white - nitroLp) * 0.12f
                s += nitroLp * 0.38f * boost + sin(TWO_PI * phase * 6f) * 0.05f * boost

                if (on) {
                    if (coinT >= 0f) {
                        val f = if (coinT < 0.07f) 1318.5f else 1760f
                        s += sin(TWO_PI * f * coinT) * exp(-coinT * 13f) * 0.22f
                        coinT += dt
                        if (coinT > 0.4f) coinT = -1f
                    }
                    if (crashT >= 0f) {
                        s += white * exp(-crashT * 5f) * 0.6f
                        s += sin(TWO_PI * 58f * crashT) * exp(-crashT * 7f) * 0.55f
                        crashT += dt
                        if (crashT > 1.2f) crashT = -1f
                    }
                    if (clickT >= 0f) {
                        s += sin(TWO_PI * 720f * clickT) * exp(-clickT * 60f) * 0.2f
                        clickT += dt
                        if (clickT > 0.08f) clickT = -1f
                    }
                } else {
                    coinT = -1f; crashT = -1f; clickT = -1f
                }

                out[i] = (s.coerceIn(-1f, 1f) * 30000f).toInt().toShort()
            }
            track.write(out, 0, BLOCK)   // blocking write paces this thread
        }

        try {
            track.stop()
        } catch (_: IllegalStateException) {
        }
        track.release()
    }

    companion object {
        const val RATE = 22050
        const val BLOCK = 512
        const val TWO_PI = (2.0 * PI).toFloat()
    }
}
