package com.kozo.parlo.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PresetPhraseEntity::class,
        InstalledArtifactEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ParloDatabase : RoomDatabase() {
    abstract fun presetPhraseDao(): PresetPhraseDao
    abstract fun installedArtifactDao(): InstalledArtifactDao

    companion object {
        fun build(context: Context): ParloDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ParloDatabase::class.java,
                "parlo.db",
            ).fallbackToDestructiveMigration().build()
    }
}
