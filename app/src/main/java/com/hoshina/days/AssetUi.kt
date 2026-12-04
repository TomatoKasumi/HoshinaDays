package com.hoshina.days

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.BigInteger

@Composable
internal fun AccountCards(summary: AssetSummary) {
    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        summary.rows.forEachIndexed { index, row ->
            Paper(Modifier.widthIn(min = 108.dp, max = 220.dp),
                listOf(MintPaper, PinkPaper, LilacPaper)[index % 3]) {
                Text("${row.account.kind.icon} ${row.account.name}", fontWeight = FontWeight.SemiBold)
                Text(yuan(row.balance))
            }
        }
        if (summary.unassigned.isNotEmpty()) Paper(Modifier.widthIn(min = 108.dp), LilacPaper) {
            Text("◇ 未分配", fontWeight = FontWeight.SemiBold)
            Text(yuan(summary.unassigned.totalBalance()))
        }
    }
}

@Composable
internal fun <T> ChoiceField(label: String, value: T, choices: List<Pair<T, String>>,
                             enabled: Boolean, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, enabled = enabled) {
            Text("$label · ${choices.firstOrNull { it.first == value }?.second.orEmpty()} ▾")
        }
        DropdownMenu(expanded, { expanded = false }) {
            choices.forEach { (option, name) ->
                DropdownMenuItem({ Text(name) }, { choose(option); expanded = false })
            }
        }
    }
}

private data class AssetInput(val id: Long?, val name: String, val kind: AssetKind, val amount: String)

@Composable
internal fun AssetForm(summary: AssetSummary, busy: Boolean, close: () -> Unit,
                       save: (List<AssetDraft>, Set<Long>) -> Unit) {
    val rows = remember {
        mutableStateListOf<AssetInput>().apply {
            addAll(summary.rows.map { AssetInput(it.account.id, it.account.name, it.account.kind,
                BigDecimal(it.balance, 2).toPlainString()) })
        }
    }
    var removed by remember { mutableStateOf(emptySet<Long>()) }
    var submitted by remember { mutableStateOf(false) }
    val balances = summary.rows.associate { it.account.id to it.balance }
    val minimum = BigInteger.valueOf(Long.MIN_VALUE)
    val maximum = BigInteger.valueOf(Long.MAX_VALUE)
    val amounts = rows.map { parseBalance(it.amount) }
    val errors = rows.mapIndexed { index, row ->
        val actual = amounts[index]
        val before = balances[row.id]
        when {
            actual == null -> "请输入有效余额"
            before == null && (actual < minimum || actual > maximum) -> "余额超出金额上限"
            before != null && (actual - before).abs() > maximum -> "校准差额超出单笔金额上限"
            else -> null
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("管理资产") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("输入各账户实际余额，支持负数及最多两位小数")
                rows.forEachIndexed { index, row ->
                    Paper(Modifier.fillMaxWidth(), LilacPaper) {
                        OutlinedTextField(row.name, { rows[index] = row.copy(name = it) },
                            label = { Text("账户名称") }, enabled = !busy, singleLine = true,
                            isError = submitted && row.name.isBlank())
                        ChoiceField("类型", row.kind, AssetKind.entries.map { it to "${it.icon} ${it.label}" },
                            !busy) { rows[index] = row.copy(kind = it) }
                        OutlinedTextField(row.amount, { rows[index] = row.copy(amount = it) },
                            label = { Text("实际余额（元）") }, enabled = !busy, singleLine = true,
                            isError = submitted && errors[index] != null,
                            supportingText = if (submitted) errors[index]?.let { error -> { Text(error) } } else null)
                        if (summary.rows.any { it.account.id == row.id && it.entries.isNotEmpty() }) {
                            Text("请先转移关联流水，再删除账户", style = MaterialTheme.typography.bodySmall)
                        } else {
                            TextButton({
                                row.id?.let { removed = removed + it }
                                rows.removeAt(index)
                            }, enabled = !busy) { Text("删除账户") }
                        }
                    }
                }
                TextButton({ rows.add(AssetInput(null, "", AssetKind.BANK, "0.00")) },
                    enabled = !busy) { Text("＋ 添加账户") }
                if (submitted && rows.any { it.name.isBlank() || parseBalance(it.amount) == null }) {
                    Text("请填写全部账户名称及有效余额", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton({
                submitted = true
                if (rows.none { it.name.isBlank() } && errors.all { it == null }) {
                    save(rows.mapIndexed { index, row ->
                        AssetDraft(row.id, row.name, row.kind, checkNotNull(amounts[index]))
                    }, removed)
                }
            }, enabled = !busy) { Text("保存资产") }
        },
        dismissButton = { TextButton(close, enabled = !busy) { Text("取消") } }
    )
}
