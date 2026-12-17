package com.kozo.parlo.engine.translation

import com.kozo.parlo.domain.model.Language
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Lightweight SentencePiece-compatible tokenizer for HuggingFace NLLB-200 `tokenizer.json`.
 * Parses exact FLORES-200 language token IDs from `added_tokens` and subword vocabulary
 * from `model.vocab`, enabling 100% offline bidirectional encoding/decoding for all 6 languages.
 */
class NllbTokenizer(
    private val pieceToId: Map<String, Int>,
    private val idToPiece: Map<Int, String>,
    private val specialTokenIds: Set<Int>,
    val languageTokenIds: Map<String, Int>,
    val bosTokenId: Int = 0,
    val padTokenId: Int = 1,
    val eosTokenId: Int = 2,
    val unkTokenId: Int = 3,
) {
    private val maxPieceLength: Int = pieceToId.keys.maxOfOrNull { it.length }?.coerceAtMost(32) ?: 16

    fun languageTokenId(language: Language): Int =
        languageTokenIds[language.floresCode]
            ?: throw IllegalStateException("FLORES-200 token ID missing for ${language.floresCode}")

    /**
     * Encodes source text into NLLB-200 encoder input IDs: [src_lang_id, ...subword_ids, eos_id].
     */
    fun encode(text: String, sourceLanguage: Language, maxTokens: Int = 192): LongArray {
        val cleaned = text.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) {
            return longArrayOf(languageTokenId(sourceLanguage).toLong(), eosTokenId.toLong())
        }

        val normalized = SPIECE_UNDERLINE + cleaned.replace(" ", SPIECE_UNDERLINE.toString())
        val ids = ArrayList<Long>(cleaned.length + 4)
        ids.add(languageTokenId(sourceLanguage).toLong())

        var pos = 0
        while (pos < normalized.length && ids.size < maxTokens - 1) {
            var matchedId: Int? = null
            var matchedLen = 0
            val maxLen = minOf(maxPieceLength, normalized.length - pos)
            for (len in maxLen downTo 1) {
                val candidate = normalized.substring(pos, pos + len)
                val id = pieceToId[candidate]
                if (id != null) {
                    matchedId = id
                    matchedLen = len
                    break
                }
            }
            if (matchedId != null) {
                ids.add(matchedId.toLong())
                pos += matchedLen
            } else {
                // Fallback byte/character encoding
                val ch = normalized.substring(pos, pos + 1)
                val charId = pieceToId[ch] ?: unkTokenId
                ids.add(charId.toLong())
                pos += 1
            }
        }

        ids.add(eosTokenId.toLong())
        return ids.toLongArray()
    }

    /**
     * Decodes generated NLLB-200 token IDs back into human-readable text.
     */
    fun decode(tokenIds: List<Int>): String {
        val sb = StringBuilder()
        for (id in tokenIds) {
            if (id == eosTokenId || id == bosTokenId || id == padTokenId || id in specialTokenIds) {
                continue
            }
            val piece = idToPiece[id] ?: continue
            if (piece.startsWith("<") && piece.endsWith(">")) continue
            sb.append(piece)
        }
        return sb.toString()
            .replace(SPIECE_UNDERLINE, ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    companion object {
        const val SPIECE_UNDERLINE: Char = '\u2581'

        fun fromFile(tokenizerJsonFile: File): NllbTokenizer {
            val raw = tokenizerJsonFile.readText(Charsets.UTF_8)
            return fromJsonString(raw)
        }

        fun fromJsonString(rawJson: String): NllbTokenizer {
            val root = Json.parseToJsonElement(rawJson).jsonObject
            val pieceToId = HashMap<String, Int>(260_000)
            val idToPiece = HashMap<Int, String>(260_000)
            val specialIds = HashSet<Int>(256)
            val langTokenIds = HashMap<String, Int>(256)

            val modelObj = root["model"]?.jsonObject
            val vocabElement = modelObj?.get("vocab")
            when (vocabElement) {
                is JsonArray -> {
                    vocabElement.forEachIndexed { idx, entry ->
                        val arr = entry.jsonArray
                        if (arr.isNotEmpty()) {
                            val token = arr[0].jsonPrimitive.content
                            pieceToId[token] = idx
                            idToPiece[idx] = token
                        }
                    }
                }
                is JsonObject -> {
                    for ((token, idElem) in vocabElement) {
                        val id = idElem.jsonPrimitive.intOrNull ?: continue
                        pieceToId[token] = id
                        idToPiece[id] = token
                    }
                }
                else -> Unit
            }

            var bos = 0
            var pad = 1
            var eos = 2
            var unk = 3

            val addedTokens = root["added_tokens"]?.jsonArray
            addedTokens?.forEach { elem ->
                val obj = elem.jsonObject
                val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@forEach
                val content = obj["content"]?.jsonPrimitive?.content ?: return@forEach
                val isSpecial = obj["special"]?.jsonPrimitive?.content == "true"
                idToPiece[id] = content
                if (isSpecial) {
                    specialIds.add(id)
                }
                when (content) {
                    "<s>" -> bos = id
                    "<pad>" -> pad = id
                    "</s>" -> eos = id
                    "<unk>" -> unk = id
                    else -> {
                        if (content.contains('_') && content.length in 7..10) {
                            langTokenIds[content] = id
                        }
                    }
                }
            }

            return NllbTokenizer(
                pieceToId = pieceToId,
                idToPiece = idToPiece,
                specialTokenIds = specialIds,
                languageTokenIds = langTokenIds,
                bosTokenId = bos,
                padTokenId = pad,
                eosTokenId = eos,
                unkTokenId = unk,
            )
        }
    }
}
