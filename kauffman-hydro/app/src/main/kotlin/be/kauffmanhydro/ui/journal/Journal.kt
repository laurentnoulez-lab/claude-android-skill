package be.kauffmanhydro.ui.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.ui.commun.vueModele
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class JournalVM(c: Conteneur) : ViewModel() {
    val entrees = c.base.journal().observer(1000).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun RouteJournal() {
    val vm = vueModele { JournalVM(it) }
    val l by vm.entrees.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (l.isEmpty()) item { Text("Journal vide.") }
        items(l, key = { it.id }) { j ->
            Column {
                Text("${Temps.dateHeure(j.instant)} · ${j.type} · ${j.objet}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(j.detail, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
            }
        }
    }
}
