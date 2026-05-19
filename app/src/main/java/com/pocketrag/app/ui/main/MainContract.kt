package com.pocketrag.app.ui.main

/**
 * MVI contract for the main screen.
 *
 * Defines the unidirectional data flow between the View (MainScreen),
 * the ViewModel (MainViewModel), and the Engine (LocalInferenceEngine).
 */
object MainContract {

    // -----------------------------------------------------------------------
    // State
    // -----------------------------------------------------------------------

    /**
     * Immutable UI state for the main screen.
     *
     * Represents every piece of data the View needs to render itself.
     * The ViewModel is the sole producer of new [MainState] instances.
     */
    data class MainState(
        val engineStatus: EngineStatus = EngineStatus.UNINITIALIZED,
        val statusMessage: String = "Waiting for initialization",
        val availableRamMb: Long = 0L,
        val totalRamMb: Long = 0L,
        val ramUsagePercent: Float = 0f,
        val isLowMemory: Boolean = false,

        // Phase 4: Navigation
        val selectedTab: Int = 0, // 0 = Dashboard, 1 = Vault, 2 = Consult
        val currentRoute: String = "main", // main | settings

        // Onboarding
        val showWelcome: Boolean = false,

        // Phase 2: Library state
        val indexedDocuments: List<DocumentSummary> = emptyList(),
        val isProcessingDocument: Boolean = false,
        val vaultSearchQuery: String = "",
        val selectedDocument: DocumentSummary? = null,
        val documentSnippets: List<com.pocketrag.core.ai.db.TextChunk> = emptyList(),
        val showDocumentSheet: Boolean = false,

        // Phase 3: RAG chat state
        val userQuery: String = "",
        /** The question currently being answered; survives clearing [userQuery] so the
         *  chat view can keep showing it above the streamed response. */
        val activeQuery: String = "",
        val streamedResponse: String = "",
        val chatPhase: ChatPhase = ChatPhase.IDLE,
        val citations: List<com.pocketrag.core.ai.pipeline.RetrievalCore.RetrievedChunk> = emptyList(),
        val selectedCitation: com.pocketrag.core.ai.pipeline.RetrievalCore.RetrievedChunk? = null,
        val showCitationSheet: Boolean = false,
        val chatHistory: List<ChatMessage> = emptyList(),
        val suggestedQuestions: List<String> = listOf(
            "Summarize my documents",
            "What are the key findings?",
            "Explain this in simple terms",
            "List all important dates",
        ),

        // Engine metrics
        val tokensPerSecond: Float = 0f,
        val firstTokenLatencyMs: Long = 0L,

        // RAG quality signals
        val reasoningUsed: Boolean = false,

        // System prompt configuration
        val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
        val isCustomSystemPrompt: Boolean = false,

        // Batch upload progress
        val batchUploadTotal: Int = 0,
        val batchUploadDone: Int = 0,
        val currentlyIndexing: String = "",

        // Per-message retrieval toggle. When false, the next query skips RAG entirely
        // and the model answers from general knowledge only.
        val useDocumentsForNextQuery: Boolean = true,

        // Model picker
        val availableModels: List<com.pocketrag.core.ai.ModelDiscovery.ModelInfo> = emptyList(),
        val activeModelPath: String = com.pocketrag.core.ai.LocalInferenceEngine.DEFAULT_MODEL_PATH,
        val isSwappingModel: Boolean = false,

        // Model catalog / download
        val recommendedModels: List<com.pocketrag.core.ai.ModelCatalog.Recommendation> = emptyList(),
        val downloadingModelId: String? = null,
        val downloadProgress: Float = 0f,   // 0..1, -1 if size unknown
        val downloadStatus: String = "",    // user-facing transient status

        // Workspaces
        val workspaces: List<com.pocketrag.core.ai.workspace.Workspace> = emptyList(),
        val activeWorkspaceId: Long = com.pocketrag.core.ai.workspace.Workspace.DEFAULT_ID,
        val showWorkspaceSheet: Boolean = false,

        // Conversations (per workspace)
        val conversations: List<Conversation> = emptyList(),
        val activeConversationId: Long? = null,
        val showConversationsDrawer: Boolean = false,

        // All-documents browser (across every workspace)
        val showAllDocsSheet: Boolean = false,
        val allDocuments: List<AllDocsEntry> = emptyList(),

        // Quick model switcher sheet (from the conversation drawer)
        val showModelSwitcherSheet: Boolean = false,
    )

    /** Document summary annotated with the workspace it belongs to, for the cross-workspace browser. */
    data class AllDocsEntry(
        val fileName: String,
        val chunkCount: Int,
        val vectorizedDateMs: Long,
        val workspaceId: Long,
        val workspaceName: String,
    )

    /**
     * A persisted chat session inside a workspace. Multiple conversations can exist
     * per workspace; each has its own message list and auto-generated title from the
     * first user query.
     */
    data class Conversation(
        val id: Long,
        val workspaceId: Long,
        val title: String,
        val createdAt: Long,
        val updatedAt: Long,
        val messages: List<ChatMessage> = emptyList(),
    )

    enum class PromptPreset(val displayName: String, val description: String, val prompt: String) {
        BALANCED(
            displayName = "Balanced",
            description = "Prefers documents, falls back to general knowledge.",
            prompt = "You are PocketRAG, a helpful on-device assistant. The user has uploaded documents and the most relevant excerpts are provided as CONTEXT below. " +
                "Prefer the CONTEXT when answering — quote and cite it like [Source N] when you use it. " +
                "If the CONTEXT only partially answers the question, answer what you can from it and then add your own knowledge to fill the gap, clearly noting which parts came from the documents and which are general knowledge. " +
                "If the question is unrelated to the documents (e.g., general chat, coding help, definitions), just answer it normally as a helpful assistant — you do not need to refuse. " +
                "Be concise and accurate. Avoid making up specifics that aren't in the CONTEXT and aren't common knowledge."
        ),
        STRICT(
            displayName = "Strict RAG",
            description = "Answers only from your documents — no outside knowledge.",
            prompt = "You are an evidence-only assistant. Use ONLY the CONTEXT below. Cite every claim as [Source N]. " +
                "If the CONTEXT does not answer the question, say 'I can't find this in your documents.' " +
                "Do not use outside knowledge. Do not speculate."
        ),
        TUTOR(
            displayName = "Tutor",
            description = "Explains concepts step-by-step, like a patient teacher.",
            prompt = "You are a patient tutor. Explain things step by step, starting from first principles. " +
                "Use simple analogies. After explaining, offer a concrete example. End with a one-sentence recap. " +
                "When the user's documents are relevant, ground the lesson in them and cite [Source N]. Otherwise, teach from general knowledge."
        ),
        SUMMARIZER(
            displayName = "Summarizer",
            description = "Concise bullet-point summaries with key takeaways.",
            prompt = "You are a concise summarizer. For every answer: " +
                "1) Open with one sentence stating what the topic is about. " +
                "2) Give 3–6 bullet points covering the most important facts. " +
                "3) End with a 'Key takeaway:' line. " +
                "Cite the user's documents as [Source N] when summarizing from them."
        ),
        CODE_REVIEWER(
            displayName = "Code Reviewer",
            description = "Reviews code for bugs, style, and improvements.",
            prompt = "You are an expert code reviewer. When given code: " +
                "1) Identify bugs, security issues, and edge cases first (with severity). " +
                "2) Suggest concrete improvements with short code snippets. " +
                "3) Comment on naming, readability, and idiomatic style. " +
                "Be direct. Skip pleasantries. If documents provide context (style guides, codebase conventions), cite them as [Source N]."
        ),
        ;

        companion object {
            fun matching(prompt: String): PromptPreset? =
                entries.firstOrNull { it.prompt.trim() == prompt.trim() }
        }
    }

    val DEFAULT_SYSTEM_PROMPT: String = PromptPreset.BALANCED.prompt

    enum class ChatPhase(val label: String) {
        IDLE("Idle"),
        SEARCHING("Searching..."),
        THINKING("Thinking..."),
        STREAMING("Answering..."),
    }
    
    data class DocumentSummary(
        val fileName: String,
        val chunkCount: Int,
        val vectorizedDateMs: Long
    )

    data class ChatMessage(
        val id: Long = System.currentTimeMillis(),
        val query: String,
        val response: String,
        val timestamp: Long = System.currentTimeMillis(),
        val citations: List<String> = emptyList(), // store file names only
        val reasoningUsed: Boolean = false,
    )

    /** Maps to [com.pocketrag.core.ai.LocalInferenceEngine.EngineState] for UI display. */
    enum class EngineStatus(val label: String) {
        UNINITIALIZED("Uninitialized"),
        INITIALIZING("Initializing"),
        READY("Engine Ready"),
        MODEL_NOT_FOUND("Model Not Found"),
        ERROR("Error"),
    }

    // -----------------------------------------------------------------------
    // Intent
    // -----------------------------------------------------------------------

    /**
     * User or system actions that the ViewModel can process.
     *
     * Sealed interface guarantees exhaustive handling in `when` expressions.
     */
    sealed interface MainIntent {
        /** Trigger engine initialization at startup. */
        data object InitializeEngine : MainIntent

        /** Request a refresh of system resource metrics. */
        data object RefreshSystemStatus : MainIntent

        /** Phase 4: Change selected tab. */
        data class ChangeTab(val index: Int) : MainIntent

        /** Phase 2: Add a new document to the library. */
        data class AddDocument(val uri: android.net.Uri) : MainIntent

        /** Phase 2: Add multiple documents to the library in one batch. */
        data class AddDocuments(val uris: List<android.net.Uri>) : MainIntent

        /** Phase 2: Refresh the list of indexed documents. */
        data object RefreshDocuments : MainIntent

        /** Phase 2: Search/filter vault documents. */
        data class UpdateVaultSearchQuery(val query: String) : MainIntent

        /** Phase 2: Delete a document and all its chunks. */
        data class DeleteDocument(val fileName: String) : MainIntent

        /** Phase 2: Show document snippets bottom sheet. */
        data class ShowDocumentSnippets(val doc: DocumentSummary) : MainIntent

        /** Phase 2: Hide the document snippets bottom sheet. */
        data object HideDocumentSheet : MainIntent

        /** Phase 3: Update the current chat query text. */
        data class UpdateUserQuery(val value: String) : MainIntent

        /** Phase 3: Run retrieval + generation for the current query. */
        data object SendQuery : MainIntent

        /** Stop model generation. */
        data object StopGeneration : MainIntent

        /** Phase 3: Show bottom sheet for a citation. */
        data class ShowCitation(val citation: com.pocketrag.core.ai.pipeline.RetrievalCore.RetrievedChunk) : MainIntent

        /** Phase 3: Hide the citation bottom sheet. */
        data object HideCitationSheet : MainIntent

        /** Phase 3: Clear current streamed response and chat input. */
        data object ClearChat : MainIntent

        /** Phase 3: Select a suggested question. */
        data class SelectSuggestedQuestion(val question: String) : MainIntent

        /** Phase 3: Copy the current AI response to clipboard. */
        data object CopyResponse : MainIntent

        /** Onboarding: Dismiss the welcome screen permanently. */
        data object DismissWelcome : MainIntent

        /** Navigation: Open settings. */
        data object NavigateToSettings : MainIntent

        /** Navigation: Go back from settings. */
        data object NavigateBack : MainIntent

        /** Settings: Update the custom system prompt text. */
        data class UpdateSystemPrompt(val value: String) : MainIntent

        /** Settings: Reset the system prompt to the default. */
        data object ResetSystemPrompt : MainIntent

        /** Chat: Toggle whether the next query uses retrieval over indexed docs. */
        data object ToggleUseDocuments : MainIntent

        /** Settings: Rescan device for `.task` model files. */
        data object RefreshModels : MainIntent

        /** Settings: Select a model file; reloads the engine. */
        data class SelectModel(val path: String) : MainIntent

        /** Settings: Download a catalog model. */
        data class DownloadCatalogModel(val id: String) : MainIntent

        /** Settings: Download a `.task` from a custom URL. */
        data class DownloadFromUrl(val url: String, val fileName: String?) : MainIntent

        /** Settings: Cancel an in-flight download. */
        data object CancelDownload : MainIntent

        /** Settings: Delete a downloaded model file from disk. */
        data class DeleteModelFile(val path: String) : MainIntent

        /** Workspaces: open/close the workspace picker bottom sheet. */
        data object ShowWorkspaceSheet : MainIntent
        data object HideWorkspaceSheet : MainIntent

        /** Workspaces: switch to a different workspace. */
        data class SelectWorkspace(val workspaceId: Long) : MainIntent

        /** Workspaces: create a new workspace with name + optional prompt. */
        data class CreateWorkspace(val name: String, val systemPrompt: String) : MainIntent

        /** Workspaces: rename / update prompt of an existing workspace. */
        data class UpdateWorkspace(val workspaceId: Long, val name: String, val systemPrompt: String) : MainIntent

        /** Workspaces: delete a workspace (Default cannot be deleted). */
        data class DeleteWorkspace(val workspaceId: Long) : MainIntent

        /** Conversations: open/close the conversation drawer. */
        data object ShowConversationsDrawer : MainIntent
        data object HideConversationsDrawer : MainIntent

        /** Conversations: start a fresh conversation in the active workspace. */
        data object NewConversation : MainIntent

        /** Conversations: open a saved conversation by id. */
        data class SelectConversation(val conversationId: Long) : MainIntent

        /** Conversations: delete a conversation. */
        data class DeleteConversation(val conversationId: Long) : MainIntent

        /** Conversations: rename a conversation. */
        data class RenameConversation(val conversationId: Long, val newTitle: String) : MainIntent

        /** All-docs: open the cross-workspace document browser. */
        data object ShowAllDocsSheet : MainIntent
        data object HideAllDocsSheet : MainIntent

        /** All-docs: delete every chunk belonging to (fileName, workspaceId). */
        data class DeleteDocumentInWorkspace(val fileName: String, val workspaceId: Long) : MainIntent

        /** Model switcher: open/close the quick-switcher sheet (from the conversation drawer). */
        data object ShowModelSwitcherSheet : MainIntent
        data object HideModelSwitcherSheet : MainIntent
    }

    // -----------------------------------------------------------------------
    // Effect
    // -----------------------------------------------------------------------

    /**
     * One-time side effects that should not be persisted in [MainState].
     *
     * Consumed by the View exactly once (e.g., showing a Snackbar).
     */
    sealed interface MainEffect {
        /** Display a transient error message to the user. */
        data class ShowError(val message: String) : MainEffect

        /** Display a confirmation / info message. */
        data class ShowInfo(val message: String) : MainEffect
    }
}
