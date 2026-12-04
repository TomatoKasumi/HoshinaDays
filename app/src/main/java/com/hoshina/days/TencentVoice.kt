package com.hoshina.days

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

private const val asrHost = "asr.tencentcloudapi.com"
private const val jsonContentType = "application/json; charset=utf-8"

private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
private fun hmac(key: ByteArray, text: String) = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key, algorithm))
    doFinal(text.toByteArray())
}

private suspend fun transcribeTencent(id: String, key: String, audio: ByteArray): String =
    withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("ProjectId", 0)
            .put("SubServiceType", 2)
            .put("EngSerViceType", "16k_zh")
            .put("SourceType", 1)
            .put("VoiceFormat", "m4a")
            .put("Data", Base64.encodeToString(audio, Base64.NO_WRAP))
            .put("DataLen", audio.size)
            .toString().toByteArray()
        val now = Instant.now()
        val date = now.atOffset(ZoneOffset.UTC).toLocalDate().toString()
        val scope = "$date/asr/tc3_request"
        val canonical = "POST\n/\n\ncontent-type:$jsonContentType\nhost:$asrHost\n\ncontent-type;host\n${hash(body)}"
        val toSign = "TC3-HMAC-SHA256\n${now.epochSecond}\n$scope\n${hash(canonical.toByteArray())}"
        val signingKey = hmac(hmac(hmac("TC3$key".toByteArray(), date), "asr"), "tc3_request")
        val signature = hmac(signingKey, toSign).hex()
        val connection = URL("https://$asrHost/").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", jsonContentType)
            connection.setRequestProperty("X-TC-Action", "SentenceRecognition")
            connection.setRequestProperty("X-TC-Version", "2019-06-14")
            connection.setRequestProperty("X-TC-Timestamp", now.epochSecond.toString())
            connection.setRequestProperty("Authorization",
                "TC3-HMAC-SHA256 Credential=$id/$scope, SignedHeaders=content-type;host, Signature=$signature")
            connection.outputStream.use { it.write(body) }
            val stream = if (connection.responseCode == 200) connection.inputStream else connection.errorStream
                ?: throw QuickInputException("腾讯云请求失败（HTTP ${connection.responseCode}）")
            val response = stream.bufferedReader().use { JSONObject(it.readText()).getJSONObject("Response") }
            response.optJSONObject("Error")?.let {
                val code = it.optString("Code")
                throw QuickInputException(when {
                    code.startsWith("AuthFailure") || code.contains("Unauthorized") ->
                        "腾讯云鉴权失败，请检查密钥、服务权限和手机时间（$code）"
                    else -> "腾讯云识别失败（$code）"
                })
            }
            response.optString("Result").takeIf { it.isNotBlank() }
                ?: throw QuickInputException("没有听清，请再说一遍")
        } finally {
            connection.disconnect()
        }
    }

@Composable
internal fun TencentVoiceButton(
    id: String, key: String, enabled: Boolean, onText: (String) -> Unit, onError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var uploading by remember { mutableStateOf(false) }

    fun release() {
        recorder?.release()
        recorder = null
        file?.delete()
        file = null
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) release()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            release()
        }
    }

    fun finish() {
        val active = recorder ?: return
        val audio = try {
            active.stop()
            file?.readBytes()
        } catch (_: RuntimeException) {
            null
        } catch (_: java.io.IOException) {
            null
        } finally {
            release()
        }
        if (audio == null || audio.isEmpty()) {
            onError("录音太短或无法读取，请重新录音")
            return
        }
        uploading = true
        scope.launch {
            try {
                onText(transcribeTencent(id, key, audio))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: QuickInputException) {
                onError(failure.message.orEmpty())
            } catch (_: Exception) {
                onError("腾讯云语音请求失败，请检查网络后重试")
            } finally {
                uploading = false
            }
        }
    }

    LaunchedEffect(recorder) {
        if (recorder != null) {
            delay(30_000)
            finish()
        }
    }

    @Suppress("DEPRECATION")
    fun start() {
        try {
            file = File.createTempFile("hoshina-voice-", ".m4a", context.cacheDir)
            val active = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            recorder = active
            active.setAudioSource(MediaRecorder.AudioSource.MIC)
            active.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            active.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            active.setAudioChannels(1)
            active.setAudioSamplingRate(16000)
            active.setAudioEncodingBitRate(32000)
            active.setOutputFile(checkNotNull(file).absolutePath)
            active.prepare()
            active.start()
        } catch (_: Exception) {
            release()
            onError("无法录音，请检查麦克风权限或是否被其他应用占用")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else onError("需要麦克风权限才能录音")
    }
    OutlinedButton(enabled = enabled && !uploading && id.isNotBlank() && key.isNotBlank(), onClick = {
        if (recorder != null) finish()
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }) {
        Text(when {
            uploading -> "转写中"
            recorder != null -> "结束并转写"
            else -> "录音"
        })
    }
}
