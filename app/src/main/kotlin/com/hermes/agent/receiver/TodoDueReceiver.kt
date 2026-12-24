package com.hermes.agent.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hermes.agent.data.todo.TodoDueAlerts
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import timber.log.Timber

/** A to-do came due, or a restart or update dropped the alarm: [TodoDueAlerts.sync] handles both. */
class TodoDueReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun todoDueAlerts(): TodoDueAlerts
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ACTION_DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                EntryPointAccessors.fromApplication(app, Deps::class.java).todoDueAlerts().sync()
            } catch (e: Exception) {
                Timber.tag("TodoDue").w(e, "due check failed")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DUE = "com.jeeves.app.action.TODO_DUE"
    }
}
