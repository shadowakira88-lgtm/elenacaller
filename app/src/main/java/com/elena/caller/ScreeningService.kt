package com.elena.caller

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallScreeningService
import kotlin.concurrent.thread

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Popup.CHANNEL_QUIET, "Past and blocked calls", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(Popup.CHANNEL, "Who is calling", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
    }
}

/** Android calls this just before the phone rings, for as long as Elena Caller is the chosen caller ID app. */
class ScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        val raw = details.handle?.schemeSpecificPart.orEmpty()
        val prefs = Prefs(this)
        var caller: Caller? = null
        var block = false
        try {
            if (raw.isNotEmpty()) {
                val c = Lookup.local(this, raw, withHistory = false)
                caller = c
                val contact = c.source == Source.CONTACT || Lookup.contactName(this, raw) != null
                block = (c.spam && prefs.blockSpam) ||
                    (c.info.foreign && prefs.blockForeign && !contact && c.source != Source.LABEL)
            }
        } finally {
            // Always answer, whatever went wrong above: without an answer the ring is delayed.
            respondToCall(
                details,
                CallResponse.Builder().setDisallowCall(block).setRejectCall(block).build()
            )
        }
        val c = caller ?: return
        val app = applicationContext
        if (block) {
            Handler(Looper.getMainLooper()).post { Popup.notify(app, c, blocked = true) }
            return
        }
        if (c.source == Source.CONTACT && !prefs.showContacts) return
        Popup.show(app, c)
        thread {
            val full = Lookup.local(app, raw)
            Popup.update(app, full)
            if (Lookup.canAskGoogle(app, full)) {
                val name = try { Lookup.google(app, full.info) } catch (e: Exception) { null }
                if (name != null) Popup.update(app, full.copy(name = name, source = Source.GOOGLE))
            }
        }
    }
}
