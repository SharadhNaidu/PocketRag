package com.pocketrag.app.ui.main

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketrag.app.ui.theme.Brass
import com.pocketrag.app.ui.theme.Mute

@Composable
fun WelcomeScreen(
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp)
                .padding(top = 96.dp, bottom = 36.dp),
        ) {
            Text(
                text = "Welcome to",
                style = typography.titleMedium,
                color = Mute,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "PocketRAG",
                style = typography.displayMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Ask questions about your own documents. Everything stays on this device — no cloud, no accounts.",
                style = typography.bodyLarge,
                color = colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(40.dp))

            FeatureRow(
                num = "1",
                title = "Pick a model",
                copy = "We'll recommend models that fit your device. A 1B model is about 500 MB.",
            )
            Spacer(modifier = Modifier.height(20.dp))
            FeatureRow(
                num = "2",
                title = "Add documents",
                copy = "PDFs and plain text are read and indexed locally.",
            )
            Spacer(modifier = Modifier.height(20.dp))
            FeatureRow(
                num = "3",
                title = "Ask anything",
                copy = "Answers are pulled from the relevant passages in your library.",
            )
            Spacer(modifier = Modifier.height(20.dp))
            FeatureRow(
                num = "4",
                title = "Stay private",
                copy = "No telemetry. No exfiltration. Nothing leaves your phone.",
            )

            Spacer(modifier = Modifier.weight(1f))

            Surface(
                onClick = onDismiss,
                color = Brass,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Get started",
                        style = typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureRow(num: String, title: String, copy: String) {
    val typography = MaterialTheme.typography
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = num,
                style = typography.labelLarge.copy(color = Brass, fontWeight = FontWeight.SemiBold),
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(
                text = title,
                style = typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = copy,
                style = typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
