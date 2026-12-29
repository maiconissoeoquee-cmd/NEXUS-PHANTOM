package com.nexus.phantom

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Real-time local monitor. It captures the microphone and plays a processed
 * signal back through the phone's current audio output.
 *
 * This does not replace Android's microphone device for other applications.
 */
class PhantomVoiceProcessor {
    @Volatile private var running = false
    @Volatile private var intensity = 0.72f
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var track: AudioTrack? = null
    private var worker: Thread? = null

    fun setIntensity(value: Int) {
        intensity = (value.coerceIn(0, 100) / 100f)
    }

    @Synchronized
    fun start(onState: (Boolean, String) -> Unit) {
        if (running) return
        running = true
        worker = Thread({
            var localRecord: AudioRecord? = null
            var localTrack: AudioTrack? = null
            var echoCanceler: AcousticEchoCanceler? = null
            var noiseSuppressor: NoiseSuppressor? = null
            try {
                val sampleRate = 22050
                val minIn = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val minOut = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minIn <= 0 || minOut <= 0) {
                    throw IllegalStateException("Formato de áudio não suportado neste aparelho.")
                }
                val bufferBytes = maxOf(minIn, minOut, 4096)

                localRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
                if (localRecord.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("Não foi possível iniciar o microfone.")
                }
                recorder = localRecord

                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(localRecord.audioSessionId)
                    echoCanceler?.enabled = true
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(localRecord.audioSessionId)
                    noiseSuppressor?.enabled = true
                }

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                localTrack = AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(audioFormat)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferBytes * 2)
                    .build()
                if (localTrack.state != AudioTrack.STATE_INITIALIZED) {
                    throw IllegalStateException("Não foi possível iniciar a saída de áudio.")
                }
                track = localTrack

                localRecord.startRecording()
                localTrack.play()
                onState(true, "PHANTOM VOICE ATIVO • USE FONES")

                val input = ShortArray(512)
                val output = ShortArray(512)
                var lowPass = 0.0
                var phase = 0.0
                val phaseStep = 2.0 * PI * 72.0 / sampleRate

                while (running) {
                    val count = localRecord.read(input, 0, input.size, AudioRecord.READ_BLOCKING)
                    if (count <= 0) {
                        if (count < 0) throw IllegalStateException("Falha ao capturar o microfone ($count).")
                        continue
                    }

                    val amount = intensity.toDouble()
                    for (i in 0 until count) {
                        val dry = input[i].toDouble() / 32768.0
                        lowPass += 0.24 * (dry - lowPass)

                        // A low carrier, filtering and soft saturation create the
                        // metallic/robotic character while keeping speech audible.
                        val carrier = 0.78 + 0.22 * sin(phase)
                        phase += phaseStep
                        if (phase > 2.0 * PI) phase -= 2.0 * PI

                        val drive = 1.0 + amount * 2.4
                        val saturated = tanh(lowPass * drive) / tanh(drive)
                        val robotic = saturated * carrier
                        val mixed = dry * (1.0 - amount * 0.78) + robotic * (amount * 0.78)
                        val limited = (mixed * 0.92).coerceIn(-1.0, 1.0)
                        output[i] = (limited * 32767.0).toInt().toShort()
                    }

                    val written = localTrack.write(output, 0, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) throw IllegalStateException("Falha ao reproduzir áudio ($written).")
                }
            } catch (error: Throwable) {
                if (running) onState(false, error.message ?: "Erro no processamento de voz.")
            } finally {
                running = false
                try { localRecord?.stop() } catch (_: Throwable) {}
                try { localTrack?.pause() } catch (_: Throwable) {}
                try { localTrack?.flush() } catch (_: Throwable) {}
                try { localTrack?.stop() } catch (_: Throwable) {}
                try { localTrack?.release() } catch (_: Throwable) {}
                try { localRecord?.release() } catch (_: Throwable) {}
                try { echoCanceler?.release() } catch (_: Throwable) {}
                try { noiseSuppressor?.release() } catch (_: Throwable) {}
                recorder = null
                track = null
                onState(false, "PHANTOM VOICE DESATIVADO")
            }
        }, "PhantomVoice").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        try { recorder?.stop() } catch (_: Throwable) {}
        try { track?.pause() } catch (_: Throwable) {}
    }

    fun isRunning(): Boolean = running
}
