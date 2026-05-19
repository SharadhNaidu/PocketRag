package com.pocketrag.app.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.halilibo.richtext.markdown.Markdown
import com.halilibo.richtext.ui.RichText
import com.halilibo.richtext.ui.RichTextStyle
import com.halilibo.richtext.ui.string.RichTextStringStyle
import com.pocketrag.app.ui.main.MainContract.ChatPhase
import com.pocketrag.app.ui.main.MainContract.MainIntent
import com.pocketrag.app.ui.main.MainContract.MainState
import com.pocketrag.app.ui.theme.Brass
import com.pocketrag.app.ui.theme.Hairline
import com.pocketrag.app.ui.theme.Mute
import com.pocketrag.app.ui.theme.Quiet
import com.pocketrag.app.ui.theme.UserBubble
import com.pocketrag.app.ui.theme.VellumRaised
import com.pocketrag.core.ai.db.TextChunk
import com.pocketrag.core.ai.pipeline.RetrievalCore

@Composable
fun ConsultTab(
    state: MainState,
    onIntent: (MainIntent) -> Unit,
    onCitationClick: (RetrievalCore.RetrievedChunk) -> Unit
) {
    val isBusy = state.chatPhase != ChatPhase.IDLE
    val colorScheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    // Auto-scroll to bottom while streaming, but throttled so we don't fight Compose
    // recomposition on every token. Snap (not animate) when streaming for less jank.
    LaunchedEffect(state.chatHistory.size) {
        scroll.animateScrollTo(scroll.maxValue)
    }
    LaunchedEffect(state.chatPhase) {
        if (state.chatPhase != ChatPhase.IDLE) scroll.animateScrollTo(scroll.maxValue)
    }
    LaunchedEffect(state.streamedResponse.length / 64) {
        // Re-run only every ~64 chars of new tokens instead of every token.
        if (state.chatPhase == ChatPhase.STREAMING) scroll.scrollTo(scroll.maxValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // History
            state.chatHistory.forEach { msg ->
                UserMessage(text = msg.query)
                Spacer(modifier = Modifier.height(20.dp))
                AssistantMessage(
                    text = msg.response,
                    citations = emptyList(),
                    onCitationClick = {},
                    isComplete = true,
                    onCopy = { clipboard.setText(AnnotatedString(msg.response)) },
                )
                Spacer(modifier = Modifier.height(28.dp))
            }

            // Current in-flight turn (never re-rendered after IDLE — duplicate fix)
            if (state.chatPhase != ChatPhase.IDLE) {
                UserMessage(text = state.activeQuery)
                Spacer(modifier = Modifier.height(20.dp))
                AssistantInFlight(
                    streamed = state.streamedResponse,
                    phase = state.chatPhase,
                    statusMessage = state.statusMessage,
                )
                Spacer(modifier = Modifier.height(28.dp))
            }

            // Empty / setup states (no chat history yet)
            if (state.chatHistory.isEmpty() && state.chatPhase == ChatPhase.IDLE) {
                when (state.engineStatus) {
                    MainContract.EngineStatus.MODEL_NOT_FOUND ->
                        ModelMissingState(
                            onGoToSettings = { onIntent(MainIntent.NavigateToSettings) }
                        )
                    MainContract.EngineStatus.ERROR ->
                        EngineErrorState(
                            message = state.statusMessage,
                            onGoToSettings = { onIntent(MainIntent.NavigateToSettings) }
                        )
                    MainContract.EngineStatus.INITIALIZING,
                    MainContract.EngineStatus.UNINITIALIZED ->
                        EngineLoadingState(message = state.statusMessage)
                    MainContract.EngineStatus.READY ->
                        EmptyChatState(
                            suggestions = state.suggestedQuestions,
                            hasDocuments = state.indexedDocuments.isNotEmpty(),
                            onSelect = { onIntent(MainIntent.SelectSuggestedQuestion(it)) }
                        )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // Hide the composer entirely when the engine can't accept queries.
        if (state.engineStatus == MainContract.EngineStatus.READY ||
            state.engineStatus == MainContract.EngineStatus.INITIALIZING ||
            state.chatHistory.isNotEmpty() ||
            state.chatPhase != ChatPhase.IDLE
        ) {
            ComposeInput(
                value = state.userQuery,
                onChange = { onIntent(MainIntent.UpdateUserQuery(it)) },
                onSend = { onIntent(MainIntent.SendQuery) },
                onStop = { onIntent(MainIntent.StopGeneration) },
                isBusy = isBusy,
                useDocuments = state.useDocumentsForNextQuery,
                hasDocuments = state.indexedDocuments.isNotEmpty(),
                onToggleDocuments = { onIntent(MainIntent.ToggleUseDocuments) },
            )
        }
    }
}

// ─── User message ────────────────────────────────────────────────────────

@Composable
private fun UserMessage(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Surface(
            color = UserBubble,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.padding(start = 48.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

// ─── Assistant message (history) ─────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun AssistantMessage(
    text: String,
    citations: List<RetrievalCore.RetrievedChunk>,
    onCitationClick: (RetrievalCore.RetrievedChunk) -> Unit,
    isComplete: Boolean,
    onCopy: () -> Unit,
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.combinedClickable(
                onClick = {},
                onLongClick = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    onCopy()
                },
            ),
        )

        if (citations.isNotEmpty() && isComplete) {
            Spacer(modifier = Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                citations.forEachIndexed { index, retrieved ->
                    val chunk = retrieved.chunk
                    CitationChip(
                        index = index + 1,
                        label = (chunk.fileName ?: "source").substringBeforeLast('.').take(28),
                        scorePercent = (retrieved.score.coerceIn(0f, 1f) * 100f).toInt(),
                        onClick = { onCitationClick(retrieved) },
                    )
                }
            }
        }

        if (isComplete && text.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
            ) {
                Surface(
                    onClick = onCopy,
                    color = Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = Mute,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Copy",
                            style = MaterialTheme.typography.labelMedium,
                            color = Mute,
                        )
                    }
                }
            }
        }
    }
}

// ─── Assistant in-flight (current turn) ─────────────────────────────────

@Composable
private fun AssistantInFlight(
    streamed: String,
    phase: ChatPhase,
    statusMessage: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (streamed.isBlank()) {
            PhaseRow(phase = phase, message = statusMessage)
        } else {
            Text(
                text = streamed,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))
            PhaseRow(phase = phase, message = "")
        }
    }
}

@Composable
private fun PhaseRow(phase: ChatPhase, message: String) {
    val label = when (phase) {
        ChatPhase.SEARCHING -> "Searching the library"
        ChatPhase.THINKING -> "Thinking"
        ChatPhase.STREAMING -> "Writing"
        ChatPhase.IDLE -> ""
    }
    val transition = rememberInfiniteTransition(label = "phase_pulse")
    val a by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "phase_alpha",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .alpha(a)
                .background(Brass, CircleShape)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Mute,
        )
        if (message.isNotBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "·",
                style = MaterialTheme.typography.bodySmall,
                color = Quiet,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = Quiet,
            )
        }
    }
}

@Composable
private fun CitationChip(index: Int, label: String, scorePercent: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = VellumRaised,
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "[$index]",
                style = MaterialTheme.typography.labelMedium.copy(color = Brass, fontWeight = FontWeight.SemiBold),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "$scorePercent%",
                    style = MaterialTheme.typography.labelSmall,
                    color = Mute,
                )
            }
        }
    }
}

// ─── Empty chat state ───────────────────────────────────────────────────

@Composable
private fun ModelMissingState(
    onGoToSettings: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(VellumRaised, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "↓",
                style = typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Brass,
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Set up your model",
            style = typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "PocketRAG runs the language model on this device. Pick one to download — a 1B model takes about 500 MB and runs on most phones.",
            style = typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
        Surface(
            onClick = onGoToSettings,
            color = Brass,
            shape = RoundedCornerShape(24.dp),
        ) {
            Text(
                text = "Choose a model",
                style = typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.background,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Or, paste a Hugging Face .task URL in Settings.",
            style = typography.bodySmall,
            color = Quiet,
        )
    }
}

@Composable
private fun EngineErrorState(
    message: String,
    onGoToSettings: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Engine error",
            style = typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(modifier = Modifier.height(20.dp))
        Surface(
            onClick = onGoToSettings,
            color = Color.Transparent,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.border(1.dp, Brass, RoundedCornerShape(24.dp)),
        ) {
            Text(
                text = "Open settings",
                style = typography.titleMedium,
                color = Brass,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun EngineLoadingState(message: String) {
    val typography = MaterialTheme.typography
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.CircularProgressIndicator(
            color = Brass,
            strokeWidth = 2.dp,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message.ifBlank { "Loading model…" },
            style = typography.bodyMedium,
            color = Mute,
        )
    }
}

@Composable
private fun EmptyChatState(
    suggestions: List<String>,
    hasDocuments: Boolean,
    onSelect: (String) -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 32.dp),
    ) {
        Text(
            text = if (hasDocuments) "Ask a question" else "Ready when you are",
            style = typography.headlineMedium,
            color = colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (hasDocuments)
                "Answers will be grounded in your library."
            else
                "Tap + Add files at the top to load PDFs or text. You can still ask general questions without documents.",
            style = typography.bodyMedium,
            color = Mute,
        )
        Spacer(modifier = Modifier.height(28.dp))
        Text(
            text = "Try",
            style = typography.labelMedium,
            color = Quiet,
        )
        Spacer(modifier = Modifier.height(8.dp))
        suggestions.forEach { q ->
            SuggestionRow(text = q, onClick = { onSelect(q) })
        }
    }
}

@Composable
private fun SuggestionRow(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .border(1.dp, Hairline, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = Mute,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ─── Compose input ──────────────────────────────────────────────────────

@Composable
private fun ComposeInput(
    value: String,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    isBusy: Boolean,
    useDocuments: Boolean,
    hasDocuments: Boolean,
    onToggleDocuments: () -> Unit,
) {
    val hairlineColor = Hairline
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(
                    color = hairlineColor,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1f,
                )
            }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        if (hasDocuments) {
            UseDocsToggle(
                useDocuments = useDocuments,
                enabled = !isBusy,
                onClick = onToggleDocuments,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(VellumRaised, RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "Message PocketRAG",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Quiet,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    textStyle = LocalTextStyle.current.merge(
                        MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    ),
                    cursorBrush = SolidColor(Brass),
                    enabled = !isBusy,
                    maxLines = 6,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            SendButton(
                isBusy = isBusy,
                ready = value.isNotBlank(),
                onSend = onSend,
                onStop = onStop,
            )
        }
    }
}

@Composable
private fun UseDocsToggle(
    useDocuments: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = Color.Transparent,
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        if (useDocuments) colorScheme.onBackground else Mute,
                        CircleShape,
                    )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (useDocuments) "Using documents" else "Documents off · tap to enable",
                style = typography.labelMedium,
                color = if (useDocuments) colorScheme.onBackground.copy(alpha = 0.7f) else Mute,
            )
        }
    }
}

@Composable
private fun SendButton(
    isBusy: Boolean,
    ready: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val (bg, fg, icon, desc, onClick, enabled) = when {
        isBusy -> SendSpec(
            bg = MaterialTheme.colorScheme.error,
            fg = MaterialTheme.colorScheme.onError,
            icon = Icons.Outlined.Stop,
            desc = "Stop",
            onClick = onStop,
            enabled = true,
        )
        ready -> SendSpec(
            bg = Brass,
            fg = MaterialTheme.colorScheme.onPrimary,
            icon = Icons.AutoMirrored.Outlined.ArrowForward,
            desc = "Send",
            onClick = onSend,
            enabled = true,
        )
        else -> SendSpec(
            bg = VellumRaised,
            fg = Quiet,
            icon = Icons.AutoMirrored.Outlined.ArrowForward,
            desc = "Send",
            onClick = {},
            enabled = false,
        )
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = bg,
        shape = CircleShape,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = desc,
                tint = fg,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private data class SendSpec(
    val bg: Color,
    val fg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val desc: String,
    val onClick: () -> Unit,
    val enabled: Boolean,
)
