package com.erthi.amanah

import android.content.ContentValues
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.os.LocaleListCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ApplicationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val captureDigests = mutableMapOf<List<Byte>, String>()

    @Test
    fun pinDashboardDocumentsSettingsBackupLocaleAndBackground() {
        setLanguage("ar")
        capture("01-onboarding-ar")
        clickText(R.string.btn_start)
        waitForTag("pin-entry")
        compose.onNodeWithTag("pin-entry").assertIsDisplayed()
        compose.onNodeWithTag("pin-confirm").assertExists()
        compose.onNodeWithTag("pin-save").assertExists().assertIsNotEnabled()
        capture("02-create-pin-ar")
        compose.onNodeWithTag("pin-entry").performScrollTo().performTextReplacement("672495")
        compose.onNodeWithTag("pin-confirm").performScrollTo().performTextReplacement("672495")
        compose.onNodeWithTag("pin-acknowledge").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("pin-save").performScrollTo().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)

        waitForText(R.string.nav_home, timeoutMillis = 30_000)
        capture("03-dashboard-ar")
        assertScreenCaptureBlocked()
        clickText(R.string.nav_vault)
        compose.onNodeWithText("خزنة كلمات المرور").assertIsDisplayed()
        assertScreenCaptureBlocked()
        capture("12-vault-ar")
        clickBack()
        waitForText(R.string.nav_home)
        verifyWillDraftEditingAndSearch()
        clickBack()
        waitForText(R.string.nav_home)
        assertScreenCaptureBlocked()
        clickText(R.string.nav_documents)
        waitForText(R.string.documents_empty)
        capture("04-documents-ar")
        compose.onNodeWithContentDescription(text(R.string.documents_add_record)).performClick()
        compose.onNodeWithText(text(R.string.documents_name)).assertIsDisplayed()
        capture("05-add-document-ar", dialog = true)
        clickText(R.string.btn_cancel)
        clickBack()

        clickText(R.string.nav_backup)
        capture("06-backup-ar")
        compose.onNodeWithText("استعادة نسخة محمولة").performScrollTo().assertIsDisplayed()
        clickBack()
        compose.onNodeWithContentDescription(text(R.string.nav_more)).performClick()
        clickText(R.string.settings_title)
        capture("07-settings-ar")
        clickText(R.string.settings_language)
        waitForText(R.string.language_picker_title)
        capture("08-language-picker-ar")

        setLanguage("fa")
        waitForText(R.string.language_picker_title)
        compose.activityRule.scenario.onActivity {
            assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, it.resources.configuration.layoutDirection)
        }
        capture("09-language-picker-fa")
        setLanguage("en")
        waitForText(R.string.language_picker_title)
        compose.activityRule.scenario.onActivity {
            assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, it.resources.configuration.layoutDirection)
        }
        capture("10-language-picker-en")

        shell("input keyevent ${KeyEvent.KEYCODE_HOME}")
        SystemClock.sleep(400)
        val packageName = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        shell("am start -n $packageName/com.erthi.amanah.MainActivity")
        waitForTag("unlock-entry")
        capture("11-unlock-en")

        // Verify the file picker separately so its outcome does not suppress screen evidence.
        compose.onNodeWithTag("unlock-entry").performScrollTo().performTextInput("672495")
        compose.onNodeWithTag("unlock-button").performScrollTo().performClick()
        waitForText(R.string.nav_home)
        clickText(R.string.nav_backup)
        compose.onNodeWithText("Restore portable backup").performScrollTo().assertIsDisplayed()
        clickBack()
        clickText(R.string.nav_documents)
        waitForText(R.string.documents_empty)
        compose.onNodeWithContentDescription(text(R.string.documents_add_record)).performClick()
        clickText(R.string.documents_attach)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.elapsedRealtime() + 12_000
        var activePackage: String?
        do {
            activePackage = automation.rootInActiveWindow?.packageName?.toString()
            if (activePackage?.endsWith(".documentsui") == true) break
            SystemClock.sleep(300)
        } while (SystemClock.elapsedRealtime() < deadline)
        check(activePackage?.endsWith(".documentsui") == true) {
            "Document picker did not gain accessibility focus: $activePackage"
        }
        shell("input keyevent ${KeyEvent.KEYCODE_BACK}")
        waitForText(R.string.documents_empty)
        compose.onAllNodesWithTag("unlock-entry").assertCountEquals(0)
        verifySystemAppearance()
    }

    private fun verifySystemAppearance() {
        val originalMode = shell("cmd uimode night").trim().substringAfterLast(' ')
        check(originalMode in setOf("auto", "no", "yes", "custom")) { "Unknown night mode: $originalMode" }
        val modeAtStart = compose.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val modes = listOf("no" to Configuration.UI_MODE_NIGHT_NO, "yes" to Configuration.UI_MODE_NIGHT_YES)
        try {
            for ((setting, expected) in modes.sortedBy { (_, mode) -> mode == modeAtStart }) {
                shell("cmd uimode night $setting")
                compose.waitUntil(15_000) {
                    runCatching {
                        (compose.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == expected
                    }.getOrDefault(false)
                }
                assertScreenCaptureBlocked()
                val unlock = compose.onAllNodesWithTag("unlock-entry")
                if (unlock.fetchSemanticsNodes().isNotEmpty()) {
                    unlock.onFirst().performScrollTo().performTextReplacement("672495")
                    compose.onNodeWithTag("unlock-button").performScrollTo().assertIsEnabled()
                        .performSemanticsAction(SemanticsActions.OnClick)
                }
                val home = text(R.string.nav_home)
                val documents = text(R.string.documents_empty)
                compose.waitUntil(15_000) {
                    compose.onAllNodes(hasText(home) or hasText(documents))
                        .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
                }
            }
        } finally {
            shell("cmd uimode night $originalMode")
        }
    }

    private fun assertScreenCaptureBlocked() {
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            val secureFlag = WindowManager.LayoutParams.FLAG_SECURE
            assertEquals(secureFlag, it.window.attributes.flags and secureFlag)
        }
    }

    private fun setLanguage(tag: String) {
        compose.activityRule.scenario.onActivity {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
        compose.waitUntil(12_000) {
            compose.activity.resources.configuration.locales[0].language == tag
        }
    }

    private fun verifyWillDraftEditingAndSearch() {
        clickText(R.string.nav_will)
        val list = compose.onNodeWithTag("will-list")
        list.assertExists()
        capture("13-wills-ar")
        list.performScrollToNode(hasText(text(R.string.will_write)))
        clickText(R.string.will_write)
        waitForTag("will-title")
        capture("14-create-will-ar")
        compose.onNodeWithTag("will-title").performTextInput("Synthetic draft 01")
        compose.onNodeWithTag("will-body").performTextInput("Synthetic will text for testing")
        compose.onNodeWithContentDescription(text(R.string.will_save_draft)).performClick()
        waitForTag("will-list")
        compose.waitUntil(12_000) {
            runCatching { list.performScrollToNode(hasContentDescription(text(R.string.will_edit))) }.isSuccess
        }
        compose.onNodeWithContentDescription(text(R.string.will_edit)).performClick()
        compose.waitUntil(12_000) {
            compose.onAllNodes(hasTestTag("will-title") and hasText("Synthetic draft 01"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        capture("15-edit-will-ar")
        compose.onNodeWithTag("will-title").performTextReplacement("Synthetic edited draft")
        compose.onNodeWithContentDescription(text(R.string.will_save_draft)).performClick()
        waitForTag("will-list")
        list.performScrollToNode(hasTestTag("will-search"))
        compose.onNodeWithTag("will-search").performTextInput("edited draft")
        list.performScrollToNode(hasText("Synthetic edited draft"))
        compose.onNodeWithText("Synthetic edited draft").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("will-search"))
        compose.onNodeWithTag("will-search").performTextReplacement("Synthetic draft 01")
        list.performScrollToNode(hasText(text(R.string.will_no_matches)))
        compose.onNodeWithText(text(R.string.will_no_matches)).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("will-search"))
        compose.onNodeWithTag("will-search").performTextReplacement("edited draft")
        val delete = text(R.string.btn_delete)
        list.performScrollToNode(hasContentDescription(delete))
        compose.onNodeWithContentDescription(delete).performClick()
        clickText(R.string.btn_cancel)
        compose.onNodeWithText("Synthetic edited draft").assertIsDisplayed()
        compose.onNodeWithContentDescription(delete).performClick()
        clickText(R.string.btn_delete)
        compose.waitUntil(12_000) {
            compose.onAllNodesWithText("Synthetic edited draft")
                .fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
        }
    }

    private fun capture(name: String, dialog: Boolean = false) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val activity = compose.activity
        val window = if (dialog) {
            val root = compose.onNode(isDialog()).fetchSemanticsNode().root as ViewRootForTest
            generateSequence(root.view) { it.parent as? View }
                .filterIsInstance<DialogWindowProvider>().first().window
        } else activity.window
        val decor = window.decorView
        val handler = Handler(Looper.getMainLooper())
        try {
            lateinit var png: ByteArray
            var digest: List<Byte>? = null
            repeat(3) { attempt ->
                if (digest == null) {
                    val finished = CountDownLatch(1)
                    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                    var result = PixelCopy.ERROR_UNKNOWN
                    try {
                        compose.runOnUiThread {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            // Copy the current app window after a rendered frame reaches its surface.
                            decor.viewTreeObserver.registerFrameCommitCallback {
                                PixelCopy.request(window, bitmap, { status ->
                                    result = status
                                    finished.countDown()
                                }, handler)
                            }
                            decor.invalidate()
                        }
                        check(finished.await(5, TimeUnit.SECONDS)) { "No rendered frame for $name" }
                        if (result == PixelCopy.SUCCESS) {
                            val bytes = ByteArrayOutputStream()
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
                            png = bytes.toByteArray()
                            val key = MessageDigest.getInstance("SHA-256").digest(png).toList()
                            if (key !in captureDigests) digest = key
                            else if (attempt == 2) error("$name duplicates ${captureDigests[key]}")
                        }
                    } finally {
                        if (finished.count == 0L) bitmap.recycle()
                    }
                }
            }
            captureDigests[checkNotNull(digest) { "PixelCopy failed for $name" }] = name
            val resolver = activity.contentResolver
            val metadata = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/ErthiScreenEvidence")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, metadata))
            try {
                requireNotNull(resolver.openOutputStream(uri)).use { it.write(png) }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } finally {
            compose.runOnUiThread { window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
    }

    private fun text(id: Int): String = compose.activity.getString(id)

    private fun clickBack() = compose.onNodeWithContentDescription(text(R.string.btn_back)).performClick()

    private fun clickText(id: Int) {
        waitForText(id)
        compose.onAllNodesWithText(text(id)).filter(hasClickAction()).onFirst().performClick()
    }

    private fun waitForText(id: Int, timeoutMillis: Long = 12_000) {
        val value = text(id)
        compose.waitUntil(timeoutMillis) {
            compose.onAllNodesWithText(value).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(12_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText() }
}
