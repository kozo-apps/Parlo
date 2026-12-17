package com.kozo.parlo.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "installed_artifacts")
data class InstalledArtifactEntity(
    @PrimaryKey val artifactId: String,
    val componentType: String,
    val localPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val installedAtMs: Long,
)

@Dao
interface InstalledArtifactDao {
    @Query("SELECT * FROM installed_artifacts")
    fun observeAll(): Flow<List<InstalledArtifactEntity>>

    @Query("SELECT * FROM installed_artifacts")
    suspend fun getAll(): List<InstalledArtifactEntity>

    @Query("SELECT * FROM installed_artifacts WHERE artifactId = :artifactId LIMIT 1")
    suspend fun getById(artifactId: String): InstalledArtifactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: InstalledArtifactEntity)

    @Query("DELETE FROM installed_artifacts WHERE artifactId = :artifactId")
    suspend fun deleteById(artifactId: String)
}
