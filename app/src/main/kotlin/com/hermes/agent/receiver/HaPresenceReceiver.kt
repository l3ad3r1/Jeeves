package com.hermes.agent.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.hermes.agent.data.presence.HaPresenceStore
import com.hermes.agent.work.HaPresenceScheduler
import timber.log.Timber

/** What a broadcast to [HaPresenceReceiver] asks for. */
internal enum class HaPresenceEvent {
    /** The system's Wi-Fi network callback fired (available or lost): check now. */
    NETWORK_CHANGED,

    /** Boot or app update dropped the system registration: register it again, then check. */
    REARM,
}

internal fun haPresenceEventFor(action: String?): HaPresenceEvent? = when (action) {
    HaPresenceReceiver.ACTION_NETWORK -> HaPresenceEvent.NETWORK_CHANGED
    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> HaPresenceEvent.REARM
    else -> null
}

/** What the receiver does for [event]; separate from [HaPresenceReceiver.onReceive] so it can be tested. */
internal fun dispatchHaPresenceEvent(event: HaPresenceEvent, store: HaPresenceStore, scheduler: HaPresenceScheduler) {
    if (!store.enabled) {
        // A stale registration (feature switched off, app restored) just removes itself.
        scheduler.updateSchedule(false)
        return
    }
    when (event) {
        HaPresenceEvent.NETWORK_CHANGED -> scheduler.enqueueCheck()
        HaPresenceEvent.REARM -> {
            scheduler.updateSchedule(true)
            scheduler.enqueueCheck()
        }
    }
}

/**
 * Entry point for the Home Assistant presence reporter's wake-ups: the PendingIntent behind the
 * system Wi-Fi callback, BOOT_COMPLETED and MY_PACKAGE_REPLACED. Not exported; the system reaches
 * it as this app. It does no work itself: it enqueues an expedited job and returns (L-019). With the
 * feature off it does nothing but drop a stale registration, so an update never starts it.
 */
class HaPresenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = haPresenceEventFor(intent.action) ?: return
        runCatching {
            val app = context.applicationContext
            val store = HaPresenceStore(app)
            dispatchHaPresenceEvent(event, store, HaPresenceScheduler(app, WorkManager.getInstance(app), store))
        }.onFailure { Timber.tag("HaPresence").w("receiver failed: ${it.javaClass.simpleName}") }
    }

    companion object {
        const val ACTION_NETWORK = "com.jeeves.app.action.HA_PRESENCE_NETWORK"
    }
}
