package be.kauffmanhydro.ui.commun

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import be.kauffmanhydro.core.Longueurs
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

val FR: Locale = Locale.forLanguageTag("fr-BE")
private val fDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", FR)
private val fHeure = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun CarteSection(
    titre: String?,
    modifier: Modifier = Modifier,
    couleur: Color? = null,
    contenu: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = if (couleur != null) CardDefaults.cardColors(containerColor = couleur) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (titre != null) Text(titre, style = MaterialTheme.typography.titleMedium)
            contenu()
        }
    }
}

@Composable
fun LigneInfo(libelle: String, valeur: String, modifier: Modifier = Modifier, couleur: Color = Color.Unspecified) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(libelle, Modifier.weight(0.45f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valeur, Modifier.weight(0.55f), style = MaterialTheme.typography.bodyMedium, color = couleur)
    }
}

@Composable
fun Pastille(texte: String, fond: Color, modifier: Modifier = Modifier, texteCouleur: Color = Color.White) {
    Text(
        texte,
        modifier = modifier.background(fond, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
        color = texteCouleur,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun BadgeExemple(modifier: Modifier = Modifier) = Pastille("EXEMPLE", Color(0xFF8E44AD), modifier)

/** Champ de saisie en mètres (virgule ou point) ; l'erreur éventuelle est affichée sous le champ. */
@Composable
fun ChampMetres(
    valeur: String,
    onChange: (String) -> Unit,
    libelle: String,
    modifier: Modifier = Modifier,
    aide: String? = null,
    erreur: String? = null,
    suffixe: String = "m",
) {
    OutlinedTextField(
        value = valeur,
        onValueChange = onChange,
        label = { Text(libelle) },
        suffix = { Text(suffixe) },
        singleLine = true,
        isError = erreur != null,
        supportingText = (erreur ?: aide)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Lecture d'un champ en mètres → mm (null si vide et facultatif). */
fun lireChamp(texte: String, decimales: Int, obligatoire: Boolean): Pair<Int?, String?> {
    if (texte.isBlank()) return null to if (obligatoire) "Valeur obligatoire" else null
    return when (val s = Longueurs.lireMetres(texte, decimales)) {
        is Longueurs.Saisie.Ok -> s.mm to null
        is Longueurs.Saisie.Erreur -> null to if (decimales == 2 && s.message.startsWith("Trop de décimales")) "Au centimètre près (2 décimales maximum)" else s.message
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoixDateHeure(date: LocalDate, heure: LocalTime, onChange: (LocalDate, LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var dialogueDate by remember { mutableStateOf(false) }
    var dialogueHeure by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { dialogueDate = true }, modifier = Modifier.weight(1f)) { Text(date.format(fDate)) }
        OutlinedButton(onClick = { dialogueHeure = true }) { Text(heure.format(fHeure)) }
    }
    if (dialogueDate) {
        val etat = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { dialogueDate = false },
            confirmButton = {
                TextButton(onClick = {
                    etat.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(), heure) }
                    dialogueDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { dialogueDate = false }) { Text("Annuler") } },
        ) { DatePicker(state = etat) }
    }
    if (dialogueHeure) {
        val etat = rememberTimePickerState(initialHour = heure.hour, initialMinute = heure.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { dialogueHeure = false },
            confirmButton = {
                TextButton(onClick = { onChange(date, LocalTime.of(etat.hour, etat.minute)); dialogueHeure = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { dialogueHeure = false }) { Text("Annuler") } },
            text = { TimePicker(state = etat) },
        )
    }
}

@Composable
fun DialogueConfirmation(
    titre: String,
    texte: String,
    libelleConfirmer: String,
    onConfirmer: () -> Unit,
    onAnnuler: () -> Unit,
    destructif: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onAnnuler,
        title = { Text(titre) },
        text = { Text(texte) },
        confirmButton = {
            TextButton(onClick = onConfirmer) {
                Text(libelleConfirmer, color = if (destructif) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onAnnuler) { Text("Annuler") } },
    )
}

/** Heure courante rafraîchie chaque minute (âge des données). */
@Composable
fun maintenantRafraichi(horloge: () -> Long = System::currentTimeMillis): Long {
    var t by remember { mutableLongStateOf(horloge()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            t = horloge()
        }
    }
    return t
}

@Composable
fun Espace(h: Int = 8) = Spacer(Modifier.width(h.dp))

/** Miniature d'une photo, réduite et redressée selon l'EXIF. */
fun chargerMiniature(f: File, maxPx: Int): Bitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var ech = 1
    while (o.outWidth / (ech * 2) >= maxPx || o.outHeight / (ech * 2) >= maxPx) ech *= 2
    val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ech }) ?: return null
    val rot = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (rot == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
}.getOrNull()

fun pourcent(v: Double): String = if (v < 0.01 && v > 0) "< 0,01 %" else "%.2f %%".format(FR, v)
