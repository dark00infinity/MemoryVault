package com.memoryvault.app

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.di.DatabaseModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every database layout the app has ever shipped can be upgraded to the current one, one step at a
 * time and all the way, with the exported schemas as the reference, and the data in it survives.
 * Add a step here with every schema change: this is what makes an update safe for real users.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), MemoryVaultDatabase::class.java)

    private val name = "migration-test.db"

    @Test
    fun every_single_step_produces_the_layout_Room_expects() {
        for (from in 1 until MemoryVaultDatabase.VERSION) {
            helper.createDatabase(name, from).close()
            helper.runMigrationsAndValidate(name, from + 1, true, *DatabaseModule.MIGRATIONS).close()
            InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(name)
        }
    }

    @Test
    fun the_whole_chain_from_the_first_version_reaches_the_current_one() {
        helper.createDatabase(name, 1).close()
        helper.runMigrationsAndValidate(name, MemoryVaultDatabase.VERSION, true, *DatabaseModule.MIGRATIONS).close()
    }

    @Test
    fun saved_items_and_their_vectors_survive_the_upgrade_to_versioned_embeddings() {
        helper.createDatabase(name, 9).use { db ->
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','note','','','','','READY','TEXT','','',1)",
            )
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob) VALUES ('gemma','one','m1',0, randomblob(3072))")
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob) VALUES ('use','two','m1',1, randomblob(400))")
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob) VALUES ('none','three','m1',2, NULL)")
        }
        helper.runMigrationsAndValidate(name, 10, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM memories").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT id, embeddingModel, length(embeddingBlob) FROM chunks ORDER BY id").use { c ->
                val rows = buildMap {
                    while (c.moveToNext()) put(c.getString(0), c.getString(1) to if (c.isNull(2)) -1 else c.getInt(2))
                }
                assertEquals("embeddinggemma-300m-int4-p1" to 3072, rows["gemma"])
                assertEquals("use-100-v1" to 400, rows["use"])
                assertEquals("" to -1, rows["none"])
            }
        }
    }

    @Test
    fun a_database_made_by_an_earlier_build_with_the_raw_partial_index_upgrades_cleanly() {
        // Builds up to version 10 created a partial unique index by hand; Room's schema check cannot account for it.
        helper.createDatabase(name, 10).use { db ->
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_memories_sourceUri` ON `memories` (`sourceUri`) WHERE `sourceUri` != ''")
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','note','','','','','READY','TEXT','','content://x/1',1)",
            )
        }
        helper.runMigrationsAndValidate(name, 11, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM memories").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            // the one-memory-per-source rule still holds: the newer insert replaces the older
            db.execSQL(
                "INSERT OR REPLACE INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('m2','b.txt','b',2,2,'text/plain',1,'','newer','','','','','READY','TEXT','','content://x/1',2)",
            )
            db.query("SELECT id FROM memories WHERE sourceUri = 'content://x/1'").use {
                assertEquals(1, it.count)
                it.moveToFirst()
                assertEquals("m2", it.getString(0))
            }
            // manual uploads (empty source) may repeat
            repeat(2) { i ->
                db.execSQL(
                    "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                        "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                        "VALUES ('manual$i','c.txt','c',3,3,'text/plain',1,'','','','','','','READY','TEXT','','',3)",
                )
            }
            db.query("SELECT COUNT(*) FROM memories WHERE sourceUri = ''").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
        }
    }

    @Test
    fun upgrading_to_the_dates_table_keeps_every_chunk_and_starts_the_dates_empty() {
        helper.createDatabase(name, 11).use { db ->
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','','','','','','READY','TEXT','','',1)",
            )
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob, embeddingModel) VALUES ('c1','due 5 December 2026','m1',0, NULL, '')")
        }
        helper.runMigrationsAndValidate(name, 12, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM chunks").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM chunk_dates").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
            db.execSQL("INSERT INTO chunk_dates (chunkId, day) VALUES ('c1', 1000)")
            // dates go with their chunk
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("DELETE FROM chunks WHERE id = 'c1'")
            db.query("SELECT COUNT(*) FROM chunk_dates").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        }
    }

    @Test
    fun upgrading_to_full_text_search_indexes_the_existing_text_and_keeps_it_in_step() {
        helper.createDatabase(name, 12).use { db ->
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('m1','policy.txt','Insurance','1','1','text/plain',1,'','call Rao','','','','','READY','TEXT','','',1)",
            )
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob, embeddingModel) VALUES ('c1','Health insurance premium due','m1',0, NULL, '')")
        }
        helper.runMigrationsAndValidate(name, 13, true, *DatabaseModule.MIGRATIONS).use { db ->
            fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
            // What was saved before the upgrade is searchable straight away.
            assertEquals(1, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"insurance\"'"))
            assertEquals(1, count("SELECT COUNT(*) FROM memories_fts WHERE memories_fts MATCH '\"rao\"'"))
            // Prefix matching works, and a word never matches inside another word.
            assertEquals(1, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"premi*\"'"))
            assertEquals(0, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"sura\"'"))

            // The tables follow the data: insert, update and delete are mirrored by the triggers.
            db.execSQL("INSERT INTO chunks (id, text, fileId, chunkIndex, embeddingBlob, embeddingModel) VALUES ('c2','passport renewal','m1',1, NULL, '')")
            assertEquals(1, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"passport\"'"))
            db.execSQL("UPDATE chunks SET text = 'visa application' WHERE id = 'c2'")
            assertEquals(0, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"passport\"'"))
            assertEquals(1, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"visa\"'"))
            db.execSQL("DELETE FROM chunks WHERE id = 'c1'")
            assertEquals(0, count("SELECT COUNT(*) FROM chunks_fts WHERE chunks_fts MATCH '\"insurance\"'"))
            db.execSQL("UPDATE memories SET userNote = 'call Sharma' WHERE id = 'm1'")
            assertEquals(0, count("SELECT COUNT(*) FROM memories_fts WHERE memories_fts MATCH '\"rao\"'"))
            assertEquals(1, count("SELECT COUNT(*) FROM memories_fts WHERE memories_fts MATCH '\"sharma\"'"))
        }
    }

    @Test
    fun upgrading_to_origins_marks_watched_folder_files_and_keeps_everything_else_as_added_by_the_person() {
        helper.createDatabase(name, 13).use { db ->
            fun insert(id: String, sourceUri: String) = db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate) " +
                    "VALUES ('$id','$id.txt','$id',1,1,'text/plain',1,'','','','','','','READY','TEXT','','$sourceUri',1)",
            )
            insert("mine", "")
            insert("scanned", "content://tree/Screenshots/doc/1")
        }
        helper.runMigrationsAndValidate(name, 14, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT id, origin, chunkerVersion FROM memories ORDER BY id").use { c ->
                val rows = buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1) to c.getInt(2)) }
                assertEquals("CAPTURED" to 1, rows["mine"])
                assertEquals("AUTO_IMPORTED" to 1, rows["scanned"])
            }
        }
    }

    @Test
    fun upgrading_to_answer_reports_adds_an_empty_table_and_keeps_the_items() {
        helper.createDatabase(name, 14).use { db ->
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate, origin, chunkerVersion) " +
                    "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','keep me','','','','','READY','TEXT','','',1,'CAPTURED',1)",
            )
        }
        helper.runMigrationsAndValidate(name, 15, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM memories").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM answer_reports").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
            db.execSQL("INSERT INTO answer_reports VALUES ('r1','q','a','','WRONG','',1,'1.0')")
            db.query("SELECT COUNT(*) FROM answer_reports").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        }
    }

    @Test
    fun upgrading_to_the_fact_ledger_adds_an_empty_table_that_follows_its_item() {
        helper.createDatabase(name, 15).use { db ->
            db.execSQL(
                "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                    "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate, origin, chunkerVersion) " +
                    "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','keep me','','','','','READY','TEXT','','',1,'CAPTURED',1)",
            )
        }
        helper.runMigrationsAndValidate(name, 16, true, *DatabaseModule.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM memories").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM facts").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("INSERT INTO facts VALUES ('f1','m1','','due_date','bill','20 Sep 2026',0,11,1,1,NULL,NULL,1)")
            db.query("SELECT COUNT(*) FROM facts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.execSQL("DELETE FROM memories WHERE id = 'm1'")
            db.query("SELECT COUNT(*) FROM facts").use { it.moveToFirst(); assertEquals("the fact goes with its item", 0, it.getInt(0)) }
        }
    }

    @Test
    fun the_schema_for_the_current_version_has_been_exported() {
        // Fails if the version was raised without exporting (building the project) and committing the schema.
        helper.createDatabase(name, MemoryVaultDatabase.VERSION).close()
        assertTrue(InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(name))
    }
}
