package wifiwalkie.android

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlin.math.roundToInt

/**
 * Buzzes while anyone on the channel is keying Morse. The strength is the share of
 * peers keying, on phones whose motor can vary its strength; on others it's
 * simply on or off.
 */
class VibrationOutput(context: Context) {
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private var amplitude = 0

    /** [strength] from 0 (off) to 1 (full). */
    @Synchronized
    fun setStrength(strength: Double) {
        val wanted = when {
            strength <= 0 -> 0
            vibrator.hasAmplitudeControl() -> (strength * 255).roundToInt().coerceIn(1, 255)
            else -> VibrationEffect.DEFAULT_AMPLITUDE
        }
        if (wanted == amplitude) return
        amplitude = wanted
        if (wanted == 0) {
            vibrator.cancel()
        } else {
            // Longer than anyone holds a key; replaced or cancelled when the keying changes.
            vibrator.vibrate(VibrationEffect.createOneShot(LONGEST_MS, wanted))
        }
    }

    private companion object {
        const val LONGEST_MS = 60_000L
    }
}
