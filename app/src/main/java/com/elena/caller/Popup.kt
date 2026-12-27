package com.elena.caller

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** The card over the call screen, and the notification that stays after the call. */
@SuppressLint("StaticFieldLeak") // only ever holds the application context
object Popup {
    const val CHANNEL = "caller"
    const val CHANNEL_QUIET = "caller_quiet"
    private const val NO_CALL_TIMEOUT = 60_000L

    private val main = Handler(Looper.getMainLooper())
    private var view: LinearLayout? = null
    private var showing: String? = null
    private var stopWatching: (() -> Unit)? = null
    private val timeout = Runnable { hide() }

    fun show(ctx: Context, c: Caller, test: Boolean = false) {
        main.post {
            hide()
            showing = c.info.key
            if (Settings.canDrawOverlays(ctx)) {
                addView(ctx, c)
                main.postDelayed(timeout, if (test) 15_000L else NO_CALL_TIMEOUT)
                if (!test) watchCall(ctx)
            }
            notify(ctx, c, blocked = false)
        }
    }

    /** New details for the same call. Ignored if the card has gone or shows another caller. */
    fun update(ctx: Context, c: Caller) {
        main.post {
            if (showing != c.info.key) return@post
            view?.let { fill(ctx, it, c) }
            notify(ctx, c, blocked = false)
        }
    }

    fun hide() {
        main.removeCallbacks(timeout)
        stopWatching?.invoke()
        stopWatching = null
        showing = null
        view?.let { v ->
            try {
                v.context.getSystemService(WindowManager::class.java).removeView(v)
            } catch (e: IllegalArgumentException) {
                // the system already took the window away
            }
        }
        view = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addView(ctx: Context, c: Caller) {
        val wm = ctx.getSystemService(WindowManager::class.java)
        val prefs = Prefs(ctx)
        val d = ctx.resources.displayMetrics
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * d.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        fill(ctx, card, c)
        val lp = WindowManager.LayoutParams(
            d.widthPixels - (24 * d.density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = if (prefs.popupY >= 0) prefs.popupY else d.heightPixels * 2 / 5
        }
        var downY = 0f
        var startY = 0
        card.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.y = (startY + (e.rawY - downY).toInt()).coerceIn(0, d.heightPixels - v.height)
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> prefs.popupY = lp.y
            }
            true
        }
        try {
            wm.addView(card, lp)
            view = card
        } catch (e: RuntimeException) {
            view = null // the notification still tells who is calling
        }
    }

    private fun fill(ctx: Context, card: LinearLayout, c: Caller) {
        val density = ctx.resources.displayMetrics.density
        card.removeAllViews()
        card.background = GradientDrawable().apply {
            cornerRadius = 20 * density
            setColor(Color.parseColor(if (c.spam) "#A61B1B" else if (c.name == null) "#24364F" else "#0F4C9C"))
        }
        fun line(text: String, size: Float, bold: Boolean = false, lines: Int = 2) = TextView(ctx).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val top = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(
            line(if (c.spam && c.name != null) "SPAM: ${c.title}" else c.title, 22f, bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val touch = (48 * density).toInt()
        top.addView(line("\u2715", 20f).apply {
            gravity = Gravity.CENTER
            contentDescription = "Close"
            setOnClickListener { hide() }
        }, LinearLayout.LayoutParams(touch, touch))
        card.addView(top)
        card.addView(line(c.info.display, 18f))
        if (c.where.isNotEmpty()) card.addView(line(c.where, 15f))
        card.addView(line(c.source.text, 14f))
        if (c.note.isNotBlank()) card.addView(line("Note: ${c.note}", 14f))
        if (c.history.isNotEmpty()) card.addView(line(c.history, 14f))
        card.visibility = View.VISIBLE
    }

    /** Takes the card away when the call ends. The first "idle" is ignored: screening runs before the phone rings. */
    private fun watchCall(ctx: Context) {
        if (!ctx.has(Manifest.permission.READ_PHONE_STATE)) return
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return
        var active = false
        fun onState(state: Int) {
            if (state != TelephonyManager.CALL_STATE_IDLE) {
                active = true
                main.removeCallbacks(timeout)
            } else if (active) {
                hide()
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = onState(state)
            }
            tm.registerTelephonyCallback(ctx.mainExecutor, cb)
            stopWatching = { tm.unregisterTelephonyCallback(cb) }
        } else {
            @Suppress("DEPRECATION")
            val l = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) = onState(state)
            }
            @Suppress("DEPRECATION")
            tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
            @Suppress("DEPRECATION")
            stopWatching = { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
        }
    }

    fun notify(ctx: Context, c: Caller, blocked: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && !ctx.has(Manifest.permission.POST_NOTIFICATIONS)) return
        val id = c.info.key.hashCode()
        val open = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_NUMBER, c.raw)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = listOf(c.info.display, c.where).filter { it.isNotEmpty() }.joinToString(" - ")
        // With the card on screen (or a blocked call) the notification is only a record, so it stays quiet.
        val channel = if (blocked || view != null) CHANNEL_QUIET else CHANNEL
        val n = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_call_note)
            .setContentTitle(if (blocked) "Blocked: ${c.title}" else c.title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText("$text\n${c.source.text}\nTap to save a name or mark as spam"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }
}
