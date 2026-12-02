package com.hoshina.days

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger

class JournalTest {
    @Test fun parsesPositiveAmountsExactly() {
        assertEquals(1L, parseCents("0.01"))
        assertEquals(1234L, parseCents("12.34"))
        assertEquals(120L, parseCents(" 1.2 "))
        assertEquals(Long.MAX_VALUE, parseCents("92233720368547758.07"))
    }

    @Test fun rejectsInvalidAmountsAndOverflow() {
        listOf("", "0", "0.00", "-1", "+1", "1.001", "1.", "1e2", "1,000", "92233720368547758.08")
            .forEach { assertNull(it, parseCents(it)) }
    }

    @Test fun computesMonthlyBalanceInCents() {
        val totals = listOf(Entry(day = 1, cents = 10000, income = true, category = "工资", note = ""),
            Entry(day = 2, cents = 1234, income = false, category = "餐饮", note = "")).totals()
        assertEquals(BigInteger.valueOf(10000), totals.income)
        assertEquals(BigInteger.valueOf(1234), totals.expense)
        assertEquals(BigInteger.valueOf(8766), totals.balance)
        assertEquals("¥87.66", yuan(totals.balance))
    }

    @Test fun measuresEmptyPartialAndCompleteProgress() {
        assertEquals(0f, emptyList<Plan>().progress().fraction, 0f)
        val plan = Plan(day = 1, title = "阅读", minute = null, note = "")
        val partial = listOf(plan, plan.copy(done = true)).progress()
        assertEquals(PlanProgress(1, 2), partial)
        assertEquals(0.5f, partial.fraction, 0f)
        assertEquals(1f, listOf(plan.copy(done = true)).progress().fraction, 0f)
    }

    @Test fun ordersByCompletionTimeAndId() {
        val plan = Plan(day = 1, title = "阅读", minute = null, note = "")
        val records = listOf(plan.copy(id = 5), plan.copy(id = 2, minute = 60),
            plan.copy(id = 1, minute = 20, done = true), plan.copy(id = 4), plan.copy(id = 3, minute = 30))
        assertEquals(listOf(3L, 2L, 4L, 5L, 1L), records.ordered().map { it.id })
    }
}
