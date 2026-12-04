package com.hoshina.days

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(indices = [Index(value = ["source", "externalId"], unique = true)])
data class ImportRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    val externalId: String,
    val day: Long,
    val cents: Long,
    val income: Boolean,
    val suggestedCategory: String = "其他",
    val title: String,
    val detail: String = "",
    val state: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis(),
    val entryId: Long? = null
)

@Dao
abstract class ImportDao {
    @Query("SELECT * FROM ImportRecord WHERE state = 'PENDING' ORDER BY createdAt DESC, id DESC")
    abstract fun pending(): kotlinx.coroutines.flow.Flow<List<ImportRecord>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(records: List<ImportRecord>): List<Long>

    @Query("SELECT * FROM ImportRecord WHERE state = 'PENDING' AND (:id IS NULL OR id = :id)")
    protected abstract suspend fun findPending(id: Long?): List<ImportRecord>

    @Insert protected abstract suspend fun addEntry(entry: Entry): Long

    @Query("UPDATE ImportRecord SET state = 'CONFIRMED', entryId = :entryId WHERE id = :id")
    protected abstract suspend fun markConfirmed(id: Long, entryId: Long)

    @Query("UPDATE ImportRecord SET state = 'DISCARDED' WHERE id = :id AND state = 'PENDING'")
    abstract suspend fun discard(id: Long)

    @Query("SELECT id FROM AssetAccount WHERE kind = :kind ORDER BY sortOrder, id LIMIT 1")
    protected abstract suspend fun accountFor(kind: String): Long?

    @Transaction
    open suspend fun confirm(id: Long? = null) {
        for (record in findPending(id)) {
            val entryId = addEntry(Entry(day = record.day, cents = record.cents,
                income = record.income, category = record.suggestedCategory, note = record.title,
                accountId = accountFor(record.source)))
            markConfirmed(record.id, entryId)
        }
    }
}

internal val migration2To3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Entry ADD COLUMN adjustment INTEGER NOT NULL DEFAULT 0")
    }
}

internal val migration1To2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE ImportRecord (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, source TEXT NOT NULL,
                externalId TEXT NOT NULL, day INTEGER NOT NULL, cents INTEGER NOT NULL,
                income INTEGER NOT NULL, suggestedCategory TEXT NOT NULL, title TEXT NOT NULL,
                detail TEXT NOT NULL, state TEXT NOT NULL, createdAt INTEGER NOT NULL, entryId INTEGER
            )
        """.trimIndent())
        db.execSQL("CREATE UNIQUE INDEX index_ImportRecord_source_externalId ON ImportRecord (source, externalId)")
    }
}

internal object JournalStore {
    private var database: JournalDatabase? = null
    private var application: Context? = null

    @Synchronized
    fun get(context: Context): JournalDatabase {
        val app = context.applicationContext
        if (application !== app) {
            database = Room.databaseBuilder(app, JournalDatabase::class.java, "hoshina.db")
                .addMigrations(migration1To2, migration2To3, migration3To4)
                .addCallback(assetDefaults).build()
            application = app
        }
        return checkNotNull(database)
    }
}
