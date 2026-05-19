package com.pocketrag.app.ui.main

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketrag.app.ui.main.MainContract.ChatMessage
import com.pocketrag.app.ui.main.MainContract.EngineStatus
import com.pocketrag.app.ui.main.MainContract.ChatPhase
import com.pocketrag.app.ui.main.MainContract.MainEffect
import com.pocketrag.app.ui.main.MainContract.MainIntent
import com.pocketrag.app.ui.main.MainContract.MainState
import com.pocketrag.core.ai.LocalInferenceEngine
import com.pocketrag.core.ai.SystemMonitor
import com.pocketrag.core.ai.db.ObjectBoxStore
import com.pocketrag.core.ai.db.TextChunk_
import com.pocketrag.core.ai.embed.LocalEmbedder
import com.pocketrag.core.ai.pipeline.DocumentProcessor
import com.pocketrag.core.ai.pipeline.RagManager
import com.pocketrag.core.ai.pipeline.RetrievalCore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for the main screen following the MVI pattern.
 *
 * - Receives [MainIntent] actions from the UI.
 * - Updates [MainState] as the single source of truth.
 * - Emits one-time [MainEffect] events for transient UI actions.
 *
 * Uses [AndroidViewModel] to access the application context for
 * system-level queries (RAM monitoring, engine initialization) without
 * holding a reference to an Activity.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MainViewModel"
        /** Interval between automatic system status refreshes (milliseconds). */
        private const val STATUS_POLL_INTERVAL_MS = 3_000L
        private const val PREFS_NAME = "pocketrag_prefs"
        private const val KEY_WELCOME_SHOWN = "welcome_shown"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_MODEL_PATH = "model_path"
    }

    private val prefs: SharedPreferences by lazy {
        getApplication<Application>().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // -----------------------------------------------------------------------
    // State & Effects
    // -----------------------------------------------------------------------

    private val _state = MutableStateFlow(MainState())

    init {
        val sp = getApplication<Application>().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = sp.getString(KEY_SYSTEM_PROMPT, null)
        if (!saved.isNullOrBlank() && saved != MainContract.DEFAULT_SYSTEM_PROMPT) {
            _state.update {
                it.copy(systemPrompt = saved, isCustomSystemPrompt = true)
            }
            RagManager.customSystemPrompt = saved
        }
        val savedModelPath = sp.getString(KEY_MODEL_PATH, null)
        if (!savedModelPath.isNullOrBlank()) {
            LocalInferenceEngine.setModelPath(savedModelPath)
            _state.update { it.copy(activeModelPath = savedModelPath) }
        }
        // Load workspace list + active conversation so the top-bar selector + drawer render
        // correctly from the first frame.
        runCatching {
            val all = com.pocketrag.core.ai.workspace.WorkspaceRepository.getAll()
            val active = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
            val conversations = ConversationStore.listForWorkspace(active)
            val activeConvId = ConversationStore.activeConversationId(active)
                ?: conversations.firstOrNull()?.id
            val activeConv = activeConvId?.let { ConversationStore.getConversation(it) }
            _state.update {
                it.copy(
                    workspaces = all,
                    activeWorkspaceId = active,
                    conversations = conversations,
                    activeConversationId = activeConv?.id,
                    chatHistory = activeConv?.messages ?: emptyList(),
                )
            }
        }

        // Mirror engine state into UI state so release()/swap reflects immediately and
        // the empty-state screen can drive off engineStatus without races.
        viewModelScope.launch {
            LocalInferenceEngine.engineState.collect { es ->
                val (status, message) = when (es) {
                    is LocalInferenceEngine.EngineState.Ready ->
                        EngineStatus.READY to "Engine ready."
                    is LocalInferenceEngine.EngineState.Initializing ->
                        EngineStatus.INITIALIZING to "Initializing inference engine..."
                    is LocalInferenceEngine.EngineState.ModelNotFound ->
                        EngineStatus.MODEL_NOT_FOUND to "No model installed. Open Settings to download one."
                    is LocalInferenceEngine.EngineState.Error ->
                        EngineStatus.ERROR to es.message
                    is LocalInferenceEngine.EngineState.Uninitialized ->
                        EngineStatus.UNINITIALIZED to "Waiting for initialization"
                }
                _state.update {
                    // Only update if it actually changed to avoid recomposition churn.
                    if (it.engineStatus == status && it.statusMessage == message) it
                    else it.copy(engineStatus = status, statusMessage = message)
                }
            }
        }
    }

    /** Observable UI state. Collect in Compose via `collectAsStateWithLifecycle()`. */
    val state: StateFlow<MainState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<MainEffect>(extraBufferCapacity = 1)

    /** One-time effects consumed by the UI (e.g., Snackbar messages). */
    val effects: SharedFlow<MainEffect> = _effects.asSharedFlow()

    private var generationJob: Job? = null
    private var downloadJob: Job? = null

    // -----------------------------------------------------------------------
    // Intent Processing
    // -----------------------------------------------------------------------

    /**
     * Entry point for all UI actions.
     *
     * The View calls this with a sealed [MainIntent] and the ViewModel
     * dispatches to the appropriate handler.
     */
    fun processIntent(intent: MainIntent) {
        when (intent) {
            MainIntent.InitializeEngine -> handleInitializeEngine()
            MainIntent.RefreshSystemStatus -> handleRefreshSystemStatus()
            is MainIntent.ChangeTab -> handleChangeTab(intent.index)
            is MainIntent.AddDocument -> handleAddDocument(intent.uri)
            is MainIntent.AddDocuments -> handleAddDocuments(intent.uris)
            is MainIntent.UpdateSystemPrompt -> handleUpdateSystemPrompt(intent.value)
            MainIntent.ResetSystemPrompt -> handleResetSystemPrompt()
            MainIntent.ToggleUseDocuments -> _state.update { it.copy(useDocumentsForNextQuery = !it.useDocumentsForNextQuery) }
            MainIntent.RefreshModels -> handleRefreshModels()
            is MainIntent.SelectModel -> handleSelectModel(intent.path)
            is MainIntent.DownloadCatalogModel -> handleDownloadCatalog(intent.id)
            is MainIntent.DownloadFromUrl -> handleDownloadFromUrl(intent.url, intent.fileName)
            MainIntent.CancelDownload -> handleCancelDownload()
            is MainIntent.DeleteModelFile -> handleDeleteModelFile(intent.path)
            MainIntent.ShowWorkspaceSheet -> {
                refreshWorkspaces()
                _state.update { it.copy(showWorkspaceSheet = true) }
            }
            MainIntent.HideWorkspaceSheet -> _state.update { it.copy(showWorkspaceSheet = false) }
            is MainIntent.SelectWorkspace -> handleSelectWorkspace(intent.workspaceId)
            is MainIntent.CreateWorkspace -> handleCreateWorkspace(intent.name, intent.systemPrompt)
            is MainIntent.UpdateWorkspace -> handleUpdateWorkspace(intent.workspaceId, intent.name, intent.systemPrompt)
            is MainIntent.DeleteWorkspace -> handleDeleteWorkspace(intent.workspaceId)
            MainIntent.ShowConversationsDrawer -> {
                refreshConversations()
                _state.update { it.copy(showConversationsDrawer = true) }
            }
            MainIntent.HideConversationsDrawer ->
                _state.update { it.copy(showConversationsDrawer = false) }
            MainIntent.NewConversation -> handleNewConversation()
            is MainIntent.SelectConversation -> handleSelectConversation(intent.conversationId)
            is MainIntent.DeleteConversation -> handleDeleteConversation(intent.conversationId)
            is MainIntent.RenameConversation -> handleRenameConversation(intent.conversationId, intent.newTitle)
            MainIntent.ShowAllDocsSheet -> handleShowAllDocsSheet()
            MainIntent.HideAllDocsSheet -> _state.update { it.copy(showAllDocsSheet = false) }
            is MainIntent.DeleteDocumentInWorkspace -> handleDeleteDocumentInWorkspace(intent.fileName, intent.workspaceId)
            MainIntent.ShowModelSwitcherSheet -> {
                handleRefreshModels()
                _state.update { it.copy(showModelSwitcherSheet = true) }
            }
            MainIntent.HideModelSwitcherSheet ->
                _state.update { it.copy(showModelSwitcherSheet = false) }
            MainIntent.RefreshDocuments -> handleRefreshDocuments()
            is MainIntent.UpdateVaultSearchQuery -> handleUpdateVaultSearchQuery(intent.query)
            is MainIntent.DeleteDocument -> handleDeleteDocument(intent.fileName)
            is MainIntent.ShowDocumentSnippets -> handleShowDocumentSnippets(intent.doc)
            MainIntent.HideDocumentSheet -> handleHideDocumentSheet()
            is MainIntent.UpdateUserQuery -> handleUpdateUserQuery(intent.value)
            MainIntent.SendQuery -> handleSendQuery()
            MainIntent.StopGeneration -> handleStopGeneration()
            is MainIntent.ShowCitation -> handleShowCitation(intent.citation)
            MainIntent.HideCitationSheet -> handleHideCitationSheet()
            MainIntent.ClearChat -> handleClearChat()
            is MainIntent.SelectSuggestedQuestion -> handleSelectSuggestedQuestion(intent.question)
            MainIntent.CopyResponse -> handleCopyResponse()
            MainIntent.DismissWelcome -> handleDismissWelcome()
            MainIntent.NavigateToSettings -> handleNavigateToSettings()
            MainIntent.NavigateBack -> handleNavigateBack()
        }
    }

    // -----------------------------------------------------------------------
    // Handlers
    // -----------------------------------------------------------------------

    private fun handleInitializeEngine() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    engineStatus = EngineStatus.INITIALIZING,
                    statusMessage = "Initializing inference engine...",
                )
            }

            val result = LocalInferenceEngine.initialize(
                getApplication<Application>().applicationContext
            )

            val (status, message) = when (result) {
                is LocalInferenceEngine.EngineState.Ready ->
                    EngineStatus.READY to "Engine ready. CPU backend active."

                is LocalInferenceEngine.EngineState.ModelNotFound ->
                    EngineStatus.MODEL_NOT_FOUND to "Model file not found. Push model via adb."

                is LocalInferenceEngine.EngineState.Error -> {
                    _effects.tryEmit(MainEffect.ShowError(result.message))
                    EngineStatus.ERROR to result.message
                }

                else ->
                    EngineStatus.UNINITIALIZED to "Unexpected state during initialization."
            }

            _state.update {
                it.copy(engineStatus = status, statusMessage = message)
            }

            // Begin periodic system status polling after initialization attempt
            startSystemStatusPolling()
        }
    }

    private fun handleRefreshSystemStatus() {
        viewModelScope.launch {
            refreshSystemStatus()
        }
    }

    private fun handleAddDocument(uri: android.net.Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isProcessingDocument = true) }

            val appContext = getApplication<Application>().applicationContext

            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers do not support persistable grants; continue with transient access.
                Log.w(TAG, "SAF permission persistence not supported for uri=$uri")
            }

            val success = try {
                DocumentProcessor.processDocument(appContext, uri)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _effects.tryEmit(MainEffect.ShowError(t.message ?: "Failed to process document"))
                false
            }

            _state.update { it.copy(isProcessingDocument = false) }

            if (success) {
                handleRefreshDocuments() // Refresh the list
            } else {
                val embedderErr = LocalEmbedder.lastError
                val msg = if (!LocalEmbedder.isInitialized && embedderErr != null) {
                    "Embedder failed to load: $embedderErr. Reinstall the app."
                } else {
                    "Could not process document. Use a supported .txt or .pdf file and allow file access."
                }
                _effects.tryEmit(MainEffect.ShowError(msg))
            }
        }
    }
    
    private fun resolveDisplayName(context: Context, uri: android.net.Uri): String {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: (uri.lastPathSegment ?: "document")
    }

    private fun handleAddDocuments(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isProcessingDocument = true,
                    batchUploadTotal = uris.size,
                    batchUploadDone = 0,
                )
            }
            val appContext = getApplication<Application>().applicationContext
            var successes = 0
            var failures = 0
            for ((index, uri) in uris.withIndex()) {
                try {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                    Log.w(TAG, "SAF permission persistence not supported for uri=$uri")
                }
                val displayName = resolveDisplayName(appContext, uri)
                _state.update { it.copy(currentlyIndexing = displayName) }
                val ok = try {
                    DocumentProcessor.processDocument(appContext, uri)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    false
                }
                if (ok) successes++ else failures++
                _state.update { it.copy(batchUploadDone = index + 1) }
            }
            _state.update {
                it.copy(
                    isProcessingDocument = false,
                    batchUploadTotal = 0,
                    batchUploadDone = 0,
                    currentlyIndexing = "",
                )
            }
            handleRefreshDocuments()
            when {
                successes > 0 && failures == 0 ->
                    _effects.tryEmit(MainEffect.ShowInfo("Added $successes document${if (successes > 1) "s" else ""} to the vault."))
                successes > 0 && failures > 0 ->
                    _effects.tryEmit(MainEffect.ShowInfo("Added $successes, $failures failed."))
                else ->
                    _effects.tryEmit(MainEffect.ShowError("Could not process any of the selected files. Use .txt or .pdf."))
            }
        }
    }

    private fun handleUpdateSystemPrompt(value: String) {
        val isCustom = value.isNotBlank() && value.trim() != MainContract.DEFAULT_SYSTEM_PROMPT
        _state.update { it.copy(systemPrompt = value, isCustomSystemPrompt = isCustom) }
        prefs.edit().putString(KEY_SYSTEM_PROMPT, value).apply()
        RagManager.customSystemPrompt = if (isCustom) value.trim() else null
    }

    private fun refreshWorkspaces() {
        val all = com.pocketrag.core.ai.workspace.WorkspaceRepository.getAll()
        val active = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
        _state.update { it.copy(workspaces = all, activeWorkspaceId = active) }
    }

    private fun handleSelectWorkspace(workspaceId: Long) {
        if (workspaceId == _state.value.activeWorkspaceId) {
            _state.update { it.copy(showWorkspaceSheet = false) }
            return
        }
        com.pocketrag.core.ai.workspace.WorkspaceRepository.setActive(workspaceId)
        refreshWorkspaces()
        loadActiveConversationForWorkspace(workspaceId)
        _state.update {
            it.copy(
                showWorkspaceSheet = false,
                streamedResponse = "",
                userQuery = "",
                citations = emptyList(),
            )
        }
        handleRefreshDocuments()
    }

    private fun loadActiveConversationForWorkspace(workspaceId: Long) {
        val conversations = ConversationStore.listForWorkspace(workspaceId)
        val activeId = ConversationStore.activeConversationId(workspaceId)
            ?: conversations.firstOrNull()?.id
        val conv = activeId?.let { ConversationStore.getConversation(it) }
        _state.update {
            it.copy(
                conversations = conversations,
                activeConversationId = conv?.id,
                chatHistory = conv?.messages ?: emptyList(),
            )
        }
    }

    private fun refreshConversations() {
        val wsId = _state.value.activeWorkspaceId
        _state.update { it.copy(conversations = ConversationStore.listForWorkspace(wsId)) }
    }

    private fun handleNewConversation() {
        val wsId = _state.value.activeWorkspaceId
        val conv = ConversationStore.createNew(wsId)
        _state.update {
            it.copy(
                conversations = ConversationStore.listForWorkspace(wsId),
                activeConversationId = conv.id,
                chatHistory = emptyList(),
                streamedResponse = "",
                userQuery = "",
                citations = emptyList(),
                showConversationsDrawer = false,
                chatPhase = ChatPhase.IDLE,
            )
        }
    }

    private fun handleSelectConversation(conversationId: Long) {
        val conv = ConversationStore.getConversation(conversationId) ?: return
        // If conversation belongs to a different workspace, switch first.
        if (conv.workspaceId != _state.value.activeWorkspaceId) {
            com.pocketrag.core.ai.workspace.WorkspaceRepository.setActive(conv.workspaceId)
            refreshWorkspaces()
            handleRefreshDocuments()
        }
        ConversationStore.setActive(conv.workspaceId, conv.id)
        _state.update {
            it.copy(
                conversations = ConversationStore.listForWorkspace(conv.workspaceId),
                activeConversationId = conv.id,
                chatHistory = conv.messages,
                streamedResponse = "",
                userQuery = "",
                citations = emptyList(),
                showConversationsDrawer = false,
                chatPhase = ChatPhase.IDLE,
            )
        }
    }

    private fun handleDeleteConversation(conversationId: Long) {
        val wsId = _state.value.activeWorkspaceId
        val wasActive = _state.value.activeConversationId == conversationId
        if (!ConversationStore.delete(conversationId)) {
            _effects.tryEmit(MainEffect.ShowError("Could not delete conversation."))
            return
        }
        val conversations = ConversationStore.listForWorkspace(wsId)
        val nextActive = if (wasActive) conversations.firstOrNull() else
            ConversationStore.getConversation(_state.value.activeConversationId ?: -1L)
        _state.update {
            it.copy(
                conversations = conversations,
                activeConversationId = nextActive?.id,
                chatHistory = nextActive?.messages ?: emptyList(),
            )
        }
        _effects.tryEmit(MainEffect.ShowInfo("Conversation deleted."))
    }

    private fun handleRenameConversation(conversationId: Long, newTitle: String) {
        ConversationStore.rename(conversationId, newTitle)
        refreshConversations()
    }

    private fun handleShowAllDocsSheet() {
        viewModelScope.launch {
            val docs = com.pocketrag.core.ai.pipeline.RetrievalCore.getAllIndexedFilesAcrossWorkspaces()
            val workspaceNames = com.pocketrag.core.ai.workspace.WorkspaceRepository.getAll()
                .associateBy({ it.id }, { it.name })
            val entries = docs.map { d ->
                MainContract.AllDocsEntry(
                    fileName = d.fileName,
                    chunkCount = d.chunkCount,
                    vectorizedDateMs = d.vectorizedDateMs,
                    workspaceId = d.workspaceId,
                    workspaceName = workspaceNames[d.workspaceId] ?: "Workspace ${d.workspaceId}",
                )
            }
            _state.update { it.copy(showAllDocsSheet = true, allDocuments = entries) }
        }
    }

    private fun handleDeleteDocumentInWorkspace(fileName: String, workspaceId: Long) {
        viewModelScope.launch {
            try {
                val box = ObjectBoxStore.textChunkBox
                val toDelete = box.query(
                    TextChunk_.fileName.equal(fileName)
                        .and(com.pocketrag.core.ai.db.TextChunk_.workspaceId.equal(workspaceId))
                ).build().find()
                if (toDelete.isNotEmpty()) box.remove(toDelete)
                _effects.tryEmit(MainEffect.ShowInfo("Deleted $fileName"))
                // Refresh both the per-workspace strip and the cross-workspace sheet.
                handleRefreshDocuments()
                handleShowAllDocsSheet()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _effects.tryEmit(MainEffect.ShowError("Failed to delete document: ${t.message}"))
            }
        }
    }

    private fun handleCreateWorkspace(name: String, systemPrompt: String) {
        val w = com.pocketrag.core.ai.workspace.WorkspaceRepository.create(name, systemPrompt)
        com.pocketrag.core.ai.workspace.WorkspaceRepository.setActive(w.id)
        refreshWorkspaces()
        _state.update {
            it.copy(
                showWorkspaceSheet = false,
                conversations = emptyList(),
                activeConversationId = null,
                chatHistory = emptyList(),
                streamedResponse = "",
                userQuery = "",
                citations = emptyList(),
            )
        }
        handleRefreshDocuments()
        _effects.tryEmit(MainEffect.ShowInfo("Created workspace '${w.name}'."))
    }

    private fun handleUpdateWorkspace(workspaceId: Long, name: String, systemPrompt: String) {
        com.pocketrag.core.ai.workspace.WorkspaceRepository.update(
            com.pocketrag.core.ai.workspace.Workspace(workspaceId, name, systemPrompt)
        )
        refreshWorkspaces()
    }

    private fun handleDeleteWorkspace(workspaceId: Long) {
        val removed = com.pocketrag.core.ai.workspace.WorkspaceRepository.delete(workspaceId)
        if (!removed) {
            _effects.tryEmit(MainEffect.ShowError("Cannot delete the Default workspace."))
            return
        }
        ConversationStore.clearWorkspace(workspaceId)
        // Remove chunks belonging to that workspace.
        viewModelScope.launch {
            try {
                val box = ObjectBoxStore.textChunkBox
                val toDelete = box.query(
                    com.pocketrag.core.ai.db.TextChunk_.workspaceId.equal(workspaceId)
                ).build().find()
                if (toDelete.isNotEmpty()) box.remove(toDelete)
            } catch (_: Throwable) {}
            refreshWorkspaces()
            handleRefreshDocuments()
            // Reload the now-active workspace's conversation list.
            val active = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
            loadActiveConversationForWorkspace(active)
            _effects.tryEmit(MainEffect.ShowInfo("Workspace removed."))
        }
    }

    private fun handleRefreshModels() {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val models = com.pocketrag.core.ai.ModelDiscovery.scan(ctx)
            val totalRam = _state.value.totalRamMb.takeIf { it > 0 }
                ?: com.pocketrag.core.ai.SystemMonitor.getSystemStatus(ctx).totalMb
            val recos = com.pocketrag.core.ai.ModelCatalog.recommend(totalRam)
                // Hide catalog entries the user already has on disk to keep the list tidy.
                .filter { reco -> models.none { it.displayName.equals(reco.model.fileName, ignoreCase = true) } }
            _state.update { it.copy(availableModels = models, recommendedModels = recos) }
        }
    }

    private fun handleDownloadCatalog(id: String) {
        val model = com.pocketrag.core.ai.ModelCatalog.ALL.firstOrNull { it.id == id }
        if (model == null) {
            _effects.tryEmit(MainEffect.ShowError("Unknown model: $id"))
            return
        }
        startDownload(url = model.url, fileName = model.fileName, displayId = model.id)
    }

    private fun handleDownloadFromUrl(url: String, fileName: String?) {
        if (url.isBlank()) {
            _effects.tryEmit(MainEffect.ShowError("Paste a URL first."))
            return
        }
        startDownload(url = url, fileName = fileName, displayId = "custom")
    }

    private fun startDownload(url: String, fileName: String?, displayId: String) {
        if (_state.value.downloadingModelId != null) {
            _effects.tryEmit(MainEffect.ShowError("Another download is already running."))
            return
        }
        _state.update {
            it.copy(
                downloadingModelId = displayId,
                downloadProgress = 0f,
                downloadStatus = "Starting…",
            )
        }
        downloadJob = viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            com.pocketrag.core.ai.ModelDownloader.download(ctx, url, fileName).collect { p ->
                when (p) {
                    is com.pocketrag.core.ai.ModelDownloader.Progress.Running -> {
                        val frac = if (p.totalBytes > 0) p.downloadedBytes.toFloat() / p.totalBytes else -1f
                        val downloadedMb = p.downloadedBytes / 1_048_576.0
                        val totalMb = if (p.totalBytes > 0) p.totalBytes / 1_048_576.0 else 0.0
                        val statusText = if (totalMb > 0)
                            "%.0f / %.0f MB".format(downloadedMb, totalMb)
                        else
                            "%.0f MB".format(downloadedMb)
                        _state.update { it.copy(downloadProgress = frac, downloadStatus = statusText) }
                    }
                    is com.pocketrag.core.ai.ModelDownloader.Progress.Done -> {
                        _state.update {
                            it.copy(
                                downloadingModelId = null,
                                downloadProgress = 0f,
                                downloadStatus = "",
                            )
                        }
                        _effects.tryEmit(MainEffect.ShowInfo("Downloaded ${java.io.File(p.path).name} — switching to it…"))
                        handleRefreshModels()
                        // Always switch to the just-downloaded model. The user explicitly asked
                        // for it; making them tap again in Settings is unhelpful.
                        handleSelectModel(p.path)
                    }
                    is com.pocketrag.core.ai.ModelDownloader.Progress.Failed -> {
                        _state.update {
                            it.copy(
                                downloadingModelId = null,
                                downloadProgress = 0f,
                                downloadStatus = "",
                            )
                        }
                        _effects.tryEmit(MainEffect.ShowError(p.message))
                    }
                }
            }
        }
    }

    private fun handleCancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.update {
            it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStatus = "")
        }
    }

    private fun handleDeleteModelFile(path: String) {
        viewModelScope.launch {
            val file = java.io.File(path)
            // Refuse to delete files outside the writable app dirs (adb-pushed ones).
            val ctx = getApplication<Application>().applicationContext
            val external = ctx.getExternalFilesDir("models")?.absolutePath
            val internal = java.io.File(ctx.filesDir, "models").absolutePath
            val deletable = (external != null && path.startsWith(external)) || path.startsWith(internal)
            if (!deletable) {
                _effects.tryEmit(MainEffect.ShowError("Push-deployed models can only be removed with `adb shell rm`."))
                return@launch
            }
            if (path == _state.value.activeModelPath) {
                _effects.tryEmit(MainEffect.ShowError("Switch to a different model before deleting this one."))
                return@launch
            }
            if (file.exists() && file.delete()) {
                _effects.tryEmit(MainEffect.ShowInfo("Deleted ${file.name}"))
            } else {
                _effects.tryEmit(MainEffect.ShowError("Could not delete file."))
            }
            handleRefreshModels()
        }
    }

    private fun handleSelectModel(path: String) {
        if (path == _state.value.activeModelPath && LocalInferenceEngine.engineState.value == LocalInferenceEngine.EngineState.Ready) {
            _effects.tryEmit(MainEffect.ShowInfo("Already using this model."))
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isSwappingModel = true,
                    activeModelPath = path,
                    engineStatus = EngineStatus.INITIALIZING,
                    statusMessage = "Switching model...",
                )
            }
            prefs.edit().putString(KEY_MODEL_PATH, path).apply()
            LocalInferenceEngine.release()
            LocalInferenceEngine.setModelPath(path)
            val result = LocalInferenceEngine.initialize(
                getApplication<Application>().applicationContext
            )
            val (status, message) = when (result) {
                is LocalInferenceEngine.EngineState.Ready ->
                    EngineStatus.READY to "Engine ready on new model."
                is LocalInferenceEngine.EngineState.ModelNotFound ->
                    EngineStatus.MODEL_NOT_FOUND to "Selected model file not found."
                is LocalInferenceEngine.EngineState.Error ->
                    EngineStatus.ERROR to result.message
                else -> EngineStatus.UNINITIALIZED to "Unexpected state after swap."
            }
            _state.update {
                it.copy(
                    isSwappingModel = false,
                    engineStatus = status,
                    statusMessage = message,
                )
            }
            if (status == EngineStatus.READY) {
                _effects.tryEmit(MainEffect.ShowInfo("Model loaded: ${java.io.File(path).name}"))
            } else {
                _effects.tryEmit(MainEffect.ShowError(message))
            }
        }
    }

    private fun handleResetSystemPrompt() {
        _state.update {
            it.copy(
                systemPrompt = MainContract.DEFAULT_SYSTEM_PROMPT,
                isCustomSystemPrompt = false,
            )
        }
        prefs.edit().remove(KEY_SYSTEM_PROMPT).apply()
        RagManager.customSystemPrompt = null
        _effects.tryEmit(MainEffect.ShowInfo("System prompt reset to default."))
    }

    private fun handleRefreshDocuments() {
        viewModelScope.launch {
            val docs = RetrievalCore.getIndexedFiles().map { doc ->
                MainContract.DocumentSummary(
                    fileName = doc.fileName,
                    chunkCount = doc.chunkCount,
                    vectorizedDateMs = doc.vectorizedDateMs
                )
            }
            _state.update { it.copy(indexedDocuments = docs) }
        }
    }

    private fun handleUpdateVaultSearchQuery(query: String) {
        _state.update { it.copy(vaultSearchQuery = query) }
    }

    private fun handleDeleteDocument(fileName: String) {
        viewModelScope.launch {
            try {
                val box = ObjectBoxStore.textChunkBox
                val toDelete = box.query(TextChunk_.fileName.equal(fileName)).build().find()
                box.remove(toDelete)
                _effects.tryEmit(MainEffect.ShowInfo("Deleted $fileName"))
                handleRefreshDocuments()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _effects.tryEmit(MainEffect.ShowError("Failed to delete document: ${t.message}"))
            }
        }
    }

    private fun handleShowDocumentSnippets(doc: MainContract.DocumentSummary) {
        viewModelScope.launch {
            try {
                val box = ObjectBoxStore.textChunkBox
                val chunks = box.query(TextChunk_.fileName.equal(doc.fileName)).build().find()
                _state.update {
                    it.copy(
                        selectedDocument = doc,
                        documentSnippets = chunks,
                        showDocumentSheet = true
                    )
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
            }
        }
    }

    private fun handleHideDocumentSheet() {
        _state.update {
            it.copy(
                showDocumentSheet = false,
                selectedDocument = null,
                documentSnippets = emptyList()
            )
        }
    }

    private fun handleUpdateUserQuery(value: String) {
        _state.update { it.copy(userQuery = value) }
    }

    private fun handleSendQuery() {
        val query = _state.value.userQuery.trim()
        if (query.isBlank()) {
            _effects.tryEmit(MainEffect.ShowError("Enter a question first."))
            return
        }

        if (_state.value.engineStatus != EngineStatus.READY) {
            _effects.tryEmit(MainEffect.ShowError("Inference engine is not ready yet."))
            return
        }

        if (_state.value.chatPhase != ChatPhase.IDLE) {
            return
        }

        generationJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    chatPhase = ChatPhase.SEARCHING,
                    streamedResponse = "",
                    tokensPerSecond = 0f,
                    firstTokenLatencyMs = 0L,
                    // Clear the input box immediately so the user doesn't see their question
                    // stuck in the field while the model answers. Keep [activeQuery] holding
                    // the question so the chat view can still render it above the streamed reply.
                    userQuery = "",
                    activeQuery = query,
                )
            }

            try {
                val history = _state.value.chatHistory.takeLast(3).map { msg ->
                    RagManager.HistoryTurn(query = msg.query, response = msg.response)
                }
                val useDocs = _state.value.useDocumentsForNextQuery
                val ragPrompt = RagManager.buildPrompt(query, history, useDocuments = useDocs)

                _state.update {
                    val nextStatus = if (ragPrompt.usedContext) {
                        val base = "Searching complete. Retrieved ${ragPrompt.citations.size} chunk(s)."
                        if (ragPrompt.reasoningUsed) "$base Reasoning mode active." else base
                    } else {
                        "No relevant library chunks found. Using base assistant behavior."
                    }
                    it.copy(
                        chatPhase = ChatPhase.THINKING,
                        statusMessage = nextStatus,
                        citations = ragPrompt.citations,
                        reasoningUsed = ragPrompt.reasoningUsed,
                    )
                }

                var firstTokenReceived = false
                val responseBuilder = StringBuilder()

                LocalInferenceEngine.generateResponseStream(ragPrompt.prompt).collect { token ->
                    if (!firstTokenReceived) {
                        firstTokenReceived = true
                        _state.update { it.copy(chatPhase = ChatPhase.STREAMING) }
                    }

                    responseBuilder.append(token)
                    _state.update { it.copy(streamedResponse = responseBuilder.toString()) }
                }

                val metrics = LocalInferenceEngine.metrics.value
                val responseText = responseBuilder.toString()

                if (!firstTokenReceived) {
                    _effects.tryEmit(MainEffect.ShowError("Model returned an empty response."))
                } else {
                    // Save to the active conversation, creating one on first turn if needed.
                    val historyEntry = ChatMessage(
                        query = query,
                        response = responseText,
                        citations = ragPrompt.citations.mapNotNull { it.chunk.fileName }.distinct(),
                        reasoningUsed = ragPrompt.reasoningUsed,
                    )
                    val newHistory = _state.value.chatHistory + historyEntry
                    val wsId = _state.value.activeWorkspaceId
                    val convId = _state.value.activeConversationId
                        ?: ConversationStore.createNew(wsId).id
                    ConversationStore.saveMessages(convId, newHistory)
                    ConversationStore.setActive(wsId, convId)
                    val refreshed = ConversationStore.listForWorkspace(wsId)
                    _state.update {
                        it.copy(
                            chatHistory = newHistory,
                            activeConversationId = convId,
                            conversations = refreshed,
                        )
                    }
                }

                _state.update {
                    it.copy(
                        chatPhase = ChatPhase.IDLE,
                        tokensPerSecond = metrics.tokensPerSecond,
                        firstTokenLatencyMs = metrics.firstTokenLatencyMs,
                        reasoningUsed = false,
                        activeQuery = "",
                    )
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _state.update { it.copy(chatPhase = ChatPhase.IDLE, activeQuery = "") }
                _effects.tryEmit(MainEffect.ShowError(t.message ?: "Failed to generate response."))
            } finally {
                generationJob = null
            }
        }
    }

    private fun handleStopGeneration() {
        generationJob?.cancel()
        generationJob = null
        _state.update {
            it.copy(
                chatPhase = ChatPhase.IDLE,
                statusMessage = "Generation stopped by user.",
                activeQuery = "",
            )
        }
    }

    private fun handleShowCitation(citation: com.pocketrag.core.ai.pipeline.RetrievalCore.RetrievedChunk) {
        _state.update {
            it.copy(
                selectedCitation = citation,
                showCitationSheet = true
            )
        }
    }

    private fun handleHideCitationSheet() {
        _state.update {
            it.copy(
                showCitationSheet = false,
                selectedCitation = null
            )
        }
    }

    private fun handleClearChat() {
        _state.update {
            it.copy(
                userQuery = "",
                streamedResponse = "",
                chatPhase = ChatPhase.IDLE,
                citations = emptyList(),
                selectedCitation = null,
                showCitationSheet = false,
                tokensPerSecond = 0f,
                firstTokenLatencyMs = 0L,
                reasoningUsed = false,
            )
        }
    }

    private fun handleSelectSuggestedQuestion(question: String) {
        _state.update { it.copy(userQuery = question) }
        handleSendQuery()
    }

    private fun handleCopyResponse() {
        val response = _state.value.streamedResponse
        if (response.isNotBlank()) {
            val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("PocketRAG Response", response))
            _effects.tryEmit(MainEffect.ShowInfo("Copied to clipboard"))
        }
    }

    private fun handleDismissWelcome() {
        prefs.edit().putBoolean(KEY_WELCOME_SHOWN, true).apply()
        _state.update { it.copy(showWelcome = false) }
    }

    private fun handleNavigateToSettings() {
        _state.update { it.copy(currentRoute = "settings") }
        // Refresh available models whenever Settings is opened, so newly pushed files appear.
        handleRefreshModels()
    }

    private fun handleNavigateBack() {
        _state.update { it.copy(currentRoute = "main") }
    }

    private fun handleChangeTab(index: Int) {
        _state.update { it.copy(selectedTab = index) }
    }

    // -----------------------------------------------------------------------
    // System Monitoring
    // -----------------------------------------------------------------------

    private suspend fun refreshSystemStatus() {
        val status = SystemMonitor.getSystemStatus(
            getApplication<Application>().applicationContext
        )
        _state.update {
            it.copy(
                availableRamMb = status.availableMb,
                totalRamMb = status.totalMb,
                ramUsagePercent = status.usagePercent,
                isLowMemory = status.isLowMemory,
            )
        }
    }

    /**
     * Polls system status at a fixed interval to keep the TopAppBar
     * subtitle current. Runs for the lifetime of the ViewModel scope.
     */
    private fun startSystemStatusPolling() {
        viewModelScope.launch {
            handleRefreshDocuments() // Initial load of documents
            // Check onboarding
            val welcomeShown = prefs.getBoolean(KEY_WELCOME_SHOWN, false)
            if (!welcomeShown) {
                _state.update { it.copy(showWelcome = true) }
            }
            while (true) {
                refreshSystemStatus()
                delay(STATUS_POLL_INTERVAL_MS)
            }
        }
    }

    // -----------------------------------------------------------------------
    // Cleanup
    // -----------------------------------------------------------------------

    fun clearAllDocuments() {
        viewModelScope.launch {
            try {
                val box = ObjectBoxStore.textChunkBox
                box.removeAll()
                handleRefreshDocuments()
                _effects.tryEmit(MainEffect.ShowInfo("All documents cleared"))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _effects.tryEmit(MainEffect.ShowError("Failed to clear documents: ${t.message}"))
            }
        }
    }

    fun clearChatHistory() {
        val wsId = _state.value.activeWorkspaceId
        ConversationStore.clearWorkspace(wsId)
        _state.update {
            it.copy(
                chatHistory = emptyList(),
                conversations = emptyList(),
                activeConversationId = null,
            )
        }
        _effects.tryEmit(MainEffect.ShowInfo("Chat history cleared"))
    }

    override fun onCleared() {
        super.onCleared()
        LocalInferenceEngine.release()
    }
}
