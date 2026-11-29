package com.memoryvault.app.core.data.room

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        MemoryEntity::class,
        ChunkEntity::class,
        ChunkDateEntity::class,
        ChunkFtsEntity::class,
        MemoryFtsEntity::class,
        ModelEntity::class,
        IndexedFolderEntity::class,
        AnswerReportEntity::class,
        FactEntity::class,
    ],
    version = MemoryVaultDatabase.VERSION,
    exportSchema = true,
)
abstract class MemoryVaultDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun chunkDao(): ChunkDao
    abstract fun modelDao(): ModelDao
    abstract fun indexedFolderDao(): IndexedFolderDao
    abstract fun answerReportDao(): AnswerReportDao
    abstract fun factDao(): FactDao

    companion object {
        /** The layout version of the database. Raise it with every schema change and add a migration and a test. */
        const val VERSION = 16

        const val DATABASE_NAME = "memoryvault.db"

        /** Where the app runs, empty, if the real database cannot be opened; the real file is left untouched. */
        const val RECOVERY_DATABASE_NAME = "memoryvault-recovery.db"
    }
}
