package com.kozo.parlo.domain.model

enum class PresetCategory(val displayName: String) {
    GREETINGS("Greetings"),
    DIRECTIONS("Directions"),
    FOOD("Food"),
    SHOPPING("Shopping"),
    EMERGENCY("Emergency"),
    CUSTOM("Custom"),
}

data class PresetPhrase(
    val id: String,
    val category: PresetCategory,
    val sourceLanguage: Language,
    val sourceText: String,
    val translations: Map<Language, String>,
    val isCustom: Boolean = false,
    val createdAtMs: Long = 0L,
) {
    fun textFor(language: Language): String? = translations[language]?.takeIf { it.isNotBlank() }
}
