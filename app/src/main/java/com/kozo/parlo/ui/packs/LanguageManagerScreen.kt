package com.kozo.parlo.ui.packs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kozo.parlo.domain.model.ComponentInstallStatus
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackStatus
import com.kozo.parlo.domain.model.ModelComponentType
import com.kozo.parlo.domain.model.PackDownloadStage
import com.kozo.parlo.presentation.packs.LanguageManagerUiState
import com.kozo.parlo.ui.components.formatStorageSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageManagerScreen(
    uiState: LanguageManagerUiState,
    onBack: () -> Unit,
    onDownload: (Language) -> Unit,
    onRetry: (Language) -> Unit,
    onCancel: (Language) -> Unit,
    onDelete: (Language) -> Unit,
) {
    var pendingDeleteLanguage by remember { mutableStateOf<Language?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Language Manager") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "storage_summary") {
                StorageSummaryCard(
                    installedCount = uiState.installedCount,
                    totalInstalledBytes = uiState.totalInstalledBytes,
                )
            }

            items(uiState.packs, key = { it.language.code }) { status ->
                LanguagePackCard(
                    status = status,
                    onDownload = { onDownload(status.language) },
                    onRetry = { onRetry(status.language) },
                    onCancel = { onCancel(status.language) },
                    onDeleteRequest = { pendingDeleteLanguage = status.language },
                )
            }
        }
    }

    pendingDeleteLanguage?.let { lang ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLanguage = null },
            title = { Text("Delete ${lang.englishName} pack?") },
            text = {
                Text(
                    "This removes the offline voice model for ${lang.englishName} and any shared STT/translation models not used by other installed languages.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(lang)
                        pendingDeleteLanguage = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteLanguage = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StorageSummaryCard(
    installedCount: Int,
    totalInstalledBytes: Long,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.OfflinePin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(30.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$installedCount / 6 languages installed",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "Offline storage used: ${formatStorageSize(totalInstalledBytes)} · Downloads continue in the background while you use other apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun LanguagePackCard(
    status: LanguagePackStatus,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (status.isInstalled) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${status.language.nativeName} (${status.language.englishName})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (status.isInstalled) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Installed",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(
                        text = if (status.isInstalled) {
                            "Ready offline · Voice ${formatStorageSize(status.spec.uniqueLanguageOnlyBytes)}"
                        } else {
                            "Pack total up to ${formatStorageSize(status.spec.totalDownloadBytes)} (voice ${formatStorageSize(status.spec.uniqueLanguageOnlyBytes)})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when {
                    status.isBusy -> {
                        OutlinedButton(onClick = onCancel) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }

                    status.isInstalled -> {
                        IconButton(onClick = onDeleteRequest) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete ${status.language.englishName} pack",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    status.stage == PackDownloadStage.FAILED || status.stage == PackDownloadStage.CANCELLED -> {
                        Button(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }

                    else -> {
                        Button(onClick = onDownload) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Download")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Component breakdown chips (STT, MT, TTS)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                status.componentStatuses.forEach { comp ->
                    ComponentStatusBadge(comp, modifier = Modifier.weight(1f))
                }
            }

            if (status.spec.notes.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = status.spec.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (status.isBusy) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { status.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(4.dp))
                val pct = (status.progress * 100).toInt().coerceIn(0, 100)
                val stageText = when (status.stage) {
                    PackDownloadStage.VERIFYING -> "Verifying integrity…"
                    PackDownloadStage.EXTRACTING -> "Extracting archive…"
                    else -> "Downloading $pct%"
                }
                Text(
                    text = "$stageText · ${status.activeComponentLabel.orEmpty()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (status.errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = status.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComponentStatusBadge(
    component: ComponentInstallStatus,
    modifier: Modifier = Modifier,
) {
    val shortTitle = when (component.type) {
        ModelComponentType.STT -> "STT"
        ModelComponentType.TRANSLATION -> "Translate"
        ModelComponentType.TTS -> "Voice"
        ModelComponentType.VAD -> "VAD"
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (component.isInstalled) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = shortTitle,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (component.isInstalled) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = if (component.isInstalled) "Installed" else formatStorageSize(component.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = if (component.isInstalled) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
