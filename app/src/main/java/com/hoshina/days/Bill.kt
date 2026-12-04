package com.hoshina.days

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal class BillException(message: String) : Exception(message)
internal data class BillResult(val records: List<ImportRecord>, val skipped: Int)

private const val MAX_BYTES = 10 * 1024 * 1024
private const val MAX_LINES = 10_000
internal const val AMOUNT = """(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]{1,2})?"""
private val billAmount = Regex("""[¥￥]?\s*($AMOUNT)\s*元?""")

internal fun billCents(text: String): Long? =
    billAmount.matchEntire(text.trim())?.groupValues?.get(1)?.replace(",", "")?.let(::parseCents)

private data class CsvRow(val line: Int, val fields: List<String>)

private fun csvRows(text: String): List<CsvRow> {
    val rows = mutableListOf<CsvRow>()
    var fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var closed = false
    var line = 1
    var start = 1
    var index = 0
    fun finishField() {
        fields.add(field.toString())
        field.clear()
        closed = false
    }
    fun finishRow() {
        finishField()
        rows.add(CsvRow(start, fields))
        fields = mutableListOf()
        start = line + 1
    }
    while (index < text.length) {
        if (line > MAX_LINES) throw BillException("账单超过 10000 行")
        val char = text[index++]
        when {
            char == '\n' || char == '\r' -> {
                if (char == '\r' && text.getOrNull(index) == '\n') index++
                if (quoted) field.append('\n') else finishRow()
                line++
            }
            quoted && char == '"' -> {
                if (text.getOrNull(index) == '"') {
                    field.append('"')
                    index++
                } else {
                    quoted = false
                    closed = true
                }
            }
            quoted -> field.append(char)
            char == ',' -> finishField()
            char == '"' && field.isEmpty() && !closed -> quoted = true
            closed && char.isWhitespace() -> Unit
            closed -> throw BillException("第 ${line} 行的 CSV 引号格式有误")
            else -> field.append(char)
        }
    }
    if (quoted) throw BillException("第 ${start} 行的 CSV 引号未闭合")
    if (fields.isNotEmpty() || field.isNotEmpty() || closed) finishRow()
    return rows
}

private val dates = listOf("uuuu-MM-dd HH:mm:ss", "uuuu/MM/dd HH:mm:ss").map {
    DateTimeFormatter.ofPattern(it).withResolverStyle(ResolverStyle.STRICT)
}
private val excluded = Regex("退款|退回|关闭|失败|取消|撤销|待支付|待付款|待收款|待接收|处理中|未支付|未收款|不计收支")

internal fun parseBill(input: InputStream): BillResult {
    val buffer = ByteArray(8192)
    val output = java.io.ByteArrayOutputStream()
    while (true) {
        val count = input.read(buffer)
        if (count == -1) break
        if (output.size() + count > MAX_BYTES) throw BillException("账单超过 10 MB")
        output.write(buffer, 0, count)
    }
    val bytes = output.toByteArray()

    fun startsWith(vararg prefix: Int) = bytes.size >= prefix.size &&
        prefix.indices.all { bytes[it].toInt() and 0xff == prefix[it] }
    if (startsWith(0x50, 0x4b, 3, 4) || startsWith(0x50, 0x4b, 5, 6) ||
        startsWith(0x50, 0x4b, 7, 8)) {
        throw BillException("检测到 ZIP/XLSX 文件，当前请解压/另存为 CSV")
    }

    val (encoding, offset) = when {
        startsWith(0xef, 0xbb, 0xbf) -> Charsets.UTF_8 to 3
        startsWith(0xff, 0xfe) -> Charsets.UTF_16LE to 2
        startsWith(0xfe, 0xff) -> Charsets.UTF_16BE to 2
        else -> {
            val pairs = minOf(bytes.size / 2, 8192)
            val evenNuls = (0 until pairs).count { bytes[it * 2] == 0.toByte() }
            val oddNuls = (0 until pairs).count { bytes[it * 2 + 1] == 0.toByte() }
            val detected = when {
                oddNuls >= 4 && oddNuls * 10 >= pairs && oddNuls > evenNuls * 8 -> Charsets.UTF_16LE
                evenNuls >= 4 && evenNuls * 10 >= pairs && evenNuls > oddNuls * 8 -> Charsets.UTF_16BE
                else -> null
            }
            detected to 0
        }
    }
    fun decode(charset: Charset) =
        charset.newDecoder().decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
    val text = try {
        if (encoding != null) decode(encoding)
        else try {
            decode(Charsets.UTF_8)
        } catch (_: CharacterCodingException) {
            decode(Charset.forName("GB18030"))
        }
    } catch (_: CharacterCodingException) {
        throw BillException("无法识别账单编码，请选择 UTF-8、UTF-16 或 GB18030 CSV")
    }
    if (text.any { it == '\u0000' || it == '\ufffd' }) throw BillException("无法识别账单编码")
    val rows = csvRows(text)
    fun normalize(value: String) = value.trim().replace("（", "(").replace("）", ")")
        .replace(Regex("\\s+"), "")
    val headerIndex = rows.indexOfFirst { row ->
        val names = row.fields.map(::normalize)
        names.any { it in listOf("交易时间", "付款时间") } &&
            names.any { it in listOf("收/支", "收支", "收入/支出", "收支类型") } &&
            names.any { it in listOf("金额", "金额(元)", "交易金额", "交易金额(元)") }
    }
    if (headerIndex < 0) throw BillException("未找到交易表头，请选择官方个人账单 CSV 并检查编码")
    val header = rows[headerIndex].fields.map(::normalize)
    val preamble = rows.take(headerIndex).flatMap { it.fields }.joinToString(" ")
    val source = when {
        "微信" in preamble || "交易单号" in header -> "WECHAT"
        "支付宝" in preamble || "交易订单号" in header || "商品说明" in header -> "ALIPAY"
        "当前状态" in header || "商品" in header -> "WECHAT"
        else -> throw BillException("无法识别账单平台，请使用支付宝或微信官方 CSV")
    }
    fun column(vararg names: String) = header.indexOfFirst { it in names }
    val time = column("交易时间", "付款时间")
    val direction = column("收/支", "收支", "收入/支出", "收支类型")
    val amount = column("金额", "金额(元)", "交易金额", "交易金额(元)")
    val party = column("交易对方", "商户", "对方")
    val product = column("商品", "商品说明", "商品名称", "商品描述")
    val status = column("交易状态", "当前状态", "状态")
    val order = column("交易订单号", "交易单号", "订单号", "交易号")
    val type = column("交易类型", "交易分类", "类型")
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    var skipped = 0
    val records = rows.drop(headerIndex + 1).mapNotNull { row ->
        fun get(index: Int) = row.fields.getOrNull(index)?.trim().orEmpty()
        val timestamp = get(time)
        if (row.fields.size < 3 || row.fields.all { it.isBlank() }) return@mapNotNull null
        val day = dates.firstNotNullOfOrNull {
            runCatching { LocalDateTime.parse(timestamp, it).toLocalDate().toEpochDay() }.getOrNull()
        }
        val cents = billCents(get(amount))
        val flow = get(direction)
        if (day == null || cents == null || flow !in listOf("收入", "支出") ||
            excluded.containsMatchIn(get(status)) || excluded.containsMatchIn(get(type))) {
            skipped++
            return@mapNotNull null
        }
        val title = get(party).takeUnless { it == "/" || it == "-" }.orEmpty()
        val detail = get(product).takeUnless { it == "/" || it == "-" }.orEmpty()
        val id = get(order).takeUnless { it in listOf("", "/", "-", "--") } ?: "csv:$hash:${row.line}"
        ImportRecord(source = source, externalId = id, day = day, cents = cents,
            income = flow == "收入", title = title.ifBlank { detail.ifBlank { "账单交易" } },
            detail = detail)
    }
    return BillResult(records, skipped)
}


