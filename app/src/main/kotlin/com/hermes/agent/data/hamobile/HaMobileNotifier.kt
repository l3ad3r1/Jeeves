package com.hermes.agent.data.hamobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hermes.agent.MainActivity
import com.hermes.agent.R
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Shows Home Assistant notifications as Android notifications. */
@Singleton
class HaMobileNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val counter = AtomicInteger(0)

    /** False when notifications are blocked (permission or channel switch), so the caller can say why nothing appeared. */
    fun show(push: HaPush.Show): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel(push)
        val tag = push.tag?.let { TAG_PREFIX + it } ?: (TAG_PREFIX + "n" + counter.incrementAndGet())
        val notification = NotificationCompat.Builder(context, push.channelId)
            .setSmallIcon(R.drawable.ic_stat_jeeves)
            .setContentTitle(push.title)
            .setContentText(push.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(push.message))
            .setPriority(if (push.high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(tapIntent(push.clickAction, tag.hashCode()))
            .build()
        return try {
            @Suppress("MissingPermission")
            manager.notify(tag, NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            Timber.tag("HaMobile").w("notification refused: SecurityException")
            false
        }
    }

    /** `clear_notification`: removes the notification that was posted with this tag. */
    fun clear(tag: String) {
        NotificationManagerCompat.from(context).cancel(TAG_PREFIX + tag, NOTIFICATION_ID)
    }

    private fun ensureChannel(push: HaPush.Show) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(push.channelId) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                push.channelId,
                push.channel,
                if (push.high) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Home Assistant notifications" },
        )
    }

    /**
     * An http(s) `clickAction`/`url` opens in the browser; anything else (a dashboard path such as
     * `/lovelace/0`, or nothing) opens Jeeves.
     */
    private fun tapIntent(clickAction: String?, requestCode: Int): PendingIntent {
        val web = clickAction?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        val intent = if (web != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private companion object {
        const val TAG_PREFIX = "ha:"
        const val NOTIFICATION_ID = 9031
    }
}
