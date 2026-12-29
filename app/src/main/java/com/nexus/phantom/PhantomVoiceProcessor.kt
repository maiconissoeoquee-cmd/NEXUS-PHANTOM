package com.nexus.phantom
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor

/** Processamento de voz local. Não substitui o microfone de outros aplicativos. */
class PhantomVoiceProcessor {
    @Volatile private var running = false
    @Volatile private var intensity = 0.72f
    @Volatile private var profile = PhantomVoice.Profile.PHANTOM
    @Volatile private var processor: PhantomVoice? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var track: AudioTrack? = null
    private var worker: Thread? = null

    fun setIntensity(value: Int) {
        intensity = value.coerceIn(0, 100) / 100f
        processor?.setProfile(profile, intensity)
    }

    fun setProfile(value: String) {
        profile = when (value.uppercase()) {
            "CYBER" -> PhantomVoice.Profile.CYBER
            "OVERLORD" -> PhantomVoice.Profile.OVERLORD
            else -> PhantomVoice.Profile.PHANTOM
        }
        processor?.setProfile(profile, intensity)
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
                val sampleRate = 48000
                val minIn = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val minOut = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (minIn <= 0 || minOut <= 0) throw IllegalStateException("Áudio de 48 kHz não é suportado neste aparelho.")
                val bufferBytes = maxOf(minIn, minOut, 8192)
                localRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes
                )
                if (localRecord.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Não foi possível iniciar o microfone.")
                recorder = localRecord
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(localRecord.audioSessionId)
                    echoCanceler?.enabled = true
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(localRecord.audioSessionId)
                    noiseSuppressor?.enabled = true
                }
                val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                localTrack = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(bufferBytes * 2).build()
                if (localTrack.state != AudioTrack.STATE_INITIALIZED) throw IllegalStateException("Não foi possível iniciar a saída de áudio.")
                track = localTrack

                val dsp = PhantomVoice(sampleRate)
                dsp.setProfile(profile, intensity)
                processor = dsp
                localRecord.startRecording()
                localTrack.play()
                onState(true, "PHANTOM VOICE ATIVO • USE FONES")

                val buffer = ShortArray(1024)
                while (running) {
                    val count = localRecord.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (count < 0) throw IllegalStateException("Falha na captura do microfone (" + count + ").")
                    if (count == 0) continue
                    dsp.process(buffer, count)
                    val written = localTrack.write(buffer, 0, count, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) throw IllegalStateException("Falha na saída de áudio (" + written + ").")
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
                processor = null
                onState(false, "PHANTOM VOICE DESATIVADO")
            }
        }, "PhantomVoice-DSP").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop() {
        running = false
        try { recorder?.stop() } catch (_: Throwable) {}
        try { track?.pause() } catch (_: Throwable) {}
    }

    fun isRunning(): Boolean = running
}
