package com.kozo.parlo.presentation.packs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class LanguageManagerUiState(
    val packs: List<LanguagePackStatus> = emptyList(),
    val installedCount: Int = 0,
    val totalInstalledBytes: Long = 0L,
)

class LanguageManagerViewModel(
    private val packManager: LanguagePackManager,
    externalScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    private val orderedLanguages = listOf(
        Language.CHINESE,
        Language.ENGLISH,
        Language.GERMAN,
        Language.JAPANESE,
        Language.THAI,
        Language.MALAY,
    )

    val uiState: StateFlow<LanguageManagerUiState> = combine(
        packManager.packStatuses,
        packManager.totalInstalledBytes,
    ) { statusMap, totalBytes ->
        val ordered = orderedLanguages.mapNotNull { statusMap[it] }
        LanguageManagerUiState(
            packs = ordered,
            installedCount = ordered.count { it.isInstalled },
            totalInstalledBytes = totalBytes,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = LanguageManagerUiState(
            packs = orderedLanguages.mapNotNull { packManager.packStatuses.value[it] },
        ),
    )

    fun download(language: Language) = packManager.downloadPack(language)
    fun retry(language: Language) = packManager.retryPack(language)
    fun cancel(language: Language) = packManager.cancelDownload(language)
    fun delete(language: Language) = packManager.deletePack(language)
    fun refresh() = packManager.refreshInstalledPacks()
}
