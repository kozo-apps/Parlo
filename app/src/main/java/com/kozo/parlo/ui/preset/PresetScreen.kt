package com.kozo.parlo.ui.preset

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.PresetCategory
import com.kozo.parlo.domain.model.PresetPhrase
import com.kozo.parlo.presentation.preset.PresetUiState

@Composable
fun PresetScreen(
    uiState: PresetUiState,
    onSelectCategory: (PresetCategory?) -> Unit,
    onPhraseTapped: (PresetPhrase) -> Unit,
    onToggleRotate180: () -> Unit,
    onReplaySelected: () -> Unit,
    onStopSpeaking: () -> Unit,
    onDismissSelected: () -> Unit,
    onAddCustomPhrase: (PresetCategory, String, String) -> Unit,
    onUpdateCustomPhrase: (PresetPhrase, PresetCategory, String, String) -> Unit,
    onDeletePhrase: (String) -> Unit,
    onOpenLanguageManager: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingPhrase by remember { mutableStateOf<PresetPhrase?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Active language banner & missing pack indicator
            if (!uiState.isTargetPackReady) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${uiState.targetLanguage.englishName} pack not downloaded — text is visible, download for offline TTS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenLanguageManager) {
                            Text("Download")
                        }
                    }
                }
            }

            if (uiState.inlineMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = uiState.inlineMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearMessage) {
                            Text("OK")
                        }
                    }
                }
            }

            // Category Filter Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "cat_all") {
                    FilterChip(
                        selected = uiState.selectedCategory == null,
                        onClick = { onSelectCategory(null) },
                        label = { Text("All") },
                    )
                }
                items(PresetCategory.entries, key = { it.name }) { category ->
                    FilterChip(
                        selected = uiState.selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = { Text(category.displayName) },
                    )
                }
            }

            // Selected Phrase Display Card (with 180° flip toggle & offline TTS playback)
            if (uiState.selectedPhrase != null) {
                SelectedPresetDisplayCard(
                    phrase = uiState.selectedPhrase,
                    userLanguage = uiState.userLanguage,
                    targetLanguage = uiState.targetLanguage,
                    resolvedTargetText = uiState.resolvedTargetText,
                    isTranslating = uiState.isTranslatingSelection,
                    isRotated180 = uiState.isDisplayRotated180,
                    isSpeaking = uiState.isSpeaking,
                    onToggleRotate180 = onToggleRotate180,
                    onReplay = onReplaySelected,
                    onStop = onStopSpeaking,
                    onDismiss = onDismissSelected,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }

            // Phrase List
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 4.dp,
                    bottom = 88.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(uiState.filteredPhrases, key = { it.id }) { phrase ->
                    PresetPhraseCard(
                        phrase = phrase,
                        userLanguage = uiState.userLanguage,
                        targetLanguage = uiState.targetLanguage,
                        isSelected = uiState.selectedPhrase?.id == phrase.id,
                        onClick = { onPhraseTapped(phrase) },
                        onEdit = if (phrase.isCustom) {
                            { editingPhrase = phrase }
                        } else {
                            null
                        },
                        onDelete = if (phrase.isCustom) {
                            { onDeletePhrase(phrase.id) }
                        } else {
                            null
                        },
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = "Add custom phrase")
        }
    }

    if (showAddDialog) {
        CustomPhraseDialog(
            title = "Add Custom Phrase",
            userLanguage = uiState.userLanguage,
            targetLanguage = uiState.targetLanguage,
            initialCategory = PresetCategory.CUSTOM,
            initialSourceText = "",
            initialTargetText = "",
            onDismiss = { showAddDialog = false },
            onSave = { category, src, tgt ->
                onAddCustomPhrase(category, src, tgt)
                showAddDialog = false
            },
        )
    }

    editingPhrase?.let { phrase ->
        CustomPhraseDialog(
            title = "Edit Custom Phrase",
            userLanguage = uiState.userLanguage,
            targetLanguage = uiState.targetLanguage,
            initialCategory = phrase.category,
            initialSourceText = phrase.sourceText,
            initialTargetText = phrase.textFor(uiState.targetLanguage).orEmpty(),
            onDismiss = { editingPhrase = null },
            onSave = { category, src, tgt ->
                onUpdateCustomPhrase(phrase, category, src, tgt)
                editingPhrase = null
            },
        )
    }
}

@Composable
private fun SelectedPresetDisplayCard(
    phrase: PresetPhrase,
    userLanguage: Language,
    targetLanguage: Language,
    resolvedTargetText: String,
    isTranslating: Boolean,
    isRotated180: Boolean,
    isSpeaking: Boolean,
    onToggleRotate180: () -> Unit,
    onReplay: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Controls row (always upright for User)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${targetLanguage.nativeName} (${targetLanguage.shortBadge})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onToggleRotate180,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = "Rotate 180 degrees",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRotated180) "180° ON" else "Flip 180°")
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close card",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Rotatable display surface for the local speaker
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { rotationZ = if (isRotated180) 180f else 0f },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isTranslating) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        Text(
                            text = resolvedTargetText.ifBlank { phrase.sourceText },
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = phrase.textFor(userLanguage) ?: phrase.sourceText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = { if (isSpeaking) onStop() else onReplay() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isSpeaking) "Stop Audio" else "Speak in ${targetLanguage.englishName}")
            }
        }
    }
}

@Composable
private fun PresetPhraseCard(
    phrase: PresetPhrase,
    userLanguage: Language,
    targetLanguage: Language,
    isSelected: Boolean,
    onClick: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val userDisplay = phrase.textFor(userLanguage) ?: phrase.sourceText
    val targetDisplay = phrase.textFor(targetLanguage)

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = phrase.category.displayName.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = userDisplay,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = targetDisplay ?: "Tap to translate offline into ${targetLanguage.englishName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (targetDisplay != null) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (onEdit != null) {
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit custom phrase",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete custom phrase",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomPhraseDialog(
    title: String,
    userLanguage: Language,
    targetLanguage: Language,
    initialCategory: PresetCategory,
    initialSourceText: String,
    initialTargetText: String,
    onDismiss: () -> Unit,
    onSave: (PresetCategory, String, String) -> Unit,
) {
    var category by remember { mutableStateOf(initialCategory) }
    var sourceText by remember { mutableStateOf(initialSourceText) }
    var targetText by remember { mutableStateOf(initialTargetText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PresetCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) },
                        )
                    }
                }
                OutlinedTextField(
                    value = sourceText,
                    onValueChange = { sourceText = it },
                    label = { Text("Phrase (${userLanguage.englishName})") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it },
                    label = { Text("${targetLanguage.englishName} translation (optional)") },
                    placeholder = { Text("Leave blank to translate offline on tap") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(category, sourceText, targetText) },
                enabled = sourceText.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
