package com.erthi.amanah

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.di.MIGRATION_1_2
import com.erthi.amanah.data.di.MIGRATION_2_3
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Exercises the production migrations from checked-in historical table definitions. */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseNames = mutableListOf<String>()

    @After
    fun deleteDatabases() {
        databaseNames.forEach { context.deleteDatabase(it) }
    }

    private fun createHistoricalDatabase(name: String, version: Int, seed: (SQLiteDatabase) -> Unit = {}) {
        databaseNames.add(name)
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (number in 1..version) {
                val sql = InstrumentationRegistry.getInstrumentation().context.assets
                    .open("migrations/$number.sql").bufferedReader().use { it.readText() }
                sql.lineSequence().filterNot { it.startsWith("--") }.joinToString("\n")
                    .split(';').map(String::trim).filter(String::isNotEmpty).forEach { db.execSQL(it) }
            }
            seed(db)
            db.version = version
        }
    }

    private fun schema(db: SupportSQLiteDatabase): Map<String, List<List<String?>>> {
        val tables = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        return tables.associateWith { name ->
            db.query("PRAGMA table_info(`$name`)").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add((0 until cursor.columnCount).map { cursor.getString(it) })
                }
            }
        }
    }

    private fun openAtVersion2(name: String): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("Historical fixture missing")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(1, oldVersion)
                        assertEquals(2, newVersion)
                        MIGRATION_1_2.migrate(db)
                    }
                },
            ).build(),
        )

    private fun openAtCurrentVersion(name: String, verify: (SupportSQLiteDatabase) -> Unit) {
        val database = Room.databaseBuilder(context, ErthiDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        try {
            // Opening through Room validates the migrated schema against the generated implementation.
            verify(database.openHelper.writableDatabase)
        } finally {
            database.close()
        }
    }

    // ── V1 → V2 ──────────────────────────────────────────────────────────────

    @Test
    fun migrate1To2_allV1TablesPreservedAndVaultItemsCreated() {
        val name = "migration-1-2-${UUID.randomUUID()}"
        createHistoricalDatabase(name, 1) { db ->
            db.execSQL("INSERT INTO wills (title, content, isDraft, legalDisclaimer, createdAt, updatedAt) VALUES ('My Will', 'Body text', 0, 1, 1000, 2000)")
            db.execSQL("INSERT INTO documents (title, category, filePath, mimeType, notes, createdAt, updatedAt) VALUES ('Passport', 'personal', '/data/app/passport.wasi_doc', 'application/pdf', '', 1000, 2000)")
            db.execSQL("INSERT INTO beneficiaries (fullName, relation, phone, email, nationalId, isEmergencyContact, emergencyPriority, canAccessWill, notes, createdAt, updatedAt) VALUES ('Ahmad', 'son', '+966500000001', 'a@a.com', '', 0, 0, 1, '', 1000, 2000)")
        }
        val expectedName = "migration-v2-expected-${UUID.randomUUID()}"
        createHistoricalDatabase(expectedName, 2)
        val expected = openAtVersion2(expectedName).use { schema(it.writableDatabase) }
        openAtVersion2(name).use { migrating ->
            val db = migrating.writableDatabase
            assertEquals(expected, schema(db))
            assertEquals(2, db.version)
            // Wills preserved.
            val willsCursor = db.query("SELECT title FROM wills")
            assertEquals(1, willsCursor.count)
            willsCursor.moveToFirst()
            assertEquals("My Will", willsCursor.getString(0))
            willsCursor.close()
            // Documents preserved.
            val docsCursor = db.query("SELECT title FROM documents")
            assertEquals(1, docsCursor.count)
            docsCursor.close()
            // Beneficiaries preserved.
            val benCursor = db.query("SELECT fullName FROM beneficiaries")
            assertEquals(1, benCursor.count)
            benCursor.close()
            // vault_items table was added.
            val tblCursor = db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='vault_items'"
            )
            assertEquals(1, tblCursor.count)
            tblCursor.close()
        }
    }

    // ── V2 → V3 ──────────────────────────────────────────────────────────────

    @Test
    fun migrate2To3_vaultItemsPreservedAndRestoreJournalCreated() {
        val name = "migration-2-3-${UUID.randomUUID()}"
        createHistoricalDatabase(name, 2) { db ->
            db.execSQL("INSERT INTO wills (title, content, isDraft, legalDisclaimer, createdAt, updatedAt) VALUES ('V2 Will', 'Content', 0, 1, 1000, 2000)")
            db.execSQL(
                "INSERT INTO vault_items (serviceName, category, password, createdAt, updatedAt) " +
                    "VALUES ('Google', 'email', 'encrypted_pass', 1000, 2000)"
            )
        }
        openAtCurrentVersion(name) { db ->
            // Wills preserved.
            val wCursor = db.query("SELECT title FROM wills")
            assertEquals(1, wCursor.count)
            wCursor.close()
            // vault_items preserved.
            val vCursor = db.query("SELECT serviceName FROM vault_items")
            assertEquals(1, vCursor.count)
            vCursor.moveToFirst()
            assertEquals("Google", vCursor.getString(0))
            vCursor.close()
            // restore_journal was added.
            val jCursor = db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='restore_journal'"
            )
            assertEquals(1, jCursor.count)
            jCursor.close()
            // restore_journal is empty after a fresh migration.
            val emptyCursor = db.query("SELECT * FROM restore_journal")
            assertEquals(0, emptyCursor.count)
            emptyCursor.close()
        }
    }

    // ── V1 → V3 (both migrations in one shot) ────────────────────────────────

    @Test
    fun migrate1To3_allV1DataPreservedBothNewTablesCreated() {
        val name = "migration-1-3-${UUID.randomUUID()}"
        createHistoricalDatabase(name, 1) { db ->
            db.execSQL("INSERT INTO wills (title, content, isDraft, legalDisclaimer, createdAt, updatedAt) VALUES ('Direct V1 Will', 'V1 content', 0, 1, 1000, 2000)")
            db.execSQL("INSERT INTO documents (title, category, filePath, mimeType, notes, createdAt, updatedAt) VALUES ('V1 Doc', 'official', '/data/doc.wasi_doc', 'application/pdf', 'notes', 1000, 2000)")
            db.execSQL("INSERT INTO debts (direction, personName, amount, currency, description, evidence, status, createdAt, updatedAt) VALUES ('owed_by_me', 'Khalid', 500.0, 'SAR', 'Car loan', '', 'pending', 1000, 2000)")
            db.execSQL("INSERT INTO assets (type, name, description, currency, location, accountReference, notes, createdAt, updatedAt) VALUES ('real_estate', 'House', 'Family home', 'SAR', 'Riyadh', '', '', 1000, 2000)")
        }
        openAtCurrentVersion(name) { db ->
            // All V1 tables preserved.
            db.query("SELECT title FROM wills").use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("Direct V1 Will", c.getString(0))
            }
            db.query("SELECT title FROM documents").use { c -> assertEquals(1, c.count) }
            db.query("SELECT personName FROM debts").use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("Khalid", c.getString(0))
            }
            db.query("SELECT name FROM assets").use { c -> assertEquals(1, c.count) }
            // Both new tables exist.
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='vault_items'").use {
                assertEquals("vault_items table must exist after v1→v3 migration", 1, it.count)
            }
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='restore_journal'").use {
                assertEquals("restore_journal table must exist after v1→v3 migration", 1, it.count)
            }
            // Final version is 3.
            assertEquals(3, db.version)
        }
    }
}
