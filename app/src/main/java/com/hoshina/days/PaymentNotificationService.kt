package com.hoshina.days

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId

private val incomeSignal = Regex("收款成功|成功收款|二维码收款到账|(?:微信支付|支付宝)收款到账")
private val expenseSignal = Regex("支付成功|付款成功|成功付款|成功支付")
private val blockedNotice = Regex(
    "退款|退回|余额变动|余额提醒|信用卡还款|待接收|待收款|待支付|待付款|优惠券|推广|聊天|" +
        "支付失败|付款失败|攻略|教程|直播间|快来抢|复制口令|点击查看|福利活动"
)
private val noticeAmount = Regex(
    """(?<![-−0-9.,])(?:[¥￥]\s*$AMOUNT(?![0-9.,])|$AMOUNT\s*元)(?![0-9.,])"""
)

private val paymentAppNames = mapOf(
    "ALIPAY" to "支付宝",
    "WECHAT" to "微信",
    "com.xunmeng.pinduoduo" to "拼多多",
    "com.ss.android.ugc.aweme" to "抖音",
    "com.taobao.taobao" to "淘宝",
    "com.jingdong.app.mall" to "京东",
    "com.sankuai.meituan" to "美团",
    "com.meituan.takeout" to "美团",
    "com.smile.gifmaker" to "快手",
    "me.ele" to "饿了么",
    "com.vipshop" to "唯品会",
    "com.jd.jrapp" to "京东金融"
)

internal fun paymentAppLabel(source: String): String = paymentAppNames[source] ?: "其他应用"

internal fun paymentSource(packageName: String): String? = when {
    packageName.startsWith("com.hoshina.days") -> null
    packageName == "com.eg.android.AlipayGphone" -> "ALIPAY"
    packageName == "com.tencent.mm" -> "WECHAT"
    else -> packageName
}

internal fun parsePaymentNotice(
    source: String, key: String, posted: Long, title: String, vararg bodies: String
): ImportRecord? {
    val text = (listOf(title) + bodies).filter { it.isNotBlank() }.distinct().joinToString("\n")
    if (blockedNotice.containsMatchIn(text)) return null
    val income = incomeSignal.containsMatchIn(text)
    val expense = expenseSignal.containsMatchIn(text)
    if (income == expense) return null
    val amounts = noticeAmount.findAll(text).map { billCents(it.value) }.toSet()
    val cents = amounts.singleOrNull() ?: return null
    val day = Instant.ofEpochMilli(posted).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    return ImportRecord(source = source, externalId = "notification:$source:$key",
        day = day, cents = cents, income = income, title = title.ifBlank { if (income) "收款成功" else "付款成功" },
        detail = bodies.filter { it.isNotBlank() }.distinct().joinToString("\n"))
}

class PaymentNotificationService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = paymentSource(sbn.packageName) ?: return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        scope.launch {
            try {
                val extras = sbn.notification.extras ?: return@launch
                if (extras.containsKey(Notification.EXTRA_MESSAGES)) return@launch
                val record = parsePaymentNotice(source, sbn.key, sbn.postTime,
                    extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                    extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
                    extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()) ?: return@launch
                val appName = runCatching {
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(sbn.packageName, 0)
                    ).toString()
                }.getOrElse { paymentAppLabel(source) }
                val titled = if (source == "ALIPAY" || source == "WECHAT") record
                    else record.copy(title = "$appName · ${record.title}")
                JournalStore.get(applicationContext).imports().insert(listOf(titled))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Log.w("PaymentNotification", "Could not save payment notification")
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
