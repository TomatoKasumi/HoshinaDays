package com.hoshina.days

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.BigInteger
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Entity(indices = [Index("day")])
data class Plan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val title: String,
    val minute: Int?,
    val note: String,
    val done: Boolean = false
)

@Entity(indices = [Index("day")])
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val cents: Long,
    val income: Boolean,
    val category: String,
    val note: String,
    @ColumnInfo(defaultValue = "0") val adjustment: Boolean = false,
    val accountId: Long? = null
)

@Dao
interface JournalDao {
    @Query("SELECT * FROM Plan WHERE day = :day")
    fun plans(day: Long): Flow<List<Plan>>

    @Query("SELECT * FROM Entry WHERE day >= :first AND day < :end ORDER BY day DESC, id DESC")
    fun entries(first: Long, end: Long): Flow<List<Entry>>

    @Query("SELECT * FROM Entry")
    fun allEntries(): Flow<List<Entry>>

    @Query("SELECT * FROM Entry")
    suspend fun entriesOnce(): List<Entry>

    @Upsert suspend fun save(plan: Plan)
    @Upsert suspend fun save(entry: Entry)
    @Delete suspend fun remove(plan: Plan)
    @Delete suspend fun remove(entry: Entry)
    @Query("UPDATE Plan SET done = NOT done WHERE id = :id")
    suspend fun toggle(id: Long)
    @Query("UPDATE Plan SET title = :title, minute = :minute, note = :note WHERE id = :id")
    suspend fun editPlan(id: Long, title: String, minute: Int?, note: String)
}

@Database(entities = [Plan::class, Entry::class, ImportRecord::class, AssetAccount::class], version = 4)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journal(): JournalDao
    abstract fun imports(): ImportDao
    abstract fun assets(): AssetDao
}

data class PlanProgress(val completed: Int, val total: Int) {
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total
}

fun List<Plan>.progress() = PlanProgress(count { it.done }, size)

fun List<Plan>.ordered() = sortedWith(
    compareBy<Plan> { it.done }.thenBy { it.minute ?: Int.MAX_VALUE }.thenBy { it.id }
)

private val amountPattern = Regex("[0-9]+(?:\\.[0-9]{1,2})?")
fun parseCents(value: String): Long? {
    val input = value.trim()
    if (!amountPattern.matches(input)) return null
    return runCatching { BigDecimal(input).movePointRight(2).longValueExact() }
        .getOrNull()?.takeIf { it > 0 }
}

fun parseMinute(value: String): Int? {
    val input = value.trim()
    if (!Regex("(?:[01]?[0-9]|2[0-3]):[0-5][0-9]").matches(input)) return null
    return input.substringBefore(':').toInt() * 60 + input.substringAfter(':').toInt()
}

fun timeText(minute: Int) = LocalTime.of(minute / 60, minute % 60).toString()
fun yuan(cents: BigInteger) = "¥" + BigDecimal(cents, 2).toPlainString()
fun yuan(cents: Long) = yuan(BigInteger.valueOf(cents))

data class Totals(val income: BigInteger, val expense: BigInteger) {
    val balance: BigInteger get() = income - expense
}

fun List<Entry>.totals(): Totals {
    val (income, expense) = filterNot { it.adjustment }.partition { it.income }
    return Totals(income.sumOf { BigInteger.valueOf(it.cents) },
        expense.sumOf { BigInteger.valueOf(it.cents) })
}

fun List<Entry>.totalBalance() = sumOf {
    val cents = BigInteger.valueOf(it.cents)
    if (it.income) cents else cents.negate()
}

fun parseBalance(value: String): BigInteger? {
    val input = value.trim()
    if (!Regex("-?[0-9]+(?:\\.[0-9]{1,2})?").matches(input)) return null
    return BigDecimal(input).movePointRight(2).toBigIntegerExact()
}

internal suspend fun JournalDatabase.reconcile(actual: BigInteger, today: LocalDate) = withTransaction {
    val dao = journal()
    val before = dao.allEntries().first().totalBalance()
    val difference = actual - before
    if (difference.signum() != 0) {
        val amount = difference.abs()
        if (amount > BigInteger.valueOf(Long.MAX_VALUE)) {
            throw BillException("平账差额超出单笔金额上限")
        }
        dao.save(Entry(day = today.toEpochDay(), cents = amount.toLong(), income = difference.signum() > 0,
            category = "余额校准", note = "调整前 " + yuan(before) + "，调整后 " + yuan(actual),
            adjustment = true))
    }
}

data class PageData<K, V>(val period: K, val records: List<V>)

internal fun JournalDatabase.observeAssetSummary() =
    invalidationTracker.createFlow("AssetAccount", "Entry").map {
        withTransaction {
            val grouped = journal().entriesOnce().groupBy { it.accountId }
            AssetSummary(assets().accounts().map { AssetSnapshot(it, grouped[it.id].orEmpty()) },
                grouped[null].orEmpty())
        }
    }

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class JournalModel(app: Application) : AndroidViewModel(app) {
    private val database = JournalStore.get(app)
    private val dao = database.journal()

    val day = MutableStateFlow(LocalDate.now())
    val month = MutableStateFlow(YearMonth.now())
    val plans = day.flatMapLatest { date ->
        dao.plans(date.toEpochDay()).map { PageData(date, it.ordered()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val entries = month.flatMapLatest { date ->
        dao.entries(date.atDay(1).toEpochDay(), date.plusMonths(1).atDay(1).toEpochDay())
            .map { PageData(date, it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val assets = database.observeAssetSummary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun saveAssets(rows: List<AssetDraft>, removed: Set<Long>, done: () -> Unit) = write(done) {
        database.saveAssets(rows, removed, LocalDate.now())
    }

    fun removeEntries(records: List<Entry>, done: () -> Unit) = write(done) {
        database.withTransaction { records.forEach { dao.remove(it) } }
    }

    val errors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val busy = MutableStateFlow(false)

    private fun write(onSuccess: () -> Unit = {}, block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                block()
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: BillException) {
                errors.emit(failure.message ?: "账单读取失败")
            } catch (_: Exception) {
                errors.tryEmit("保存变更失败，请重试")
            } finally {
                busy.value = false
            }
        }
    }

    fun save(plan: Plan, done: () -> Unit) = write(done) {
        if (plan.id == 0L) dao.save(plan)
        else dao.editPlan(plan.id, plan.title, plan.minute, plan.note)
    }
    fun save(entry: Entry, done: () -> Unit) = write(done) {
        database.withTransaction {
            if (entry.accountId != null && database.assets().find(entry.accountId) == null) {
                throw BillException("该账户已删除，请重新选择")
            }
            dao.save(entry)
        }
    }
    internal fun saveQuickInput(plans: List<Plan>, entries: List<Entry>, done: () -> Unit) =
        write(done) {
            database.withTransaction {
                plans.forEach { dao.save(it) }
                for (entry in entries) {
                    if (entry.accountId != null && database.assets().find(entry.accountId) == null) {
                        throw BillException("该账户已删除，请重新选择")
                    }
                    dao.save(entry)
                }
            }
        }

    fun remove(plan: Plan, done: () -> Unit) = write(done) { dao.remove(plan) }
    fun remove(entry: Entry, done: () -> Unit) = write(done) { dao.remove(entry) }
    fun toggle(plan: Plan) = write { dao.toggle(plan.id) }

    private val imports = database.imports()
    val pending = imports.pending().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun confirm(id: Long? = null) = write { imports.confirm(id) }
    fun discard(id: Long) = write { imports.discard(id) }

    fun importCsv(uri: android.net.Uri) = write {
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            getApplication<Application>().contentResolver.openInputStream(uri)?.use(::parseBill)
                ?: throw BillException("无法打开账单文件")
        }
        val inserted = imports.insert(result.records).count { it != -1L }
        errors.emit("新增待确认 $inserted 条，重复 ${result.records.size - inserted} 条，跳过或失败 ${result.skipped} 条")
    }
}
