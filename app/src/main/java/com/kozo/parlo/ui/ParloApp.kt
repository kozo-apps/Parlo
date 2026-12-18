package com.kozo.parlo.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kozo.parlo.AppContainer
import com.kozo.parlo.presentation.packs.LanguageManagerViewModel
import com.kozo.parlo.presentation.preset.PresetViewModel
import com.kozo.parlo.presentation.talk.TalkViewModel
import com.kozo.parlo.ui.packs.LanguageManagerScreen
import com.kozo.parlo.ui.preset.PresetScreen
import com.kozo.parlo.ui.talk.TalkScreen

private enum class MainTab(val title: String) {
    TALK("Talk"),
    PRESET("Preset"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParloApp(container: AppContainer) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
    }

    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Foreground service runs regardless; granting shows live notification progress.
    }

    val requestNotificationIfNeeded: () -> Unit = {
        if (!askedNotificationPermission &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val talkViewModel: TalkViewModel = viewModel(
        factory = simpleFactory {
            TalkViewModel(
                settingsRepository = container.settingsRepository,
                packManager = container.packManager,
                audioCaptureSource = container.audioCaptureSource,
                sttEngine = container.sttEngine,
                translationEngine = container.translationEngine,
                ttsEngine = container.ttsEngine,
            )
        },
    )
    val presetViewModel: PresetViewModel = viewModel(
        factory = simpleFactory {
            PresetViewModel(
                presetRepository = container.presetRepository,
                settingsRepository = container.settingsRepository,
                packManager = container.packManager,
                translationEngine = container.translationEngine,
                ttsEngine = container.ttsEngine,
            )
        },
    )
    val languageManagerViewModel: LanguageManagerViewModel = viewModel(
        factory = simpleFactory {
            LanguageManagerViewModel(packManager = container.packManager)
        },
    )

    val talkState by talkViewModel.uiState.collectAsStateWithLifecycle()
    val presetState by presetViewModel.uiState.collectAsStateWithLifecycle()
    val managerState by languageManagerViewModel.uiState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.TALK) }
    var showLanguageManager by rememberSaveable { mutableStateOf(false) }

    if (showLanguageManager) {
        LanguageManagerScreen(
            uiState = managerState,
            onBack = { showLanguageManager = false },
            onDownload = { lang ->
                requestNotificationIfNeeded()
                languageManagerViewModel.download(lang)
            },
            onRetry = { lang ->
                requestNotificationIfNeeded()
                languageManagerViewModel.retry(lang)
            },
            onCancel = languageManagerViewModel::cancel,
            onDelete = languageManagerViewModel::delete,
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Parlo",
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudOff,
                                    contentDescription = "Offline mode",
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            talkViewModel.stopSpeaking()
                            showLanguageManager = true
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = "Language Manager",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Packs (${managerState.installedCount}/6)")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == MainTab.TALK,
                    onClick = {
                        presetViewModel.stopSpeaking()
                        selectedTab = MainTab.TALK
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Talk",
                        )
                    },
                    label = { Text(MainTab.TALK.title) },
                )
                NavigationBarItem(
                    selected = selectedTab == MainTab.PRESET,
                    onClick = {
                        talkViewModel.stopSpeaking()
                        selectedTab = MainTab.PRESET
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Bookmark,
                            contentDescription = "Preset",
                        )
                    },
                    label = { Text(MainTab.PRESET.title) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                MainTab.TALK -> TalkScreen(
                    uiState = talkState,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onOpenLanguageManager = { showLanguageManager = true },
                    onSelectUserLanguage = talkViewModel::selectUserLanguage,
                    onSelectLocalLanguage = talkViewModel::selectLocalLanguage,
                    onSwapLanguages = talkViewModel::swapLanguages,
                    onToggleAutoSpeak = talkViewModel::toggleAutoSpeak,
                    onToggleAccentBoost = talkViewModel::toggleAccentBoost,
                    onDismissFirstRunPrompt = talkViewModel::dismissFirstRunPrompt,
                    onClearError = talkViewModel::clearInlineError,
                    onClearHistory = talkViewModel::clearHistory,
                    onReplayTurn = talkViewModel::replayTurn,
                    onStopSpeaking = talkViewModel::stopSpeaking,
                    onSpeakDown = { side ->
                        if (!hasMicPermission) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        talkViewModel.onSpeakButtonDown(side, hasMicPermission)
                    },
                    onSpeakUp = { side -> talkViewModel.onSpeakButtonUp(side) },
                    onSpeakCancel = { side -> talkViewModel.onSpeakButtonCancel(side) },
                )

                MainTab.PRESET -> PresetScreen(
                    uiState = presetState,
                    onSelectCategory = presetViewModel::selectCategory,
                    onPhraseTapped = presetViewModel::onPhraseTapped,
                    onToggleRotate180 = presetViewModel::toggleRotate180,
                    onReplaySelected = presetViewModel::replaySelected,
                    onStopSpeaking = presetViewModel::stopSpeaking,
                    onDismissSelected = presetViewModel::dismissSelectedCard,
                    onAddCustomPhrase = presetViewModel::addCustomPhrase,
                    onUpdateCustomPhrase = presetViewModel::updateCustomPhrase,
                    onDeletePhrase = presetViewModel::deletePhrase,
                    onOpenLanguageManager = { showLanguageManager = true },
                    onClearMessage = presetViewModel::clearMessage,
                )
            }
        }
    }
}

private inline fun <reified T : ViewModel> simpleFactory(
    crossinline creator: () -> T,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
}
