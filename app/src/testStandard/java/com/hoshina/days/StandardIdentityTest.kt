package com.hoshina.days

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StandardIdentityTest {
    @Test fun keepsStandardIdentityAndNana() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("com.hoshina.days", context.packageName)
        assertEquals("星奈手帐", context.getString(R.string.app_name))
        assertEquals(R.drawable.gemini, petImages.last())
    }
}
