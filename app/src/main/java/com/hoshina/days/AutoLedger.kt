package com.hoshina.days

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

@Composable
internal fun AutoLedgerEntry(model: JournalModel, count: Int, openReview: () -> Unit) {
    val context = LocalContext.current
    val busy by model.busy.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.importCsv(it)
    }
    LifecycleResumeEffect(context) {
        val component = ComponentName(context, PaymentNotificationService::class.java)
        enabled = if (android.os.Build.VERSION.SDK_INT >= 27) {
            context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(component)
        } else {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
        }
        onPauseOrDispose {}
    }

    var manage by remember { mutableStateOf(false) }
    Surface(color = PinkPaper, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { manage = true }
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("✦")
            Text("自动记账", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(if (enabled) "已开启" else "未开启", style = MaterialTheme.typography.bodySmall)
            if (count > 0) Badge(containerColor = Pink, contentColor = Ink) { Text("$count") }
            Text("›")
        }
    }
    if (manage) AlertDialog(
        onDismissRequest = { manage = false },
        title = { Text("自动记账管理") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (enabled) "通知识别已开启" else "通知识别未开启")
                Text("仅在本机尝试识别各应用的明确支付成功通知。识别结果先进入待确认，确认后才计入账本。", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({
                        try {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        } catch (_: android.content.ActivityNotFoundException) {
                            model.errors.tryEmit("此设备无法打开通知使用权设置")
                        }
                    }, Modifier.heightIn(min = 48.dp)) { Text(if (enabled) "通知使用权设置" else "开启通知识别", color = Ink) }
                    TextButton({
                        try {
                            picker.launch(arrayOf("*/*"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            model.errors.tryEmit("此设备无法打开文件选择器")
                        }
                    }, Modifier.heightIn(min = 48.dp), enabled = !busy) { Text("导入账单", color = Ink) }
                }
                Text("从支付宝或微信官方渠道导出个人对账 CSV，解压后选择文件。",
                    style = MaterialTheme.typography.bodySmall)
                if (count > 0) {
                    Button({ manage = false; openReview() }, Modifier.heightIn(min = 48.dp)) {
                        Text("待确认 $count")
                    }
                }
            }
        },
        confirmButton = { TextButton({ manage = false }) { Text("关闭") } }
    )
}

@Composable
internal fun ImportReview(model: JournalModel, pending: List<ImportRecord>, close: () -> Unit) {
    val busy by model.busy.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("待确认交易") },
        text = {
            if (pending.isEmpty()) Text("没有待确认的交易")
            else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pending, key = { it.id }) { record ->
                    Paper(Modifier.fillMaxWidth(), LilacPaper) {
                        val platform = paymentAppLabel(record.source)
                        val direction = if (record.income) "收入" else "支出"
                        Text("$platform · $direction ${yuan(record.cents)}", fontWeight = FontWeight.Bold)
                        Text(LocalDate.ofEpochDay(record.day).toString())
                        Text(record.title)
                        if (record.detail.isNotBlank() && record.detail != record.title) Text(record.detail)
                        Text("建议分类 · ${record.suggestedCategory}")
                        Row {
                            TextButton({ model.confirm(record.id) }, Modifier.heightIn(min = 48.dp), enabled = !busy) {
                                Text("确认入账", color = Ink)
                            }
                            TextButton({ model.discard(record.id) }, Modifier.heightIn(min = 48.dp), enabled = !busy) {
                                Text("忽略", color = Ink)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ model.confirm() }, Modifier.heightIn(min = 48.dp), enabled = !busy && pending.isNotEmpty()) {
                Text("全部入账", color = Ink)
            }
        },
        dismissButton = { TextButton(close, Modifier.heightIn(min = 48.dp)) { Text("关闭", color = Ink) } }
    )
}

