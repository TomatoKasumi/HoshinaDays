package com.hoshina.days

import org.junit.Assert.*
import org.junit.Test

class ImportParsingTest {
    @Test fun noticesRequireExplicitDirectionAndExactPositiveMoney() {
        fun parse(text: String, source: String = "ALIPAY") = parsePaymentNotice(source, "key", 0, text)
        assertEquals(123456L, parse("付款成功 ￥1,234.56")?.cents)
        assertEquals(false, parse("支付成功 ¥12.34")?.income)
        assertEquals(true, parse("微信支付收款成功 0.01元", "WECHAT")?.income)
        assertEquals(1L, parse("收款成功 0.01元", "WECHAT")?.cents)
        for (text in listOf("退款成功 ¥1", "余额 ¥1", "信用卡还款付款成功 ¥1",
            "转账待接收 ¥1", "你好 ¥1", "付款成功", "订单 ¥1", "付款成功 ¥0",
            "付款成功 ¥1.234", "付款成功 ¥92233720368547758.08", "付款成功 1,23元")) {
            assertNull(text, parse(text))
        }
    }

    @Test fun alipayBalancePaymentIsAnExpense() {
        val record = parsePaymentNotice("ALIPAY", "key", 0, "支付宝",
            "支付成功", "支付方式：余额\n￥12.34")
        assertEquals(1234L, record?.cents)
        assertEquals(false, record?.income)
    }

    @Test fun wechatChangePaymentIsAnExpense() {
        val record = parsePaymentNotice("WECHAT", "key", 0, "微信支付",
            "支付成功", "零钱支付\n¥0.01")
        assertEquals(1L, record?.cents)
        assertEquals(false, record?.income)
    }

    @Test fun balanceNoticesAreRejected() {
        for (body in listOf("余额变动 ¥1", "账户余额变动 ¥1", "账户余额提醒 ¥1")) {
            assertNull(body, parsePaymentNotice("ALIPAY", "key", 0, "支付宝", body))
            assertNull(body, parsePaymentNotice("ALIPAY", "key", 0, "支付宝", "支付成功", body))
        }
    }

    @Test fun alipayBomAndQuotedFields() {
        val csv = "\uFEFF支付宝交易流水\r\n交易时间,交易对方,商品说明,收/支,金额,交易状态,交易订单号\r\n" +
            "2026-11-02 12:30:45,商户,\"商品, \"\"甲\"\"\r\n第二行\",支出,1.23,交易成功,0001\r\n" +
            "2026-02-30 12:30:45,商户,商品,支出,1.23,交易成功,0002\r\n" +
            "2026-11-02 12:30:45,商户,商品,收入,1.23,退款成功,0003\r\n"
        val result = parseBill(csv.byteInputStream())
        assertEquals(2, result.skipped)
        val record = result.records.single()
        assertEquals("ALIPAY", record.source)
        assertEquals("0001", record.externalId)
        assertEquals("商品, \"甲\"\n第二行", record.detail)
        assertEquals(123L, record.cents)
    }

    @Test fun wechatGb18030AndStableDistinctFallbackIds() {
        val csv = "微信支付账单\n交易时间,交易对方,商品,收/支,金额（元）,当前状态,交易单号\n" +
            "2026/11/02 12:30:45,张三,转账,收入,¥0.01,已收款,/\n".repeat(2) +
            "2026/11/02 12:30:45,张三,转账,不计收支,¥1,已收款,123"
        val bytes = csv.toByteArray(charset("GB18030"))
        val result = parseBill(bytes.inputStream())
        assertEquals(1, result.skipped)
        assertEquals(listOf("微信" to "张三", "微信" to "张三"),
            result.records.map { (if (it.source == "WECHAT") "微信" else it.source) to it.title })
        val ids = result.records.map { it.externalId }
        assertEquals(2, ids.distinct().size)
        assertEquals(ids, parseBill(bytes.inputStream()).records.map { it.externalId })
    }
    @Test fun genericShoppingPaymentNoticesAreAccepted() {
        val cases = listOf(
            Triple("com.xunmeng.pinduoduo", "拼多多", "实付款 ¥19.90"),
            Triple("com.ss.android.ugc.aweme", "抖音", "订单金额 ￥29.90"),
            Triple("com.taobao.taobao", "淘宝", "付款金额 39.00元"),
            Triple("com.example.shop", "某商城", "支付金额 ¥0.01")
        )
        for ((packageName, title, amount) in cases) {
            val record = parsePaymentNotice(packageName, "key", 0, title, "支付成功", amount)
            assertEquals(packageName, record?.source)
            assertEquals(false, record?.income)
            assertNotNull(record?.cents)
            assertEquals(packageName, paymentSource(packageName))
        }
        assertEquals("拼多多", paymentAppLabel("com.xunmeng.pinduoduo"))
        assertEquals("抖音", paymentAppLabel("com.ss.android.ugc.aweme"))
        assertEquals("淘宝", paymentAppLabel("com.taobao.taobao"))
        assertEquals("其他应用", paymentAppLabel("com.example.shop"))
        assertNull(paymentSource("com.hoshina.days"))
    }

    @Test fun genericMarketingAndChatNoticesAreRejected() {
        assertNull(parsePaymentNotice("com.xunmeng.pinduoduo", "key", 0, "拼多多", "支付成功攻略", "点击查看 ¥9.90"))
        assertNull(parsePaymentNotice("com.ss.android.ugc.aweme", "key", 0, "抖音", "支付成功", "直播间福利 ¥9.90"))
        assertNull(parsePaymentNotice("com.example.shop", "key", 0, "客服聊天", "支付成功 ¥9.90"))
        assertNull(parsePaymentNotice("com.example.shop", "key", 0, "某商城", "支付成功", "¥9.90", "原价 ¥19.90"))
        assertNull(parsePaymentNotice("com.example.shop", "key", 0, "某商城", "退款成功 ¥9.90"))
    }

    private val wechat = "微信支付账单\r\n交易时间,交易对方,商品,收/支,金额（元）,当前状态,交易单号\r\n" +
        "2026/11/02 12:30:45,张三,转账,收入,¥0.01,已收款,123\r\n"

    private fun checkWechat(bytes: ByteArray) {
        val record = parseBill(bytes.inputStream()).records.single()
        assertEquals("WECHAT", record.source)
        assertEquals(1L, record.cents)
        assertEquals("123", record.externalId)
    }

    @Test fun wechatUtf16LeBom() =
        checkWechat(byteArrayOf(-1, -2) + wechat.toByteArray(Charsets.UTF_16LE))

    @Test fun wechatUtf16BeBom() =
        checkWechat(byteArrayOf(-2, -1) + wechat.toByteArray(Charsets.UTF_16BE))

    @Test fun wechatUtf16WithoutBom() {
        checkWechat(wechat.toByteArray(Charsets.UTF_16LE))
        checkWechat(wechat.toByteArray(Charsets.UTF_16BE))
    }

    @Test fun zipAndXlsxHaveFormatHint() {
        for (magic in listOf(byteArrayOf(80, 75, 3, 4), byteArrayOf(80, 75, 5, 6))) {
            val error = assertThrows(BillException::class.java) { parseBill(magic.inputStream()) }
            assertTrue(error.message.orEmpty().contains("当前请解压/另存为 CSV"))
        }
    }
}
