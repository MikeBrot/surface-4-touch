package de.mikebrot.surface4touch.net

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import de.mikebrot.surface4touch.model.ConnectionConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Properties
import java.util.concurrent.Executors

/**
 * Streams live desktop audio from Omarchy Linux (PipeWire / pipewire-pulse)
 * over a dedicated SSH exec channel directly into an Android AudioTrack.
 */
class AudioStreamManager {

    private val cleanupExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "audio-stop").apply { isDaemon = true }
    }

    @Volatile
    private var stopRequested: Boolean = false
    @Volatile
    private var activeSession: Session? = null
    @Volatile
    private var activeChannel: ChannelExec? = null
    @Volatile
    private var activeTrack: AudioTrack? = null

    fun stop() {
        stopRequested = true
        val ch = activeChannel
        val sess = activeSession
        val trk = activeTrack
        activeChannel = null
        activeSession = null
        activeTrack = null
        // Pause/stop unblocks any pending write() safely; native release() happens ONLY in streamLoop's finally block.
        try {
            trk?.pause()
            trk?.flush()
            trk?.stop()
        } catch (_: Throwable) {
        }
        if (ch != null || sess != null) {
            cleanupExecutor.execute {
                try {
                    ch?.disconnect()
                } catch (_: Throwable) {
                }
                try {
                    sess?.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }

    suspend fun streamLoop(
        cfg: ConnectionConfig,
        audioQuality: String,
        audioBuffer: String,
        onStatus: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopRequested = false
        val sampleRate = when (audioQuality) {
            "eco" -> 22050
            "hd" -> 48000
            else -> 44100
        }
        val channels = if (audioQuality == "eco") 1 else 2
        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        val bufMult = when (audioBuffer) {
            "low" -> 1
            "stable" -> 4
            else -> 2
        }
        val trackBufBytes = minBuf * bufMult
        val readChunkSize = (minBuf / 2).coerceIn(1024, 8192)

        var session: Session? = null
        var channel: ChannelExec? = null
        var track: AudioTrack? = null

        suspend fun emitStatus(msg: String) {
            if (!stopRequested && currentCoroutineContext().isActive) {
                withContext(Dispatchers.Main.immediate) {
                    onStatus(msg)
                }
            }
        }

        try {
            emitStatus("Verbinde Linux-Audio...")
            val jsch = JSch()
            if (cfg.useKeyAuth && cfg.privateKeyPem.isNotBlank()) {
                val keyBytes = cfg.privateKeyPem.trim().toByteArray(Charsets.UTF_8)
                val passBytes = if (cfg.keyPassphrase.isNotEmpty()) cfg.keyPassphrase.toByteArray(Charsets.UTF_8) else null
                jsch.addIdentity("surface-audio-key", keyBytes, null, passBytes)
            }
            session = jsch.getSession(cfg.user, cfg.host, cfg.sshPort)
            if (!cfg.useKeyAuth && cfg.password.isNotEmpty()) {
                session.setPassword(cfg.password)
            }
            val props = Properties()
            props["StrictHostKeyChecking"] = "no"
            props["PreferredAuthentications"] = if (cfg.useKeyAuth) {
                "publickey,password,keyboard-interactive"
            } else {
                "password,keyboard-interactive,publickey"
            }
            session.setConfig(props)
            session.serverAliveInterval = 15000
            session.connect(6000)
            if (stopRequested || !currentCoroutineContext().isActive) return@withContext
            activeSession = session

            val remoteCmd = buildString {
                append("export XDG_RUNTIME_DIR=/run/user/\$(id -u); ")
                append("if command -v parec >/dev/null 2>&1; then ")
                append("  MON=\$(pactl get-default-sink 2>/dev/null).monitor; ")
                append("  [ \"\$MON\" = \".monitor\" ] && MON=\"@DEFAULT_SINK@.monitor\"; ")
                append("  exec parec --format=s16le --rate=$sampleRate --channels=$channels --latency-msec=${if (audioBuffer == "low") 30 else if (audioBuffer == "stable") 120 else 60} -d \"\$MON\" 2>/dev/null; ")
                append("elif command -v pw-record >/dev/null 2>&1; then ")
                append("  exec pw-record --target=@DEFAULT_AUDIO_SINK@ --rate=$sampleRate --channels=$channels --format=s16 - 2>/dev/null; ")
                append("else ")
                append("  echo 'Kein parec oder pw-record gefunden' >&2; exit 1; ")
                append("fi")
            }

            channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(remoteCmd)
            val input = channel.inputStream
            channel.connect(5000)
            if (stopRequested || !currentCoroutineContext().isActive) return@withContext
            activeChannel = channel

            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(trackBufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (stopRequested || !currentCoroutineContext().isActive) return@withContext
            track.play()
            activeTrack = track

            val qLabel = when (audioQuality) {
                "eco" -> "22 kHz Mono"
                "hd" -> "48 kHz Stereo"
                else -> "44 kHz Stereo"
            }
            emitStatus("🔊 Linux-Audio aktiv ($qLabel)")

            val buf = ByteArray(readChunkSize)
            while (!stopRequested && currentCoroutineContext().isActive && !channel.isClosed) {
                val n = input.read(buf)
                if (n < 0 || stopRequested) break
                if (n > 0) {
                    val written = track.write(buf, 0, n)
                    if (written < 0) break
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            if (!stopRequested) {
                try {
                    emitStatus("Audio-Fehler: ${e.message ?: "Stream beendet"}")
                } catch (_: Throwable) {
                }
            }
        } finally {
            if (activeChannel === channel) activeChannel = null
            if (activeSession === session) activeSession = null
            if (activeTrack === track) activeTrack = null
            try { channel?.disconnect() } catch (_: Throwable) {}
            try { session?.disconnect() } catch (_: Throwable) {}
            try {
                track?.pause()
                track?.flush()
                track?.stop()
            } catch (_: Throwable) {}
            try { track?.release() } catch (_: Throwable) {}
        }
    }
}
