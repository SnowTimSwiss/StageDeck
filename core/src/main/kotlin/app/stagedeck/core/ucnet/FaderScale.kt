package app.stagedeck.core.ucnet

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Fader position (0.0..1.0, what the console sends) <-> dB.
 * The curve is the community-reverse-engineered approximation (unity = ~0.725), so dB values
 * are approximate. Stored levels are positions, not dB, to stay exact.
 */
object FaderScale {
    private const val MIN_DB = -60.0
    private const val MAX_DB = 10.0

    private fun curve(db: Double) = (72.5204177782 + 2.473473992 * db + 0.026567557 * db * db + 0.0000880866 * db * db * db) / 100.0

    fun positionAt(db: Double): Float = curve(db.coerceIn(MIN_DB, MAX_DB)).coerceIn(0.0, 1.0).toFloat()

    /** Approximate dB for a position; positions near the bottom report [MIN_DB]. */
    fun dbAt(position: Float): Double {
        if (position <= positionAt(MIN_DB)) return MIN_DB
        if (position >= 1f) return MAX_DB
        var lo = MIN_DB
        var hi = MAX_DB
        repeat(40) { val mid = (lo + hi) / 2; if (curve(mid) < position) lo = mid else hi = mid }
        return (lo + hi) / 2
    }

    /** Position after moving [deltaDb] from [position]. */
    fun step(position: Float, deltaDb: Float): Float = positionAt(dbAt(position) + deltaDb)

    /** "≈ -6 dB", "≈ 0 dB", "≈ +3 dB" or "≈ -inf" */
    fun label(position: Float): String {
        val db = dbAt(position)
        if (db <= MIN_DB + 0.5) return "≈ −∞"
        val r = Math.round(db).toInt()
        return "≈ " + (if (r > 0) "+$r" else if (r < 0) "−${-r}" else "0") + " dB"
    }

    fun isAt(current: Float, target: Float) = abs(current - target) <= 0.01f
}

/** Sends eased intermediate values from [from] to [to] over [ms] (~25 updates/s), then stops. */
fun CoroutineScope.launchFade(from: Float, to: Float, ms: Int, send: (Float) -> Unit): Job =
    launch(Dispatchers.Default) {
        val stepMs = 40L
        val steps = (ms / stepMs).toInt().coerceAtLeast(1)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            val eased = (-(cos(PI * t) - 1) / 2).toFloat()
            send(if (i == steps) to else from + (to - from) * eased)
            if (i < steps) delay(stepMs)
        }
    }
