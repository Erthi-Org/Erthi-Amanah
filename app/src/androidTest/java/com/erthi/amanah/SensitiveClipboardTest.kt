package com.erthi.amanah

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SensitiveClipboardTest {
    @Test
    fun vaultClipIsMarkedSensitiveAndExpiryPreservesNewerClip() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val focusDeadline = SystemClock.elapsedRealtime() + 10_000
            var focused = false
            do {
                scenario.onActivity { focused = it.hasWindowFocus() }
                if (!focused) SystemClock.sleep(100)
            } while (!focused && SystemClock.elapsedRealtime() < focusDeadline)
            assertTrue("The activity must have clipboard focus", focused)

            scenario.onActivity { activity ->
                val clipboard = requireNotNull(activity.getSystemService(ClipboardManager::class.java))
                activity.sensitiveClipboard.copy("Vault clipboard fixture", "synthetic-clipboard-value")
                assertTrue(
                    clipboard.primaryClipDescription?.extras
                        ?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true,
                )
                clipboard.setPrimaryClip(ClipData.newPlainText("Replacement fixture", "synthetic-replacement"))
            }

            SystemClock.sleep(31_000)
            scenario.onActivity { activity ->
                activity.sensitiveClipboard.clearExpired()
                val clipboard = requireNotNull(activity.getSystemService(ClipboardManager::class.java))
                assertEquals("Replacement fixture", clipboard.primaryClipDescription?.label?.toString())
                if (android.os.Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
                else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
