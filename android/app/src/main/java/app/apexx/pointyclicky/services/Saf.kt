// No iOS twin: iOS's security-scoped URLs are real paths; Android's picked files and folders are
// content URIs (Storage Access Framework). Twin's mapping: read through the ContentResolver and
// copied into the app's own storage, because the unpackers and ScummVM need real paths. A disc
// image is the exception: read where it lies, through its own descriptor (`Document`), since it
// is as big as a disc and only its files are wanted (Twin's mapping: a big file read in place).
package app.apexx.pointyclicky.services

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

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

    fun safeName(n: String) = n.replace('/', '_').ifEmpty { "file" }

    // MARK: A document read where it lies

    /** A picked document as a disc image's file: read at any offset through its own descriptor,
     *  never copied (a file:// URI, the dev tools' own, is the file itself). */
    fun source(uri: Uri): DiscImage.Source = if (uri.scheme == "file") DiscImage.OnDisk(File(uri.path!!)) else Document(uri, name(uri))

    /** Whether a document can be read at any offset: a file on the phone or a card can; a
     *  provider that streams (a cloud drive's pipe) can't, and is copied in instead. */
    fun seekable(uri: Uri): Boolean = uri.scheme == "file" || runCatching { DocumentBlob(uri).close() }.isSuccess

    data class Document(val uri: Uri, override val name: String) : DiscImage.Source() {
        override fun open(): Blob = DocumentBlob(uri)
    }

    /** A document's bytes through the descriptor its provider hands over: positional reads on
     *  the one channel, nothing kept in memory but the piece asked for. */
    private class DocumentBlob(uri: Uri) : Blob() {
        private val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("can't open $uri")
        private val stream: FileInputStream
        override val size: Long
        init {
            try {
                Os.lseek(pfd.fileDescriptor, 0, OsConstants.SEEK_CUR)       // a pipe or a socket throws: not a file to seek in
                stream = FileInputStream(pfd.fileDescriptor)
                size = stream.channel.size()
            } catch (e: Exception) { runCatching { pfd.close() }; throw IOException("can't read $uri in place", e) }
        }
        override fun read(at: Long, n: Int): ByteArray {
            if (at >= size || n <= 0) return ByteArray(0)
            val buf = ByteBuffer.allocate(minOf(n.toLong(), size - at).toInt())
            var pos = at
            while (buf.hasRemaining()) { val r = stream.channel.read(buf, pos); if (r <= 0) break; pos += r }
            return if (buf.position() == buf.capacity()) buf.array() else buf.array().copyOf(buf.position())
        }
        override fun close() { runCatching { stream.close() }; runCatching { pfd.close() } }
    }
}
