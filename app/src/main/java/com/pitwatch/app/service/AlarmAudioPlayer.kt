package com.pitwatch.app.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Audible + haptic mission-critical alarm player bound to USAGE_ALARM / STREAM_ALARM,
 * with AudioFocus management, DND-bypassing VibrationAttributes, silent/low-volume override,
 * and guaranteed ToneGenerator fallback without leaking MediaPlayer native handles.
 */
class AlarmAudioPlayer(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    private var approachToneGenerator: ToneGenerator? = null
    private var previousAlarmVolume: Int? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile
    var isPlaying: Boolean = false
        private set

    @Synchronized
    fun start(soundUriString: String?, overrideSilent: Boolean) {
        if (isPlaying) return
        isPlaying = true

        val am = audioManager
        if (am != null) {
            requestAlarmFocus(am)
        }

        if (overrideSilent && am != null) {
            runCatching {
                val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                val target = (max * 0.85f).toInt().coerceAtLeast(1)
                if (cur < target) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
                    previousAlarmVolume = cur
                }
            }
        }

        startVibration()

        val uri: Uri? = soundUriString?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val startedPlayer = if (uri != null) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                mp.setOnErrorListener { failedMp, _, _ ->
                    runCatching { failedMp.release() }
                    synchronized(this@AlarmAudioPlayer) {
                        if (mediaPlayer === failedMp) mediaPlayer = null
                        if (isPlaying) startToneFallback()
                    }
                    true
                }
                mp.setDataSource(context, uri)
                mp.isLooping = true
                mp.setOnPreparedListener { preparedMp ->
                    synchronized(this@AlarmAudioPlayer) {
                        if (isPlaying && mediaPlayer === preparedMp) {
                            runCatching { preparedMp.start() }.onFailure {
                                runCatching { preparedMp.release() }
                                mediaPlayer = null
                                startToneFallback()
                            }
                        } else {
                            runCatching { preparedMp.release() }
                        }
                    }
                }
                mediaPlayer = mp
                mp.prepareAsync()
                true
            } catch (_: Throwable) {
                runCatching { mp.release() }
                mediaPlayer = null
                false
            }
        } else {
            false
        }

        if (!startedPlayer) {
            startToneFallback()
        }
    }

    @Synchronized
    fun playApproachChime() {
        if (isPlaying) return
        runCatching {
            approachToneGenerator?.release()
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            approachToneGenerator = tg
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 320)
            mainHandler.postDelayed({
                synchronized(this@AlarmAudioPlayer) {
                    if (approachToneGenerator === tg) {
                        runCatching {
                            tg.stopTone()
                            tg.release()
                        }
                        approachToneGenerator = null
                    }
                }
            }, 650L)
        }
    }

    @Synchronized
    fun stop() {
        isPlaying = false
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null

        runCatching {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        }
        toneGenerator = null

        runCatching {
            approachToneGenerator?.stopTone()
            approachToneGenerator?.release()
        }
        approachToneGenerator = null

        runCatching { vibrator?.cancel() }

        val am = audioManager
        audioFocusRequest?.let { req ->
            runCatching { am?.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null

        val restore = previousAlarmVolume
        previousAlarmVolume = null
        if (restore != null && am != null) {
            runCatching {
                am.setStreamVolume(AudioManager.STREAM_ALARM, restore, 0)
            }
        }
    }

    private fun startToneFallback() {
        if (toneGenerator != null) return
        runCatching {
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 95).apply {
                startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, -1)
            }
        }
    }

    private fun requestAlarmFocus(am: AudioManager) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        audioFocusRequest = req
        runCatching { am.requestAudioFocus(req) }
    }

    private fun startVibration() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 800), 0)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, audioAttrs)
            }
        }
    }
}
