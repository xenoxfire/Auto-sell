package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * AccessibilityService providing:
 * - Fast clipboard reading under Android 10+
 * - Auto-paste of Column A & B into the first two empty editable fields
 * - Event-driven auto-tap for "Log in", Column A value, and "Next" (ACTION_CLICK + dispatchGesture fallback)
 * - Auto-fill of labeled "Full name" field (+ optional fallback to first empty field)
 */
class AutoPasteAccessibilityService : AccessibilityService() {

    data class PasteResult(
        val success: Boolean,
        val filledCount: Int,
        val method: String,
        val message: String
    )

    data class AutoActionResult(
        val success: Boolean,
        val message: String
    )

    private val uiChangeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 32)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            uiChangeEvents.tryEmit(Unit)
        }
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
     * Reads exact raw clipboard text using the AccessibilityService context (allowed on Android 10+).
     */
    fun readClipboardText(): String {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return@runCatching ""
            if (clip.itemCount == 0) return@runCatching ""
            val item = clip.getItemAt(0)
            item.text?.toString() ?: item.coerceToText(this)?.toString().orEmpty()
        }.getOrDefault("")
    }

    /**
     * Finds the first two visible, empty editable fields (top to bottom) and fills them
     * with `value1` (Column A) and `value2` (Column B).
     */
    suspend fun pasteTwoFields(value1: String, value2: String): PasteResult {
        val values = listOf(value1, value2)
        val targets = findEmptyEditableNodes()

        if (targets.isEmpty()) {
            return PasteResult(false, 0, "none", "No empty text fields found on screen")
        }

        var filled = 0
        var usedPasteFallback = false
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val originalClip: ClipData? = runCatching { cm.primaryClip }.getOrNull()

        val countToFill = minOf(values.size, targets.size)
        for (i in 0 until countToFill) {
            val node = targets[i]
            val value = values[i]
            if (trySetText(node, value)) {
                filled++
            } else if (tryClipboardPaste(node, value, cm)) {
                filled++
                usedPasteFallback = true
            }
        }

        if (usedPasteFallback && originalClip != null) {
            delay(180)
            runCatching { cm.setPrimaryClip(originalClip) }
        }

        val methodLabel = if (usedPasteFallback) "SET_TEXT + PASTE fallback" else "ACTION_SET_TEXT"
        return if (filled > 0) {
            PasteResult(true, filled, methodLabel, "Filled $filled of 2 fields")
        } else {
            PasteResult(false, 0, methodLabel, "Could not write into detected fields")
        }
    }

    /**
     * Finds and taps a visible node whose text or contentDescription matches any of `buttonNames`
     * (case/whitespace insensitive). Uses ACTION_CLICK with dispatchGesture center-tap fallback.
     */
    suspend fun tapButtonByNames(
        buttonNames: List<String>,
        timeoutSec: Int
    ): AutoActionResult {
        val normalizedTargets = buttonNames.map { normalizeCompact(it) }.filter { it.isNotEmpty() }
        if (normalizedTargets.isEmpty()) {
            return AutoActionResult(false, "No button names configured")
        }
        val deadlineMs = System.currentTimeMillis() + (timeoutSec.coerceIn(1, 30) * 1000L)

        while (System.currentTimeMillis() <= deadlineMs) {
            val match = findNodeMatching { node ->
                val textNorm = normalizeCompact(node.text?.toString().orEmpty())
                val descNorm = normalizeCompact(node.contentDescription?.toString().orEmpty())
                val exactMatch = normalizedTargets.any { target ->
                    (textNorm.isNotEmpty() && textNorm == target) ||
                        (descNorm.isNotEmpty() && descNorm == target)
                }
                if (exactMatch) true else {
                    // Fallback: clickable button whose label contains the target word
                    node.isClickable && normalizedTargets.any { target ->
                        (textNorm.isNotEmpty() && textNorm.contains(target)) ||
                            (descNorm.isNotEmpty() && descNorm.contains(target))
                    }
                }
            }
            if (match != null) {
                val ok = clickNodeOrGesture(match)
                if (ok) {
                    val label = match.text?.toString()?.takeIf { it.isNotBlank() }
                        ?: match.contentDescription?.toString().orEmpty()
                    return AutoActionResult(true, "Tapped button \"$label\"")
                }
            }
            waitForUiChangeOrRetry()
        }
        return AutoActionResult(false, "Button not found (${buttonNames.joinToString("/")})")
    }

    /**
     * Waits for an on-screen text/contentDescription matching `targetValue` (ignoring case & spaces),
     * preferring non-editable nodes so we tap the loaded page entry rather than the login input box.
     */
    suspend fun tapTextMatchingValue(
        targetValue: String,
        timeoutSec: Int
    ): AutoActionResult {
        val targetNorm = normalizeCompact(targetValue)
        if (targetNorm.isEmpty()) {
            return AutoActionResult(false, "Column A value is empty")
        }
        val deadlineMs = System.currentTimeMillis() + (timeoutSec.coerceIn(1, 30) * 1000L)

        while (System.currentTimeMillis() <= deadlineMs) {
            // Prefer exact non-editable visible match first (loaded page result)
            val nonEditableExact = findNodeMatching { node ->
                !isLikelyEditable(node) && matchesCompact(node, targetNorm, allowContains = false)
            }
            val candidate = nonEditableExact ?: findNodeMatching { node ->
                !isLikelyEditable(node) && matchesCompact(node, targetNorm, allowContains = true)
            }
            if (candidate != null) {
                val ok = clickNodeOrGesture(candidate)
                if (ok) return AutoActionResult(true, "Tapped \"$targetValue\"")
            }
            waitForUiChangeOrRetry()
        }
        return AutoActionResult(false, "Text \"$targetValue\" not found within ${timeoutSec}s")
    }

    /**
     * Waits for an empty editable field matching `fieldLabels` (e.g. "Full name"),
     * fills it with `value`, and immediately taps the `nextButtonNames` button (e.g. "Next").
     * Falls back to the first empty editable field ONLY when `fallbackToFirstEmpty` is true.
     */
    suspend fun fillLabeledFieldAndTapNext(
        value: String,
        fieldLabels: List<String>,
        nextButtonNames: List<String>,
        fallbackToFirstEmpty: Boolean,
        timeoutSec: Int
    ): AutoActionResult {
        val labelTargets = fieldLabels.map { normalizeCompact(it) }.filter { it.isNotEmpty() }
        val deadlineMs = System.currentTimeMillis() + (timeoutSec.coerceIn(1, 30) * 1000L)
        var targetField: AccessibilityNodeInfo? = null
        var usedFallback = false

        while (System.currentTimeMillis() <= deadlineMs) {
            val allEmpty = findEmptyEditableNodes()
            val labeled = if (labelTargets.isNotEmpty()) {
                allEmpty.firstOrNull { node -> matchesFieldLabel(node, labelTargets) }
            } else null

            if (labeled != null) {
                targetField = labeled
                break
            }
            waitForUiChangeOrRetry()
        }

        if (targetField == null && fallbackToFirstEmpty) {
            targetField = findEmptyEditableNodes().firstOrNull()
            usedFallback = targetField != null
        }

        if (targetField == null) {
            return AutoActionResult(
                false,
                "Field \"${fieldLabels.joinToString("/")}\" not found within ${timeoutSec}s"
            )
        }

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val originalClip = runCatching { cm.primaryClip }.getOrNull()
        var pasted = trySetText(targetField, value)
        if (!pasted) {
            pasted = tryClipboardPaste(targetField, value, cm)
            if (pasted && originalClip != null) {
                delay(150)
                runCatching { cm.setPrimaryClip(originalClip) }
            }
        }
        if (!pasted) {
            return AutoActionResult(false, "Could not fill target field")
        }

        // Wait briefly for Next button to become active after text entry
        delay(80)
        val nextRes = tapButtonByNames(nextButtonNames, timeoutSec = 5)
        val fieldNote = if (usedFallback) "fallback field" else "\"${fieldLabels.firstOrNull() ?: "Full name"}\""
        return if (nextRes.success) {
            AutoActionResult(true, "Filled $fieldNote & tapped Next")
        } else {
            AutoActionResult(true, "Filled $fieldNote (${nextRes.message})")
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private suspend fun waitForUiChangeOrRetry() {
        withTimeoutOrNull(100L) {
            uiChangeEvents.first()
        }
    }

    private suspend fun clickNodeOrGesture(node: AccessibilityNodeInfo): Boolean {
        // Walk up clickable parent chain first
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.isEnabled) {
                val clicked = runCatching { current.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                    .getOrDefault(false)
                if (clicked) return true
            }
            current = current.parent
            depth++
        }
        // Fallback: tap center of node bounds via dispatchGesture
        return dispatchCenterTap(node)
    }

    private suspend fun dispatchCenterTap(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.isEmpty || rect.centerX() <= 0 || rect.centerY() <= 0) return false
        val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val deferred = CompletableDeferred<Boolean>()
        val started = runCatching {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        deferred.complete(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        deferred.complete(false)
                    }
                },
                null
            )
        }.getOrDefault(false)
        if (!started) return false
        return withTimeoutOrNull(1000L) { deferred.await() } ?: false
    }

    private fun getSearchRoots(): List<AccessibilityNodeInfo> {
        val visited = ArrayList<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { root ->
            if (root.packageName != packageName) visited.add(root)
        }
        windows?.forEach { win ->
            if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                win.root?.let { root ->
                    if (root.packageName != packageName && visited.none { it == root }) {
                        visited.add(root)
                    }
                }
            }
        }
        return visited
    }

    private fun findNodeMatching(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (root in getSearchRoots()) {
            val found = searchTree(root, predicate)
            if (found != null) return found
        }
        return null
    }

    private fun searchTree(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && predicate(node)) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 8 && r.height() > 8) return node
        }
        for (i in 0 until node.childCount) {
            val hit = searchTree(node.getChild(i), predicate)
            if (hit != null) return hit
        }
        return null
    }

    private fun findEmptyEditableNodes(): List<AccessibilityNodeInfo> {
        val candidates = ArrayList<Pair<Rect, AccessibilityNodeInfo>>()
        for (root in getSearchRoots()) {
            collectEditableNodes(root, candidates)
        }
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
        for (i in 0 until node.childCount) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun matchesFieldLabel(node: AccessibilityNodeInfo, targets: List<String>): Boolean {
        val parts = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.let { parts.add(it) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            node.tooltipText?.toString()?.let { parts.add(it) }
        }
        node.contentDescription?.toString()?.let { parts.add(it) }
        node.text?.toString()?.let { parts.add(it) }
        node.viewIdResourceName?.let { parts.add(it) }
        // Also inspect immediate previous sibling / parent label text (common in WebViews!)
        val parent = node.parent
        if (parent != null) {
            for (i in 0 until parent.childCount) {
                val sib = parent.getChild(i) ?: continue
                if (sib == node) break
                sib.text?.toString()?.let { parts.add(it) }
                sib.contentDescription?.toString()?.let { parts.add(it) }
            }
        }
        val normalizedParts = parts.map { normalizeCompact(it) }.filter { it.isNotEmpty() }
        return targets.any { target ->
            normalizedParts.any { p -> p == target || p.contains(target) }
        }
    }

    private fun matchesCompact(
        node: AccessibilityNodeInfo,
        targetNorm: String,
        allowContains: Boolean
    ): Boolean {
        val t = normalizeCompact(node.text?.toString().orEmpty())
        val d = normalizeCompact(node.contentDescription?.toString().orEmpty())
        return if (allowContains) {
            (t.isNotEmpty() && t.contains(targetNorm)) || (d.isNotEmpty() && d.contains(targetNorm))
        } else {
            (t.isNotEmpty() && t == targetNorm) || (d.isNotEmpty() && d == targetNorm)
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

        internal fun normalizeCompact(raw: String): String {
            return raw.lowercase().replace(Regex("\\s+"), "")
        }
    }
}
