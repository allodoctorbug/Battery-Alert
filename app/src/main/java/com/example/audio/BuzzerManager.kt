package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.R
import com.example.data.AlertSoundType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

object BuzzerManager {

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val lock = Any()
    private var activeTrack: AudioTrack? = null
    private var mediaPlayer: MediaPlayer? = null
    private var playJob: Job? = null
    private var appContext: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun playAlert(
        context: Context,
        alertType: AlertSoundType = AlertSoundType.SENSUAL_VOICE,
        durationMs: Int = 800,
        frequencyHz: Int = 880,
        vibrate: Boolean = true,
        onComplete: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        stop()

        when (alertType) {
            AlertSoundType.SENSUAL_VOICE -> playSensualVoice(appCtx, vibrate, onComplete)
            AlertSoundType.BEEP -> playBeep(appCtx, durationMs, frequencyHz, vibrate, onComplete)
        }
    }

    private fun playSensualVoice(
        context: Context,
        vibrate: Boolean,
        onComplete: (() -> Unit)?
    ) {
        playJob = scope.launch(Dispatchers.IO) {
            try {
                _isPlaying.value = true

                if (vibrate) {
                    triggerSensualVibration(context)
                }

                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    context.resources.openRawResourceFd(R.raw.voice_batterie_dechargee).use { afd ->
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                    prepare()
                }

                synchronized(lock) {
                    if (!isActive) {
                        player.release()
                        return@launch
                    }
                    mediaPlayer = player
                }

                player.setOnCompletionListener {
                    stop()
                    onComplete?.invoke()
                }
                player.setOnErrorListener { _, _, _ ->
                    stop()
                    onComplete?.invoke()
                    true
                }

                player.start()
            } catch (e: Exception) {
                e.printStackTrace()
                stop()
                onComplete?.invoke()
            }
        }
    }

    private fun playBeep(
        context: Context,
        durationMs: Int,
        frequencyHz: Int,
        vibrate: Boolean,
        onComplete: (() -> Unit)?
    ) {
        playJob = scope.launch {
            try {
                _isPlaying.value = true

                if (vibrate) {
                    triggerBeepVibration(context, durationMs)
                }

                playToneTrack(durationMs = durationMs, frequencyHz = frequencyHz)
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isPlaying.value = false
                onComplete?.invoke()
            }
        }
    }

    private fun playToneTrack(durationMs: Int, frequencyHz: Int) {
        val sampleRate = 44100
        val numSamples = (durationMs * sampleRate) / 1000
        if (numSamples <= 0) return

        val buffer = ShortArray(numSamples)
        val rampSamples = (0.04 * sampleRate).toInt().coerceAtMost(numSamples / 4)

        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            var sample = sin(2.0 * Math.PI * frequencyHz.toDouble() * t)

            if (i < rampSamples) {
                sample *= i.toDouble() / rampSamples
            } else if (i > numSamples - rampSamples) {
                sample *= (numSamples - i).toDouble() / rampSamples
            }

            val scaledSample = (sample * Short.MAX_VALUE * 0.95).toInt()
            buffer[i] = scaledSample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(buffer.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        synchronized(lock) {
            if (!_isPlaying.value) {
                track.release()
                return
            }
            activeTrack = track
        }

        track.write(buffer, 0, buffer.size)
        track.play()

        val waitTimeMs = (durationMs + 80).toLong()
        val step = 50L
        var elapsed = 0L
        while (elapsed < waitTimeMs && _isPlaying.value) {
            Thread.sleep(step)
            elapsed += step
        }

        synchronized(lock) {
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {}
            if (activeTrack === track) {
                activeTrack = null
            }
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun triggerSensualVibration(context: Context) {
        try {
            val vibrator = getVibrator(context) ?: return
            val pattern = longArrayOf(0, 180, 120, 260)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(300)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun triggerBeepVibration(context: Context, durationMs: Int) {
        try {
            val vibrator = getVibrator(context) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val tail = (durationMs - 450).coerceAtLeast(150).toLong()
                val pattern = longArrayOf(0, 250, 120, tail)
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs.toLong())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stop() {
        synchronized(lock) {
            playJob?.cancel()
            playJob = null

            try {
                mediaPlayer?.let {
                    if (it.isPlaying) {
                        it.stop()
                    }
                    it.release()
                }
            } catch (_: Exception) {}
            mediaPlayer = null

            try {
                activeTrack?.let {
                    it.stop()
                    it.release()
                }
            } catch (_: Exception) {}
            activeTrack = null

            try {
                appContext?.let { ctx -> getVibrator(ctx)?.cancel() }
            } catch (_: Exception) {}

            _isPlaying.value = false
        }
    }
}
