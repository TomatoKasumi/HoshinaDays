package com.hoshina.days

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun QuickInput(
    model: JournalModel, accounts: List<AssetAccount>, busy: Boolean,
    apiKey: String, updateKey: (String) -> Unit, close: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf("") }
    var drafts by remember { mutableStateOf<List<QuickDraft>?>(null) }
    var cloudVoice by remember { mutableStateOf(true) }
    var systemVoice by remember { mutableStateOf(false) }
    var voiceSettings by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val voiceCredential = remember(context) { DeepSeekCredential(context, "tencent_asr") }
    var voiceKeys by remember {
        mutableStateOf(runCatching { voiceCredential.read().split(' ', limit = 2) }.getOrDefault(emptyList()))
    }
    var voiceIdInput by remember { mutableStateOf("") }
    var voiceKeyInput by remember { mutableStateOf("") }
    val voiceId = voiceKeys.firstOrNull().orEmpty()
    val voiceKey = voiceKeys.getOrNull(1).orEmpty()
    val scope = rememberCoroutineScope()
    val selected = drafts.orEmpty().filter { it.included }
    val plans = selected.mapNotNull { it.plan() }
    val entries = selected.mapNotNull { it.entry() }

    Dialog(onDismissRequest = { if (!busy) close() },
        properties = DialogProperties(usePlatformDefaultWidth = true)) {
        Surface(Modifier.fillMaxWidth().heightIn(max = 500.dp), shape = RoundedCornerShape(26.dp), color = Cream) {
            Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ if (!busy) close() }) { Text("关闭") }
                    Text("说一句", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(enabled = !loading && !busy, onClick = {
                        editingKey = !editingKey
                        keyInput = ""
                    }) { Text(if (apiKey.isBlank()) "绑定 Key" else "Key 已绑定") }
                }
                if (editingKey) {
                    OutlinedTextField(keyInput, { keyInput = it }, Modifier.fillMaxWidth(),
                        label = { Text("DeepSeek API Key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), enabled = !loading)
                    Row {
                        TextButton(enabled = keyInput.isNotBlank() && !loading, onClick = {
                            try {
                                updateKey(keyInput.trim())
                                keyInput = ""
                                editingKey = false
                                error = ""
                            } catch (_: Exception) {
                                error = "无法在本机保存密钥，请重试"
                            }
                        }) { Text("绑定到本机") }
                        if (apiKey.isNotBlank()) TextButton(enabled = !loading, onClick = {
                            try {
                                updateKey("")
                                keyInput = ""
                                error = ""
                            } catch (_: Exception) {
                                error = "无法解除绑定，请重试"
                            }
                        }) { Text("解除绑定") }
                    }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.seek), "DeepSeek 娘", Modifier.size(52.dp))
                        Surface(color = LilacPaper, shape = RoundedCornerShape(18.dp)) {
                            Text("今天有什么要安排，或有什么要记账？", Modifier.padding(12.dp))
                        }
                    }
                    if (submitted.isNotEmpty()) {
                        Surface(Modifier.align(Alignment.End).widthIn(max = 320.dp),
                            color = PinkPaper, shape = RoundedCornerShape(18.dp)) {
                            Text(submitted, Modifier.padding(12.dp))
                        }
                    }
                    if (voiceSettings) {
                        Text("腾讯云一句话识别。录音在转写时发送给腾讯云。")
                        OutlinedTextField(voiceIdInput, { voiceIdInput = it }, Modifier.fillMaxWidth(),
                            label = { Text("腾讯云 SecretId") }, singleLine = true)
                        OutlinedTextField(voiceKeyInput, { voiceKeyInput = it }, Modifier.fillMaxWidth(),
                            label = { Text("腾讯云 SecretKey") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation())
                        Row {
                            TextButton(enabled = voiceIdInput.isNotBlank() && voiceKeyInput.isNotBlank(), onClick = {
                                try {
                                    val pair = listOf(voiceIdInput.trim(), voiceKeyInput.trim())
                                    voiceCredential.save(pair.joinToString(" "))
                                    voiceKeys = pair
                                    voiceIdInput = ""
                                    voiceKeyInput = ""
                                    voiceSettings = false
                                    error = ""
                                } catch (_: Exception) {
                                    error = "无法保存腾讯云密钥，请重试"
                                }
                            }) { Text("绑定") }
                            if (voiceKey.isNotBlank()) TextButton(onClick = {
                                try {
                                    voiceCredential.save("")
                                    voiceKeys = emptyList()
                                    voiceIdInput = ""
                                    voiceKeyInput = ""
                                } catch (_: Exception) {
                                    error = "无法解除腾讯云绑定，请重试"
                                }
                            }) { Text("解绑") }
                        }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    drafts?.forEachIndexed { index, draft ->
                        val preview = drafts ?: return@forEachIndexed
                        QuickDraftEditor(draft, accounts, !busy) { changed ->
                            drafts = preview.toMutableList().also { it[index] = changed }
                        }
                    }
                    if (selected.isNotEmpty() && plans.size + entries.size != selected.size) {
                        Text("请补全所选草稿，再确认收支账户。")
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
                if (drafts != null) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = !busy, onClick = { drafts = null }) { Text("返回编辑") }
                        Button(enabled = !busy && selected.isNotEmpty() && plans.size + entries.size == selected.size,
                            onClick = { model.saveQuickInput(plans, entries, close) }) { Text("保存所选") }
                    }
                } else {
                    Text("发送时会把输入文字、日期和时区提供给 DeepSeek。",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(input, { input = it.take(1500) },
                        Modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(22.dp),
                        placeholder = { Text("输入待办或收支，或点下方麦克风") },
                        maxLines = 4, enabled = !loading)
                    if (cloudVoice && voiceKey.isNotBlank()) Text("录音将通过腾讯云转写。",
                        style = MaterialTheme.typography.bodySmall)
                    if (!cloudVoice && systemVoice) Text("系统语音由设备服务提供，可能会上传音频。",
                        style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val appendSpeech: (String) -> Unit = { speech ->
                            input = listOf(input, speech).filter { it.isNotBlank() }.joinToString(" ").take(1500)
                            error = ""
                        }
                        if (cloudVoice) {
                            if (voiceKey.isBlank()) {
                                TextButton(onClick = { voiceSettings = !voiceSettings }) { Text("设置腾讯云") }
                            } else {
                                TencentVoiceButton(voiceId, voiceKey, !loading, appendSpeech) { error = it }
                            }
                        } else {
                            LocalVoiceButton(!loading, systemVoice, appendSpeech) { error = it }
                        }
                        var voiceMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(enabled = !loading, onClick = { voiceMenu = true }) { Text("语音方式") }
                            DropdownMenu(voiceMenu, { voiceMenu = false }) {
                                DropdownMenuItem({ Text("腾讯云录音转写") }, {
                                    cloudVoice = true
                                    voiceMenu = false
                                    voiceSettings = voiceKey.isBlank()
                                })
                                DropdownMenuItem({ Text("管理腾讯云密钥") }, {
                                    cloudVoice = true
                                    voiceMenu = false
                                    voiceSettings = true
                                })
                                DropdownMenuItem({ Text("系统语音") }, {
                                    cloudVoice = false
                                    systemVoice = true
                                    voiceMenu = false
                                    voiceSettings = false
                                })
                                DropdownMenuItem({ Text("本机语音") }, {
                                    cloudVoice = false
                                    systemVoice = false
                                    voiceMenu = false
                                    voiceSettings = false
                                })
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Button(enabled = !loading && apiKey.isNotBlank() && input.isNotBlank(), onClick = {
                            submitted = input.trim()
                            loading = true
                            error = ""
                            scope.launch {
                                try {
                                    val result = interpretQuickInput(apiKey.trim(), submitted, LocalDate.now(), ZoneId.systemDefault())
                                    if (result.isEmpty()) error = "没有识别到待办或收支，请补充说明"
                                    else drafts = result
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: QuickInputException) {
                                    error = failure.message.orEmpty()
                                } catch (_: Exception) {
                                    error = "无法获取识别结果，请检查网络后重试"
                                } finally {
                                    loading = false
                                }
                            }
                        }) { Text("发送") }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickDraftEditor(
    draft: QuickDraft, accounts: List<AssetAccount>, enabled: Boolean, update: (QuickDraft) -> Unit
) {
    var pickingAccount by remember { mutableStateOf(false) }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(draft.included, { update(draft.copy(included = it)) }, enabled = enabled)
        Text(when (draft.type) { "plan" -> "待办"; "income" -> "收入"; else -> "支出" })
    }
    if (!draft.included) return
    OutlinedTextField(draft.date, { update(draft.copy(date = it)) }, Modifier.fillMaxWidth(),
        label = { Text("日期（YYYY-MM-DD）") }, singleLine = true, enabled = enabled)
    if (draft.type == "plan") {
        OutlinedTextField(draft.title, { update(draft.copy(title = it)) }, Modifier.fillMaxWidth(),
            label = { Text("标题") }, singleLine = true, enabled = enabled)
        OutlinedTextField(draft.time, { update(draft.copy(time = it)) }, Modifier.fillMaxWidth(),
            label = { Text("时间（可留空）") }, singleLine = true, enabled = enabled)
    } else {
        OutlinedTextField(draft.amount, { update(draft.copy(amount = it)) }, Modifier.fillMaxWidth(),
            label = { Text("金额（元）") }, singleLine = true, enabled = enabled)
        var pickingCategory by remember { mutableStateOf(false) }
        Box {
            TextButton(enabled = enabled, onClick = { pickingCategory = true }) {
                val choices = if (draft.type == "income") incomes else expenses
                Text(draft.category.takeIf { it in choices } ?: "选择分类")
            }
            DropdownMenu(pickingCategory, { pickingCategory = false }) {
                (if (draft.type == "income") incomes else expenses).forEach { category ->
                    DropdownMenuItem({ Text(category) }, {
                        update(draft.copy(category = category))
                        pickingCategory = false
                    })
                }
            }
        }
        Box {
            TextButton(enabled = enabled, onClick = { pickingAccount = true }) {
                Text(if (draft.accountReviewed) {
                    accounts.firstOrNull { it.id == draft.account }?.name ?: "账户：未分配"
                } else if (draft.accountHint.isBlank()) "确认账户" else "确认账户（识别到：${draft.accountHint}）")
            }
            DropdownMenu(pickingAccount, { pickingAccount = false }) {
                DropdownMenuItem({ Text("未分配") }, {
                    update(draft.copy(account = null, accountReviewed = true))
                    pickingAccount = false
                })
                accounts.forEach { account ->
                    DropdownMenuItem({ Text(account.name) }, {
                        update(draft.copy(account = account.id, accountReviewed = true))
                        pickingAccount = false
                    })
                }
            }
        }
    }
    OutlinedTextField(draft.note, { update(draft.copy(note = it)) }, Modifier.fillMaxWidth(),
        label = { Text("备注") }, enabled = enabled)
}

@Composable
private fun LocalVoiceButton(enabled: Boolean, systemVoice: Boolean, onText: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    DisposableEffect(recognizer) {
        val active = recognizer
        onDispose { active?.destroy() }
    }

    val systemActivity = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (text.isNullOrBlank()) onError("没有收到转写结果，请重试") else onText(text)
        }
    }
    fun speechIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")

    fun start() {
        if (!systemVoice && (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context))) {
            onError("本机识别不可用，可切换到系统语音或使用键盘")
            return
        }
        try {
            val active = if (systemVoice) {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    try {
                        systemActivity.launch(speechIntent())
                    } catch (_: ActivityNotFoundException) {
                        onError("设备未安装系统语音服务，可使用键盘的语音输入")
                    }
                    return
                }
                SpeechRecognizer.createSpeechRecognizer(context)
            } else if (Build.VERSION.SDK_INT >= 31) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else return
            recognizer = active
            active.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (recognizer !== active) return
                    recognizer = null
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (text.isNullOrBlank()) onError("没有听清，请重试") else onText(text)
                }
                override fun onError(error: Int) {
                    if (recognizer !== active) return
                    recognizer = null
                    onError("语音识别未完成，请切换识别方式或使用键盘")
                }
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            active.startListening(speechIntent())
        } catch (_: RuntimeException) {
            recognizer?.destroy()
            recognizer = null
            onError("无法启动本机语音识别，请使用键盘输入")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) start() else onError("需要麦克风权限才能转写语音")
    }
    OutlinedButton(enabled = enabled, onClick = {
        if (recognizer != null) {
            recognizer?.cancel()
            recognizer = null
        } else if (!systemVoice && (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context))) {
            onError("本机识别不可用，可切换到系统语音或使用键盘")
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            start()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }) { Text(if (recognizer == null) "麦克风" else "正在听 · 取消") }
}
