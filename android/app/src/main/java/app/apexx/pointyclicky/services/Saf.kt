// No iOS twin: iOS's security-scoped URLs are real paths; Android's picked files and folders are
// content URIs (Storage Access Framework). Twin's mapping: read through the ContentResolver and
// copied into the app's own storage, because the unpackers and ScummVM need real paths.
package app.apexx.pointyclicky.services

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream

object Saf {
    lateinit var context: Context; private set
    fun start(context: Context) { this.context = context.applicationContext }

    /** A picked file or folder as a DocumentFile (a tree for a folder). */
    fun doc(uri: Uri): DocumentFile? =
        if (DocumentsContract.isTreeUri(uri)) DocumentFile.fromTreeUri(context, uri)
        else if (uri.scheme == "file") DocumentFile.fromFile(File(uri.path!!))
        else DocumentFile.fromSingleUri(context, uri)

    /** The name the player sees for it. */
    fun name(uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path!!).name
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return doc(uri)?.name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    /** Copies one document into `dest` (a file), 1 MB at a time; `wrote` hears each piece. */
    fun copy(doc: DocumentFile, dest: File, wrote: (Int) -> Unit = {}) {
        dest.parentFile?.mkdirs()
        context.contentResolver.openInputStream(doc.uri)!!.use { input ->
            FileOutputStream(dest).use { out ->
                val buf = ByteArray(1 shl 20)
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); wrote(n) }
            }
        }
    }

    /** Copies a picked file, or a folder with everything in it, under `into` (its own name kept).
     *  Returns what was made there. */
    fun copyIn(uri: Uri, into: File, wrote: (Int) -> Unit = {}): File {
        val d = doc(uri) ?: throw java.io.IOException("can't read ${uri.lastPathSegment}")
        val target = File(into, safeName(d.name ?: name(uri)))
        copyDoc(d, target, wrote)
        return target
    }

    private fun copyDoc(d: DocumentFile, target: File, wrote: (Int) -> Unit) {
        if (d.isDirectory) {
            target.mkdirs()
            for (kid in d.listFiles()) {
                val n = kid.name ?: continue
                if (n.startsWith(".")) continue
                copyDoc(kid, File(target, safeName(n)), wrote)
            }
        } else copy(d, target, wrote)
    }

    /** Its bytes, a folder's all added up. */
    fun size(d: DocumentFile): Long = if (d.isDirectory) d.listFiles().sumOf { size(it) } else d.length()

    private fun safeName(n: String) = n.replace('/', '_').ifEmpty { "file" }
}
