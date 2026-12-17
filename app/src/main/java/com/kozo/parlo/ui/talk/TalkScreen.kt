package com.kozo.parlo.ui.talk

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kozo.parlo.domain.model.ActiveCaptureUi
import com.kozo.parlo.domain.model.ConversationTurn
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.RecordingMode
import com.kozo.parlo.domain.model.SpeakerSide
import com.kozo.parlo.presentation.talk.TalkUiState
import com.kozo.parlo.ui.components.speakButtonGesture
import com.kozo.parlo.ui.theme.ParloLocalPaneDark
import com.kozo.parlo.ui.theme.ParloLocalPaneLight
import com.kozo.parlo.ui.theme.ParloUserPaneDark
import com.kozo.parlo.ui.theme.ParloUserPaneLight

@Composable
fun TalkScreen(
    uiState: TalkUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenLanguageManager: () -> Unit,
    onSelectUserLanguage: (Language) -> Unit,
    onSelectLocalLanguage: (Language) -> Unit,
    onSwapLanguages: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleAccentBoost: () -> Unit,
    onDismissFirstRunPrompt: () -> Unit,
    onClearError: () -> Unit,
    onClearHistory: () -> Unit,
    onReplayTurn: (ConversationTurn) -> Unit,
    onStopSpeaking: () -> Unit,
    onSpeakDown: (SpeakerSide) -> Unit,
    onSpeakUp: (SpeakerSide) -> Unit,
    onSpeakCancel: (SpeakerSide) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val localPaneBg = if (isDark) ParloLocalPaneDark else ParloLocalPaneLight
    val userPaneBg = if (isDark) ParloUserPaneDark else ParloUserPaneLight

    val animatedUserWeight by animateFloatAsState(
        targetValue = uiState.paneFocus.userWeight,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "userPaneWeight",
    )
    val animatedLocalWeight by animateFloatAsState(
        targetValue = uiState.paneFocus.localWeight,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "localPaneWeight",
    )

    Column(modifier = modifier.fillMaxSize()) {
        // =========================================================================
        // ANIMATED SPLIT-SCREEN CONTAINER (Top 180°-rotated Local Pane + User Pane)
        // =========================================================================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            // TOP PANE: Local Speaker (Rotated 180°, NO language selector per spec)
            Box(
                modifier = Modifier
                    .weight(animatedLocalWeight.coerceAtLeast(0.18f))
                    .fillMaxWidth()
                    .background(localPaneBg)
                    .graphicsLayer { rotationZ = 180f },
            ) {
                LocalSpeakerPane(
                    localLanguage = uiState.localLanguage,
                    turns = uiState.turns,
                    activeCapture = uiState.activeCapture,
                    speakingTurnId = uiState.speakingTurnId,
                    onReplayTurn = onReplayTurn,
                    onStopSpeaking = onStopSpeaking,
                )
            }

            // Center split divider bar
            HorizontalDivider(
                thickness = 2.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
            )

            // BOTTOM PANE: User Speaker (Upright, owns language-pair selector & controls)
            Box(
                modifier = Modifier
                    .weight(animatedUserWeight.coerceAtLeast(0.18f))
                    .fillMaxWidth()
                    .background(userPaneBg),
            ) {
                UserSpeakerPane(
                    uiState = uiState,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = onRequestMicPermission,
                    onOpenLanguageManager = onOpenLanguageManager,
                    onSelectUserLanguage = onSelectUserLanguage,
                    onSelectLocalLanguage = onSelectLocalLanguage,
                    onSwapLanguages = onSwapLanguages,
                    onToggleAutoSpeak = onToggleAutoSpeak,
                    onToggleAccentBoost = onToggleAccentBoost,
                    onDismissFirstRunPrompt = onDismissFirstRunPrompt,
                    onClearError = onClearError,
                    onClearHistory = onClearHistory,
                    onReplayTurn = onReplayTurn,
                    onStopSpeaking = onStopSpeaking,
                )
            }
        }

        // =========================================================================
        // FIXED USER-SIDE DUAL-BUTTON DOCK (OUTSIDE animated weight container!)
        // Exact screen coordinates never change during 3/4 <-> 1/4 transitions.
        // =========================================================================
        FixedDualSpeakControlDock(
            uiState = uiState,
            onSpeakDown = onSpeakDown,
            onSpeakUp = onSpeakUp,
            onSpeakCancel = onSpeakCancel,
        )
    }
}

@Composable
private fun LocalSpeakerPane(
    localLanguage: Language,
    turns: List<ConversationTurn>,
    activeCapture: ActiveCaptureUi,
    speakingTurnId: String?,
    onReplayTurn: (ConversationTurn) -> Unit,
    onStopSpeaking: () -> Unit,
) {
    val listState = rememberLazyListState()
    val hasLiveLocalBubble = activeCapture.activeSpeaker != null &&
        (activeCapture.mode != RecordingMode.IDLE)

    LaunchedEffect(turns.size, activeCapture.partialSourceText, activeCapture.partialTranslatedText) {
        val total = turns.size + if (hasLiveLocalBubble) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        // Read-only Local language label (no language selector on Local pane!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = "${localLanguage.nativeName} · ${localLanguage.shortBadge}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (activeCapture.activeSpeaker == SpeakerSide.LOCAL &&
                activeCapture.mode != RecordingMode.IDLE
            ) {
                LiveStatusPill(
                    text = when (activeCapture.mode) {
                        RecordingMode.PROCESSING -> localLanguage.translatingLabel
                        else -> localLanguage.listeningLabel
                    },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (turns.isEmpty() && !hasLiveLocalBubble) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = localLanguage.nativeName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(turns, key = { "local_${it.id}" }) { turn ->
                    // On Local pane, emphasize the text in Local's language:
                    // - If User spoke, Local reads turn.translatedText (large) + subtle original
                    // - If Local spoke, Local sees what was heard (turn.sourceText)
                    val primaryText = if (turn.speaker == SpeakerSide.USER) {
                        turn.translatedText.ifBlank { turn.sourceText }
                    } else {
                        turn.sourceText
                    }
                    val secondaryText = if (turn.speaker == SpeakerSide.USER) {
                        turn.sourceText
                    } else {
                        turn.translatedText
                    }
                    val isThisSpeaking = speakingTurnId == turn.id

                    TranscriptCard(
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        isEmphasized = turn.speaker == SpeakerSide.USER,
                        accentColor = if (turn.speaker == SpeakerSide.USER) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        isSpeaking = isThisSpeaking,
                        showReplay = turn.speaker == SpeakerSide.USER && turn.translatedText.isNotBlank(),
                        onReplayClick = {
                            if (isThisSpeaking) onStopSpeaking() else onReplayTurn(turn)
                        },
                    )
                }

                if (hasLiveLocalBubble) {
                    item(key = "local_live_streaming") {
                        val livePrimary = when (activeCapture.activeSpeaker) {
                            SpeakerSide.USER -> activeCapture.partialTranslatedText.ifBlank {
                                if (activeCapture.partialSourceText.isNotBlank()) {
                                    localLanguage.translatingLabel
                                } else {
                                    "…"
                                }
                            }
                            SpeakerSide.LOCAL -> activeCapture.partialSourceText.ifBlank {
                                localLanguage.listeningLabel
                            }
                            else -> ""
                        }
                        LiveStreamingCard(
                            text = livePrimary,
                            subtext = if (activeCapture.activeSpeaker == SpeakerSide.USER) {
                                activeCapture.partialSourceText
                            } else {
                                ""
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserSpeakerPane(
    uiState: TalkUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenLanguageManager: () -> Unit,
    onSelectUserLanguage: (Language) -> Unit,
    onSelectLocalLanguage: (Language) -> Unit,
    onSwapLanguages: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleAccentBoost: () -> Unit,
    onDismissFirstRunPrompt: () -> Unit,
    onClearError: () -> Unit,
    onClearHistory: () -> Unit,
    onReplayTurn: (ConversationTurn) -> Unit,
    onStopSpeaking: () -> Unit,
) {
    val listState = rememberLazyListState()
    val hasLiveUserBubble = uiState.activeCapture.activeSpeaker != null &&
        uiState.activeCapture.mode != RecordingMode.IDLE

    LaunchedEffect(
        uiState.turns.size,
        uiState.activeCapture.partialSourceText,
        uiState.activeCapture.partialTranslatedText,
    ) {
        val total = uiState.turns.size + if (hasLiveUserBubble) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        // Language-pair selector row — strictly on the User pane only!
        UserLanguageSelectorBar(
            userLanguage = uiState.userLanguage,
            localLanguage = uiState.localLanguage,
            autoSpeakEnabled = uiState.autoSpeakEnabled,
            accentBoostEnabled = uiState.accentBoostEnabled,
            hasHistory = uiState.turns.isNotEmpty(),
            onSelectUserLanguage = onSelectUserLanguage,
            onSelectLocalLanguage = onSelectLocalLanguage,
            onSwapLanguages = onSwapLanguages,
            onToggleAutoSpeak = onToggleAutoSpeak,
            onToggleAccentBoost = onToggleAccentBoost,
            onClearHistory = onClearHistory,
        )

        // First-run / missing pack banner
        if (uiState.missingLanguages.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            MissingPackPromptCard(
                missingLanguages = uiState.missingLanguages,
                showDismiss = uiState.showFirstRunLanguagePrompt,
                onOpenLanguageManager = onOpenLanguageManager,
                onDismiss = onDismissFirstRunPrompt,
            )
        }

        // Inline error or mic permission prompt
        if (uiState.inlineError != null) {
            Spacer(modifier = Modifier.height(6.dp))
            InlineErrorBanner(
                message = uiState.inlineError,
                actionLabel = when {
                    !hasMicPermission || uiState.needsMicPermission -> "Allow Mic"
                    uiState.missingLanguages.isNotEmpty() -> "Languages"
                    else -> "Dismiss"
                },
                onAction = {
                    when {
                        !hasMicPermission || uiState.needsMicPermission -> onRequestMicPermission()
                        uiState.missingLanguages.isNotEmpty() -> onOpenLanguageManager()
                        else -> onClearError()
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (uiState.turns.isEmpty() && !hasLiveUserBubble) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Ready for offline face-to-face talk",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Hold to talk, or quick tap for hands-free.\nBoth controls stay fixed below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(uiState.turns, key = { "user_${it.id}" }) { turn ->
                    // On User pane:
                    // - If Local spoke, emphasize turn.translatedText (in User's language)
                    // - If User spoke, show User's utterance + translation preview + replay button
                    val primaryText = if (turn.speaker == SpeakerSide.LOCAL) {
                        turn.translatedText.ifBlank { turn.sourceText }
                    } else {
                        turn.sourceText
                    }
                    val secondaryText = if (turn.speaker == SpeakerSide.LOCAL) {
                        turn.sourceText
                    } else {
                        turn.translatedText
                    }
                    val isThisSpeaking = uiState.speakingTurnId == turn.id

                    TranscriptCard(
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        isEmphasized = turn.speaker == SpeakerSide.LOCAL,
                        accentColor = if (turn.speaker == SpeakerSide.LOCAL) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        isSpeaking = isThisSpeaking,
                        showReplay = turn.translatedText.isNotBlank(),
                        onReplayClick = {
                            if (isThisSpeaking) onStopSpeaking() else onReplayTurn(turn)
                        },
                    )
                }

                if (hasLiveUserBubble) {
                    item(key = "user_live_streaming") {
                        val capture = uiState.activeCapture
                        val livePrimary = when (capture.activeSpeaker) {
                            SpeakerSide.USER -> capture.partialSourceText.ifBlank {
                                uiState.userLanguage.listeningLabel
                            }
                            SpeakerSide.LOCAL -> capture.partialSourceText.ifBlank {
                                "${uiState.localLanguage.englishName} speaker is talking…"
                            }
                            else -> ""
                        }
                        val liveSecondary = if (capture.activeSpeaker == SpeakerSide.USER) {
                            capture.partialTranslatedText
                        } else {
                            ""
                        }
                        LiveStreamingCard(
                            text = livePrimary,
                            subtext = liveSecondary,
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserLanguageSelectorBar(
    userLanguage: Language,
    localLanguage: Language,
    autoSpeakEnabled: Boolean,
    accentBoostEnabled: Boolean,
    hasHistory: Boolean,
    onSelectUserLanguage: (Language) -> Unit,
    onSelectLocalLanguage: (Language) -> Unit,
    onSwapLanguages: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleAccentBoost: () -> Unit,
    onClearHistory: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LanguagePickerChip(
            label = "You",
            selected = userLanguage,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            onSelect = onSelectUserLanguage,
            modifier = Modifier.weight(1f),
        )

        IconButton(
            onClick = onSwapLanguages,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapHoriz,
                contentDescription = "Swap languages",
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        LanguagePickerChip(
            label = "Local",
            selected = localLanguage,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            onSelect = onSelectLocalLanguage,
            modifier = Modifier.weight(1f),
        )

        IconButton(
            onClick = onToggleAutoSpeak,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = if (autoSpeakEnabled) {
                    Icons.AutoMirrored.Rounded.VolumeUp
                } else {
                    Icons.AutoMirrored.Rounded.VolumeOff
                },
                contentDescription = if (autoSpeakEnabled) "Auto-speak ON" else "Auto-speak OFF",
                tint = if (autoSpeakEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (userLanguage == Language.ENGLISH || localLanguage == Language.ENGLISH) {
            IconButton(
                onClick = onToggleAccentBoost,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = if (accentBoostEnabled) "Non-native EN boost ON" else "Non-native EN boost OFF",
                    tint = if (accentBoostEnabled) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        if (hasHistory) {
            IconButton(
                onClick = onClearHistory,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = "Clear conversation",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LanguagePickerChip(
    label: String,
    selected: Language,
    containerColor: Color,
    contentColor: Color,
    onSelect: (Language) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                    Text(
                        text = selected.nativeName,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            Language.entries.forEach { lang ->
                DropdownMenuItem(
                    text = {
                        Text("${lang.nativeName} (${lang.englishName})")
                    },
                    onClick = {
                        expanded = false
                        onSelect(lang)
                    },
                )
            }
        }
    }
}

@Composable
private fun TranscriptCard(
    primaryText: String,
    secondaryText: String,
    isEmphasized: Boolean,
    accentColor: Color,
    isSpeaking: Boolean,
    showReplay: Boolean,
    onReplayClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = accentColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isEmphasized) 1.dp else 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = primaryText,
                    style = if (isEmphasized) {
                        MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp)
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (secondaryText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = secondaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showReplay) {
                IconButton(
                    onClick = onReplayClick,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isSpeaking) "Stop playback" else "Replay offline TTS",
                        tint = if (isSpeaking) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveStreamingCard(
    text: String,
    subtext: String,
    containerColor: Color,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (subtext.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MissingPackPromptCard(
    missingLanguages: List<Language>,
    showDismiss: Boolean,
    onOpenLanguageManager: () -> Unit,
    onDismiss: () -> Unit,
) {
    val missingNames = missingLanguages.joinToString(", ") { it.englishName }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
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
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Offline packs needed: $missingNames",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Download once to translate without internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                )
            }
            TextButton(onClick = onOpenLanguageManager) {
                Text("Download")
            }
            if (showDismiss) {
                TextButton(onClick = onDismiss) {
                    Text("Later")
                }
            }
        }
    }
}

@Composable
private fun InlineErrorBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction) {
                Text(
                    text = actionLabel,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun LiveStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/**
 * Fixed-position User-side bottom control dock containing BOTH the User speak button
 * and the Local speak button. Anchored outside the animated split-screen weight column
 * so coordinates remain 100% immobile during 3/4 <-> 1/4 transitions.
 */
@Composable
private fun FixedDualSpeakControlDock(
    uiState: TalkUiState,
    onSpeakDown: (SpeakerSide) -> Unit,
    onSpeakUp: (SpeakerSide) -> Unit,
    onSpeakCancel: (SpeakerSide) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FixedSpeakButton(
                    speaker = SpeakerSide.USER,
                    language = uiState.userLanguage,
                    sideCaption = "YOU · ${uiState.userLanguage.shortBadge}",
                    label = uiState.buttonLabelFor(SpeakerSide.USER),
                    mode = if (uiState.activeCapture.activeSpeaker == SpeakerSide.USER) {
                        uiState.activeCapture.mode
                    } else {
                        RecordingMode.IDLE
                    },
                    audioLevel = if (uiState.activeCapture.activeSpeaker == SpeakerSide.USER) {
                        uiState.activeCapture.audioLevel
                    } else {
                        0f
                    },
                    idleContainerColor = MaterialTheme.colorScheme.primary,
                    activeContainerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onPressDown = { onSpeakDown(SpeakerSide.USER) },
                    onPressUp = { onSpeakUp(SpeakerSide.USER) },
                    onPressCancel = { onSpeakCancel(SpeakerSide.USER) },
                    modifier = Modifier.weight(1f),
                )

                FixedSpeakButton(
                    speaker = SpeakerSide.LOCAL,
                    language = uiState.localLanguage,
                    sideCaption = "LOCAL · ${uiState.localLanguage.shortBadge}",
                    label = uiState.buttonLabelFor(SpeakerSide.LOCAL),
                    mode = if (uiState.activeCapture.activeSpeaker == SpeakerSide.LOCAL) {
                        uiState.activeCapture.mode
                    } else {
                        RecordingMode.IDLE
                    },
                    audioLevel = if (uiState.activeCapture.activeSpeaker == SpeakerSide.LOCAL) {
                        uiState.activeCapture.audioLevel
                    } else {
                        0f
                    },
                    idleContainerColor = MaterialTheme.colorScheme.secondary,
                    activeContainerColor = Color(0xFFD62828),
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    onPressDown = { onSpeakDown(SpeakerSide.LOCAL) },
                    onPressUp = { onSpeakUp(SpeakerSide.LOCAL) },
                    onPressCancel = { onSpeakCancel(SpeakerSide.LOCAL) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FixedSpeakButton(
    speaker: SpeakerSide,
    language: Language,
    sideCaption: String,
    label: String,
    mode: RecordingMode,
    audioLevel: Float,
    idleContainerColor: Color,
    activeContainerColor: Color,
    contentColor: Color,
    onPressDown: () -> Unit,
    onPressUp: () -> Unit,
    onPressCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = mode == RecordingMode.HOLD_TO_TALK || mode == RecordingMode.HANDS_FREE_LOCKED
    val isProcessing = mode == RecordingMode.PROCESSING

    val bgColor by animateColorAsState(
        targetValue = when {
            isActive -> activeContainerColor
            isProcessing -> idleContainerColor.copy(alpha = 0.72f)
            else -> idleContainerColor
        },
        animationSpec = tween(160),
        label = "speakBtnBg_${speaker.name}",
    )

    val pulseScale by animateFloatAsState(
        targetValue = if (isActive) 1.0f + (audioLevel * 0.25f) else 1.0f,
        animationSpec = tween(90),
        label = "micPulse_${speaker.name}",
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        tonalElevation = if (isActive) 8.dp else 2.dp,
        shadowElevation = if (isActive) 6.dp else 2.dp,
        modifier = modifier
            .height(74.dp)
            .clip(RoundedCornerShape(18.dp))
            .speakButtonGesture(
                speaker = speaker,
                onPressDown = onPressDown,
                onPressUp = onPressUp,
                onPressCancel = onPressCancel,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = if (isActive) 0.28f else 0.16f)),
            ) {
                when {
                    isProcessing -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = contentColor,
                    )
                    mode == RecordingMode.HANDS_FREE_LOCKED -> Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = label,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "${language.nativeName} $label",
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sideCaption,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.85f),
                    maxLines = 1,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
