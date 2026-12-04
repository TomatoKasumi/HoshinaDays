package com.hoshina.days

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FishOverlayTest {
    @Test fun deniedPermissionDoesNotStartService() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("com.hoshina.days.dafeiyu", app.packageName)
        assertEquals("星奈手帐·大肥鱼", app.getString(R.string.app_name))
        assertEquals(R.drawable.fish_idle, petImages.last())
        assertEquals(4, petImages.toSet().size)
        assertFalse(Settings.canDrawOverlays(app))
        assertFalse(startFishOverlay(app))
        assertNull(shadowOf(app).nextStartedService)
    }
}
