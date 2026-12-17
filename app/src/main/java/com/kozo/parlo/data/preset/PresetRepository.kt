package com.kozo.parlo.data.preset

import com.kozo.parlo.data.local.PresetPhraseDao
import com.kozo.parlo.data.local.PresetPhraseEntity
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.PresetCategory
import com.kozo.parlo.domain.model.PresetPhrase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

interface PresetRepository {
    val phrases: Flow<List<PresetPhrase>>
    suspend fun seedBuiltInIfNeeded()
    suspend fun addCustomPhrase(
        category: PresetCategory,
        sourceLanguage: Language,
        sourceText: String,
        translations: Map<Language, String>,
    ): PresetPhrase

    suspend fun updatePhrase(phrase: PresetPhrase)
    suspend fun deletePhrase(id: String)
}

class RoomPresetRepository(
    private val dao: PresetPhraseDao,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : PresetRepository {

    override val phrases: Flow<List<PresetPhrase>> = dao.observeAll().map { entities ->
        entities.map { it.toDomain(json) }
    }

    override suspend fun seedBuiltInIfNeeded() {
        if (dao.count() == 0) {
            dao.insertAllIgnore(BuiltInPresets.phrases.map { it.toEntity(json) })
        }
    }

    override suspend fun addCustomPhrase(
        category: PresetCategory,
        sourceLanguage: Language,
        sourceText: String,
        translations: Map<Language, String>,
    ): PresetPhrase {
        val mergedTranslations = translations.toMutableMap().apply {
            put(sourceLanguage, sourceText.trim())
        }
        val phrase = PresetPhrase(
            id = "custom_${UUID.randomUUID()}",
            category = category,
            sourceLanguage = sourceLanguage,
            sourceText = sourceText.trim(),
            translations = mergedTranslations,
            isCustom = true,
            createdAtMs = System.currentTimeMillis(),
        )
        dao.upsert(phrase.toEntity(json))
        return phrase
    }

    override suspend fun updatePhrase(phrase: PresetPhrase) {
        dao.upsert(phrase.toEntity(json))
    }

    override suspend fun deletePhrase(id: String) {
        dao.deleteById(id)
    }
}

private fun PresetPhrase.toEntity(json: Json): PresetPhraseEntity {
    val mapByCode = translations.entries.associate { (lang, text) -> lang.code to text }
    return PresetPhraseEntity(
        id = id,
        category = category.name,
        sourceLanguageCode = sourceLanguage.code,
        sourceText = sourceText,
        translationsJson = json.encodeToString(mapByCode),
        isCustom = isCustom,
        createdAtMs = createdAtMs,
    )
}

private fun PresetPhraseEntity.toDomain(json: Json): PresetPhrase {
    val decoded = runCatching {
        json.decodeFromString<Map<String, String>>(translationsJson)
    }.getOrDefault(emptyMap())
    val byLang = decoded.mapNotNull { (code, text) ->
        Language.fromCode(code)?.let { it to text }
    }.toMap()
    val parsedCategory = runCatching { PresetCategory.valueOf(category) }
        .getOrDefault(PresetCategory.CUSTOM)
    return PresetPhrase(
        id = id,
        category = parsedCategory,
        sourceLanguage = Language.fromCodeOrDefault(sourceLanguageCode, Language.ENGLISH),
        sourceText = sourceText,
        translations = byLang,
        isCustom = isCustom,
        createdAtMs = createdAtMs,
    )
}
