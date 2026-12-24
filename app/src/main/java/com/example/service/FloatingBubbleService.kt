package com.example.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.SheetPilotApp
import com.example.core.ActionBubbleMode
import com.example.core.AppSettings
import com.example.core.AutomationEngine
import com.example.core.BotConfig
import com.example.core.ReplyChip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Persistent foreground overlay service using TWO separate WRAP_CONTENT windows:
 * 1) bubbleWindow: ONLY the draggable vertical column of round dark neon bubbles.
 * 2) chipWindow:   ONLY the reply chips, added when chips exist and REMOVED when empty,
 *                  positioned next to the bubbles and following drag/snap smoothly.
 * Every empty pixel outside a bubble or chip passes touches straight through to the app underneath.
 */
class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var engine: AutomationEngine
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Window 1: Bubbles only
    private var bubbleRoot: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    // Window 2: Chips only (added only when non-empty, removed when empty)
    private var chipRoot: LinearLayout? = null
    private var chipParams: WindowManager.LayoutParams? = null
    private var isChipWindowAdded = false

    // Optional confirmation dialog overlay (only when "Ask before sending" is ON)
    private var confirmOverlay: View? = null

    private var totpBubble: FrameLayout? = null
    private var totpBadge: TextView? = null
    private var nextRowBubble: FrameLayout? = null
    private var lockBubble: FrameLayout? = null
    private var sendBubble: FrameLayout? = null
    private var sendBadge: TextView? = null
    private var actionBubble: FrameLayout? = null
    private var actionIcon: TextView? = null

    private var snappedRight = true
    private var edgeAnimator: ValueAnimator? = null
    private var touchSlop = 12
    private var currentSettings = AppSettings()

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        engine = SheetPilotApp.getEngine(this)
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        currentSettings = engine.settings.value

        createNotificationChannel()
        startForegroundSafe()
        setupBubbleWindow()
        observeEngineState()
        engine.setServiceRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        edgeAnimator?.cancel()
        removeChipWindow()
        removeBubbleWindow()
        removeConfirmOverlay()
        serviceScope.cancel()
        engine.setServiceRunning(false)
    }

    private fun stopSelfCleanly() {
        engine.hapticTick()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundSafe() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingBubbleService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${BotConfig.APP_NAME} running")
            .setContentText("Long-press ☯ bubble to stop")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    // -------------------------------------------------------------------------
    // Window 1: Bubbles ONLY
    // -------------------------------------------------------------------------

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun setupBubbleWindow() {
        val (savedX, savedY, savedRight) = engine.prefs.loadBubblePosition()
        snappedRight = savedRight

        val bubbles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val (bTotp, tvTotpBadge) = createBubbleView(
            emoji = "☯",
            ringColor = Color.parseColor("#22D3EE"),
            badgeColor = Color.parseColor("#22D3EE"),
            badgeTextColor = Color.parseColor("#090C14"),
            withBadge = true
        )
        totpBubble = bTotp
        totpBadge = tvTotpBadge

        val (bNext, _) = createBubbleView(
            emoji = "👥",
            ringColor = Color.parseColor("#8B5CF6")
        )
        nextRowBubble = bNext

        val (bLock, _) = createBubbleView(
            emoji = "🔒",
            ringColor = Color.parseColor("#F59E0B")
        )
        lockBubble = bLock

        val (bSend, tvSendBadge) = createBubbleView(
            emoji = "📨",
            ringColor = Color.parseColor("#38BDF8"),
            badgeColor = Color.parseColor("#F59E0B"),
            badgeTextColor = Color.parseColor("#090C14"),
            withBadge = true
        )
        sendBubble = bSend
        sendBadge = tvSendBadge

        val (bAction, _) = createBubbleView(
            emoji = "❎",
            ringColor = Color.parseColor("#F43F5E")
        )
        actionBubble = bAction
        actionIcon = bAction.getChildAt(0) as? TextView
        bAction.visibility = View.GONE

        bubbles.addView(bTotp)
        bubbles.addView(bNext)
        bubbles.addView(bLock)
        bubbles.addView(bSend)
        bubbles.addView(bAction)

        attachBubbleTouch(bTotp, onTap = { engine.onBubbleTotpTap() }, onLongPress = { stopSelfCleanly() })
        attachBubbleTouch(bNext, onTap = { engine.onBubbleNextRowTap() })
        attachBubbleTouch(bLock, onTap = { engine.onBubbleLockTap() })
        attachBubbleTouch(bSend, onTap = { engine.onBubbleSendPayloadTap() })
        attachBubbleTouch(bAction, onTap = { engine.onBubbleActionStatusTap() })

        val metrics = resources.displayMetrics
        val bubbleW = dp(currentSettings.bubbleSizeDp)
        val defaultX = if (savedRight) (metrics.widthPixels - bubbleW).coerceAtLeast(0) else 0
        val startX = if (savedX >= 0) savedX.coerceIn(0, (metrics.widthPixels - bubbleW).coerceAtLeast(0)) else defaultX
        val startY = savedY.coerceIn(dp(60), (metrics.heightPixels - dp(260)).coerceAtLeast(dp(60)))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        bubbleRoot = bubbles
        bubbleParams = params
        applyBubbleAppearance(currentSettings)

        runCatching { windowManager.addView(bubbles, params) }
            .onFailure { engine.showToast("Overlay permission denied") }
    }

    private fun createBubbleView(
        emoji: String,
        ringColor: Int,
        badgeColor: Int = Color.parseColor("#22D3EE"),
        badgeTextColor: Int = Color.parseColor("#090C14"),
        withBadge: Boolean = false
    ): Pair<FrameLayout, TextView?> {
        val sizePx = dp(currentSettings.bubbleSizeDp)
        val container = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                bottomMargin = dp(8)
            }
            background = createBubbleDrawable(ringColor)
            elevation = dp(4).toFloat()
        }

        val iconView = TextView(this).apply {
            text = emoji
            setTextSize(TypedValue.COMPLEX_UNIT_SP, currentSettings.bubbleSizeDp * 0.40f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        container.addView(iconView)

        var badgeView: TextView? = null
        if (withBadge) {
            badgeView = TextView(this).apply {
                visibility = View.GONE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTextColor(badgeTextColor)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(1), dp(4), dp(1))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(badgeColor)
                }
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    bottomMargin = dp(1)
                }
            }
            container.addView(badgeView)
        }
        return container to badgeView
    }

    private fun createBubbleDrawable(ringColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EB0B0F1A"))
            setStroke(dp(2), ringColor)
        }
    }

    private fun applyBubbleAppearance(settings: AppSettings) {
        currentSettings = settings
        val sizePx = dp(settings.bubbleSizeDp)
        val iconSp = settings.bubbleSizeDp * 0.40f
        bubbleRoot?.alpha = settings.bubbleOpacity
        chipRoot?.alpha = settings.bubbleOpacity

        lockBubble?.visibility = if (settings.showLockBubble) View.VISIBLE else View.GONE

        val list = listOf(totpBubble, nextRowBubble, lockBubble, sendBubble, actionBubble)
        for (bubble in list) {
            bubble ?: continue
            val lp = bubble.layoutParams as? LinearLayout.LayoutParams ?: continue
            lp.width = sizePx
            lp.height = sizePx
            bubble.layoutParams = lp
            (bubble.getChildAt(0) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, iconSp)
        }
        repositionChipWindow()
    }

    // -------------------------------------------------------------------------
    // Window 2: Separate Chips Overlay (WRAP_CONTENT, removed when empty!)
    // -------------------------------------------------------------------------

    private fun renderChips(chips: List<ReplyChip>) {
        if (chips.isEmpty()) {
            removeChipWindow()
            return
        }

        val container = chipRoot ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = currentSettings.bubbleOpacity
        }.also { chipRoot = it }

        container.removeAllViews()
        container.gravity = if (snappedRight) Gravity.END else Gravity.START

        for (chip in chips) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#EB101726"))
                    setStroke(dp(1), Color.parseColor("#6622D3EE"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
                elevation = dp(3).toFloat()
                isClickable = true
                isFocusable = true
                setOnClickListener { engine.onChipTap(chip) }
            }

            val labelTv = TextView(this).apply {
                text = chip.displayLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTextColor(Color.parseColor("#94A3B8"))
                includeFontPadding = false
            }

            val valueTv = TextView(this).apply {
                text = chip.value
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(Color.parseColor("#E2F8FF"))
                typeface = Typeface.MONOSPACE
                includeFontPadding = false
                maxWidth = dp(170)
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
            }

            card.addView(labelTv)
            card.addView(valueTv)
            container.addView(card)
        }

        // Measure exact chip window width/height so it hugs the bubbles with zero wasted area
        val wSpec = View.MeasureSpec.makeMeasureSpec(dp(180), View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST)
        container.measure(wSpec, hSpec)
        val measuredW = container.measuredWidth

        val bParams = bubbleParams ?: return
        val gap = dp(8)
        val targetX = if (snappedRight) {
            (bParams.x - measuredW - gap).coerceAtLeast(0)
        } else {
            val bubbleW = bubbleRoot?.width?.takeIf { it > 0 } ?: dp(currentSettings.bubbleSizeDp)
            (bParams.x + bubbleW + gap)
        }

        if (!isChipWindowAdded) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = targetX
                y = bParams.y
            }
            chipParams = params
            runCatching {
                windowManager.addView(container, params)
                isChipWindowAdded = true
            }
        } else {
            chipParams?.let { cp ->
                cp.x = targetX
                cp.y = bParams.y
                runCatching { windowManager.updateViewLayout(container, cp) }
            }
        }
    }

    private fun repositionChipWindow() {
        if (!isChipWindowAdded) return
        val cRoot = chipRoot ?: return
        val cp = chipParams ?: return
        val bp = bubbleParams ?: return

        cRoot.gravity = if (snappedRight) Gravity.END else Gravity.START
        val wSpec = View.MeasureSpec.makeMeasureSpec(dp(180), View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST)
        cRoot.measure(wSpec, hSpec)
        val chipW = cRoot.measuredWidth.takeIf { it > 0 } ?: cRoot.width
        val bubbleW = bubbleRoot?.width?.takeIf { it > 0 } ?: dp(currentSettings.bubbleSizeDp)
        val gap = dp(8)

        cp.x = if (snappedRight) {
            (bp.x - chipW - gap).coerceAtLeast(0)
        } else {
            bp.x + bubbleW + gap
        }
        cp.y = bp.y
        runCatching { windowManager.updateViewLayout(cRoot, cp) }
    }

    private fun removeChipWindow() {
        if (!isChipWindowAdded) return
        chipRoot?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        isChipWindowAdded = false
        chipParams = null
    }

    // -------------------------------------------------------------------------
    // State observers
    // -------------------------------------------------------------------------

    private fun observeEngineState() {
        serviceScope.launch {
            engine.settings.collect { settings ->
                applyBubbleAppearance(settings)
            }
        }

        serviceScope.launch {
            combine(engine.isActionBubbleVisible, engine.actionBubbleMode) { visible, mode ->
                visible to mode
            }.collect { (visible, mode) ->
                val b = actionBubble ?: return@collect
                b.visibility = if (visible) View.VISIBLE else View.GONE
                val isComplete = mode == ActionBubbleMode.COMPLETE
                actionIcon?.text = if (isComplete) "✅" else "❎"
                b.background = createBubbleDrawable(
                    Color.parseColor(if (isComplete) "#10B981" else "#F43F5E")
                )
            }
        }

        serviceScope.launch {
            engine.totpCountdownSec.collect { rem ->
                val badge = totpBadge ?: return@collect
                if (rem != null && rem > 0) {
                    badge.visibility = View.VISIBLE
                    badge.text = "${rem}s"
                    val urgent = rem <= 6
                    val c = Color.parseColor(if (urgent) "#F43F5E" else "#22D3EE")
                    (badge.background as? GradientDrawable)?.setColor(c)
                    totpBubble?.background = createBubbleDrawable(c)
                } else {
                    badge.visibility = View.GONE
                    totpBubble?.background = createBubbleDrawable(Color.parseColor("#22D3EE"))
                }
            }
        }

        serviceScope.launch {
            engine.pendingWritesCount.collect { count ->
                val badge = sendBadge ?: return@collect
                if (count > 0) {
                    badge.visibility = View.VISIBLE
                    badge.text = if (count > 9) "9+" else "$count"
                } else {
                    badge.visibility = View.GONE
                }
            }
        }

        serviceScope.launch {
            engine.chips.collect { chips ->
                renderChips(chips)
            }
        }

        serviceScope.launch {
            engine.pendingConfirm2faSecret.collect { secret ->
                if (secret != null) showConfirm2faOverlay(secret) else removeConfirmOverlay()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Smooth Drag + Edge Snap (chips window follows bubble window!)
    // -------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubbleTouch(
        view: View,
        onTap: () -> Unit,
        onLongPress: (() -> Unit)? = null
    ) {
        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false
        var longPressTriggered = false

        val longPressRunnable = Runnable {
            if (!isDragging && onLongPress != null) {
                longPressTriggered = true
                onLongPress()
            }
        }

        view.setOnTouchListener { v, event ->
            val bp = bubbleParams ?: return@setOnTouchListener false
            val bRoot = bubbleRoot ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    edgeAnimator?.cancel()
                    initialX = bp.x
                    initialY = bp.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    longPressTriggered = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
                    if (onLongPress != null) {
                        mainHandler.postDelayed(longPressRunnable, 650L)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (isDragging) {
                        val metrics = resources.displayMetrics
                        val w = bRoot.width.takeIf { it > 0 } ?: dp(currentSettings.bubbleSizeDp)
                        val h = bRoot.height.takeIf { it > 0 } ?: dp(260)
                        bp.x = (initialX + dx).coerceIn(0, (metrics.widthPixels - w).coerceAtLeast(0))
                        bp.y = (initialY + dy).coerceIn(dp(24), (metrics.heightPixels - h).coerceAtLeast(dp(24)))
                        runCatching { windowManager.updateViewLayout(bRoot, bp) }
                        repositionChipWindow()
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (isDragging) snapToNearestEdge() else if (!longPressTriggered) onTap()
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToNearestEdge() {
        val bp = bubbleParams ?: return
        val bRoot = bubbleRoot ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val w = bRoot.width.takeIf { it > 0 } ?: dp(currentSettings.bubbleSizeDp)
        val centerX = bp.x + w / 2
        val targetRight = centerX >= screenWidth / 2
        val targetX = if (targetRight) (screenWidth - w).coerceAtLeast(0) else 0

        snappedRight = targetRight

        edgeAnimator?.cancel()
        edgeAnimator = ValueAnimator.ofInt(bp.x, targetX).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                bp.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(bRoot, bp) }
                repositionChipWindow()
            }
            start()
        }
        engine.prefs.saveBubblePosition(targetX, bp.y, targetRight)
    }

    // -------------------------------------------------------------------------
    // Optional confirmation dialog for 🔒 ("Ask before sending")
    // -------------------------------------------------------------------------

    private fun showConfirm2faOverlay(secret: String) {
        removeConfirmOverlay()
        val masked = if (secret.length > 8) "${secret.take(4)}••••${secret.takeLast(4)}" else "••••"

        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#88000000"))
            setOnClickListener { engine.dismissSend2faDialog() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#111726"))
                setStroke(dp(1), Color.parseColor("#66F59E0B"))
            }
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(dp(290), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        val title = TextView(this).apply {
            text = "🔒 Send 2FA Secret to Bot?"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val body = TextView(this).apply {
            text = "Secret ($masked) is already copied. Send it to your bot now?"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, dp(16))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val cancelBtn = TextView(this).apply {
            text = "Cancel"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { engine.dismissSend2faDialog() }
        }

        val sendBtn = TextView(this).apply {
            text = "Send"
            setTextColor(Color.parseColor("#090C14"))
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#F59E0B"))
            }
            setOnClickListener { engine.confirmSend2faToBot() }
        }

        buttons.addView(cancelBtn)
        buttons.addView(sendBtn)
        card.addView(title)
        card.addView(body)
        card.addView(buttons)
        backdrop.addView(card)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        confirmOverlay = backdrop
        runCatching { windowManager.addView(backdrop, params) }
    }

    private fun removeConfirmOverlay() {
        val view = confirmOverlay ?: return
        runCatching { windowManager.removeView(view) }
        confirmOverlay = null
    }

    private fun removeBubbleWindow() {
        val view = bubbleRoot ?: return
        runCatching { windowManager.removeView(view) }
        bubbleRoot = null
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val CHANNEL_ID = "sheet_pilot_floating"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.example.action.STOP_FLOATING"

        fun start(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java)
            context.stopService(intent)
        }
    }
}
