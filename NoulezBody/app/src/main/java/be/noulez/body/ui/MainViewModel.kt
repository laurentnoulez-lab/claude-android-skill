package be.noulez.body.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.AppSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Réglages d'affichage (thème) ; `null` tant qu'ils ne sont pas chargés (écran de démarrage maintenu). */
@HiltViewModel
class MainViewModel @Inject constructor(settingsRepository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
