package ru.school.timetable.service

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SignalMode

/**
 * Короткий сигнал (не более 10 секунд). Долгий wakelock запрещён §0, поэтому
 * сервис держит PARTIAL_WAKE_LOCK максимум на длительность сигнала и затем
 * обязательно снимает его.
 */
class SignalPlayer(private val context: Context) {

    fun willPlay(settings: AppSettings): Boolean = willPlay(settings, dndAllows(settings))

    suspend fun play(settings: AppSettings): Boolean = withContext(Dispatchers.IO) {
        if (!dndAllows(settings)) return@withContext false
        val sound = settings.signalMode == SignalMode.SOUND_AND_VIBRATION
        val vibration = settings.vibrationEnabled && settings.signalMode != SignalMode.SILENT
        if (!sound && !vibration) return@withContext false
        playInternal(settings, sound = sound, vibration = vibration)
    }

    private suspend fun playInternal(
        settings: AppSettings,
        sound: Boolean,
        vibration: Boolean,
    ): Boolean {
        val durationMs = settings.effectiveSignalDurationSeconds * 1000L
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val audioManager = context.getSystemService(AudioManager::class.java)
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener { }
            .build()
        val focusGranted = audioManager.requestAudioFocus(focusRequest) ==
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        var player: MediaPlayer? = null
        val vibrator = vibrator()
        var played = false
        try {
            if (sound && focusGranted) {
                player = runCatching { createPlayer(settings, audioAttributes) }.getOrNull()
                player?.start()
            }
            if (vibration) {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0, 350, 180, 500, 180, 650),
                        0,
                    ),
                )
            }
            played = player != null || (vibration && vibrator != null)

            if (settings.rampVolume && player != null) {
                player.setVolume(0.15f, 0.15f)
            }

            val start = SystemClock.elapsedRealtime()
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                if (elapsed >= durationMs) break
                if (settings.rampVolume && player != null) {
                    val fraction = (elapsed.toFloat() / 2_000f).coerceIn(0.15f, 1f)
                    player.setVolume(fraction, fraction)
                }
                delay(250)
            }
        } finally {
            runCatching { player?.stop() }
            runCatching { player?.release() }
            vibrator?.cancel()
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
        return played
    }

    private fun createPlayer(
        settings: AppSettings,
        audioAttributes: AudioAttributes,
    ): MediaPlayer {
        val preferred = settings.ringtoneUri?.let(Uri::parse)
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val candidates = listOfNotNull(preferred, fallback).distinct()

        var lastError: Throwable? = null
        for (uri in candidates) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(audioAttributes)
                player.isLooping = true
                player.setDataSource(context, uri)
                player.prepare()
                return player
            } catch (error: Throwable) {
                lastError = error
                runCatching { player.release() }
            }
        }
        throw lastError ?: IllegalStateException("No ringtone available")
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    private fun dndAllows(settings: AppSettings): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return true
        val filter = manager.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) return true
        if (!settings.ignoreDnd) return false
        // Без policy access приложение не имеет права обходить DND — не врём
        // пользователю и не пытаемся играть вслепую.
        return manager.isNotificationPolicyAccessGranted
    }

    companion object {
        fun willPlay(settings: AppSettings, dndAllowed: Boolean): Boolean {
            if (!dndAllowed) return false
            val sound = settings.signalMode == SignalMode.SOUND_AND_VIBRATION
            val vibration = settings.vibrationEnabled && settings.signalMode != SignalMode.SILENT
            return sound || vibration
        }
    }
}
