package be.noulez.body.timer

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Signal de fin de repos : vibration et/ou sonnerie.
 *
 * La sonnerie utilise le flux « alarme » (volume des alarmes du téléphone) et non plus le flux
 * « notifications » : ce dernier est coupé en mode vibreur ou silencieux, ce qui rendait le son
 * inaudible sur la plupart des téléphones. Le bouton « muet » de la séance coupe la sonnerie.
 */
@Singleton
class RestAlert @Inject constructor(@param:ApplicationContext private val context: Context) {

    suspend fun play(sound: Boolean, vibration: Boolean) {
        if (vibration) vibrate()
        if (sound) ring()
    }

    private fun vibrate() {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 350, 150, 500), -1))
    }

    /** Trois bips (deux courts, un long), environ 1,3 s au total. */
    private suspend fun ring() {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        } catch (_: RuntimeException) {
            return // Générateur indisponible (rare) : la vibration a déjà signalé la fin.
        }
        try {
            repeat(2) {
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
                delay((BEEP_MS + GAP_MS).toLong())
            }
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, LONG_BEEP_MS)
            delay((LONG_BEEP_MS + GAP_MS).toLong())
        } finally {
            tone.release()
        }
    }

    private companion object {
        const val BEEP_MS = 180
        const val LONG_BEEP_MS = 600
        const val GAP_MS = 170
    }
}
