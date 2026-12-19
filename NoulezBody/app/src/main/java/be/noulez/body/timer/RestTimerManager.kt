package be.noulez.body.timer

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * État du minuteur de repos. Les instants sont exprimés en `elapsedRealtime` (horloge qui continue
 * de tourner en veille profonde), ce qui garantit un décompte exact écran éteint.
 */
data class RestTimerState(
    val running: Boolean = false,
    val startedAtElapsed: Long = 0,
    val endAtElapsed: Long = 0,
    val totalSec: Int = 0,
    /** Série dont la validation a déclenché le repos (le repos réel lui est attribué). */
    val setLogId: Long? = null,
    val workoutId: Long? = null,
    /** Libellé de la prochaine étape (ex. « Squat — série 2 »). */
    val nextLabel: String = "",
    /** Vrai pendant quelques secondes après la fin naturelle du décompte. */
    val justFinished: Boolean = false,
    /** Temps restant figé pendant une pause de la séance (null : le décompte tourne). */
    val pausedRemainingMs: Long? = null,
    /** Cumul des pauses pendant ce repos (exclu du repos réellement pris). */
    val pausedAccumMs: Long = 0,
    /** Instant (elapsedRealtime) du début de la pause en cours. */
    val pausedAtElapsed: Long? = null,
) {
    val paused: Boolean get() = pausedRemainingMs != null

    fun remainingSec(now: Long = SystemClock.elapsedRealtime()): Int = when {
        !running -> 0
        pausedRemainingMs != null -> ((pausedRemainingMs + 999) / 1000).toInt()
        else -> ((endAtElapsed - now + 999) / 1000).toInt().coerceAtLeast(0)
    }
}

/** Source de vérité unique du minuteur, partagée entre l'écran de séance et le service. */
@Singleton
class RestTimerManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val workoutRepository: WorkoutRepository,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(RestTimerState())
    val state: StateFlow<RestTimerState> = _state.asStateFlow()

    fun start(seconds: Int, setLogId: Long?, workoutId: Long?, nextLabel: String) {
        // Un repos encore actif est clôturé (le repos réellement pris est enregistré).
        if (_state.value.running) stop(recordRest = true)
        if (seconds <= 0) return
        val now = SystemClock.elapsedRealtime()
        _state.value = RestTimerState(
            running = true, startedAtElapsed = now, endAtElapsed = now + seconds * 1000L, totalSec = seconds,
            setLogId = setLogId, workoutId = workoutId, nextLabel = nextLabel,
        )
        ContextCompat.startForegroundService(context, Intent(context, RestTimerService::class.java))
    }

    /** −15 s / +15 s. */
    fun adjust(deltaSec: Int) {
        _state.update { s ->
            when {
                !s.running -> s
                s.pausedRemainingMs != null -> s.copy(
                    pausedRemainingMs = (s.pausedRemainingMs + deltaSec * 1000L).coerceAtLeast(0),
                    totalSec = (s.totalSec + deltaSec).coerceAtLeast(0),
                )
                else -> {
                val now = SystemClock.elapsedRealtime()
                val newEnd = (s.endAtElapsed + deltaSec * 1000L).coerceAtLeast(now)
                    s.copy(endAtElapsed = newEnd, totalSec = (s.totalSec + deltaSec).coerceAtLeast(0))
                }
            }
        }
    }

    /** Pause de la séance : le décompte est figé (sans effet si aucun repos n'est en cours). */
    fun pause() {
        _state.update { s ->
            if (!s.running || s.paused) s else {
                val now = SystemClock.elapsedRealtime()
                s.copy(pausedRemainingMs = (s.endAtElapsed - now).coerceAtLeast(0), pausedAtElapsed = now)
            }
        }
    }

    /** Reprise de la séance : le décompte repart du temps restant au moment de la pause. */
    fun resume() {
        _state.update { s ->
            val remaining = s.pausedRemainingMs
            if (!s.running || remaining == null) s else {
                val now = SystemClock.elapsedRealtime()
                s.copy(
                    endAtElapsed = now + remaining, pausedRemainingMs = null, pausedAtElapsed = null,
                    pausedAccumMs = s.pausedAccumMs + (now - (s.pausedAtElapsed ?: now)).coerceAtLeast(0),
                )
            }
        }
    }

    /** « Passer » : met fin au repos maintenant. */
    fun skip() = stop(recordRest = true)

    /** Appelé par le service lorsque le décompte arrive à zéro. */
    fun onCountdownFinished() {
        val s = _state.value
        if (!s.running || s.paused) return
        record(s, endElapsed = s.endAtElapsed)
        _state.value = s.copy(running = false, justFinished = true)
    }

    fun clearFinishedFlag() = _state.update { it.copy(justFinished = false) }

    /** Arrête le minuteur (ex. fin de séance) ; [recordRest] enregistre le repos pris jusqu'ici. */
    fun stop(recordRest: Boolean) {
        val s = _state.value
        if (s.running && recordRest) {
            val now = SystemClock.elapsedRealtime()
            // En pause, le repos pris s'arrête au début de la pause.
            val end = s.pausedAtElapsed ?: minOf(now, s.endAtElapsed)
            record(s, endElapsed = end)
        }
        _state.value = RestTimerState()
    }

    private fun record(s: RestTimerState, endElapsed: Long) {
        val setId = s.setLogId ?: return
        val taken = ((endElapsed - s.startedAtElapsed - s.pausedAccumMs) / 1000).toInt().coerceAtLeast(0)
        scope.launch { workoutRepository.setRestTaken(setId, taken) }
    }
}
