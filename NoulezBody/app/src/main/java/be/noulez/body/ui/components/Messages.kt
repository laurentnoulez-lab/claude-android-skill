package be.noulez.body.ui.components

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Message éphémère (snackbar), éventuellement annulable. */
class UiMessage(
    @param:StringRes val textRes: Int,
    val args: List<Any> = emptyList(),
    val undo: (suspend () -> Unit)? = null,
)

/** ViewModel de base : diffusion des messages et gestion de l'action « Annuler ». */
abstract class MessageViewModel : ViewModel() {
    private val channel = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = channel.receiveAsFlow()

    protected fun message(@StringRes res: Int, vararg args: Any, undo: (suspend () -> Unit)? = null) {
        channel.trySend(UiMessage(res, args.toList(), undo))
    }

    fun performUndo(message: UiMessage) {
        message.undo?.let { action -> viewModelScope.launch { action() } }
    }
}

val LocalSnackbarHostState = staticCompositionLocalOf { SnackbarHostState() }

/** Affiche les messages d'un ViewModel dans la snackbar globale (avec « Annuler » si prévu). */
@Composable
fun MessageEffect(viewModel: MessageViewModel) {
    val host = LocalSnackbarHostState.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel, resources) {
        viewModel.messages.collect { m ->
            launch {
                host.currentSnackbarData?.dismiss()
                val text = resources.getString(m.textRes, *m.args.toTypedArray())
                val result = host.showSnackbar(
                    message = text,
                    actionLabel = if (m.undo != null) resources.getString(R.string.action_undo) else null,
                    withDismissAction = m.undo == null,
                    duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) viewModel.performUndo(m)
            }
        }
    }
}
