package com.zetilace.gallery.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The user has to allow changes on the card at [root]. [wasWrong] if something else was chosen in the last attempt. */
data class CardRequest(val root: String, val label: String, val attempts: Int = 0, val wasWrong: Boolean = false)

/** Asks for memory cards that Android 8 to 10 only lets apps change with permission for the whole card. */
class CardAccess internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val cards: CardDocuments,
) {
    private val _request = MutableStateFlow<CardRequest?>(null)

    /** To be answered with [onResult] or [refuse]. */
    val request: StateFlow<CardRequest?> = _request.asStateFlow()

    private val turn = Mutex()

    @Volatile
    private var answer: CompletableDeferred<Boolean>? = null

    /** Waits until files at [paths] can be changed. False if the user refuses. */
    suspend fun ensure(paths: List<String>): Boolean {
        if (Build.VERSION.SDK_INT >= 30) return true
        return withContext(Dispatchers.IO) {
            val used = cards.roots.filter { root -> paths.any { it == root || it.startsWith("$root/") } }
            turn.withLock { used.all { cards.isAllowed(it) || ask(it) } }
        }
    }

    /** Opens the question of the system. */
    fun intent(request: CardRequest): Intent {
        val volume = context.getSystemService(StorageManager::class.java).getStorageVolume(File(request.root))
        if (Build.VERSION.SDK_INT >= 29) volume?.let { return it.createOpenDocumentTreeIntent() }
        // A plain yes or no, which some devices do not have.
        @Suppress("DEPRECATION")
        val simple = if (request.attempts == 0) volume?.createAccessIntent(null) else null
        return simple ?: Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
    }

    /** [tree] is what the user chose in the screen of [intent], or null. */
    fun onResult(tree: Uri?) {
        scope.launch(Dispatchers.IO) {
            val root = tree?.let(cards::accept)
            val asked = _request.value ?: return@launch
            if (root == asked.root) {
                answer?.complete(true)
            } else {
                _request.update { it?.copy(attempts = it.attempts + 1, wasWrong = tree != null) }
            }
        }
    }

    fun refuse() {
        answer?.complete(false)
    }

    private suspend fun ask(root: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        this.answer = answer
        _request.value = CardRequest(root, volumeLabel(context, root))
        return try {
            answer.await()
        } finally {
            _request.value = null
            this.answer = null
        }
    }
}
