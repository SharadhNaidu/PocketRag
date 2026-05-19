package com.pocketrag.app.ui.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pocketrag.app.ui.main.MainContract.ChatPhase
import com.pocketrag.app.ui.main.MainContract.DocumentSummary
import com.pocketrag.app.ui.main.MainContract.EngineStatus
import com.pocketrag.app.ui.main.MainContract.MainEffect
import com.pocketrag.app.ui.main.MainContract.MainIntent
import com.pocketrag.app.ui.theme.Brass
import com.pocketrag.app.ui.theme.Hairline
import com.pocketrag.app.ui.theme.Mute
import com.pocketrag.app.ui.theme.Quiet
import com.pocketrag.app.ui.theme.Sage
import com.pocketrag.app.ui.theme.Terracotta
import com.pocketrag.app.ui.theme.VellumRaised
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val navController = rememberNavController()
    val hairlineColor = Hairline

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            viewModel.processIntent(MainIntent.AddDocuments(uris))
        }
    }

    val citationSheetState = rememberModalBottomSheetState()
    val documentSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val workspaceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val allDocsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val modelSwitcherSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(state.currentRoute) {
        val route = if (state.currentRoute == "main") "main" else "settings"
        // Wait until NavHost has installed its graph; otherwise navigate() crashes.
        val currentDest = navController.currentDestination?.route ?: return@LaunchedEffect
        if (currentDest != route) {
            navController.navigate(route) {
                popUpTo("main") { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is MainEffect.ShowError -> snackbarHostState.showSnackbar(message = effect.message)
                is MainEffect.ShowInfo -> snackbarHostState.showSnackbar(message = effect.message)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.processIntent(MainIntent.InitializeEngine)
    }

    LaunchedEffect(state.isProcessingDocument) {
        if (!state.isProcessingDocument && state.indexedDocuments.isNotEmpty()) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()

    // Keep the visible drawer state in sync with the VM intent for programmatic opens.
    LaunchedEffect(state.showConversationsDrawer) {
        if (state.showConversationsDrawer && !drawerState.isOpen) {
            drawerState.open()
        } else if (!state.showConversationsDrawer && drawerState.isOpen) {
            drawerState.close()
        }
    }
    // Reflect user-driven drawer closes back into VM state so the next "open" intent works.
    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.currentValue == DrawerValue.Closed && state.showConversationsDrawer) {
            viewModel.processIntent(MainIntent.HideConversationsDrawer)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = state.currentRoute == "main",
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = colorScheme.surface,
                modifier = Modifier.width(300.dp),
            ) {
                ConversationsDrawer(
                    workspaceName = state.workspaces.firstOrNull { it.id == state.activeWorkspaceId }?.name
                        ?: "Default",
                    conversations = state.conversations,
                    activeId = state.activeConversationId,
                    onNew = { viewModel.processIntent(MainIntent.NewConversation) },
                    onSelect = { viewModel.processIntent(MainIntent.SelectConversation(it)) },
                    onDelete = { viewModel.processIntent(MainIntent.DeleteConversation(it)) },
                    onWorkspaces = {
                        viewModel.processIntent(MainIntent.HideConversationsDrawer)
                        viewModel.processIntent(MainIntent.ShowWorkspaceSheet)
                    },
                    onAllDocs = {
                        viewModel.processIntent(MainIntent.HideConversationsDrawer)
                        viewModel.processIntent(MainIntent.ShowAllDocsSheet)
                    },
                    onModels = {
                        viewModel.processIntent(MainIntent.HideConversationsDrawer)
                        viewModel.processIntent(MainIntent.ShowModelSwitcherSheet)
                    },
                    activeModelName = state.availableModels.firstOrNull {
                        it.path == state.activeModelPath
                    }?.displayName ?: java.io.File(state.activeModelPath).name,
                    onSettings = {
                        viewModel.processIntent(MainIntent.HideConversationsDrawer)
                        viewModel.processIntent(MainIntent.NavigateToSettings)
                    },
                    hairline = hairlineColor,
                )
            }
        },
    ) {
    Scaffold(
        containerColor = colorScheme.background,
        topBar = {
            if (state.currentRoute == "main") {
                AppTopBar(
                    status = state.engineStatus,
                    workspaceName = state.workspaces.firstOrNull { it.id == state.activeWorkspaceId }?.name
                        ?: "Default",
                    onMenu = { viewModel.processIntent(MainIntent.ShowConversationsDrawer) },
                    onWorkspace = { viewModel.processIntent(MainIntent.ShowWorkspaceSheet) },
                    onNewChat = { viewModel.processIntent(MainIntent.NewConversation) },
                    onSettings = { viewModel.processIntent(MainIntent.NavigateToSettings) },
                    hairline = hairlineColor,
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "main",
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            composable("main") {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        DocumentStrip(
                            documents = state.indexedDocuments,
                            isProcessing = state.isProcessingDocument,
                            batchTotal = state.batchUploadTotal,
                            batchDone = state.batchUploadDone,
                            currentlyIndexing = state.currentlyIndexing,
                            onAdd = { filePickerLauncher.launch(arrayOf(
                                "text/*",
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", // .docx
                                "application/msword", // .doc (best-effort)
                                "application/octet-stream", // fallback for some pickers
                            )) },
                            onChipClick = { viewModel.processIntent(MainIntent.ShowDocumentSnippets(it)) },
                        )
                        ConsultTab(
                            state = state,
                            onIntent = { viewModel.processIntent(it) },
                            onCitationClick = { viewModel.processIntent(MainIntent.ShowCitation(it)) }
                        )
                    }

                    if (state.showWelcome) {
                        WelcomeScreen(
                            onDismiss = { viewModel.processIntent(MainIntent.DismissWelcome) }
                        )
                    }

                    // Citation sheet
                    if (state.showCitationSheet && state.selectedCitation != null) {
                        ModalBottomSheet(
                            onDismissRequest = { viewModel.processIntent(MainIntent.HideCitationSheet) },
                            sheetState = citationSheetState,
                            containerColor = colorScheme.surface,
                            dragHandle = { SheetHandle() },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .padding(bottom = 32.dp)
                            ) {
                                val selected = state.selectedCitation
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Source",
                                            style = typography.labelMedium,
                                            color = Mute,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = selected?.chunk?.fileName ?: "Unknown",
                                            style = typography.titleLarge,
                                            color = colorScheme.onSurface,
                                        )
                                        val pageNum = selected?.chunk?.pageNumber ?: 0
                                        if (pageNum > 0) {
                                            Text(
                                                text = "Page $pageNum",
                                                style = typography.bodySmall,
                                                color = Mute,
                                            )
                                        }
                                    }
                                    if (selected != null) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                        RelevanceBadge(score = selected.score)
                                    }
                                }
                                Spacer(modifier = Modifier.height(20.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(VellumRaised, RoundedCornerShape(12.dp))
                                        .padding(16.dp)
                                ) {
                                    Text(
                                        text = selected?.chunk?.textContent ?: "",
                                        style = typography.bodyMedium,
                                        color = colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    // Workspace switcher sheet
                    if (state.showWorkspaceSheet) {
                        ModalBottomSheet(
                            onDismissRequest = { viewModel.processIntent(MainIntent.HideWorkspaceSheet) },
                            sheetState = workspaceSheetState,
                            containerColor = colorScheme.surface,
                            dragHandle = { SheetHandle() },
                        ) {
                            WorkspaceSheetContent(
                                workspaces = state.workspaces,
                                activeId = state.activeWorkspaceId,
                                onSelect = { viewModel.processIntent(MainIntent.SelectWorkspace(it)) },
                                onCreate = { name, prompt ->
                                    viewModel.processIntent(MainIntent.CreateWorkspace(name, prompt))
                                },
                                onDelete = { viewModel.processIntent(MainIntent.DeleteWorkspace(it)) },
                            )
                        }
                    }

                    // Quick model switcher (from drawer)
                    if (state.showModelSwitcherSheet) {
                        ModalBottomSheet(
                            onDismissRequest = { viewModel.processIntent(MainIntent.HideModelSwitcherSheet) },
                            sheetState = modelSwitcherSheetState,
                            containerColor = colorScheme.surface,
                            dragHandle = { SheetHandle() },
                        ) {
                            ModelSwitcherSheet(
                                models = state.availableModels,
                                activePath = state.activeModelPath,
                                isSwapping = state.isSwappingModel,
                                onSelect = {
                                    viewModel.processIntent(MainIntent.SelectModel(it))
                                    viewModel.processIntent(MainIntent.HideModelSwitcherSheet)
                                },
                                onOpenSettings = {
                                    viewModel.processIntent(MainIntent.HideModelSwitcherSheet)
                                    viewModel.processIntent(MainIntent.NavigateToSettings)
                                },
                            )
                        }
                    }

                    // All-docs (cross-workspace) sheet
                    if (state.showAllDocsSheet) {
                        ModalBottomSheet(
                            onDismissRequest = { viewModel.processIntent(MainIntent.HideAllDocsSheet) },
                            sheetState = allDocsSheetState,
                            containerColor = colorScheme.surface,
                            dragHandle = { SheetHandle() },
                        ) {
                            AllDocsSheetContent(
                                entries = state.allDocuments,
                                activeWorkspaceId = state.activeWorkspaceId,
                                onSwitchToWorkspace = { wsId ->
                                    viewModel.processIntent(MainIntent.HideAllDocsSheet)
                                    viewModel.processIntent(MainIntent.SelectWorkspace(wsId))
                                },
                                onDelete = { fileName, wsId ->
                                    viewModel.processIntent(MainIntent.DeleteDocumentInWorkspace(fileName, wsId))
                                },
                            )
                        }
                    }

                    // Document snippets sheet
                    if (state.showDocumentSheet && state.selectedDocument != null) {
                        ModalBottomSheet(
                            onDismissRequest = { viewModel.processIntent(MainIntent.HideDocumentSheet) },
                            sheetState = documentSheetState,
                            containerColor = colorScheme.surface,
                            dragHandle = { SheetHandle() },
                        ) {
                            DocumentSheetContent(
                                state = state,
                                onDelete = {
                                    state.selectedDocument?.let {
                                        viewModel.processIntent(MainIntent.DeleteDocument(it.fileName))
                                    }
                                    viewModel.processIntent(MainIntent.HideDocumentSheet)
                                },
                            )
                        }
                    }
                }
            }
            composable("settings") {
                SettingsScreen(
                    state = state,
                    onIntent = { viewModel.processIntent(it) },
                    onClearAllDocuments = { viewModel.clearAllDocuments() },
                    onClearChatHistory = { viewModel.clearChatHistory() }
                )
            }
        }
    }
    } // end ModalNavigationDrawer
}

// ─── Top bar ─────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(
    status: EngineStatus,
    workspaceName: String,
    onMenu: () -> Unit,
    onWorkspace: () -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
    hairline: Color,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onMenu) {
                Icon(
                    imageVector = Icons.Outlined.Menu,
                    contentDescription = "Conversations",
                    tint = Mute,
                )
            }
        },
        title = {
            Surface(
                onClick = onWorkspace,
                color = Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Column {
                        Text(
                            text = "PocketRAG",
                            style = typography.labelSmall,
                            color = Mute,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = workspaceName,
                                style = typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Outlined.UnfoldMore,
                                contentDescription = "Switch workspace",
                                tint = Mute,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    StatusDot(status = status)
                }
            }
        },
        actions = {
            IconButton(onClick = onNewChat) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "New chat",
                    tint = Mute,
                )
            }
            IconButton(onClick = onSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = Mute,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colorScheme.background,
            scrolledContainerColor = colorScheme.background,
        ),
        windowInsets = WindowInsets.statusBars,
        modifier = Modifier.drawBehind {
            drawLine(
                color = hairline,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1f,
            )
        },
    )
}

@Composable
private fun StatusDot(status: EngineStatus) {
    val color = when (status) {
        EngineStatus.READY -> Sage
        EngineStatus.INITIALIZING, EngineStatus.UNINITIALIZED -> MaterialTheme.colorScheme.onSurfaceVariant
        EngineStatus.ERROR, EngineStatus.MODEL_NOT_FOUND -> Terracotta
    }
    Box(
        modifier = Modifier
            .size(8.dp)
            .background(color, CircleShape)
    )
}

// ─── Document strip ──────────────────────────────────────────────────────

@Composable
private fun DocumentStrip(
    documents: List<DocumentSummary>,
    isProcessing: Boolean,
    batchTotal: Int,
    batchDone: Int,
    currentlyIndexing: String,
    onAdd: () -> Unit,
    onChipClick: (DocumentSummary) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "__add__") {
                AddDocumentChip(
                    onClick = onAdd,
                    isProcessing = isProcessing,
                    batchTotal = batchTotal,
                    batchDone = batchDone,
                )
            }
            items(items = documents, key = { it.fileName }) { doc ->
                DocumentChip(doc = doc, onClick = { onChipClick(doc) })
            }
        }
        if (isProcessing && currentlyIndexing.isNotBlank()) {
            Text(
                text = "Indexing $currentlyIndexing…",
                style = MaterialTheme.typography.labelSmall,
                color = Mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun AddDocumentChip(
    onClick: () -> Unit,
    isProcessing: Boolean,
    batchTotal: Int,
    batchDone: Int,
) {
    val typography = MaterialTheme.typography
    val label = when {
        batchTotal > 0 -> "Indexing ${batchDone + 1}/$batchTotal"
        isProcessing -> "Indexing"
        else -> "Add files"
    }
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "addChip")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "addChipPulse",
    )
    Surface(
        onClick = onClick,
        enabled = !isProcessing,
        color = Color.Transparent,
        modifier = Modifier.border(1.dp, Brass, RoundedCornerShape(20.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .alpha(pulse)
                        .background(Brass, CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    tint = Brass,
                    modifier = Modifier.size(14.dp),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = typography.labelLarge.copy(color = Brass),
            )
        }
    }
}

@Composable
private fun DocumentChip(doc: DocumentSummary, onClick: () -> Unit) {
    val typography = MaterialTheme.typography
    Surface(
        onClick = onClick,
        color = VellumRaised,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = Mute,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = doc.fileName.substringBeforeLast('.').take(24),
                style = typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ─── Document snippets sheet ─────────────────────────────────────────────

@Composable
private fun DocumentSheetContent(
    state: MainContract.MainState,
    onDelete: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val doc = state.selectedDocument ?: return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
    ) {
        Text(
            text = "Document",
            style = typography.labelMedium,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = doc.fileName,
            style = typography.titleLarge,
            color = colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${doc.chunkCount} chunks",
            style = typography.bodySmall,
            color = Mute,
        )

        if (state.documentSnippets.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Sample passages",
                style = typography.labelMedium,
                color = Mute,
            )
            Spacer(modifier = Modifier.height(10.dp))
            state.documentSnippets.take(3).forEach { chunk ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(VellumRaised, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = chunk.textContent ?: "",
                        style = typography.bodyMedium,
                        color = colorScheme.onSurface,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.documentSnippets.size > 3) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "+ ${state.documentSnippets.size - 3} more",
                    style = typography.labelSmall,
                    color = Quiet,
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Surface(
            onClick = onDelete,
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colorScheme.error, RoundedCornerShape(24.dp))
        ) {
            Box(
                modifier = Modifier.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Remove from library",
                    style = typography.labelLarge.copy(color = colorScheme.error),
                )
            }
        }
    }
}

// ─── Workspace sheet ─────────────────────────────────────────────────────

@Composable
private fun WorkspaceSheetContent(
    workspaces: List<com.pocketrag.core.ai.workspace.Workspace>,
    activeId: Long,
    onSelect: (Long) -> Unit,
    onCreate: (name: String, prompt: String) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val creatingState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val newNameState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val newPromptState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val creating = creatingState.value
    val newName = newNameState.value
    val newPrompt = newPromptState.value

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
    ) {
        Text(
            text = "Workspaces",
            style = typography.labelMedium,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Group documents by topic. Each workspace has its own library and system prompt.",
            style = typography.bodySmall,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VellumRaised, RoundedCornerShape(12.dp))
        ) {
            workspaces.forEachIndexed { index, w ->
                Surface(
                    onClick = { onSelect(w.id) },
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .border(
                                    width = if (w.id == activeId) 5.dp else 1.5.dp,
                                    color = if (w.id == activeId) Sage else Mute,
                                    shape = CircleShape,
                                )
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = w.name,
                                style = typography.titleMedium,
                                color = colorScheme.onSurface,
                            )
                            if (w.systemPrompt.isNotBlank()) {
                                Text(
                                    text = "Custom prompt",
                                    style = typography.bodySmall,
                                    color = Mute,
                                )
                            }
                        }
                        if (w.id != com.pocketrag.core.ai.workspace.Workspace.DEFAULT_ID) {
                            IconButton(onClick = { onDelete(w.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = "Delete workspace",
                                    tint = Mute,
                                )
                            }
                        }
                    }
                }
                if (index < workspaces.lastIndex) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 50.dp)
                            .height(1.dp)
                            .background(Hairline)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (!creating) {
            Surface(
                onClick = { creatingState.value = true },
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Brass, RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        tint = Brass,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "New workspace",
                        style = typography.labelLarge.copy(color = Brass),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VellumRaised, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = "Name",
                    style = typography.labelMedium,
                    color = Mute,
                )
                Spacer(modifier = Modifier.height(4.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = newName,
                    onValueChange = { newNameState.value = it },
                    textStyle = typography.titleMedium.copy(color = colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Brass),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "System prompt (optional)",
                    style = typography.labelMedium,
                    color = Mute,
                )
                Spacer(modifier = Modifier.height(4.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = newPrompt,
                    onValueChange = { newPromptState.value = it },
                    textStyle = typography.bodyMedium.copy(color = colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Brass),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.TextButton(onClick = {
                        creatingState.value = false
                        newNameState.value = ""
                        newPromptState.value = ""
                    }) {
                        Text("Cancel", color = Mute)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    androidx.compose.material3.TextButton(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onCreate(newName.trim(), newPrompt.trim())
                                creatingState.value = false
                                newNameState.value = ""
                                newPromptState.value = ""
                            }
                        },
                        enabled = newName.isNotBlank(),
                    ) {
                        Text("Create", color = Brass)
                    }
                }
            }
        }
    }
}

@Composable
private fun RelevanceBadge(score: Float) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val pct = (score.coerceIn(0f, 1f) * 100f).toInt()
    val (label, tint) = when {
        pct >= 75 -> "Strong match" to Sage
        pct >= 50 -> "Good match" to Brass
        pct >= 25 -> "Weak match" to Mute
        else -> "Loose match" to Mute
    }
    Column(horizontalAlignment = Alignment.End) {
        Box(
            modifier = Modifier
                .background(VellumRaised, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(tint, CircleShape)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$pct%",
                    style = typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = typography.labelSmall,
            color = Mute,
        )
    }
}

@Composable
private fun SheetHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 4.dp)
                .background(Hairline, RoundedCornerShape(2.dp))
        )
    }
}

// ─── Conversations drawer (Gemini-style) ────────────────────────────────

@Composable
private fun ConversationsDrawer(
    workspaceName: String,
    conversations: List<MainContract.Conversation>,
    activeId: Long?,
    onNew: () -> Unit,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onWorkspaces: () -> Unit,
    onAllDocs: () -> Unit,
    onModels: () -> Unit,
    activeModelName: String,
    onSettings: () -> Unit,
    hairline: Color,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        // Header
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(
                text = "PocketRAG",
                style = typography.labelMedium,
                color = Mute,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = workspaceName,
                style = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // New chat
        DrawerRow(
            icon = Icons.Outlined.Edit,
            label = "New chat",
            emphasized = true,
            onClick = onNew,
        )
        // Workspaces
        DrawerRow(
            icon = Icons.Outlined.AutoStories,
            label = "Workspaces",
            onClick = onWorkspaces,
        )
        // All documents (across every workspace)
        DrawerRow(
            icon = Icons.Outlined.Description,
            label = "All documents",
            onClick = onAllDocs,
        )
        // Quick model switcher
        DrawerRow(
            icon = Icons.Outlined.Memory,
            label = "Model — $activeModelName",
            onClick = onModels,
        )

        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(hairline)
        )
        Text(
            text = "Chats",
            style = typography.labelMedium,
            color = Mute,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )

        if (conversations.isEmpty()) {
            Text(
                text = "No conversations yet. Start a new chat.",
                style = typography.bodySmall,
                color = Mute,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f, fill = true)) {
                items(items = conversations, key = { it.id }) { conv ->
                    ConversationDrawerItem(
                        title = conv.title,
                        active = conv.id == activeId,
                        onClick = { onSelect(conv.id) },
                        onDelete = { onDelete(conv.id) },
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(hairline)
        )
        DrawerRow(
            icon = Icons.Outlined.Settings,
            label = "Settings",
            onClick = onSettings,
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DrawerRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    emphasized: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (emphasized) colorScheme.onSurface else Mute,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = if (emphasized) typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    else typography.bodyLarge,
            color = colorScheme.onSurface,
        )
    }
}

@Composable
private fun ConversationDrawerItem(
    title: String,
    active: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val bg = if (active) VellumRaised else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .background(bg, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.ChatBubbleOutline,
            contentDescription = null,
            tint = if (active) colorScheme.onSurface else Mute,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = typography.bodyMedium.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (active) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete chat",
                tint = Mute,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ─── All-docs sheet (cross-workspace) ───────────────────────────────────

@Composable
private fun AllDocsSheetContent(
    entries: List<MainContract.AllDocsEntry>,
    activeWorkspaceId: Long,
    onSwitchToWorkspace: (Long) -> Unit,
    onDelete: (String, Long) -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 32.dp)
    ) {
        Text(
            text = "All documents",
            style = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Files indexed across every workspace.",
            style = typography.bodySmall,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (entries.isEmpty()) {
            Text(
                text = "No documents have been indexed yet. Tap “+ Add files” to upload.",
                style = typography.bodyMedium,
                color = Mute,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            val grouped = entries.groupBy { it.workspaceName }
            LazyColumn(modifier = Modifier.heightIn(max = 520.dp)) {
                for ((wsName, docs) in grouped) {
                    item(key = "header_$wsName") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = wsName,
                                style = typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colorScheme.onSurface,
                            )
                            val wsId = docs.first().workspaceId
                            if (wsId != activeWorkspaceId) {
                                Text(
                                    text = "Switch",
                                    style = typography.labelSmall,
                                    color = Sage,
                                    modifier = Modifier.clickable { onSwitchToWorkspace(wsId) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            } else {
                                Text(
                                    text = "Active",
                                    style = typography.labelSmall,
                                    color = Mute,
                                )
                            }
                        }
                    }
                    items(items = docs, key = { it.workspaceId.toString() + "/" + it.fileName }) { d ->
                        AllDocsRow(entry = d, onDelete = { onDelete(d.fileName, d.workspaceId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AllDocsRow(
    entry: MainContract.AllDocsEntry,
    onDelete: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(VellumRaised, RoundedCornerShape(10.dp))
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Description,
            contentDescription = null,
            tint = Mute,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.fileName,
                style = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${entry.chunkCount} chunk${if (entry.chunkCount == 1) "" else "s"}",
                style = typography.labelSmall,
                color = Mute,
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete document",
                tint = Mute,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// ─── Model switcher (drawer entry) ──────────────────────────────────────

@Composable
private fun ModelSwitcherSheet(
    models: List<com.pocketrag.core.ai.ModelDiscovery.ModelInfo>,
    activePath: String,
    isSwapping: Boolean,
    onSelect: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp)
    ) {
        Text(
            text = "Switch model",
            style = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Tap a model to load it. The active model is highlighted.",
            style = typography.bodySmall,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (models.isEmpty()) {
            Text(
                text = "No model files installed yet. Open Settings to download one.",
                style = typography.bodyMedium,
                color = Mute,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                items(items = models, key = { it.path }) { m ->
                    val active = m.path == activePath
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(
                                if (active) VellumRaised else Color.Transparent,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable(enabled = !isSwapping && !active) { onSelect(m.path) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = m.displayName,
                                style = typography.bodyMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${m.source} · ${com.pocketrag.core.ai.ModelDiscovery.formatBytes(m.sizeBytes)}",
                                style = typography.labelSmall,
                                color = Mute,
                            )
                        }
                        if (active) {
                            Text(
                                text = "Active",
                                style = typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Sage,
                            )
                        } else if (isSwapping) {
                            Text(
                                text = "…",
                                style = typography.labelMedium,
                                color = Mute,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                text = "Download more in Settings",
                style = typography.labelLarge,
                color = Sage,
                modifier = Modifier
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}
