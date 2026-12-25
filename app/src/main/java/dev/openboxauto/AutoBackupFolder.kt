package dev.openboxauto

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dev.openboxauto.AutoBackupRules.FolderException
import dev.openboxauto.AutoBackupRules.Problem
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

/** Un file della cartella; [size] null se chi la tiene non lo dice. */
class FolderFile(val id: String, val name: String, val size: Long?)

/** La cartella delle copie, vista da [AutoBackup]. Vera: [SafFolder]; nei test ce n'e' una finta. */
interface BackupFolder {
    val tree: String
    /** Si puo' usare? Se no lancia [FolderException] col motivo. */
    fun check()
    /** Il file [id] com'e' adesso, null se non c'e' (piu'). */
    fun stat(id: String): FolderFile?
    fun list(): List<FolderFile>
    /** File vuoto nuovo: il nome vero puo' essere diverso da [name], si legge dal risultato. */
    fun create(name: String): FolderFile
    /** Scrive [from]; se [stop] diventa vero si ferma con [CancellationException]. */
    fun write(id: String, from: File, stop: () -> Boolean)
    fun read(id: String): InputStream
    /** Rinomina e restituisce il nuovo riferimento, null se qui non si puo'. */
    fun rename(id: String, name: String): String?
    fun delete(id: String): Boolean
}

/** Cartella scelta col selettore di Android (Storage Access Framework): del telefono, di una scheda o di un'app cloud. */
class SafFolder(context: Context, override val tree: String) : BackupFolder {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val treeUri = Uri.parse(tree)

    private fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
    private fun rootId(): String = DocumentsContract.getTreeDocumentId(treeUri)

    private class Row(val id: String, val name: String, val size: Long?, val mime: String, val flags: Int)

    private fun rows(uri: Uri): List<Row>? = resolver.query(uri,
        arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS),
        null, null, null)?.use { c ->
        // Un fornitore puo' dare le colonne in un altro ordine, o non darle tutte.
        fun col(n: String) = c.getColumnIndex(n)
        val (id, name, size) = listOf(col(Document.COLUMN_DOCUMENT_ID), col(Document.COLUMN_DISPLAY_NAME), col(Document.COLUMN_SIZE))
        val mime = col(Document.COLUMN_MIME_TYPE)
        val flags = col(Document.COLUMN_FLAGS)
        buildList {
            while (c.moveToNext()) add(Row(
                if (id >= 0) c.getString(id).orEmpty() else "",
                if (name >= 0) c.getString(name).orEmpty() else "",
                if (size >= 0 && !c.isNull(size)) c.getLong(size) else null,
                if (mime >= 0) c.getString(mime).orEmpty() else "",
                if (flags >= 0) c.getInt(flags) else 0))
        }
    }

    private fun root(): Row {
        if (!held(app, tree)) throw FolderException(Problem.PERMISSION)
        val r = try {
            rows(uri(rootId()))?.firstOrNull()
        } catch (e: SecurityException) {
            throw FolderException(Problem.PERMISSION, e)
        } catch (e: Exception) { // chi teneva la cartella non c'e' piu', o la memoria e' scollegata
            throw FolderException(Problem.FOLDER, e)
        }
        if (r == null || r.mime != Document.MIME_TYPE_DIR) throw FolderException(Problem.FOLDER)
        return r
    }

    /** Nome da mostrare della cartella. */
    fun name(): String = root().name

    override fun check() {
        if (root().flags and Document.FLAG_DIR_SUPPORTS_CREATE == 0) throw FolderException(Problem.WRITE)
    }

    private fun row(id: String): Row? = try {
        rows(uri(id))?.firstOrNull()?.takeIf { it.mime != Document.MIME_TYPE_DIR }
    } catch (_: SecurityException) { // «non e' dentro la cartella»: cosi' risponde Android per un file tolto
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: FileNotFoundException) {
        null
    }

    override fun stat(id: String): FolderFile? = row(id)?.let { FolderFile(id, it.name, it.size) }

    override fun list(): List<FolderFile> {
        root()
        return (rows(DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId())) ?: throw IOException("elenco non leggibile"))
            .filter { it.mime != Document.MIME_TYPE_DIR && it.id.isNotEmpty() }.map { FolderFile(it.id, it.name, it.size) }
    }

    override fun create(name: String): FolderFile {
        // Tipo generico per il nome provvisorio: con quello degli zip Android aggiungerebbe «.zip».
        val mime = if (name.endsWith(".zip")) "application/zip" else "application/octet-stream"
        val made = DocumentsContract.createDocument(resolver, uri(rootId()), mime, name) ?: throw IOException("file non creato")
        val id = DocumentsContract.getDocumentId(made)
        return stat(id) ?: FolderFile(id, name, null)
    }

    override fun write(id: String, from: File, stop: () -> Boolean) {
        val pfd = resolver.openFileDescriptor(uri(id), "w") ?: throw IOException("file non apribile")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            from.inputStream().use { copy(it, out, stop) }
            out.flush()
            runCatching { out.fd.sync() } // un'app cloud puo' dare un tubo, che non si sincronizza
        }
    }

    override fun read(id: String): InputStream = resolver.openInputStream(uri(id)) ?: throw IOException("file non leggibile")

    override fun rename(id: String, name: String): String? {
        if ((row(id)?.flags ?: 0) and Document.FLAG_SUPPORTS_RENAME == 0) return null
        return DocumentsContract.renameDocument(resolver, uri(id), name)?.let { DocumentsContract.getDocumentId(it) }
    }

    override fun delete(id: String): Boolean = DocumentsContract.deleteDocument(resolver, uri(id))

    /** Il file [id] come lo apre il ripristino ([BackupUi.load]). */
    fun fileUri(id: String): Uri = uri(id)

    companion object {
        /** Il permesso di leggere e scrivere in [tree] c'e' ancora. */
        fun held(context: Context, tree: String): Boolean = context.contentResolver.persistedUriPermissions
            .any { it.uri.toString() == tree && it.isReadPermission && it.isWritePermission }

        fun copy(input: InputStream, out: java.io.OutputStream, stop: () -> Boolean) {
            val buf = ByteArray(32 * 1024)
            while (true) {
                if (stop()) throw CancellationException("copia interrotta")
                val n = input.read(buf)
                if (n < 0) return
                out.write(buf, 0, n)
            }
        }
    }
}
