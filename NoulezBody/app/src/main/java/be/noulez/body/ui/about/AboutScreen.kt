package be.noulez.body.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import be.noulez.body.BuildConfig
import be.noulez.body.R
import be.noulez.body.ui.components.LabeledValue
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AboutScreen(onBack: () -> Unit, onChangelog: () -> Unit) {
    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.about_title), onBack = onBack) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Image(painterResource(R.drawable.ic_logo), stringResource(R.string.cd_logo), Modifier.size(112.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.about_tagline), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            SectionCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LabeledValue(stringResource(R.string.about_version), BuildConfig.VERSION_NAME, Modifier.weight(1f))
                    LabeledValue(stringResource(R.string.about_version_code), BuildConfig.VERSION_CODE.toString(), Modifier.weight(1f))
                    LabeledValue(stringResource(R.string.about_build_date), BuildConfig.BUILD_DATE, Modifier.weight(1.2f))
                }
            }
            Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            FilledTonalButton(onClick = onChangelog, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.about_changelog)) }
        }
    }
}

/** Journal des modifications embarqué (assets/CHANGELOG.md, copié depuis la racine du projet au build). */
@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val text by produceState("") {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("CHANGELOG.md").bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrDefault("")
        }
    }
    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.about_changelog), onBack = onBack) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MarkdownLite(text)
        }
    }
}

/** Rendu minimal du Markdown du CHANGELOG : titres #, ##, ###, puces « - » et paragraphes. */
@Composable
private fun MarkdownLite(text: String) {
    text.lines().forEach { raw ->
        val line = raw.trimEnd()
        when {
            line.isBlank() -> Unit
            line.startsWith("### ") -> Text(clean(line.removePrefix("### ")), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp).semantics { heading() })
            line.startsWith("## ") -> Text(clean(line.removePrefix("## ")), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 16.dp).semantics { heading() })
            line.startsWith("# ") -> Text(clean(line.removePrefix("# ")), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            line.trimStart().startsWith("- ") -> {
                val indent = (line.length - line.trimStart().length) / 2
                Row(Modifier.padding(start = (8 + indent * 16).dp)) {
                    Text("•  ", style = MaterialTheme.typography.bodyMedium)
                    Text(clean(line.trimStart().removePrefix("- ")), style = MaterialTheme.typography.bodyMedium)
                }
            }
            else -> Text(clean(line), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun clean(s: String) = s.replace("**", "").replace("`", "")
