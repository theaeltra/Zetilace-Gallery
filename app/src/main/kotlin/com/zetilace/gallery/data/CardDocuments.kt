package com.zetilace.gallery.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.OsConstants
import android.util.Log
import com.zetilace.gallery.core.CardFiles
import com.zetilace.gallery.core.FileStamp
import java.io.File
import java.io.FileNotFoundException

/** Reaches memory cards through the documents of the system, once the user has allowed it for the whole card. */
internal class CardDocuments(private val context: Context) : CardFiles {
    private val resolver = context.contentResolver

    override val roots: List<String> get() = cardRoots(context)

    fun isAllowed(root: String): Boolean = treeOf(File(root).name) != null

    /** Keeps the permission for [tree], and returns the root of its card. Null unless [tree] is a whole card. */
    fun accept(tree: Uri): String? {
        if (tree.authority != AUTHORITY || !DocumentsContract.isTreeUri(tree)) return null
        val id = DocumentsContract.getTreeDocumentId(tree)
        val root = roots.find { "${File(it).name}:" == id } ?: return null
        return try {
            resolver.takePersistableUriPermission(
                tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            root
        } catch (e: SecurityException) {
            Log.w(TAG, "The permission cannot be kept", e)
            null
        }
    }

    override fun create(path: ByteArray): Int = attempt {
        val document = createDocument(File(path.decodeToString()), "application/octet-stream")
        val file = try {
            resolver.openFileDescriptor(document, "w")
        } catch (e: Exception) {
            discard(document)
            throw e
        }
        file?.detachFd() ?: run {
            discard(document)
            -OsConstants.EIO
        }
    }

    override fun createFolder(path: ByteArray): Int = attempt {
        createDocument(File(path.decodeToString()), Document.MIME_TYPE_DIR)
        0
    }

    override fun rename(from: ByteArray, to: ByteArray): Int {
        val source = File(from.decodeToString())
        val target = File(to.decodeToString())
        val stamp = FileStamp(source.length(), source.lastModified())
        val result = attempt { move(source, target) }
        // Android 9 fails after it has renamed the file, because it then looks for the old name.
        return if (result != 0 && hasMoved(source, target, stamp)) 0 else result
    }

    private fun hasMoved(source: File, target: File, stamp: FileStamp): Boolean {
        // Unlike asking for a file, this never returns what the storage remembers from before.
        val before = source.parentFile?.list() ?: return false
        val after = target.parentFile?.list() ?: return false
        return source.name !in before && target.name in after &&
            FileStamp(target.length(), target.lastModified()) == stamp
    }

    private fun move(source: File, target: File): Int {
        val isSameFolder = source.parent == target.parent
        return when {
            cardOf(source.path) != cardOf(target.path) -> -OsConstants.EXDEV
            !isSameFolder && source.name != target.name -> -OsConstants.EXDEV
            target.exists() -> -OsConstants.EEXIST
            isSameFolder -> renameDocument(source, target)
            else -> {
                val moved = DocumentsContract.moveDocument(
                    resolver,
                    documentOf(source.path),
                    documentOf(source.parentFile!!.path),
                    documentOf(target.parentFile!!.path),
                )
                if (moved == null) -OsConstants.EIO else 0
            }
        }
    }

    override fun remove(path: ByteArray): Int = attempt {
        val file = File(path.decodeToString())
        when {
            // Deleting the document of a folder would delete everything in it.
            file.isDirectory -> -OsConstants.EISDIR
            !file.exists() -> -OsConstants.ENOENT
            DocumentsContract.deleteDocument(resolver, documentOf(file.path)) -> 0
            else -> -OsConstants.EIO
        }
    }

    /** The system picks another name if the wanted one is taken or not allowed, which counts as a failure here. */
    private fun createDocument(file: File, type: String): Uri {
        if (file.exists()) throw CardException(OsConstants.EEXIST)
        val folder = documentOf(file.parentFile!!.path)
        val document = DocumentsContract.createDocument(resolver, folder, type, file.name)
            ?: throw CardException(OsConstants.EIO)
        if (DocumentsContract.getDocumentId(document) != documentId(file.path)) {
            discard(document)
            throw CardException(nameError(file))
        }
        return document
    }

    private fun renameDocument(source: File, target: File): Int {
        val renamed = DocumentsContract.renameDocument(resolver, documentOf(source.path), target.name)
            ?: return -OsConstants.EIO
        if (DocumentsContract.getDocumentId(renamed) == documentId(target.path)) return 0
        val error = nameError(target)
        DocumentsContract.renameDocument(resolver, renamed, source.name)
        return -error
    }

    /** With EEXIST, the native library tries the next number, which does not help if the name is not allowed. */
    private fun nameError(wanted: File) = if (wanted.exists()) OsConstants.EEXIST else OsConstants.EINVAL

    /** Only for documents that were just created, and are empty. */
    private fun discard(document: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, document)
        } catch (e: FileNotFoundException) {
            Log.w(TAG, "Already gone", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not remove an empty file", e)
        }
    }

    private fun documentOf(path: String): Uri {
        val card = cardOf(path)
        val id = documentId(path)
        if (card == null || id == null) throw CardException(OsConstants.EINVAL)
        val tree = treeOf(card) ?: throw CardException(OsConstants.EACCES)
        return DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }

    private fun treeOf(card: String): Uri? = resolver.persistedUriPermissions.find {
        it.isWritePermission && it.uri.authority == AUTHORITY && DocumentsContract.isTreeUri(it.uri) &&
            DocumentsContract.getTreeDocumentId(it.uri) == "$card:"
    }?.uri

    private class CardException(val error: Int) : Exception()

    private inline fun attempt(action: () -> Int): Int = try {
        action()
    } catch (e: CardException) {
        -e.error
    } catch (e: FileNotFoundException) {
        Log.w(TAG, "Not found", e)
        -OsConstants.ENOENT
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed", e)
        -OsConstants.EACCES
    } catch (e: Exception) {
        Log.w(TAG, "Failed", e)
        -OsConstants.EIO
    }

    private companion object {
        const val TAG = "CardDocuments"
        const val AUTHORITY = "com.android.externalstorage.documents"
    }
}

/** Name of the card that [path] is on, such as `1234-5678`. Before Android 11, cards are always below `/storage`. */
internal fun cardOf(path: String): String? =
    path.removePrefix("/storage/").takeIf { it != path }?.substringBefore('/')?.ifEmpty { null }

/** The system names documents by their card and the path on it. */
internal fun documentId(path: String): String? =
    cardOf(path)?.let { card -> "$card:" + path.removePrefix("/storage/$card").removePrefix("/") }
