package com.hoshina.days

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collect
import java.time.LocalDate
import java.time.YearMonth

internal val Cream = Color(0xFFFFF9F5)
internal val Ink = Color(0xFF443B4A)
internal val Pink = Color(0xFFF78DA7)
internal val Lavender = Color(0xFFA99BDF)
internal val Mint = Color(0xFF83CDB0)
internal val LilacPaper = Color(0xFFF0EAFB)
internal val MintPaper = Color(0xFFDEF5E9)
internal val PinkPaper = Color(0xFFFFE7EC)
private val PageShape = RoundedCornerShape(24.dp)

class MainActivity : ComponentActivity() {
    private val journal by viewModels<JournalModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Pink, onPrimary = Ink, primaryContainer = PinkPaper,
                    onPrimaryContainer = Ink, secondary = Lavender,
                    secondaryContainer = LilacPaper, onSecondaryContainer = Ink,
                    tertiary = Mint, background = Cream, surface = Cream,
                    onSurface = Ink, onBackground = Ink, onSurfaceVariant = Color(0xFF675B70),
                    outline = Color(0xFF81748A), error = Color(0xFF9B334C)
                )
            ) { JournalApp(journal) }
        }
    }
}

private data class PlanEditor(val day: LocalDate, val plan: Plan?)
private data class EntryEditor(val day: LocalDate, val entry: Entry?)

@Composable
private fun JournalApp(model: JournalModel) {
    var quickInput by rememberSaveable { mutableStateOf(false) }
    val credential = DeepSeekCredential(androidx.compose.ui.platform.LocalContext.current)
    var deepSeekKey by remember { mutableStateOf(runCatching { credential.read() }.getOrDefault("")) }
    var ledger by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var planEditor by remember { mutableStateOf<PlanEditor?>(null) }
    var entryEditor by remember { mutableStateOf<EntryEditor?>(null) }
    val day by model.day.collectAsStateWithLifecycle()
    val month by model.month.collectAsStateWithLifecycle()
    val plans by model.plans.collectAsStateWithLifecycle()
    val entries by model.entries.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val assets by model.assets.collectAsStateWithLifecycle()
    var reconcile by remember { mutableStateOf(false) }
    val pending by model.pending.collectAsStateWithLifecycle()
    var review by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        containerColor = Cream,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFFFFF0F2)) {
                listOf("计划", "说一句", "账本").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = if (index == 1) quickInput else !quickInput && ledger == (index == 2),
                        onClick = { if (index == 1) quickInput = true else ledger = index == 2 },
                        icon = { Text(listOf("✦", "◉", "▤")[index]) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            stateHolder.SaveableStateProvider(ledger.toString()) {
                if (ledger) {
                    LedgerPage(month, entries?.takeIf { it.period == month }?.records, filter,
                        onFilter = { filter = it },
                        changeMonth = { model.month.value = month.plusMonths(it) },
                        reset = { model.month.value = YearMonth.now() },
                        add = {
                            val today = LocalDate.now()
                            entryEditor = EntryEditor(if (YearMonth.from(today) == month) today else month.atDay(1), null)
                        },
                        edit = { entryEditor = EntryEditor(LocalDate.ofEpochDay(it.day), it) },
                        assets = assets, reconcile = { reconcile = true }, busy = busy,
                        remove = model::removeEntries,
                        autoLedger = { AutoLedgerEntry(model, pending.size) { review = true } })
                } else {
                    PlansPage(day, plans?.takeIf { it.period == day }?.records, busy,
                        changeDay = { model.day.value = day.plusDays(it) },
                        reset = { model.day.value = LocalDate.now() },
                        add = { planEditor = PlanEditor(day, null) },
                        edit = { planEditor = PlanEditor(day, it) },
                        toggle = model::toggle)
                }
            }
            FloatingNana(!ledger && day == LocalDate.now() &&
                plans?.takeIf { it.period == day }?.records.orEmpty().let { it.isNotEmpty() && it.all(Plan::done) })
        }
    }
    if (quickInput) QuickInput(model, assets?.rows.orEmpty().map { it.account }, busy,
        deepSeekKey, { credential.save(it); deepSeekKey = it }) { quickInput = false }
    if (review) ImportReview(model, pending) { review = false }
    planEditor?.let { editor ->
        PlanForm(editor.day, editor.plan, busy, { planEditor = null },
            save = { model.save(it) { planEditor = null } },
            delete = { model.remove(it) { planEditor = null } })
    }
    if (reconcile) assets?.let { summary ->
        AssetForm(summary, busy, { reconcile = false }) { rows, removed ->
            model.saveAssets(rows, removed) { reconcile = false }
        }
    }
    entryEditor?.let { editor ->
        if (editor.entry?.adjustment == true) {
            AlertDialog(
                onDismissRequest = { if (!busy) entryEditor = null },
                title = { Text("删除平账校准？") },
                text = { Text(editor.entry.note) },
                confirmButton = {
                    TextButton({ model.remove(editor.entry) { entryEditor = null } }, enabled = !busy) {
                        Text("确认删除")
                    }
                },
                dismissButton = { TextButton({ entryEditor = null }, enabled = !busy) { Text("取消") } }
            )
        } else EntryForm(editor.day, editor.entry, busy, { entryEditor = null },
            save = { model.save(it) { entryEditor = null } },
            delete = { model.remove(it) { entryEditor = null } },
            accounts = assets?.rows.orEmpty().map { it.account })
    }
}

@Composable
internal fun Paper(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier, shape = PageShape,
        colors = CardDefaults.cardColors(containerColor = color, contentColor = Ink),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEFE3EA))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
private fun Header(ledger: Boolean, period: String) {
    Paper(Modifier.fillMaxWidth(), if (ledger) MintPaper else LilacPaper) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (ledger) "✦  星奈的账本" else "✦  星奈手帐  ☁", fontWeight = FontWeight.SemiBold)
                Text(if (ledger) "收支小记" else "你好呀！", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold)
                Text(period, style = MaterialTheme.typography.bodyMedium)
            }
            Box(Modifier.size(108.dp, 76.dp).clipToBounds()) {
                Image(
                    painterResource(if (ledger) R.drawable.seek else R.drawable.gemini),
                    contentDescription = if (ledger) "账本顶部鲸鱼女仆" else "手帐顶部猫耳人物",
                    modifier = Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true).size(108.dp),
                    alignment = Alignment.TopCenter,
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

@Composable
private fun PeriodControls(previous: String, next: String, today: String,
                           shift: (Long) -> Unit, reset: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton({ shift(-1) }, Modifier.heightIn(min = 48.dp)) { Text("‹  $previous", color = Ink) }
        TextButton(reset, Modifier.heightIn(min = 48.dp)) { Text(today, color = Ink) }
        TextButton({ shift(1) }, Modifier.heightIn(min = 48.dp)) { Text("$next  ›", color = Ink) }
    }
}

@Composable
private fun PlansPage(day: LocalDate, plans: List<Plan>?, busy: Boolean, changeDay: (Long) -> Unit,
                      reset: () -> Unit, add: () -> Unit, edit: (Plan) -> Unit, toggle: (Plan) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Header(false, "${day.year}年${day.monthValue}月${day.dayOfMonth}日")
            PeriodControls("前一天", "后一天", "回到今天", changeDay, reset)
            plans?.progress()?.let { progress ->
                Paper(Modifier.fillMaxWidth(), PinkPaper) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(progress = { progress.fraction },
                                modifier = Modifier.fillMaxSize(), color = Color(0xFFAB4564),
                                trackColor = Color(0xFFF1C2CF), strokeWidth = 6.dp)
                            Text("${(progress.fraction * 100).toInt()}%", fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("完成 ${progress.completed} / ${progress.total} 项", fontWeight = FontWeight.Bold)
                            Text(when {
                                progress.total == 0 -> "这一天还没有计划"
                                progress.total == progress.completed -> "今天的计划都完成啦"
                                else -> "还有 ${progress.total - progress.completed} 项待完成"
                            })
                        }
                    }
                }
            }
            AddButton("新增计划", add)
        }
        if (plans == null) item { Text("正在读取计划…") }
        items(plans.orEmpty(), key = { it.id }) { plan ->
            Paper(Modifier.fillMaxWidth(), if (plan.done) Color(0xFFF7F2F8) else Color.White) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(plan.done, { toggle(plan) }, Modifier.size(48.dp), enabled = !busy)
                    Column(Modifier.weight(1f)) {
                        Text(plan.title, fontWeight = FontWeight.SemiBold,
                            color = if (plan.done) Color(0xFF74677A) else Ink,
                            textDecoration = if (plan.done) TextDecoration.LineThrough else TextDecoration.None)
                        plan.minute?.let { Text(timeText(it)) }
                        if (plan.note.isNotBlank()) Text(plan.note, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton({ edit(plan) }, Modifier.heightIn(min = 48.dp)) { Text("编辑", color = Ink) }
                }
            }
        }
    }
}

@Composable
private fun AddButton(label: String, add: () -> Unit) {
    Button(add, Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
        shape = RoundedCornerShape(18.dp)) { Text("＋ $label", fontWeight = FontWeight.Bold) }
}

@Composable
private fun LedgerPage(month: YearMonth, entries: List<Entry>?, filter: Int, onFilter: (Int) -> Unit,
                       changeMonth: (Long) -> Unit, reset: () -> Unit, add: () -> Unit, edit: (Entry) -> Unit,
                       assets: AssetSummary?, reconcile: () -> Unit, busy: Boolean,
                       remove: (List<Entry>, () -> Unit) -> Unit,
                       autoLedger: @Composable () -> Unit) {
    val visible = entries.orEmpty().filter { filter == 0 || (!it.adjustment && it.income == (filter == 2)) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember(month, filter) { mutableStateOf(emptySet<Long>()) }
    var confirming by remember(month, filter) { mutableStateOf(false) }
    val selection = visible.filter { it.id in selected }
    LaunchedEffect(visible) { selected = selected.intersect(visible.map { it.id }.toSet()) }
    if (confirming && selection.isNotEmpty()) AlertDialog(
        onDismissRequest = { if (!busy) confirming = false },
        title = { Text("删除 ${selection.size} 条流水？") },
        text = { Text("删除后无法恢复。") },
        confirmButton = {
            TextButton({
                remove(selection) {
                    confirming = false
                    selecting = false
                    selected = emptySet()
                }
            }, enabled = !busy) { Text("确认删除") }
        },
        dismissButton = { TextButton({ confirming = false }, enabled = !busy) { Text("取消") } }
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Header(true, "${month.year}年${month.monthValue}月")
            PeriodControls("上一月", "下一月", "回到本月", changeMonth, reset)
            autoLedger()
            Paper(Modifier.fillMaxWidth().padding(top = 8.dp), LilacPaper) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("资产总额", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextButton(reconcile, Modifier.heightIn(min = 48.dp), enabled = assets != null,
                        colors = ButtonDefaults.textButtonColors(contentColor = Ink)) { Text("管理资产") }
                }
                Text(assets?.total?.let(::yuan) ?: "读取中…", Modifier.testTag("ledger-total"), style = MaterialTheme.typography.headlineMedium)
                Text("账户期初余额与全部正式流水之和（含校准）", style = MaterialTheme.typography.bodySmall)
                entries?.totals()?.let { Text("本月结余 " + yuan(it.balance)) }
            }
            entries?.totals()?.let { totals ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Paper(Modifier.weight(1f), MintPaper) { Text("＋ 收入"); Text(yuan(totals.income)) }
                    Paper(Modifier.weight(1f), PinkPaper) { Text("− 支出"); Text(yuan(totals.expense)) }
                }
            }
            assets?.let { AccountCards(it) }
            AddButton("新增流水", add)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部", "支出", "收入").forEachIndexed { index, label ->
                    JournalChip(label, index == filter) { onFilter(index) }
                }
            }
            if (selecting) {
                Text("已选 ${selection.size} 条")
                Row {
                    TextButton({ selected = visible.map { it.id }.toSet() }, enabled = visible.isNotEmpty()) { Text("全选") }
                    TextButton({ selecting = false; selected = emptySet() }) { Text("取消") }
                    TextButton({ confirming = true }, enabled = selection.isNotEmpty() && !busy) { Text("删除") }
                }
            } else {
                TextButton({ selecting = true }, enabled = visible.isNotEmpty()) { Text("多选") }
            }
        }
        if (visible.isEmpty()) item {
            Paper(Modifier.fillMaxWidth()) {
                Text(when {
                    entries == null -> "正在读取流水…"
                    entries.isEmpty() -> "这个月还没有流水"
                    filter == 1 -> "这个月还没有支出"
                    else -> "这个月还没有收入"
                })
            }
        }

        visible.groupBy { it.day }.forEach { (date, records) ->
            item {
                val local = LocalDate.ofEpochDay(date)
                Text("${local.monthValue}月${local.dayOfMonth}日", Modifier.padding(start = 8.dp),
                    fontWeight = FontWeight.SemiBold)
            }
            records.forEach { entry ->
                item(key = entry.id) {
                    Paper(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selecting) Checkbox(entry.id in selected, { checked ->
                                selected = if (checked) selected + entry.id else selected - entry.id
                            }, Modifier.testTag("select-entry-${entry.id}"), enabled = !busy)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (entry.adjustment) "平账校准" else categoryIcon(entry.category) + " " + entry.category, fontWeight = FontWeight.Bold)
                                Text(
                                    if (entry.adjustment) (if (entry.income) "+" else "−") + yuan(entry.cents)
                                    else if (entry.income) "收入 +" + yuan(entry.cents) else "支出 −" + yuan(entry.cents),
                                    Modifier.background(if (entry.income) MintPaper else PinkPaper, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = if (entry.income) Color(0xFF245B48) else Color(0xFF863D51)
                                )
                                Text(assets?.rows?.firstOrNull { it.account.id == entry.accountId }
                                    ?.account?.name ?: "未分配", style = MaterialTheme.typography.bodySmall)
                                if (entry.note.isNotBlank()) Text(entry.note, style = MaterialTheme.typography.bodySmall)
                            }
                            if (!selecting) TextButton({ edit(entry) }, Modifier.heightIn(min = 48.dp)) {
                                Text(if (entry.adjustment) "删除" else "编辑", color = Ink)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun JournalChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, { Text(label) }, Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp), border = null,
        colors = FilterChipDefaults.filterChipColors(containerColor = Color(0xFFF3ECF0),
            labelColor = Ink, selectedContainerColor = Color(0xFFDCD0F5), selectedLabelColor = Ink))
}

