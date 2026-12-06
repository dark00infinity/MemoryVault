package com.memoryvault.app.di

import android.content.Context
import android.os.Build
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.util.Log
import com.memoryvault.app.core.data.room.DatabaseEncryption
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.CorruptFiles
import com.memoryvault.app.core.data.room.EncryptedOpenHelperFactory
import com.memoryvault.app.core.data.room.KeyUnavailableException
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import com.memoryvault.app.core.data.room.KeepCorruptFilesFactory

import com.memoryvault.app.core.data.repository.FileStorageRepositoryImpl
import com.memoryvault.app.core.data.repository.IndexedFolderRepositoryImpl
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.repository.ModelRepositoryImpl
import com.memoryvault.app.core.data.room.AnswerReportDao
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

    // One memory per source file: a second insert of the same watched-folder file replaces the
    // first, as it did when this was a partial unique index. A trigger does it because Room checks
    // every index of a table against its exported schema and has no way to declare a partial
    // one, so a raw index made every later upgrade fail validation. The index that makes the
    // lookup fast is declared on the entity instead. Empty sourceUri (manual uploads) may repeat.
    internal const val SOURCE_URI_TRIGGER_SQL =
        "CREATE TRIGGER IF NOT EXISTS `memories_one_per_source` BEFORE INSERT ON `memories` " +
            "WHEN NEW.`sourceUri` != '' " +
            "BEGIN DELETE FROM `memories` WHERE `sourceUri` = NEW.`sourceUri` AND `id` != NEW.`id`; END"

    // v6 -> v7 used to add a partial unique index on sourceUri. That index is now a trigger plus an
    // ordinary index (see MIGRATION_10_11), so this step does nothing: a database that went through the old
    // step is fixed in 10 -> 11, and one that did not never gets the index.
    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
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

    // v9 -> v10: every vector now records which embedding model made it (and its prompt format).
    // Vectors of 3,072 bytes (768 floats) came from EmbeddingGemma, anything else from the bundled
    // encoder; rows without a vector stay empty.
    private val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE chunks ADD COLUMN embeddingModel TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "UPDATE chunks SET embeddingModel = CASE WHEN length(embeddingBlob) = 3072 " +
                    "THEN 'embeddinggemma-300m-int4-p1' ELSE 'use-100-v1' END WHERE embeddingBlob IS NOT NULL",
            )
        }
    }

    /** Every step from the first version to the current one, in order. Tests run the whole chain. */
    internal val MIGRATIONS: Array<Migration>
        get() = arrayOf(
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
        MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
    )

    /** The saved items are encrypted with a key kept in the Android Keystore (see [DatabaseKey]). */
    internal fun build(context: Context, name: String): MemoryVaultDatabase {
        return Room.databaseBuilder(context, MemoryVaultDatabase::class.java, name)
            .openHelperFactory(openHelperFactory(context))
            .addMigrations(*MIGRATIONS)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    db.execSQL(SOURCE_URI_TRIGGER_SQL)
                }

                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    // A REPLACE insert deletes the row it replaces without firing delete triggers unless this is on, which would
                    // leave the full-text index pointing at text that is gone.
                    db.execSQL("PRAGMA recursive_triggers = ON")
                }
            })
            .build()
    }

    // v10 -> v11: the sourceUri rule moves from a raw partial unique index (which Room's schema
    // check cannot account for) to an ordinary index plus a trigger. Existing rows are unchanged.
    private val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP INDEX IF EXISTS `index_memories_sourceUri`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_memories_sourceUri` ON `memories` (`sourceUri`)")
            db.execSQL(SOURCE_URI_TRIGGER_SQL)
        }
    }

    /**
     * Unit tests run on a computer, where neither the Android Keystore nor the SQLCipher native
     * library exists, so they use the plain file. On a phone this is always false.
     */
    private val onTestJvm: Boolean get() = Build.FINGERPRINT == "robolectric"

    private fun openHelperFactory(context: Context): SupportSQLiteOpenHelper.Factory {
        if (onTestJvm) return KeepCorruptFilesFactory(context)
        DatabaseEncryption.load()
        return EncryptedOpenHelperFactory(context, DatabaseKey.appPassphrase(context))
    }

    // v11 -> v12: the dates written in each chunk's text, so "which bills are due this week" can find them. The table
    // starts empty; the background re-index reads the text of items saved earlier and fills it in.
    private val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chunk_dates` (`chunkId` TEXT NOT NULL, `day` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`chunkId`, `day`), FOREIGN KEY(`chunkId`) REFERENCES `chunks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chunk_dates_day` ON `chunk_dates` (`day`)")
        }
    }

    // v15 -> v16: the fact ledger (see FactEntity). Starts empty; the background re-index fills it in.
    internal val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `facts` (`id` TEXT NOT NULL, `memoryId` TEXT NOT NULL, `chunkId` TEXT NOT NULL, `role` TEXT NOT NULL, " +
                    "`docType` TEXT NOT NULL, `valueText` TEXT NOT NULL, `start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `normalized` INTEGER, " +
                    "`validFrom` INTEGER NOT NULL, `validTo` INTEGER, `supersededBy` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`memoryId`) REFERENCES `memories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_facts_memoryId` ON `facts` (`memoryId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_facts_docType_role` ON `facts` (`docType`, `role`)")
        }
    }

    // v14 -> v15: reports of wrong answers, kept until the person sends them (see AnswerReports).
    internal val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `answer_reports` (`id` TEXT NOT NULL, `question` TEXT NOT NULL, `answer` TEXT NOT NULL, " +
                    "`sourceIds` TEXT NOT NULL, `reason` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`appVersion` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
        }
    }

    // v13 -> v14: where each item came from, and which chunker made its chunks. Files that came from a watched folder are
    // recognised by their source address; everything else already there was added by the person.
    internal val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `memories` ADD COLUMN `origin` TEXT NOT NULL DEFAULT 'CAPTURED'")
            db.execSQL("ALTER TABLE `memories` ADD COLUMN `chunkerVersion` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("UPDATE `memories` SET `origin` = 'AUTO_IMPORTED' WHERE `sourceUri` != ''")
        }
    }

    // v12 -> v13: full-text indexes for keyword search (see ChunkFtsEntity, MemoryFtsEntity), with the same tables and
    // content-sync triggers Room makes for a new database, filled from the rows already there.
    internal val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `chunks_fts` USING FTS4(`text` TEXT NOT NULL, tokenize=unicode61, content=`chunks`)")
            ftsSyncTriggers("chunks_fts", "chunks", listOf("text")).forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO `chunks_fts`(`chunks_fts`) VALUES ('rebuild')")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `memories_fts` USING FTS4(`filename` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`tags` TEXT NOT NULL, `userNote` TEXT NOT NULL, `ocrText` TEXT NOT NULL, `extractedText` TEXT NOT NULL, " +
                    "tokenize=unicode61, content=`memories`)",
            )
            ftsSyncTriggers("memories_fts", "memories", listOf("filename", "title", "tags", "userNote", "ocrText", "extractedText"))
                .forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO `memories_fts`(`memories_fts`) VALUES ('rebuild')")
        }
    }

    /** The four triggers Room creates to keep an external-content FTS table in step with its content table. */
    internal fun ftsSyncTriggers(fts: String, content: String, columns: List<String>): List<String> {
        val names = columns.joinToString(", ") { "`$it`" }
        val values = columns.joinToString(", ") { "NEW.`$it`" }
        val delete = "DELETE FROM `$fts` WHERE `docid`=OLD.`rowid`;"
        val insert = "INSERT INTO `$fts`(`docid`, $names) VALUES (NEW.`rowid`, $values);"
        return listOf(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_${fts}_BEFORE_UPDATE BEFORE UPDATE ON `$content` BEGIN $delete END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_${fts}_BEFORE_DELETE BEFORE DELETE ON `$content` BEGIN $delete END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_${fts}_AFTER_UPDATE AFTER UPDATE ON `$content` BEGIN $insert END",
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_${fts}_AFTER_INSERT AFTER INSERT ON `$content` BEGIN $insert END",
        )
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MemoryVaultDatabase =
        openSafely(context, MemoryVaultDatabase.DATABASE_NAME)

    /**
     * Opens the database, upgrading it if the app update changed its layout. The file is copied
     * aside first; if the upgrade fails the copy is put back and the app runs on a temporary empty
     * database (with a message on the home screen) so the person's items stay exactly as they
     * were until a fixed update can upgrade them. Nothing is ever deleted.
     */
    internal fun openSafely(
        context: Context,
        name: String,
        builder: (Context, String) -> MemoryVaultDatabase = { c, n -> build(c, n) },
    ): MemoryVaultDatabase {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        // First of all: an interrupted encryption leaves no file under the database's name until this puts one back.
        DatabaseEncryption.recoverInterrupted(context, name)
        if (!context.getDatabasePath(name).exists() && DatabaseSafety.unacknowledgedCopies(context, name).isNotEmpty()) {
            // The earlier file was set aside and nothing has taken its place: say so, and let the person decide (Home screen).
            DatabaseSafety.recordFailure(context, "Your saved items could not be opened. A copy was kept; the vault is read-only until you start a new one.")
            DatabaseSafety.runningOnRecovery = true
            return temporary(context)
        }
        val upgradedFrom = if (onTestJvm) {
            DatabaseSafety.snapshotIfUpgrading(context, name, MemoryVaultDatabase.VERSION)
        } else {
            val passphrase = try {
                DatabaseKey.appPassphrase(context)
            } catch (e: KeyUnavailableException) {
                // The Keystore did not answer. The key and the database are left exactly as they are; the app runs on a
                // temporary database for now and the next start tries again.
                Log.e("DatabaseModule", "The database key could not be read", e)
                DatabaseSafety.recordFailure(context, "Your saved items could not be opened this time because the phone's key store did not respond. Nothing was changed. Close and reopen the app to try again.")
                DatabaseSafety.runningOnRecovery = true
                return temporary(context)
            }
            // A database from a build before encryption is converted first; if that fails it stays as it
            // was and the failure is shown, the same as a failed upgrade.
            try {
                DatabaseEncryption.encryptIfPlaintext(context, name, passphrase)
            } catch (e: Exception) {
                Log.e("DatabaseModule", "The database could not be encrypted", e)
                DatabaseSafety.recordFailure(context, "Encrypting the saved items failed: ${e.message ?: e.javaClass.simpleName}")
                DatabaseSafety.runningOnRecovery = true
                return build(context, MemoryVaultDatabase.RECOVERY_DATABASE_NAME)
            }
            DatabaseSafety.snapshotIfUpgrading(context, name, MemoryVaultDatabase.VERSION) { DatabaseEncryption.storedVersion(it, passphrase) }
        }
        val database = builder(context, name)
        return try {
            // Runs any upgrade now, not at the first query. Android quietly falls back to a read-only
            // database when it cannot open one for writing (and then skips the upgrade), so that
            // counts as a failure too, not as success.
            val opened = database.openHelper.writableDatabase
            check(!opened.isReadOnly) { "The database could only be opened read-only" }
            check(opened.version == MemoryVaultDatabase.VERSION) { "The database is at version ${opened.version}, not ${MemoryVaultDatabase.VERSION}" }
            if (upgradedFrom != null) DatabaseSafety.clearFailure(context)
            DatabaseSafety.noteCleanStart(context, name)
            // Debug builds only: how long the key, the upgrade checks and the open took (a raw key skips the key derivation).
            if (com.memoryvault.app.BuildConfig.DEBUG) {
                Log.i("DatabaseModule", "database '$name' opened in ${android.os.SystemClock.elapsedRealtime() - startedAt} ms")
            }
            database
        } catch (e: Exception) {
            runCatching { database.close() }
            Log.e("DatabaseModule", "The saved items could not be opened", e)
            DatabaseSafety.recordFailure(context, e.message ?: e.javaClass.simpleName)
            DatabaseSafety.runningOnRecovery = true
            if (upgradedFrom != null) {
                DatabaseSafety.restoreSnapshot(context, name)
            } else if (generateSequence<Throwable>(e) { it.cause }.any { it is SQLiteNotADatabaseException }) {
                // Damaged, or encrypted with a key this phone no longer has: keep the file under another name
                // so the next start can make a new one, instead of failing on it forever.
                CorruptFiles.setAside(context.getDatabasePath(name).path)
            }
            build(context, MemoryVaultDatabase.RECOVERY_DATABASE_NAME).also { it.openHelper.writableDatabase }
        }
    }

    /**
     * An empty database in memory, for a start on which the real one cannot be opened at all (its key could not be read).
     * Nothing written to it is kept, and nothing on disk is touched.
     */
    internal fun temporary(context: Context): MemoryVaultDatabase =
        Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    db.execSQL(SOURCE_URI_TRIGGER_SQL)
                }
            })
            .build()

    @Provides
    fun provideMemoryDao(db: MemoryVaultDatabase): MemoryDao = db.memoryDao()

    @Provides
    fun provideChunkDao(db: MemoryVaultDatabase): ChunkDao = db.chunkDao()

    @Provides
    fun provideModelDao(db: MemoryVaultDatabase): ModelDao = db.modelDao()

    @Provides
    fun provideIndexedFolderDao(db: MemoryVaultDatabase): IndexedFolderDao = db.indexedFolderDao()

    @Provides
    fun provideAnswerReportDao(db: MemoryVaultDatabase): AnswerReportDao = db.answerReportDao()

    @Provides
    fun provideFactDao(db: MemoryVaultDatabase): com.memoryvault.app.core.data.room.FactDao = db.factDao()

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
