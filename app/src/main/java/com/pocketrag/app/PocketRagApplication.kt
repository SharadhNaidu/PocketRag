package com.pocketrag.app

import android.app.Application
import com.pocketrag.core.ai.db.ObjectBoxStore
import com.pocketrag.core.ai.embed.LocalEmbedder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Application class for PocketRAG.
 *
 * Initializes ObjectBox and MediaPipe Text Embedder on startup.
 */
class PocketRagApplication : Application() {

    override fun onCreate() {
        super.onCreate()


        // Initialize ObjectBox Vector DB
        ObjectBoxStore.init(this)

        // Initialize workspaces — ensures Default workspace exists before any document
        // processing or retrieval happens.
        com.pocketrag.core.ai.workspace.WorkspaceRepository.init(this)

        // Conversation persistence (multi-thread per workspace). Auto-migrates any
        // legacy single-thread history saved under the old ChatHistoryStore key.
        com.pocketrag.app.ui.main.ConversationStore.init(this)
        
        // Initialize the local embedder on a background thread
        CoroutineScope(Dispatchers.Default).launch {
            LocalEmbedder.init(this@PocketRagApplication)
        }
    }
}
