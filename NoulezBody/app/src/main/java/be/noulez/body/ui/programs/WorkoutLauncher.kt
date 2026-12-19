package be.noulez.body.ui.programs

import be.noulez.body.R
import be.noulez.body.domain.usecase.StartWorkoutResult
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Démarrage d'une séance partagé par les écrans (accueil, entraînement, éditeur) : émet l'id de la
 * séance à ouvrir ; si une séance est déjà en cours, c'est elle qui est reprise.
 */
class WorkoutLauncher(private val startWorkout: StartWorkoutUseCase, private val onMessage: (Int) -> Unit) {
    private val channel = Channel<Long>(Channel.BUFFERED)
    val openWorkout: Flow<Long> = channel.receiveAsFlow()

    suspend fun start(sessionId: Long) = handle(startWorkout(sessionId))

    /** Séance libre, non liée à un entraînement (1.6.0). */
    suspend fun startFree(name: String) = handle(startWorkout.startFree(name))

    private suspend fun handle(result: StartWorkoutResult) {
        when (val r = result) {
            is StartWorkoutResult.Started -> channel.send(r.workoutId)
            is StartWorkoutResult.AlreadyInProgress -> {
                onMessage(R.string.workout_already_running)
                channel.send(r.workoutId)
            }
            StartWorkoutResult.SessionNotFound -> onMessage(R.string.session_not_found)
            StartWorkoutResult.SessionEmpty -> onMessage(R.string.session_empty)
        }
    }
}
