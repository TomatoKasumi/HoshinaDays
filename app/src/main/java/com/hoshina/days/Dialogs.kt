package com.hoshina.days

import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import java.time.LocalDate

internal val expenses = listOf("餐饮", "购物", "交通", "娱乐", "学习", "医疗", "居住", "其他")
internal val incomes = listOf("工资", "兼职", "红包", "其他")
private val icons = mapOf(
    "餐饮" to "🍙", "购物" to "🛍️", "交通" to "🚃", "娱乐" to "🎮",
    "学习" to "📚", "医疗" to "🩹", "居住" to "🏠",
    "工资" to "💰", "兼职" to "💼", "红包" to "🧧"
)
internal fun categoryIcon(category: String) = icons[category] ?: "✨"

@Composable
internal fun PlanForm(day: LocalDate, plan: Plan?, busy: Boolean, close: () -> Unit,
                      save: (Plan) -> Unit, delete: (Plan) -> Unit) {
    var title by rememberSaveable { mutableStateOf(plan?.title.orEmpty()) }
    var time by rememberSaveable { mutableStateOf(plan?.minute?.let(::timeText).orEmpty()) }
    var note by rememberSaveable { mutableStateOf(plan?.note.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val minute = parseMinute(time)
    Editor(
        if (plan == null) "新增计划" else "编辑计划", busy, close,
        delete = plan?.let { { delete(it) } },
        save = {
            submitted = true
            if (title.isNotBlank() && (time.isBlank() || minute != null)) {
                save(Plan(plan?.id ?: 0, day.toEpochDay(), title.trim(), minute, note.trim(), plan?.done ?: false))
            }
        }
    ) {
        Text(day.toString())
        FormField(title, { title = it }, "标题",
            if (submitted && title.isBlank()) "请填写标题" else null)
        FormField(time, { time = it }, "时间（选填，HH:mm）",
            if (submitted && time.isNotBlank() && minute == null) "请输入有效时间，例如 09:30" else null)
        FormField(note, { note = it }, "备注（选填）", multiline = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryForm(day: LocalDate, entry: Entry?, busy: Boolean, close: () -> Unit,
                       save: (Entry) -> Unit, delete: (Entry) -> Unit, accounts: List<AssetAccount>) {
    var amount by rememberSaveable {
        mutableStateOf(entry?.let { java.math.BigDecimal.valueOf(it.cents, 2).toPlainString() }.orEmpty())
    }
    var income by rememberSaveable { mutableStateOf(entry?.income ?: false) }
    var category by rememberSaveable { mutableStateOf(entry?.category.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(day.toString()) }
    var note by rememberSaveable { mutableStateOf(entry?.note.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var account by rememberSaveable { mutableStateOf(entry?.accountId) }
    val categories = if (income) incomes else expenses
    val cents = parseCents(amount)
    val local = remember(date) {
        val input = date.trim()
        if (Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(input)) {
            runCatching { LocalDate.parse(input) }.getOrNull()?.takeIf { it.year > 0 }
        } else null
    }
    Editor(if (entry == null) "新增流水" else "编辑流水", busy, close,
        delete = entry?.let { { delete(it) } },
        save = {
            submitted = true
            if (cents != null && local != null && category in categories) {
                save(Entry(entry?.id ?: 0, local.toEpochDay(), cents, income, category, note.trim(), accountId = account))
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JournalChip("− 支出", !income) {
                if (income) { income = false; category = "" }
            }
            JournalChip("＋ 收入", income) {
                if (!income) { income = true; category = "" }
            }
        }
        FormField(amount, { amount = it }, "金额（元）",
            if (submitted && cents == null) "请输入大于 0 且最多两位小数的有效金额" else null,
            keyboardType = KeyboardType.Decimal)
        ChoiceField("账户", account, listOf(null to "未分配") + accounts.map { it.id to it.name }, !busy) { account = it }
        Text("分类", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.forEach { label ->
                JournalChip("${categoryIcon(label)} $label", category == label) { category = label }
            }
        }
        if (submitted && category !in categories) Text("请选择分类", color = MaterialTheme.colorScheme.error)
        FormField(date, { date = it }, "日期（YYYY-MM-DD）",
            if (submitted && local == null) "请输入有效日期，例如 2026-12-01" else null)
        FormField(note, { note = it }, "备注（选填）", multiline = true)
    }
}

@Composable
private fun FormField(value: String, change: (String) -> Unit, label: String, error: String? = null,
                      keyboardType: KeyboardType = KeyboardType.Text, multiline: Boolean = false) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().heightIn(min = 48.dp),
        label = { Text(label) }, singleLine = !multiline, maxLines = if (multiline) 4 else 1,
        isError = error != null, supportingText = error?.let { message -> { Text(message) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType))
}

@Composable
private fun Editor(title: String, busy: Boolean, close: () -> Unit, delete: (() -> Unit)?,
                   save: () -> Unit, fields: @Composable ColumnScope.() -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!busy) close() }) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
        Paper(Modifier.fillMaxWidth(), Cream) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = fields)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (delete != null) TextButton({ confirming = true }, Modifier.heightIn(min = 48.dp),
                    enabled = !busy) { Text("删除", color = MaterialTheme.colorScheme.error) }
                TextButton(close, Modifier.heightIn(min = 48.dp), enabled = !busy) { Text("取消", color = Ink) }
                Button(save, Modifier.heightIn(min = 48.dp), enabled = !busy) { Text("保存") }
            }
            if (busy) Text("正在保存变更…")
        }
    }
    if (confirming && delete != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("删除这条记录？") },
            text = { Text("删除后无法恢复。") },
            dismissButton = {
                TextButton({ confirming = false }, Modifier.heightIn(min = 48.dp)) { Text("取消", color = Ink) }
            },
            confirmButton = {
                Button({ confirming = false; delete() }, Modifier.heightIn(min = 48.dp),
                    enabled = !busy) { Text("确认删除") }
            }
        )
    }
}
