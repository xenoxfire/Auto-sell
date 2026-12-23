package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay

/**
 * AccessibilityService that locates visible EMPTY editable fields in on-screen order
 * (top to bottom) across native apps, browsers, and WebViews, and fills them via
 * ACTION_SET_TEXT with automatic fallback to focus + ACTION_PASTE from clipboard.
 */
class AutoPasteAccessibilityService : AccessibilityService() {

    data class PasteResult(
        val success: Boolean,
        val filledCount: Int,
        val method: String,
        val message: String
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Lightweight event-driven architecture: no heavy background polling needed here.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
    }

    /**
     * Finds the first two visible, empty editable fields (top to bottom) and fills them
     * with `value1` (Column A) and `value2` (Column B).
     */
    suspend fun pasteTwoFields(value1: String, value2: String): PasteResult {
        val values = listOf(value1, value2)
        val targets = findEmptyEditableNodes()

        if (targets.isEmpty()) {
            return PasteResult(
                success = false,
                filledCount = 0,
                method = "none",
                message = "No empty text fields found on screen"
            )
        }

        var filled = 0
        var usedPasteFallback = false
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val originalClip: ClipData? = runCatching { cm.primaryClip }.getOrNull()

        val countToFill = minOf(values.size, targets.size)
        for (i in 0 until countToFill) {
            val node = targets[i]
            val value = values[i]
            val okSetText = trySetText(node, value)
            if (okSetText) {
                filled++
            } else {
                val okPaste = tryClipboardPaste(node, value, cm)
                if (okPaste) {
                    filled++
                    usedPasteFallback = true
                }
            }
        }

        // Restore previous clipboard only if we borrowed it for fallback paste
        if (usedPasteFallback && originalClip != null) {
            delay(180)
            runCatching { cm.setPrimaryClip(originalClip) }
        }

        val methodLabel = if (usedPasteFallback) "SET_TEXT + PASTE fallback" else "ACTION_SET_TEXT"
        return if (filled > 0) {
            PasteResult(
                success = true,
                filledCount = filled,
                method = methodLabel,
                message = "Filled $filled of 2 fields"
            )
        } else {
            PasteResult(
                success = false,
                filledCount = 0,
                method = methodLabel,
                message = "Could not write into detected fields"
            )
        }
    }

    private fun findEmptyEditableNodes(): List<AccessibilityNodeInfo> {
        val candidates = ArrayList<Pair<Rect, AccessibilityNodeInfo>>()
        val visitedRoots = ArrayList<AccessibilityNodeInfo>()

        // Prefer active window first, then inspect interactive application windows (helps WebViews/split-screen)
        rootInActiveWindow?.let { visitedRoots.add(it) }
        windows?.forEach { win ->
            if (win.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) {
                win.root?.let { root ->
                    if (root.packageName != packageName && visitedRoots.none { it == root }) {
                        visitedRoots.add(root)
                    }
                }
            }
        }

        for (root in visitedRoots) {
            collectEditableNodes(root, candidates)
        }

        // Sort strictly top-to-bottom (small row tolerance), then left-to-right
        return candidates
            .sortedWith(compareBy({ it.first.top / 16 }, { it.first.left }))
            .map { it.second }
    }

    private fun collectEditableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<Pair<Rect, AccessibilityNodeInfo>>
    ) {
        if (node == null) return
        if (node.isVisibleToUser && node.isEnabled && isLikelyEditable(node) && isEffectivelyEmpty(node)) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 24 && rect.height() > 16) {
                out.add(rect to node)
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun isLikelyEditable(node: AccessibilityNodeInfo): Boolean {
        if (node.isEditable) return true
        val cls = node.className?.toString().orEmpty()
        if (cls.contains("EditText", ignoreCase = true) ||
            cls.contains("AutoCompleteTextView", ignoreCase = true)
        ) {
            return true
        }
        // Check WebView / browser contentEditable inputs that expose SET_TEXT action
        val hasSetText = node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        return hasSetText && !cls.contains("TextView", ignoreCase = true)
    }

    private fun isEffectivelyEmpty(node: AccessibilityNodeInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) {
            return true
        }
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return true
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.trim().orEmpty()
        } else ""
        return hint.isNotEmpty() && text == hint
    }

    private fun trySetText(node: AccessibilityNodeInfo, value: String): Boolean {
        return runCatching {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
    }

    private suspend fun tryClipboardPaste(
        node: AccessibilityNodeInfo,
        value: String,
        cm: ClipboardManager
    ): Boolean {
        return runCatching {
            cm.setPrimaryClip(ClipData.newPlainText("SheetPilot", value))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            delay(100)
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
    }

    companion object {
        @Volatile
        var instance: AutoPasteAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }
}
