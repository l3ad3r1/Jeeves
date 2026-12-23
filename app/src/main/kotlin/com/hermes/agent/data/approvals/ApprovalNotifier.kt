package com.hermes.agent.data.approvals

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hermes.agent.data.agent.ToolActionSummary
import com.hermes.agent.domain.tool.BackgroundApprovals
import com.hermes.agent.domain.tool.DataEgress
import com.hermes.agent.domain.tool.PendingConfirmation
import kotlinx.serialization.json.JsonPrimitive
import com.hermes.agent.domain.tool.ToolConfirmationService
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable-ish approvals for background work. A routine, watch or delegated task that needs the
 * user's OK used to be refused at once ("nobody to ask"). Now, while notifications are allowed,
 * the request is posted as a notification with Allow and Deny, and the run waits up to
 * [ToolConfirmationService.BACKGROUND_CONFIRMATION_TIMEOUT_MS]; no answer is a Deny.
 *
 * Allow needs the phone unlocked (API 31+). The text says what was asked, with typed text and
 * secrets hidden ([ToolActionSummary]). Interactive requests keep the in-app dialog only.
 */
@Singleton
class ApprovalNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val confirmations: ToolConfirmationService,
    private val backgroundApprovals: BackgroundApprovals,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true
        // Ask only while the question can actually be seen.
        backgroundApprovals.check = { NotificationManagerCompat.from(context).areNotificationsEnabled() }
        scope.launch {
            var shown: String? = null
            confirmations.pendingRequest.collect { pending ->
                if (pending?.background == true) {
                    post(pending)
                    shown = pending.id
                } else if (shown != null) {
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
                    shown = null
                }
            }
        }
    }

    private fun post(pending: PendingConfirmation) {
        ensureChannel()
        // A memory decision must show the whole fact: the short summary leaves out the id and most arguments.
        val (tool, arguments) = DataEgress.target(pending.call)
        val asked = if (tool == "life_memory_decide") {
            arguments.entries.joinToString("\n") { "${it.key}: ${(it.value as? JsonPrimitive)?.content ?: it.value}" }
        } else {
            ToolActionSummary.of(pending.call.arguments)
        }
        val text = if (asked.isEmpty()) pending.call.name else "${pending.call.name}: $asked"
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.hermes.agent.R.drawable.ic_stat_jeeves)
            .setContentTitle("Jeeves needs your OK")
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$text\n\nA background task is waiting. No answer within 5 minutes counts as Deny.",
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(action(pending.id, approved = true))
            .addAction(action(pending.id, approved = false))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { Timber.tag("Approvals").w(it, "Could not post the approval notification") }
    }

    private fun action(requestId: String, approved: Boolean): NotificationCompat.Action {
        val intent = Intent(context, ApprovalActionReceiver::class.java)
            .setAction(if (approved) ACTION_ALLOW else ACTION_DENY)
            .putExtra(EXTRA_REQUEST_ID, requestId)
        val pi = PendingIntent.getBroadcast(
            context,
            if (approved) 1 else 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, if (approved) "Allow" else "Deny", pi)
            // Allowing acts on the user's behalf, so it needs the phone unlocked; denying never does.
            .setAuthenticationRequired(approved)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Approvals", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "A background task needs your OK to act" },
        )
    }

    companion object {
        const val CHANNEL_ID = "approvals"
        const val NOTIFICATION_ID = 0x4A70
        const val ACTION_ALLOW = "com.jeeves.approvals.ALLOW"
        const val ACTION_DENY = "com.jeeves.approvals.DENY"
        const val EXTRA_REQUEST_ID = "request_id"
    }
}

/** Answers a background approval from its notification. Not exported: only our PendingIntents reach it. */
@AndroidEntryPoint
class ApprovalActionReceiver : BroadcastReceiver() {

    @Inject lateinit var confirmations: ToolConfirmationService

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ApprovalNotifier.EXTRA_REQUEST_ID) ?: return
        val approved = intent.action == ApprovalNotifier.ACTION_ALLOW
        // A stale id (already answered or timed out) is ignored by the service itself.
        confirmations.submitConfirmation(id, approved)
        NotificationManagerCompat.from(context).cancel(ApprovalNotifier.NOTIFICATION_ID)
        Timber.tag("Approvals").i("Answered %s from notification: %s", id, if (approved) "allow" else "deny")
    }
}
