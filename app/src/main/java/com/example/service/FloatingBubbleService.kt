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
 * Foreground overlay service showing ONE draggable window with a column of dark neon-ringed
 * emoji bubbles and monospace reply chips beside them.
 *
 * Bubble order (top to bottom):
 *   ☯ (TOTP copy + countdown; LONG-PRESS stops everything)
 *   👥 (Next row + auto-paste Col A/B + start bot commands)
 *   🔒 (Copy 2FA secret or ask confirm to send to bot)
 *   📨 (Send ALL clipboard text to bot + sheet; turns ❎ -> ✅)
 *   ❎ / ✅ (Hidden until 👥 tapped)
 */
class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var engine: AutomationEngine
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayRoot: LinearLayout? = null
    private var bubbleColumn: LinearLayout? = null
    private var chipColumn: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var confirmOverlay: View? = null

    private var totpBubble: FrameLayout? = null
    private var totpIcon: TextView? = null
    private var totpBadge: TextView? = null
    private var nextRowBubble: FrameLayout? = null
    private var lockBubble: FrameLayout? = null
    private var sendBubble: FrameLayout? = null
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
        setupOverlayWindow()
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
        removeOverlayWindow()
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
    // ONE Overlay Window: Bubbles + Side Monospace Chips
    // -------------------------------------------------------------------------

    private fun setupOverlayWindow() {
        val (savedX, savedY, savedRight) = engine.prefs.loadBubblePosition()
        snappedRight = savedRight

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            clipChildren = false
            clipToPadding = false
        }

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (snappedRight) Gravity.END else Gravity.START
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }

        val bubbles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val (bTotp, tvTotpIcon, tvTotpBadge) = createBubbleView(
            emoji = "☯",
            ringColor = Color.parseColor("#22D3EE"), // Neon cyan
            showBadge = true
        )
        totpBubble = bTotp
        totpIcon = tvTotpIcon
        totpBadge = tvTotpBadge

        val (bNext, _, _) = createBubbleView(
            emoji = "👥",
            ringColor = Color.parseColor("#8B5CF6") // Electric violet
        )
        nextRowBubble = bNext

        val (bLock, _, _) = createBubbleView(
            emoji = "🔒",
            ringColor = Color.parseColor("#F59E0B") // Amber gold
        )
        lockBubble = bLock

        val (bSend, _, _) = createBubbleView(
            emoji = "📨",
            ringColor = Color.parseColor("#38BDF8") // Sky cyan
        )
        sendBubble = bSend

        val (bAction, tvActionIcon, _) = createBubbleView(
            emoji = "❎",
            ringColor = Color.parseColor("#F43F5E") // Rose for cancel initially
        )
        actionBubble = bAction
        actionIcon = tvActionIcon
        bAction.visibility = View.GONE

        bubbles.addView(bTotp)
        bubbles.addView(bNext)
        bubbles.addView(bLock)
        bubbles.addView(bSend)
        bubbles.addView(bAction)

        // Attach drag + tap + long-press handlers on every bubble so dragging works anywhere on the bar
        attachBubbleTouch(bTotp, onTap = { engine.onBubbleTotpTap() }, onLongPress = { stopSelfCleanly() })
        attachBubbleTouch(bNext, onTap = { engine.onBubbleNextRowTap() })
        attachBubbleTouch(bLock, onTap = { engine.onBubbleLockTap() })
        attachBubbleTouch(bSend, onTap = { engine.onBubbleSendPayloadTap() })
        attachBubbleTouch(bAction, onTap = { engine.onBubbleActionStatusTap() })

        overlayRoot = root
        bubbleColumn = bubbles
        chipColumn = chips

        arrangeColumnsForSide()

        val metrics = resources.displayMetrics
        val defaultX = if (savedRight) metrics.widthPixels else 0
        val startX = if (savedX >= 0) savedX else defaultX
        val startY = savedY.coerceIn(dp(60), (metrics.heightPixels - dp(260)).coerceAtLeast(dp(60)))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        layoutParams = params
        applyBubbleAppearance(currentSettings)

        runCatching { windowManager.addView(root, params) }
            .onFailure { engine.showToast("Overlay permission denied") }
    }

    private fun arrangeColumnsForSide() {
        val root = overlayRoot ?: return
        val bubbles = bubbleColumn ?: return
        val chips = chipColumn ?: return
        root.removeAllViews()
        chips.gravity = if (snappedRight) Gravity.END else Gravity.START
        if (snappedRight) {
            root.addView(chips)
            root.addView(bubbles)
        } else {
            root.addView(bubbles)
            root.addView(chips)
        }
    }

    private fun createBubbleView(
        emoji: String,
        ringColor: Int,
        showBadge: Boolean = false
    ): Triple<FrameLayout, TextView, TextView?> {
        val sizePx = dp(currentSettings.bubbleSizeDp)
        val container = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                bottomMargin = dp(8)
            }
            background = createBubbleDrawable(ringColor)
            elevation = dp(6).toFloat()
        }

        val iconView = TextView(this).apply {
            text = emoji
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (currentSettings.bubbleSizeDp * 0.40f))
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        container.addView(iconView)

        var badgeView: TextView? = null
        if (showBadge) {
            badgeView = TextView(this).apply {
                visibility = View.GONE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTextColor(Color.parseColor("#090C14"))
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(1), dp(4), dp(1))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#22D3EE"))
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

        return Triple(container, iconView, badgeView)
    }

    private fun createBubbleDrawable(ringColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EB0B0F1A")) // Near-black circle
            setStroke(dp(2), ringColor)
        }
    }

    private fun applyBubbleAppearance(settings: AppSettings) {
        currentSettings = settings
        val sizePx = dp(settings.bubbleSizeDp)
        val iconSp = settings.bubbleSizeDp * 0.40f
        overlayRoot?.alpha = settings.bubbleOpacity

        val list = listOf(totpBubble, nextRowBubble, lockBubble, sendBubble, actionBubble)
        for (bubble in list) {
            bubble ?: continue
            val lp = bubble.layoutParams as? LinearLayout.LayoutParams ?: continue
            lp.width = sizePx
            lp.height = sizePx
            bubble.layoutParams = lp
            val firstChild = bubble.getChildAt(0) as? TextView
            firstChild?.setTextSize(TypedValue.COMPLEX_UNIT_SP, iconSp)
        }
    }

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
                    (badge.background as? GradientDrawable)?.setColor(
                        Color.parseColor(if (urgent) "#F43F5E" else "#22D3EE")
                    )
                    totpBubble?.background = createBubbleDrawable(
                        Color.parseColor(if (urgent) "#F43F5E" else "#22D3EE")
                    )
                } else {
                    badge.visibility = View.GONE
                    totpBubble?.background = createBubbleDrawable(Color.parseColor("#22D3EE"))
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
                if (secret != null) {
                    showConfirm2faOverlay(secret)
                } else {
                    removeConfirmOverlay()
                }
            }
        }
    }

    private fun renderChips(chips: List<ReplyChip>) {
        val container = chipColumn ?: return
        container.removeAllViews()
        if (chips.isEmpty()) return

        for (chip in chips) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#E6101726"))
                    setStroke(dp(1), Color.parseColor("#5522D3EE"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
                elevation = dp(4).toFloat()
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
                ellipsize = android.text.TextUtils.TruncateAt.END
            }

            card.addView(labelTv)
            card.addView(valueTv)
            container.addView(card)
        }
    }

    // -------------------------------------------------------------------------
    // Smooth drag + edge snap + tap + long-press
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
            val params = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    edgeAnimator?.cancel()
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    longPressTriggered = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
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
                        val rootW = overlayRoot?.width ?: dp(60)
                        val rootH = overlayRoot?.height ?: dp(260)
                        params.x = (initialX + dx).coerceIn(0, (metrics.widthPixels - rootW).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(dp(24), (metrics.heightPixels - rootH).coerceAtLeast(dp(24)))
                        runCatching { windowManager.updateViewLayout(overlayRoot, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (isDragging) {
                            snapToNearestEdge()
                        } else if (!longPressTriggered) {
                            onTap()
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToNearestEdge() {
        val params = layoutParams ?: return
        val root = overlayRoot ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val rootWidth = root.width.coerceAtLeast(dp(60))
        val centerX = params.x + rootWidth / 2
        val targetRight = centerX >= screenWidth / 2
        val targetX = if (targetRight) (screenWidth - rootWidth).coerceAtLeast(0) else 0

        if (snappedRight != targetRight) {
            snappedRight = targetRight
            arrangeColumnsForSide()
        }

        edgeAnimator?.cancel()
        edgeAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val value = anim.animatedValue as Int
                params.x = value
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
        engine.prefs.saveBubblePosition(targetX, params.y, targetRight)
    }

    // -------------------------------------------------------------------------
    // Floating confirmation dialog for 🔒 ("Send 2FA secret to bot")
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
            text = "Active row secret ($masked) will be sent directly to your Telegram bot."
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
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

    private fun removeOverlayWindow() {
        val view = overlayRoot ?: return
        runCatching { windowManager.removeView(view) }
        overlayRoot = null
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
