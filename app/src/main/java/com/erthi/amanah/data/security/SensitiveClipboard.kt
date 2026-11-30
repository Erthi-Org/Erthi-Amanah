package com.erthi.amanah.data.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Owns only the clipboard entry created by a vault copy action. Main-thread use only. */
@Singleton
class SensitiveClipboard @Inject constructor(@ApplicationContext context: Context) {
    private val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
    private val handler = Handler(Looper.getMainLooper())
    private val clearWhenExpired = Runnable { clearExpired() }
    private var ownedToken: String? = null
    private var expiresAt = 0L

    fun copy(label: String, password: String) {
        val token = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(label, password)
        clip.description.extras = PersistableBundle().apply {
            // The platform uses the same key on SDKs where the constant is available.
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putString(TOKEN_KEY, token)
        }
        clipboard.setPrimaryClip(clip)
        ownedToken = token
        expiresAt = SystemClock.elapsedRealtime() + LIFETIME_MS
        handler.removeCallbacks(clearWhenExpired)
        handler.postDelayed(clearWhenExpired, LIFETIME_MS)
    }

    fun clearExpired() {
        val token = ownedToken ?: return
        if (SystemClock.elapsedRealtime() < expiresAt) return

        // Android may restrict clipboard reads while the activity lacks focus.
        // Keep the ownership token so we can retry when focus returns.
        val description = clipboard.primaryClipDescription ?: return
        if (description.extras?.getString(TOKEN_KEY) == token) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
        ownedToken = null
    }

    private companion object {
        const val TOKEN_KEY = "com.erthi.amanah.clipboard_token"
        const val LIFETIME_MS = 30_000L
    }
}
