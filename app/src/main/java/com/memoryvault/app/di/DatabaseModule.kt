package com.memoryvault.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

import com.memoryvault.app.core.data.repository.FileStorageRepositoryImpl
import com.memoryvault.app.core.data.repository.IndexedFolderRepositoryImpl
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.repository.ModelRepositoryImpl
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.IndexedFolderDao
import com.memoryvault.app.core.data.room.MemoryDao
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.data.room.ModelDao
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.IndexedFolderRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.vector.VectorStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE chunks ADD COLUMN embedding TEXT NOT NULL DEFAULT ''")
        }
    }

    // v2 -> v3 dropped the unused chat_messages table (chat history moved into the RAG pipeline).
    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS chat_messages")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE models ADD COLUMN kind TEXT NOT NULL DEFAULT 'LLM'")
        }
    }

    // Opt-in SAF folder auto-indexing: watched folders table + dedup/date columns on memories.
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE memories ADD COLUMN sourceUri TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE memories ADD COLUMN capturedDate INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `indexed_folders` (" +
                    "`uri` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                    "`addedDate` INTEGER NOT NULL, `lastScanDate` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`uri`))",
            )
        }
    }

    // v5 -> v6 switches chunk embeddings from a comma-separated TEXT column to a
    // raw float32 BLOB (smaller, no string-parsing cost). SQLite on minSdk 29
    // devices predates ALTER TABLE DROP COLUMN, so the table is recreated instead.
    // Old embeddings are intentionally not carried over — same "hit Re-index" flow
    // already required when switching embedding models.
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chunks_new` (" +
                    "`id` TEXT NOT NULL, `text` TEXT NOT NULL, `fileId` TEXT NOT NULL, " +
                    "`chunkIndex` INTEGER NOT NULL, `embeddingBlob` BLOB, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL("INSERT INTO chunks_new (id, text, fileId, chunkIndex) SELECT id, text, fileId, chunkIndex FROM chunks")
            db.execSQL("DROP TABLE chunks")
            db.execSQL("ALTER TABLE chunks_new RENAME TO chunks")
        }
    }

    // v6 -> v7: enforcing the sourceUri dedup invariant at the DB layer instead of only
    // at the WorkManager scheduling layer (periodic and manual folder scans use different
    // unique-work names, so that alone can't prevent both racing into insertMemory for the
    // same file). Partial index (empty sourceUri = manual uploads, always allowed to repeat)
    // isn't expressible via Room's @Entity indices, so it's added via raw SQL — both here
    // (upgrade path) and in the onCreate callback below (fresh-install path), since a brand
    // new database is built straight from the annotated entities and never runs this
    // migration at all.
    // OnConflictStrategy.REPLACE on insertMemory already resolves ANY unique-constraint hit,
    // not just the primary key, so a race that slips past the in-app check still collapses
    // to one row at insert time instead of producing a duplicate.
    internal const val SOURCE_URI_UNIQUE_INDEX_SQL =
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_memories_sourceUri` " +
            "ON `memories` (`sourceUri`) WHERE `sourceUri` != ''"

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(SOURCE_URI_UNIQUE_INDEX_SQL)
        }
    }

    // v7 -> v8: embeddings now come from a different model (different dimensions), so old
    // vectors are unusable. Clearing them lets the background re-index rebuild them.
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE chunks SET embeddingBlob = NULL")
        }
    }

    // v8 -> v9: chunks are now embedded together with their item's title, so old vectors are
    // out of date. Clearing them lets the background re-index rebuild them.
    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE chunks SET embeddingBlob = NULL")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MemoryVaultDatabase {
        return Room.databaseBuilder(
            context,
            MemoryVaultDatabase::class.java,
            MemoryVaultDatabase.DATABASE_NAME,
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    db.execSQL(SOURCE_URI_UNIQUE_INDEX_SQL)
                }
            })
            .build()
    }

    @Provides
    fun provideMemoryDao(db: MemoryVaultDatabase): MemoryDao = db.memoryDao()

    @Provides
    fun provideChunkDao(db: MemoryVaultDatabase): ChunkDao = db.chunkDao()

    @Provides
    fun provideModelDao(db: MemoryVaultDatabase): ModelDao = db.modelDao()

    @Provides
    fun provideIndexedFolderDao(db: MemoryVaultDatabase): IndexedFolderDao = db.indexedFolderDao()

    @Provides
    @Singleton
    fun provideMemoryRepository(
        database: MemoryVaultDatabase,
        memoryDao: MemoryDao,
        chunkDao: ChunkDao,
        vectorStore: VectorStore,
        fileStorageRepository: FileStorageRepository,
    ): MemoryRepository = MemoryRepositoryImpl(database, memoryDao, chunkDao, vectorStore, fileStorageRepository)

    @Provides
    @Singleton
    fun provideModelRepository(
        modelDao: ModelDao,
    ): ModelRepository = ModelRepositoryImpl(modelDao)

    @Provides
    @Singleton
    fun provideFileStorageRepository(
        @ApplicationContext context: Context,
    ): FileStorageRepository = FileStorageRepositoryImpl(context)

    @Provides
    @Singleton
    fun provideIndexedFolderRepository(
        indexedFolderDao: IndexedFolderDao,
    ): IndexedFolderRepository = IndexedFolderRepositoryImpl(indexedFolderDao)
}
