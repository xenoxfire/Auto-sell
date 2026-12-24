package com.example.service

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred

/**
 * Tiny transparent focusable Activity used ONLY as a fallback on Android 10+
 * when reading the clipboard from a background overlay service returns empty/null.
 * Reads the exact raw clipboard string in onWindowFocusChanged(true), completes
 * the waiting deferred, and finishes immediately with zero animation.
 */
class ClipboardReaderActivity : Activity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val exactText = runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return@runCatching ""
            if (clip.itemCount == 0) return@runCatching ""
            val item = clip.getItemAt(0)
            item.text?.toString() ?: item.coerceToText(this)?.toString().orEmpty()
        }.getOrDefault("")
        completeRequest(exactText)
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!handled) {
            handled = true
            completeRequest("")
        }
    }

    companion object {
        @Volatile
        private var pendingDeferred: CompletableDeferred<String>? = null

        fun launchForClipboard(context: Context): CompletableDeferred<String> {
            pendingDeferred?.cancel()
            val deferred = CompletableDeferred<String>()
            pendingDeferred = deferred
            val intent = Intent(context, ClipboardReaderActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            runCatching { context.startActivity(intent) }
                .onFailure { deferred.complete("") }
            return deferred
        }

        private fun completeRequest(text: String) {
            val d = pendingDeferred
            pendingDeferred = null
            if (d != null && !d.isCompleted) {
                d.complete(text)
            }
        }
    }
}
