package be.kauffmanhydro.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class FichierManifeste(val nom: String, val octets: Long, val sha256: String)

@Serializable
data class Manifeste(
    val format: Int,
    val application: String,
    val versionApp: String,
    val creeLe: Long,
    val fichiers: List<FichierManifeste>,
    val resume: Map<String, Int> = emptyMap(),
)

class SauvegardeInvalide(message: String) : Exception(message)

/**
 * Archive de sauvegarde (ZIP) : fichiers de données + manifest.json contenant, pour chaque fichier,
 * sa taille et son empreinte SHA-256. La lecture vérifie tout avant que l'application ne remplace
 * quoi que ce soit.
 */
object ArchiveSauvegarde {
    const val FORMAT = 1
    const val APPLICATION = "be.kauffmanhydro"
    const val MANIFESTE = "manifest.json"
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    class Ecrivain internal constructor(private val zip: ZipOutputStream) {
        internal val fichiers = mutableListOf<FichierManifeste>()

        fun fichier(nom: String, ecrire: (OutputStream) -> Unit) {
            verifierNom(nom)
            require(nom != MANIFESTE)
            zip.putNextEntry(ZipEntry(nom))
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            val compteur = object : FilterOutputStream(zip) {
                override fun write(b: Int) { out.write(b); n++ }
                override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); n += len }
                override fun close() { flush() } // ne ferme pas le ZIP
            }
            val digest = DigestOutputStream(compteur, md)
            ecrire(digest)
            digest.flush()
            zip.closeEntry()
            fichiers += FichierManifeste(nom, n, md.digest().hex())
        }
    }

    fun ecrire(out: OutputStream, versionApp: String, creeLe: Long, resume: Map<String, Int>, contenu: Ecrivain.() -> Unit) {
        val zip = ZipOutputStream(out)
        val e = Ecrivain(zip)
        e.contenu()
        val m = Manifeste(FORMAT, APPLICATION, versionApp, creeLe, e.fichiers.toList(), resume)
        zip.putNextEntry(ZipEntry(MANIFESTE))
        zip.write(json.encodeToString(Manifeste.serializer(), m).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.finish()
    }

    /**
     * Extrait l'archive dans [dossier] (vide) et vérifie le manifeste : présence, taille et empreinte
     * de chaque fichier, absence de fichier non déclaré. Lève [SauvegardeInvalide] en cas de problème.
     */
    fun lireEtVerifier(input: InputStream, dossier: File): Manifeste {
        dossier.mkdirs()
        val trouves = mutableMapOf<String, Pair<Long, String>>()
        var manifesteTexte: String? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val entree = zip.nextEntry ?: break
                if (entree.isDirectory) continue
                val nom = entree.name
                try { verifierNom(nom) } catch (e: IllegalArgumentException) { throw SauvegardeInvalide("Nom de fichier interdit dans l'archive : $nom") }
                if (nom == MANIFESTE) {
                    manifesteTexte = zip.readBytes().toString(Charsets.UTF_8)
                    continue
                }
                val cible = File(dossier, nom)
                if (!cible.canonicalPath.startsWith(dossier.canonicalPath + File.separator)) throw SauvegardeInvalide("Chemin interdit : $nom")
                cible.parentFile?.mkdirs()
                val md = MessageDigest.getInstance("SHA-256")
                var n = 0L
                cible.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = zip.read(buf)
                        if (r < 0) break
                        md.update(buf, 0, r); o.write(buf, 0, r); n += r
                    }
                }
                trouves[nom] = n to md.digest().hex()
            }
        }
        val texte = manifesteTexte ?: throw SauvegardeInvalide("Fichier manifest.json absent : ce n'est pas une sauvegarde Hydro Kauffman")
        val m = try { json.decodeFromString(Manifeste.serializer(), texte) } catch (e: Exception) {
            throw SauvegardeInvalide("Manifeste illisible : ${e.message}")
        }
        if (m.application != APPLICATION) throw SauvegardeInvalide("Sauvegarde d'une autre application (${m.application})")
        if (m.format > FORMAT) throw SauvegardeInvalide("Format de sauvegarde ${m.format} plus récent que cette version de l'application (format $FORMAT)")
        for (f in m.fichiers) {
            val t = trouves[f.nom] ?: throw SauvegardeInvalide("Fichier manquant dans l'archive : ${f.nom}")
            if (t.first != f.octets || t.second != f.sha256) throw SauvegardeInvalide("Fichier altéré ou incomplet : ${f.nom}")
        }
        val nonDeclares = trouves.keys - m.fichiers.map { it.nom }.toSet()
        if (nonDeclares.isNotEmpty()) throw SauvegardeInvalide("Fichiers non déclarés dans l'archive : ${nonDeclares.joinToString()}")
        return m
    }

    private fun verifierNom(nom: String) {
        require(nom.isNotBlank() && !nom.startsWith("/") && !nom.contains("..") && !nom.contains('\\')) { "Nom interdit : $nom" }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

/** Ligne de valeur de station dans la sauvegarde (CSV séparé par des points-virgules). */
data class LigneValeur(val serie: String, val t: Long, val valeur: Double?, val qualite: Int?, val pasS: Int)

object CsvValeurs {
    const val ENTETE = "serie;t_utc_ms;valeur;qualite;pas_s"

    fun ecrire(w: Writer, lignes: Sequence<LigneValeur>): Int {
        w.write(ENTETE); w.write("\n")
        var n = 0
        for (l in lignes) {
            w.write(l.serie); w.write(";")
            w.write(l.t.toString()); w.write(";")
            w.write(l.valeur?.toString() ?: ""); w.write(";")
            w.write(l.qualite?.toString() ?: ""); w.write(";")
            w.write(l.pasS.toString()); w.write("\n")
            n++
        }
        w.flush()
        return n
    }

    fun lire(r: BufferedReader, bloc: (LigneValeur) -> Unit): Int {
        var n = 0
        for (l in sequence(r)) { bloc(l); n++ }
        return n
    }

    /** Lecture paresseuse (ligne par ligne) : permet d'insérer par lots sans tout charger en mémoire. */
    fun sequence(r: BufferedReader): Sequence<LigneValeur> = sequence {
        val entete = r.readLine() ?: throw SauvegardeInvalide("Fichier de valeurs vide")
        if (entete.trim() != ENTETE) throw SauvegardeInvalide("En-tête inattendu dans le fichier de valeurs")
        var no = 1
        while (true) {
            val ligne = r.readLine() ?: break
            no++
            if (ligne.isBlank()) continue
            val p = ligne.split(';')
            if (p.size != 5) throw SauvegardeInvalide("Ligne $no invalide dans le fichier de valeurs")
            val l = try {
                LigneValeur(p[0], p[1].toLong(), p[2].takeIf { it.isNotEmpty() }?.toDouble(), p[3].takeIf { it.isNotEmpty() }?.toInt(), p[4].toInt())
            } catch (e: NumberFormatException) {
                throw SauvegardeInvalide("Ligne $no invalide dans le fichier de valeurs")
            }
            yield(l)
        }
    }
}
