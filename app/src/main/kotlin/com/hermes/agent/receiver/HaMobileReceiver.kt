package com.hermes.agent.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.hermes.agent.data.hamobile.HaMobileLocations
import com.hermes.agent.data.hamobile.HaMobileStore
import com.hermes.agent.work.HaMobileScheduler
import timber.log.Timber

/** What a broadcast to [HaMobileReceiver] asks for. */
internal enum class HaMobileEvent { MOVED, REARM }

internal fun haMobileEventFor(action: String?): HaMobileEvent? = when (action) {
    HaMobileReceiver.ACTION_LOCATION -> HaMobileEvent.MOVED
    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> HaMobileEvent.REARM
    else -> null
}

/**
 * Wake-ups for the Home Assistant device: the system's location PendingIntent (the phone moved
 * about 100 m), BOOT_COMPLETED and MY_PACKAGE_REPLACED (the system dropped that request). It does
 * no work itself, only enqueues a job; the job reads the fix, so no coordinate crosses WorkManager.
 * Not exported; with the device unregistered it removes whatever stale request is left.
 */
class HaMobileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = haMobileEventFor(intent.action) ?: return
        runCatching {
            val app = context.applicationContext
            val store = HaMobileStore(app)
            val scheduler = HaMobileScheduler(app, WorkManager.getInstance(app), store, HaMobileLocations(app))
            if (!store.registered) {
                scheduler.apply()
                return
            }
            when (event) {
                HaMobileEvent.MOVED -> {
                    scheduler.ensureService()
                    scheduler.enqueueLocation()
                }
                HaMobileEvent.REARM -> {
                    scheduler.apply()
                    scheduler.enqueueLocation(force = true)
                }
            }
        }.onFailure { Timber.tag("HaMobile").w("receiver failed: ${it.javaClass.simpleName}") }
    }

    companion object {
        const val ACTION_LOCATION = "com.jeeves.app.action.HA_MOBILE_LOCATION"
    }
}
