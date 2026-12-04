package com.hoshina.days

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.YearMonth

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
// Wider windows can leave Compose text-field dialogs perpetually measuring on Robolectric.
@Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h960dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityAcceptanceTest {
    private val ui = createAndroidComposeRule<MainActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @get:Rule
    val isolation: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            // Robolectric creates a new Application per test, but AndroidX's factory
            // caches the first Application in the sandbox.
            ReflectionHelpers.setStaticField(AndroidViewModelFactory::class.java, "_instance", null)
            context.deleteDatabase("hoshina.db")
        }
        override fun after() { context.deleteDatabase("hoshina.db") }
    }).around(ui)

    @Test
    fun planCanBeAddedCompletedEditedAndDeleted() {
        await("完成 0 / 0 项")
        click("＋ 新增计划")
        field("标题").performTextInput("阅读 30 分钟")
        field("时间", substring = true).performTextInput("09:30")
        click("保存")
        await("完成 0 / 1 项")
        await("阅读 30 分钟")
        ui.onNodeWithText("09:30").assertIsDisplayed()
        val checkbox = ui.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        checkbox.assertIsOff().performClick()
        await("100%")
        checkbox.assertIsOn()
        ui.onNodeWithContentDescription(petDescription).performClick()
        await("哇，今天的计划都完成啦！")
        screenshot("pet-standard-v1_3")

        click("编辑")
        field("标题").performTextReplacement("阅读 45 分钟")
        click("保存")
        await("阅读 45 分钟")
        ui.onNodeWithText("阅读 30 分钟").assertDoesNotExist()
        ui.onNodeWithText("100%").assertIsDisplayed()

        click("编辑")
        deleteRecord()
        await("完成 0 / 0 项")
        ui.onNodeWithText("阅读 45 分钟").assertDoesNotExist()
    }

    @Test
    fun ledgerUpdatesBalanceFiltersAndPersistsAfterDatabaseCloses() {
        val activityDbPath = ui.activity.getDatabasePath("hoshina.db").canonicalFile
        click("账本")
        await("资产总额")
        click("＋ 新增流水")
        field("金额（元）").performTextInput("12.34")
        ui.onNodeWithText("餐饮", substring = true).performClick()
        click("保存")
        awaitTotal("¥-12.34")

        click("＋ 新增流水")
        click("＋ 收入")
        field("金额（元）").performTextInput("100")
        ui.onNodeWithText("工资", substring = true).performClick()
        click("保存")
        awaitTotal("¥87.66")
        ui.onNodeWithText("自动记账").assertIsDisplayed()
        ui.onNodeWithText("导入账单").assertDoesNotExist()
        screenshot("accounts-v1_3")
        ui.onNodeWithTag("floating-nana").performTouchInput {
            swipe(center, center - androidx.compose.ui.geometry.Offset(0f, 600f))
        }
        scrollToLedgerText("支出 −¥12.34")
        await("支出 −¥12.34")
        scrollToLedgerText("收入 +¥100.00")
        await("收入 +¥100.00")

        click("支出")
        scrollToLedgerText("支出 −¥12.34")
        await("支出 −¥12.34")
        ui.onNodeWithText("收入 +¥100.00").assertDoesNotExist()
        awaitTotal("¥87.66")
        click("收入")
        scrollToLedgerText("收入 +¥100.00")
        await("收入 +¥100.00")
        ui.onNodeWithText("支出 −¥12.34").assertDoesNotExist()
        ui.onNode(hasText("编辑") and hasClickAction()).performScrollTo().performClick()
        await("编辑流水")
        deleteRecord()
        awaitTotal("¥-12.34")
        scrollToLedgerText("这个月还没有收入")
        ui.onNodeWithText("这个月还没有收入").assertIsDisplayed()

        // Closing the scenario leaves the process-wide Room instance available to the listener.
        assertEquals(activityDbPath, context.getDatabasePath("hoshina.db").canonicalFile)
        assertTrue("Missing on-disk database at $activityDbPath", activityDbPath.isFile)
        ui.activityRule.scenario.close()
        assertTrue("Database missing after close at $activityDbPath", activityDbPath.isFile)
        val month = YearMonth.now()
        val reopened = Room.databaseBuilder(context, JournalDatabase::class.java, "hoshina.db").build()
        try {
            val records = runBlocking {
                withTimeout(10_000) {
                    reopened.journal().entries(
                        month.atDay(1).toEpochDay(),
                        month.plusMonths(1).atDay(1).toEpochDay()
                    ).first()
                }
            }
            assertEquals("Reopened $activityDbPath for $month", 1, records.size)
            val expense = records.single()
            assertEquals(1234L, expense.cents)
            assertEquals("餐饮", expense.category)
            assertEquals(false, expense.income)
        } finally {
            reopened.close()
        }
    }

    @Test
    fun ledgerShowsAndReviewsIncomingTransactions() {
        click("账本")
        await("资产总额")
        runBlocking {
            JournalStore.get(context).imports().insert(listOf(ImportRecord(
                source = "ALIPAY", externalId = "acceptance", day = java.time.LocalDate.now().toEpochDay(),
                cents = 1234, income = false, title = "示例商户"
            )))
        }
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("自动记账"))
        await("自动记账")
        await("未开启")
        awaitTotal("¥0.00")
        await("1")
        screenshot("ledger-auto")
        click("自动记账")
        await("待确认 1")
        click("待确认 1")
        await("支付宝 · 支出 ¥12.34")
        await("示例商户")
        click("全部入账")
        await("没有待确认的交易")
        click("关闭")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("资产总额"))
        awaitTotal("¥-12.34")
    }

    @Test
    fun assetDialogCreatesAndDeletesCalibration() {
        click("账本")
        awaitTotal("¥0.00")
        click("管理资产")
        ui.onAllNodes(hasText("实际余额（元）") and hasSetTextAction()).onFirst()
            .performTextReplacement("-2.50")
        click("保存资产")
        awaitTotal("¥-2.50")
        click("支出")
        ui.onNodeWithText("平账校准").assertDoesNotExist()
        click("全部")
        click("删除")
        click("确认删除")
        awaitTotal("¥0.00")
    }

    @Test
    fun batchSelectionRespectsFilters() {
        val dao = JournalStore.get(context).journal()
        val day = java.time.LocalDate.now().toEpochDay()
        runBlocking {
            dao.save(Entry(day = day, cents = 100, income = false, category = "餐饮", note = "第一笔"))
            dao.save(Entry(day = day, cents = 200, income = false, category = "交通", note = "第二笔"))
            dao.save(Entry(day = day, cents = 500, income = true, category = "工资", note = "保留"))
            dao.save(Entry(day = YearMonth.now().minusMonths(1).atDay(1).toEpochDay(),
                cents = 700, income = false, category = "其他", note = "上月"))
        }
        click("账本")
        awaitTotal("¥-5.00")
        click("多选")
        val first = hasTestTag("select-entry-1")
        val second = hasTestTag("select-entry-2")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(first)
        ui.onNode(first).performClick().assertIsOn()
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(second)
        ui.onNode(second).performClick().assertIsOn()
        click("支出")
        await("已选 0 条")
        click("全选")
        await("已选 2 条")
        click("删除")
        await("删除 2 条流水？")
        click("确认删除")
        awaitTotal("¥-2.00")
        assertEquals(setOf("保留", "上月"), runBlocking { dao.allEntries().first().map { it.note }.toSet() })
    }

    @Test
    fun petRespondsToTouchAndKeepsItsPositionAcrossTabs() {
        val pet = ui.onNodeWithTag("floating-nana")
        val before = pet.fetchSemanticsNode().boundsInRoot
        pet.performTouchInput { swipe(center, center - androidx.compose.ui.geometry.Offset(125f, 160f)) }
        val after = pet.fetchSemanticsNode().boundsInRoot
        assertTrue(after.left < before.left && after.top < before.top)
        click("账本")
        assertEquals(after, pet.fetchSemanticsNode().boundsInRoot)
        pet.performTouchInput { click() }
        ui.onNodeWithText(petReplies.first()).assertIsDisplayed()
    }

    private fun scrollToLedgerText(label: String) {
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label))
    }

    private fun click(label: String) {
        val target = hasText(label) and hasClickAction()
        if (ui.onAllNodes(target).fetchSemanticsNodes().isEmpty()) {
            ui.onNode(hasScrollToNodeAction()).performScrollToNode(target)
        }
        ui.onNode(target).performClick()
    }

    private fun field(label: String, substring: Boolean = false) =
        ui.onNode(hasText(label, substring = substring) and hasSetTextAction())

    private fun awaitTotal(value: String) {
        val total = hasTestTag("ledger-total") and hasText(value)
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("ledger-total"))
        ui.waitUntilExactlyOneExists(total, timeoutMillis = 10_000)
        ui.onNode(total).assertIsDisplayed()
    }

    private fun await(label: String) {
        ui.waitUntilExactlyOneExists(hasText(label), timeoutMillis = 10_000)
        ui.onNodeWithText(label).assertIsDisplayed()
    }

    private fun deleteRecord() {
        click("删除")
        await("删除这条记录？")
        click("确认删除")
    }

    private fun screenshot(name: String) {
        val dir = File(requireNotNull(System.getProperty("acceptance.output")))
        check(dir.isDirectory || dir.mkdirs())
        val bitmap = ui.runOnIdle {
            val root = ui.activity.findViewById<View>(android.R.id.content)
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also {
                root.draw(Canvas(it))
            }
        }
        val flavorName = if (ui.activity.packageName.endsWith(".dafeiyu")) {
            when (name) {
                "pet-standard-v1_3" -> "pet-dafeiyu-v1_3"
                "accounts-v1_3" -> "accounts-dafeiyu-v1_3"
                else -> "$name-dafeiyu"
            }
        } else name
        val file = dir.resolve("$flavorName.png")
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        assertTrue(file.length() > 0)
    }
}

