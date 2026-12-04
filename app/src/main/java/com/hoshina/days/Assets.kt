package com.hoshina.days

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.math.BigInteger
import java.time.LocalDate

enum class AssetKind(val label: String, val icon: String) {
    CASH("现金", "💵"), ALIPAY("支付宝", "▣"), WECHAT("微信", "✦"),
    BANK("银行卡", "💳"), OTHER("其他", "◇")
}

@Entity
data class AssetAccount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: AssetKind,
    val openingCents: Long,
    val sortOrder: Int
)

data class AssetSnapshot(val account: AssetAccount, val entries: List<Entry>)

@Dao
interface AssetDao {
    @Query("SELECT * FROM AssetAccount ORDER BY sortOrder, id")
    suspend fun accounts(): List<AssetAccount>
    @Query("SELECT * FROM AssetAccount WHERE id = :id")
    suspend fun find(id: Long): AssetAccount?
    @Query("SELECT * FROM Entry WHERE accountId = :id")
    suspend fun entries(id: Long): List<Entry>
    @Upsert suspend fun save(account: AssetAccount)
    @Delete suspend fun remove(account: AssetAccount)
}

data class AssetSummary(val rows: List<AssetSnapshot>, val unassigned: List<Entry>) {
    val total = rows.sumOf { it.balance } + unassigned.totalBalance()
}
val AssetSnapshot.balance get() = BigInteger.valueOf(account.openingCents) + entries.totalBalance()
data class AssetDraft(val id: Long?, val name: String, val kind: AssetKind, val actual: BigInteger)

private fun seed(db: SupportSQLiteDatabase) {
    AssetKind.entries.filter { it != AssetKind.OTHER }.forEachIndexed { index, kind ->
        db.execSQL("INSERT OR IGNORE INTO AssetAccount (id,name,kind,openingCents,sortOrder) VALUES (?,?,?,?,?)",
            arrayOf<Any>(index + 1, kind.label, kind.name, 0, index))
    }
}
internal val assetDefaults = object : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) = seed(db)
}
internal val migration3To4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE AssetAccount (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL, openingCents INTEGER NOT NULL, sortOrder INTEGER NOT NULL)")
        db.execSQL("ALTER TABLE Entry ADD COLUMN accountId INTEGER")
        seed(db)
    }
}

internal suspend fun JournalDatabase.saveAssets(rows: List<AssetDraft>, removed: Set<Long>, today: LocalDate) =
    withTransaction {
        val dao = assets()
        val accounts = dao.accounts().associateBy { it.id }
        if (rows.any { it.name.isBlank() }) throw BillException("请输入所有账户名称")
        val deletions = removed.mapNotNull { id ->
            if (dao.entries(id).isNotEmpty()) throw BillException("请先转移该账户的流水，再删除账户")
            accounts[id]
        }
        val updates = rows.mapIndexed { index, row ->
            val existing = row.id?.let { id ->
                accounts[id]?.takeUnless { id in removed }
                    ?: throw BillException("账户已变更，请重新打开资产表单")
            }
            if (existing == null && row.actual.bitLength() > 63) {
                throw BillException("新账户余额超出金额上限")
            }
            val opening = existing?.openingCents ?: row.actual.toLong()
            val account = AssetAccount(existing?.id ?: 0, row.name.trim(), row.kind, opening, index)
            val adjustment = existing?.let {
                val before = AssetSnapshot(it, dao.entries(it.id)).balance
                val difference = row.actual - before
                if (difference.abs() > BigInteger.valueOf(Long.MAX_VALUE)) {
                    throw BillException("「${row.name}」的校准差额超出单笔金额上限")
                }
                if (difference.signum() == 0) null else Entry(
                    day = today.toEpochDay(), cents = difference.abs().toLong(),
                    income = difference.signum() > 0, category = "余额校准", adjustment = true,
                    accountId = it.id, note = "调整前 ${yuan(before)}，调整后 ${yuan(row.actual)}"
                )
            }
            account to adjustment
        }
        deletions.forEach { dao.remove(it) }
        updates.forEach { (account, adjustment) ->
            dao.save(account)
            if (adjustment != null) journal().save(adjustment)
        }
    }
