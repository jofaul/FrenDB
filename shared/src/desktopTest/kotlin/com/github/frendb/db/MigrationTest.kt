package com.github.frendb.db

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/**
 * Databases created by the Android-only app (schema 1, Room 2) must open in the
 * multiplatform app (schema 2, Room 3) without losing data.
 */
class MigrationTest {

    private val dbFile = createTempDirectory("frendb-migration").resolve(DATABASE_NAME)
    private val driver = BundledSQLiteDriver()

    private val helper = MigrationTestHelper(
        schemaDirectoryPath = Path("schemas"),
        databasePath = dbFile,
        driver = driver,
        databaseClass = AppDatabase::class,
    )

    @Test
    fun version1DataSurvivesTheMigrationToVersion2() = runTest {
        val user = Uuid.random()
        val alice = Uuid.random()
        val school = Uuid.random()
        val bob = Uuid.random()
        val connection = Uuid.random()

        helper.createDatabase(1).use { db ->
            db.execSQL("insert into user (id, name) values ('$user', 'local')")
            db.execSQL("insert into entity_type (name, description) values ('Person', 'A person'), ('School', null)")
            db.execSQL(
                "insert into entity (id, creator_id, name, type, details) values " +
                    "('$alice', '$user', 'Alice', 'Person', 'friend'), " +
                    "('$bob', '$user', 'Bob', 'Person', null), " +
                    "('$school', '$user', 'Riverside', 'School', null)"
            )
            db.execSQL(
                "insert into connection (id, creator_id, entity_a, entity_b, connecting_entity, start_date, end_date, details) " +
                    "values ('$connection', '$user', '$alice', '$bob', '$school', '2010-09-01', null, 'class')"
            )
        }

        // Validates the migrated schema against schemas/.../2.json.
        helper.runMigrationsAndValidate(2).close()

        val database = Room.databaseBuilder<AppDatabase>(name = dbFile.toString())
            .setDriver(driver)
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        try {
            val entities = database.entityDao().getAll()
            assertEquals(setOf("Alice", "Bob", "Riverside"), entities.map { it.name }.toSet())
            assertTrue(entities.all { it.updatedAt == 0L })
            val migrated = database.connectionDao().getAll().single()
            assertEquals(connection, migrated.id)
            assertEquals(kotlinx.datetime.LocalDate(2010, 9, 1), migrated.startDate)
            assertEquals("class", migrated.details)
            assertTrue(database.syncOutboxDao().getAll().isEmpty())
        } finally {
            database.close()
        }
    }
}
