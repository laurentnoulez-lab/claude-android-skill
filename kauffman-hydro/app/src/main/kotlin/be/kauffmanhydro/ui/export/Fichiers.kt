package be.kauffmanhydro.ui.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream

object Fichiers {
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_ZIP = "application/zip"

    /** Fichier temporaire partageable (cache/partage). */
    fun temporaire(context: Context, nom: String): File = File(context.cacheDir, "partage").apply { mkdirs(); listFiles()?.forEach { it.delete() } }.let { File(it, nom) }

    fun partager(context: Context, f: File, mime: String, titre: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f)
        val envoi = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, f.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(envoi, titre).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Android 10+ : écriture directe dans Téléchargements/Hydro Kauffman (aucune permission nécessaire). */
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun versTelechargements(context: Context, nom: String, mime: String, ecrire: suspend (OutputStream) -> Unit): Uri {
        val valeurs = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nom)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Hydro Kauffman")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val cr = context.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valeurs) ?: error("Impossible de créer le fichier dans Téléchargements")
        try {
            cr.openOutputStream(uri)!!.use { ecrire(it) }
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
