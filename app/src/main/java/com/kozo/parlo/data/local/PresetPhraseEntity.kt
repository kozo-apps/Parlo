package com.kozo.parlo.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "preset_phrases")
data class PresetPhraseEntity(
    @PrimaryKey val id: String,
    val category: String,
    val sourceLanguageCode: String,
    val sourceText: String,
    val translationsJson: String,
    val isCustom: Boolean,
    val createdAtMs: Long,
)

@Dao
interface PresetPhraseDao {
    @Query("SELECT * FROM preset_phrases ORDER BY isCustom DESC, createdAtMs DESC")
    fun observeAll(): Flow<List<PresetPhraseEntity>>

    @Query("SELECT COUNT(*) FROM preset_phrases")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PresetPhraseEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<PresetPhraseEntity>)

    @Query("DELETE FROM preset_phrases WHERE id = :id")
    suspend fun deleteById(id: String)
}
