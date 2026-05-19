package com.pocketrag.app.ui.main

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketrag.app.ui.main.MainContract.EngineStatus
import com.pocketrag.app.ui.main.MainContract.MainIntent
import com.pocketrag.app.ui.main.MainContract.MainState
import com.pocketrag.app.ui.theme.Brass
import com.pocketrag.app.ui.theme.Hairline
import com.pocketrag.app.ui.theme.Mute
import com.pocketrag.app.ui.theme.Quiet
import com.pocketrag.app.ui.theme.Sage
import com.pocketrag.app.ui.theme.Terracotta
import com.pocketrag.app.ui.theme.ThemeMode
import com.pocketrag.app.ui.theme.ThemePreference
import com.pocketrag.app.ui.theme.VellumRaised

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MainState,
    onIntent: (MainIntent) -> Unit,
    onClearAllDocuments: () -> Unit,
    onClearChatHistory: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val clipboard = LocalClipboardManager.current
    val hairlineColor = Hairline
    var confirmClearDocs by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        style = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colorScheme.onBackground,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onIntent(MainIntent.NavigateBack) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colorScheme.onBackground,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colorScheme.background,
                    scrolledContainerColor = colorScheme.background,
                ),
                modifier = Modifier.drawBehind {
                    drawLine(
                        color = hairlineColor,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 1f,
                    )
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 40.dp),
        ) {

            // Appearance
            SectionHeader("Appearance")
            Spacer(modifier = Modifier.height(8.dp))
            ThemeRadioGroup(
                current = ThemePreference.mode,
                onSelect = { ThemePreference.set(it) },
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Engine telemetry (moved from Today)
            SectionHeader("Engine")
            Spacer(modifier = Modifier.height(12.dp))
            EngineCard(state = state)

            Spacer(modifier = Modifier.height(32.dp))

            // Model picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SectionHeader("Model")
                TextButton(onClick = { onIntent(MainIntent.RefreshModels) }) {
                    Text(
                        text = "Rescan",
                        style = typography.labelLarge,
                        color = Mute,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Drop `.task` files in /data/local/tmp/ (adb push) or Android/data/com.pocketrag.app/files/models/ and tap to load.",
                style = typography.bodySmall,
                color = Quiet,
            )
            Spacer(modifier = Modifier.height(12.dp))
            ModelPicker(
                models = state.availableModels,
                activePath = state.activeModelPath,
                isSwapping = state.isSwappingModel,
                onSelect = { onIntent(MainIntent.SelectModel(it)) },
                onCopyPath = { clipboard.setText(AnnotatedString(it)) },
                onDelete = { onIntent(MainIntent.DeleteModelFile(it)) },
            )

            // In-flight download banner
            if (state.downloadingModelId != null) {
                Spacer(modifier = Modifier.height(12.dp))
                DownloadProgressCard(
                    label = state.downloadStatus.ifBlank { "Downloading…" },
                    progress = state.downloadProgress,
                    onCancel = { onIntent(MainIntent.CancelDownload) },
                )
            }

            // Recommended models
            if (state.recommendedModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Recommended for your device",
                    style = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Based on your device's total RAM (${if (state.totalRamMb > 0) "${state.totalRamMb} MB" else "unknown"}).",
                    style = typography.bodySmall,
                    color = Quiet,
                )
                Spacer(modifier = Modifier.height(10.dp))
                state.recommendedModels.forEach { reco ->
                    CatalogModelCard(
                        recommendation = reco,
                        isDownloading = state.downloadingModelId == reco.model.id,
                        onDownload = { onIntent(MainIntent.DownloadCatalogModel(reco.model.id)) },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            // Custom URL download
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Download from URL",
                style = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Paste a direct link to a MediaPipe `.task` file (e.g., from Hugging Face).",
                style = typography.bodySmall,
                color = Quiet,
            )
            Spacer(modifier = Modifier.height(10.dp))
            CustomUrlDownloader(
                enabled = state.downloadingModelId == null,
                onDownload = { url, name -> onIntent(MainIntent.DownloadFromUrl(url, name)) },
            )

            Spacer(modifier = Modifier.height(32.dp))

            // System prompt
            SectionHeader("System prompt")
            Spacer(modifier = Modifier.height(6.dp))
            val activePreset = remember(state.systemPrompt) {
                MainContract.PromptPreset.matching(state.systemPrompt)
            }
            Text(
                text = activePreset?.description
                    ?: "Steer how the assistant responds. Applies to every question, alongside the retrieved context.",
                style = typography.bodySmall,
                color = Mute,
            )
            Spacer(modifier = Modifier.height(12.dp))
            PresetRow(
                active = MainContract.PromptPreset.matching(state.systemPrompt),
                onSelect = { onIntent(MainIntent.UpdateSystemPrompt(it.prompt)) },
            )
            Spacer(modifier = Modifier.height(12.dp))
            SystemPromptEditor(
                value = state.systemPrompt,
                isCustom = state.isCustomSystemPrompt,
                onChange = { onIntent(MainIntent.UpdateSystemPrompt(it)) },
                onReset = { onIntent(MainIntent.ResetSystemPrompt) },
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Data
            SectionHeader("Data")
            Spacer(modifier = Modifier.height(4.dp))
            DataActionRow(
                label = "Clear conversation history",
                hint = "Removes saved chats from this device.",
                onClick = onClearChatHistory,
                destructive = false,
            )
            DividerLineLocal()
            DataActionRow(
                label = "Erase entire library",
                hint = "Deletes all documents and embeddings. Cannot be undone.",
                onClick = { confirmClearDocs = true },
                destructive = true,
            )
            DividerLineLocal()

            Spacer(modifier = Modifier.height(32.dp))

            // About
            SectionHeader("About")
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "PocketRAG",
                style = typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.onBackground,
            )
            Text(
                text = "Version 1.0.0",
                style = typography.bodySmall,
                color = Mute,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Local-first RAG assistant. All inference happens on this device using Gemma 3n via MediaPipe.",
                style = typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmClearDocs) {
        AlertDialog(
            onDismissRequest = { confirmClearDocs = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(text = "Erase library?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("This permanently deletes every indexed document and its embeddings. This action cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearDocs = false
                    onClearAllDocuments()
                }) {
                    Text("Erase", color = colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearDocs = false }) {
                    Text("Cancel", color = Mute)
                }
            }
        )
    }
}

// ─── Model picker ───────────────────────────────────────────────────────

@Composable
private fun ModelPicker(
    models: List<com.pocketrag.core.ai.ModelDiscovery.ModelInfo>,
    activePath: String,
    isSwapping: Boolean,
    onSelect: (String) -> Unit,
    onCopyPath: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    if (models.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(VellumRaised, RoundedCornerShape(12.dp))
                .padding(16.dp),
        ) {
            Text(
                text = "No model files found. Push one via `adb push model.task /data/local/tmp/`.",
                style = typography.bodyMedium,
                color = Mute,
            )
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
    ) {
        models.forEachIndexed { index, model ->
            ModelRow(
                model = model,
                isActive = model.path == activePath,
                isSwapping = isSwapping && model.path == activePath,
                onSelect = { onSelect(model.path) },
                onCopyPath = { onCopyPath(model.path) },
                onDelete = { onDelete(model.path) },
            )
            if (index < models.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp)
                        .height(1.dp)
                        .background(Hairline)
                )
            }
        }
    }
}

@Composable
private fun ModelRow(
    model: com.pocketrag.core.ai.ModelDiscovery.ModelInfo,
    isActive: Boolean,
    isSwapping: Boolean,
    onSelect: () -> Unit,
    onCopyPath: () -> Unit,
    onDelete: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        onClick = onSelect,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .border(
                        width = if (isActive) 6.dp else 1.5.dp,
                        color = if (isActive) Sage else Mute,
                        shape = CircleShape,
                    )
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.displayName,
                    style = typography.titleMedium,
                    color = colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = com.pocketrag.core.ai.ModelDiscovery.formatBytes(model.sizeBytes),
                        style = typography.bodySmall,
                        color = Mute,
                    )
                    Text(
                        text = "  ·  ",
                        style = typography.bodySmall,
                        color = Quiet,
                    )
                    Text(
                        text = model.source,
                        style = typography.bodySmall,
                        color = Mute,
                    )
                    if (isSwapping) {
                        Text(
                            text = "  ·  loading…",
                            style = typography.bodySmall,
                            color = Brass,
                        )
                    }
                }
            }
            IconButton(onClick = onCopyPath) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy path",
                    tint = Mute,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete model",
                    tint = Mute,
                )
            }
        }
    }
}

// ─── Catalog + download ─────────────────────────────────────────────────

@Composable
private fun CatalogModelCard(
    recommendation: com.pocketrag.core.ai.ModelCatalog.Recommendation,
    isDownloading: Boolean,
    onDownload: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val m = recommendation.model
    Surface(
        color = VellumRaised,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = m.displayName,
                        style = typography.titleMedium,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${m.approxSizeMb} MB  ·  needs ${m.minDeviceRamMb / 1024} GB RAM",
                        style = typography.bodySmall,
                        color = Mute,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    onClick = onDownload,
                    enabled = !isDownloading,
                    color = if (isDownloading) VellumRaised else Brass,
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = if (isDownloading) "Downloading…" else "Download",
                        style = typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isDownloading) Mute else colorScheme.background,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            if (!recommendation.fitsDevice) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .background(
                            Terracotta.copy(alpha = 0.12f),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "Heavy for this device",
                        style = typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Terracotta,
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = m.description,
                style = typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (m.notes.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = m.notes,
                    style = typography.labelSmall,
                    color = Quiet,
                )
            }
        }
    }
}

@Composable
private fun DownloadProgressCard(
    label: String,
    progress: Float,
    onCancel: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = label,
                style = typography.bodyMedium,
                color = colorScheme.onSurface,
            )
            TextButton(onClick = onCancel) {
                Text("Cancel", color = colorScheme.error)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (progress >= 0f) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress },
                color = Brass,
                trackColor = Hairline,
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        } else {
            androidx.compose.material3.LinearProgressIndicator(
                color = Brass,
                trackColor = Hairline,
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        }
    }
}

@Composable
private fun CustomUrlDownloader(
    enabled: Boolean,
    onDownload: (url: String, fileName: String?) -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val urlState = remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        BasicTextField(
            value = urlState.value,
            onValueChange = { urlState.value = it },
            textStyle = typography.bodyMedium.copy(color = colorScheme.onSurface),
            cursorBrush = SolidColor(Brass),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (urlState.value.isEmpty()) {
                    Text(
                        text = "https://…/model.task",
                        style = typography.bodyMedium,
                        color = Quiet,
                    )
                }
                inner()
            },
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                onClick = {
                    val url = urlState.value.trim()
                    if (url.isNotBlank()) {
                        onDownload(url, null)
                        urlState.value = ""
                    }
                },
                enabled = enabled && urlState.value.isNotBlank(),
                color = if (enabled && urlState.value.isNotBlank()) Brass else VellumRaised,
                shape = RoundedCornerShape(20.dp),
            ) {
                Text(
                    text = "Download",
                    style = typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled && urlState.value.isNotBlank()) colorScheme.background else Mute,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ─── Prompt presets ─────────────────────────────────────────────────────

@Composable
private fun PresetRow(
    active: MainContract.PromptPreset?,
    onSelect: (MainContract.PromptPreset) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(MainContract.PromptPreset.entries.toList()) { preset ->
            PresetChip(
                preset = preset,
                selected = active == preset,
                onClick = { onSelect(preset) },
            )
        }
    }
}

@Composable
private fun PresetChip(
    preset: MainContract.PromptPreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        onClick = onClick,
        color = if (selected) VellumRaised else Color.Transparent,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.border(
            width = 1.dp,
            color = if (selected) colorScheme.onBackground.copy(alpha = 0.6f) else Hairline,
            shape = RoundedCornerShape(20.dp),
        ),
    ) {
        Text(
            text = preset.displayName,
            style = typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

// ─── System prompt editor ───────────────────────────────────────────────

@Composable
private fun SystemPromptEditor(
    value: String,
    isCustom: Boolean,
    onChange: (String) -> Unit,
    onReset: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = typography.bodyMedium.copy(color = colorScheme.onSurface),
            cursorBrush = SolidColor(Brass),
            keyboardOptions = KeyboardOptions.Default,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isCustom) "Custom prompt active" else "Using default prompt",
                style = typography.labelSmall,
                color = if (isCustom) Brass else Mute,
            )
            TextButton(
                onClick = onReset,
                enabled = isCustom,
            ) {
                Text(
                    text = "Reset to default",
                    color = if (isCustom) Brass else Quiet,
                    style = typography.labelLarge,
                )
            }
        }
    }
}

// ─── Section header ─────────────────────────────────────────────────────

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onBackground,
    )
}

// ─── Theme radio group ──────────────────────────────────────────────────

@Composable
private fun ThemeRadioGroup(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
    ) {
        ThemeMode.entries.forEachIndexed { index, mode ->
            ThemeRadioRow(
                mode = mode,
                selected = current == mode,
                onSelect = { onSelect(mode) },
            )
            if (index < ThemeMode.entries.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp)
                        .height(1.dp)
                        .background(Hairline)
                )
            }
        }
    }
}

@Composable
private fun ThemeRadioRow(
    mode: ThemeMode,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val description = when (mode) {
        ThemeMode.SYSTEM -> "Follows your device setting."
        ThemeMode.LIGHT -> "Always light."
        ThemeMode.DARK -> "Always dark."
    }
    Surface(
        onClick = onSelect,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioCircle(selected = selected)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Mute,
                )
            }
        }
    }
}

@Composable
private fun RadioCircle(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .border(
                width = if (selected) 6.dp else 1.5.dp,
                color = if (selected) Brass else Mute,
                shape = CircleShape,
            ),
    )
}

// ─── Engine card ─────────────────────────────────────────────────────────

@Composable
private fun EngineCard(state: MainState) {
    val typography = MaterialTheme.typography
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VellumRaised, RoundedCornerShape(12.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val color = when (state.engineStatus) {
                EngineStatus.READY -> Sage
                EngineStatus.ERROR, EngineStatus.MODEL_NOT_FOUND -> Terracotta
                else -> Brass
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = state.engineStatus.label,
                style = typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = state.statusMessage,
            style = typography.bodySmall,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(16.dp))
        TelemetryRow("Backend", com.pocketrag.core.ai.LocalInferenceEngine.activeBackend)
        TelemetryRow("Memory", if (state.totalRamMb > 0) "${state.availableRamMb} / ${state.totalRamMb} MB" else "—")
        TelemetryRow("Context", "1024 tokens")
        TelemetryRow(
            "Speed",
            if (state.engineStatus == EngineStatus.READY && state.tokensPerSecond > 0)
                "%.1f tokens/s".format(state.tokensPerSecond)
            else "—",
        )
        TelemetryRow(
            "First token",
            if (state.firstTokenLatencyMs > 0) "${state.firstTokenLatencyMs} ms" else "—",
        )
        Spacer(modifier = Modifier.height(8.dp))
        TelemetryRow("Library", "${state.indexedDocuments.size} documents · ${state.indexedDocuments.sumOf { it.chunkCount }} chunks")
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Mute,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// ─── Data action ────────────────────────────────────────────────────────

@Composable
private fun DataActionRow(
    label: String,
    hint: String,
    onClick: () -> Unit,
    destructive: Boolean,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = if (destructive) Mute else Quiet,
            )
        }
    }
}

@Composable
private fun DividerLineLocal() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline)
    )
}
