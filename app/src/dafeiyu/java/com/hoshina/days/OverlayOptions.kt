package com.hoshina.days

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal fun startFishOverlay(context: Context): Boolean {
    if (!Settings.canDrawOverlays(context)) return false
    return runCatching {
        context.startForegroundService(Intent(context, FishOverlayService::class.java)) != null
    }.getOrDefault(false)
}

@Composable
internal fun OverlayOptions() {
    val context = LocalContext.current
    val running by FishOverlayService.running.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = Settings.canDrawOverlays(context)
        message = if (allowed) "权限已授权，可以开启桌宠。" else "尚未获得悬浮权限。"
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!startFishOverlay(context)) message = "未能启动桌宠，请检查悬浮权限。"
    }
    TextButton(onClick = {
        allowed = Settings.canDrawOverlays(context)
        message = null
        open = true
    }) { Text("桌宠") }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("悬浮到其他应用") },
        text = {
            Column {
                Text("开启后，肥鱼会显示在其他应用上层。首次使用需在系统设置中授权。长按悬浮肥鱼可停止。本版本的手帐数据独立保存。")
                message?.let { Text(it) }
                Switch(checked = running, onCheckedChange = { enabled ->
                    message = null
                    allowed = Settings.canDrawOverlays(context)
                    if (!enabled) {
                        context.stopService(Intent(context, FishOverlayService::class.java))
                    } else if (!allowed) {
                        runCatching {
                            settings.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.fromParts("package", context.packageName, null)))
                        }.onFailure { message = "无法打开悬浮权限设置。" }
                    } else if (Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else if (!startFishOverlay(context)) {
                        message = "未能启动桌宠，请检查悬浮权限。"
                    }
                })
                Text(if (running) "桌宠运行中" else "桌宠已关闭")
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("完成") } }
    )
}
