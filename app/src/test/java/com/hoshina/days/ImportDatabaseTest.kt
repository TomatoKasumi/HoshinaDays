package com.hoshina.days

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun accountMetadataEditsEmitFreshSummaries() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java)
            .addCallback(assetDefaults).build()
        try {
            kotlinx.coroutines.withTimeout(5_000) {
                val original = db.assets().accounts().first()
                val renamed = original.copy(name = "备用金")
                val retyped = renamed.copy(kind = AssetKind.OTHER)
                val updates = kotlinx.coroutines.channels.Channel<AssetSummary>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                val job = launch { db.observeAssetSummary().collect { updates.send(it) } }
                try {
                    assertEquals(original, updates.receive().rows.first().account)
                    db.assets().save(renamed)
                    assertEquals(renamed, updates.receive().rows.first().account)
                    db.assets().save(retyped)
                    assertEquals(retyped, updates.receive().rows.first().account)
                } finally { job.cancel() }
            }
        } finally { db.close() }
    }

    @Test fun confirmationAndDiscardAreIdempotent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val imports = db.imports()
            val a = ImportRecord(source = "WECHAT", externalId = "a", day = 10, cents = 101,
                income = false, title = "商户")
            val b = a.copy(externalId = "b")
            val ids = imports.insert(listOf(a, a, b))
            assertEquals(-1L, ids[1])
            assertEquals(2, imports.pending().first().size)
            assertEquals(0, db.journal().entries(0, 30).first().size)
            imports.discard(ids.last())
            assertEquals(listOf(-1L), imports.insert(listOf(b)))
            awaitAll(async { imports.confirm() }, async { imports.confirm(ids.first()) })
            imports.confirm(ids.first())
            assertTrue(imports.pending().first().isEmpty())
            val entries = db.journal().entries(0, 30).first()
            assertEquals(101L, entries.single().cents)
            db.journal().remove(entries.single())
            assertEquals("-101", entries.totals().balance.toString())
            assertEquals(listOf(-1L), imports.insert(listOf(a)))
        } finally { db.close() }
    }

    @Test fun balanceReconcilesAcrossMonthsAndDuplicateRequests() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        try {
            val today = java.time.LocalDate.of(2026, 12, 2)
            val day = today.toEpochDay()
            val dao = db.journal()
            dao.save(Entry(day = day - 35, cents = 1000, income = true, category = "工资", note = ""))
            dao.save(Entry(day = day, cents = 300, income = false, category = "餐饮", note = ""))
            db.imports().insert(listOf(ImportRecord(source = "WECHAT", externalId = "pending",
                day = day, cents = 800, income = true, title = "待确认")))
            assertEquals("700", dao.allEntries().first().totalBalance().toString())
            val desired = parseBalance("9.00")!!
            awaitAll(async { db.reconcile(desired, today) }, async { db.reconcile(desired, today) })
            val positive = dao.allEntries().first().single { it.adjustment }
            assertTrue(positive.income)
            assertEquals(200L, positive.cents)
            db.reconcile(parseBalance("-1.25")!!, today)
            val records = dao.entries(day, day + 1).first()
            assertEquals(1025L, records.single { it.adjustment && !it.income }.cents)
            assertEquals("-125", dao.allEntries().first().totalBalance().toString())
            assertEquals("-300", records.totals().balance.toString())
            db.reconcile(parseBalance("-1.25")!!, today)
            assertEquals(3, dao.entries(day, day + 1).first().size)
        } finally { db.close() }
    }

    @Test fun multipleAccountBalancesAndDeletionAreAtomic() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java)
            .addCallback(assetDefaults).build()
        try {
            val today = java.time.LocalDate.of(2026, 12, 2)
            val accounts = db.assets().accounts()
            assertEquals(listOf("现金", "支付宝", "微信", "银行卡"), accounts.map { it.name })
            val cash = accounts.first()
            val drafts = listOf(
                AssetDraft(cash.id, "钱包", cash.kind, parseBalance("-2.50")!!),
                AssetDraft(accounts[1].id, "支付宝", AssetKind.ALIPAY, parseBalance("3.25")!!),
                AssetDraft(null, "储蓄卡", AssetKind.BANK, parseBalance("10.00")!!)
            )
            db.saveAssets(drafts, emptySet(), today)
            db.saveAssets(drafts.take(2), emptySet(), today)
            val entries = db.journal().allEntries().first()
            assertEquals(2, entries.size)
            assertTrue(entries.all { it.adjustment })
            val snapshot = db.assets().accounts().map { account ->
                AssetSnapshot(account, entries.filter { it.accountId == account.id })
            }
            assertEquals(parseBalance("10.75"), AssetSummary(snapshot, emptyList()).total)
            val error = runCatching {
                db.saveAssets(emptyList(), linkedSetOf(accounts.last().id, cash.id), today)
            }.exceptionOrNull()
            assertTrue(error is BillException)
            assertNotNull(db.assets().find(accounts.last().id))
            val pending = ImportRecord(source = "ALIPAY", externalId = "中文账单", day = today.toEpochDay(),
                cents = 100, income = false, title = "测试商户")
            db.imports().insert(listOf(pending))
            assertEquals(2, db.journal().allEntries().first().size)
            db.imports().confirm()
            assertEquals(accounts[1].id, db.journal().allEntries().first().single { !it.adjustment }.accountId)
        } finally { db.close() }
    }

    @Test fun migrationFromThreeKeepsCalibrationAndImportState() = runBlocking {
        val name = "migration-three.db"
        val day = 10L
        val configuration = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE Plan (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, day INTEGER NOT NULL, title TEXT NOT NULL, minute INTEGER, note TEXT NOT NULL, done INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX index_Plan_day ON Plan(day)")
                    db.execSQL("CREATE TABLE Entry (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, day INTEGER NOT NULL, cents INTEGER NOT NULL, income INTEGER NOT NULL, category TEXT NOT NULL, note TEXT NOT NULL)")
                    db.execSQL("CREATE INDEX index_Entry_day ON Entry(day)")
                    migration1To2.migrate(db)
                    migration2To3.migrate(db)
                    db.execSQL("INSERT INTO Entry VALUES (6, 10, 321, 0, '余额校准', '旧校准', 1)")
                    db.execSQL("INSERT INTO ImportRecord VALUES (2, 'ALIPAY', 'existing', 10, 321, 0, '其他', '旧账单', '', 'CONFIRMED', 0, 6)")
                }
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    error("Unexpected upgrade while preparing the v3 fixture")
            }).build()
        androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(configuration).use {
            assertEquals(3, it.writableDatabase.version)
        }
        val db = Room.databaseBuilder(context, JournalDatabase::class.java, name)
            .addMigrations(migration3To4).build()
        try {
            val entries = db.journal().entries(day, day + 1).first()
            assertNull(entries.single().accountId)
            assertTrue(entries.single().adjustment)
            assertEquals(parseBalance("-3.21"), entries.totalBalance())
            assertEquals(4, db.assets().accounts().size)
            assertEquals(listOf(-1L), db.imports().insert(listOf(
                ImportRecord(source = "ALIPAY", externalId = "existing", day = day,
                    cents = 321, income = false, title = "旧账单")
            )))
        } finally { db.close() }
    }

    @Test fun migrationPreservesBothOriginalTables() = runBlocking {
        val name = "migration.db"
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE Plan (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, day INTEGER NOT NULL, title TEXT NOT NULL, minute INTEGER, note TEXT NOT NULL, done INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX index_Plan_day ON Plan(day)")
            db.execSQL("CREATE TABLE Entry (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, day INTEGER NOT NULL, cents INTEGER NOT NULL, income INTEGER NOT NULL, category TEXT NOT NULL, note TEXT NOT NULL)")
            db.execSQL("CREATE INDEX index_Entry_day ON Entry(day)")
            db.execSQL("INSERT INTO Plan VALUES (5, 10, '读书', NULL, '', 1)")
            db.execSQL("INSERT INTO Entry VALUES (6, 10, 321, 0, '其他', '旧流水')")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, JournalDatabase::class.java, name)
            .addMigrations(migration1To2, migration2To3, migration3To4).build()
        try {
            assertEquals(Plan(5, 10, "读书", null, "", true), db.journal().plans(10).first().single())
            assertEquals(Entry(6, 10, 321, false, "其他", "旧流水"), db.journal().entries(0, 30).first().single())
            assertTrue(db.imports().pending().first().isEmpty())
            assertEquals(4, db.assets().accounts().size)
        } finally { db.close() }
    }
}


