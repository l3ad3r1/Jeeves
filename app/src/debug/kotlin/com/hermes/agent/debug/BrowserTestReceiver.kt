package com.hermes.agent.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hermes.agent.data.tools.browser.BrowserTool
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber
import javax.inject.Inject

/**
 * DEBUG-ONLY adb seam that drives the real [BrowserTool] without a model, so the live Browser
 * screen and Take control can be checked on a device. Debug source set only; never in a release.
 * Approval-gated actions (click, type) are not offered here.
 *
 *   adb shell am broadcast -a com.jeeves.debug.BROWSER --es action open --es url https://example.com
 *   adb shell am broadcast -a com.jeeves.debug.BROWSER --es action snapshot
 *   adb shell am broadcast -a com.jeeves.debug.BROWSER --es action close
 */
@AndroidEntryPoint
class BrowserTestReceiver : BroadcastReceiver() {

    @Inject lateinit var browser: BrowserTool
    @Inject lateinit var appSession: com.hermes.agent.data.appagent.AppInteractionSession
    @Inject lateinit var confirmations: com.hermes.agent.domain.tool.ToolConfirmationService
    @Inject lateinit var voice: com.hermes.agent.data.voice.VoiceOutputManager

    override fun onReceive(context: Context, intent: Intent) {
        // adb shell am broadcast -a com.jeeves.debug.APP_SESSION --es package com.android.settings   (or --ez clear true)
        // adb shell am broadcast -a com.jeeves.debug.ASK_BACKGROUND   (asks only; no tool runs)
        // adb shell am broadcast -a com.jeeves.debug.SPEAK   (says one fixed line with the reply voice)
        //   --es voice en-gb-x-gbd   tries that voice first;  --es text "…"  says that instead;
        //   --ez list true  logs the English voices
        if (intent.action == "com.jeeves.debug.SPEAK") {
            intent.getStringExtra("voice")?.let { voice.preferredVoices = listOf(it) }
            if (intent.getBooleanExtra("list", false)) {
                voice.initialize { voice.englishVoiceNames().forEach { Timber.tag("GATE").i("voice: %s", it) } }
                return
            }
            voice.shutdown()
            voice.initialize { ready ->
                Timber.tag("GATE").i("speak: engine ready=%s", ready)
                if (ready) scope.launch {
                    voice.speak(intent.getStringExtra("text") ?: "Good afternoon. Jeeves at your service. How may I help?").collect { event ->
                        Timber.tag("GATE").i("speak: %s", event)
                    }
                }
            }
            return
        }
        if (intent.action == "com.jeeves.debug.ASK_BACKGROUND") {
            scope.launch {
                val call = com.hermes.agent.domain.llm.ToolCall(
                    "debug-ask",
                    "browser",
                    mapOf("action" to JsonPrimitive("click"), "ref" to JsonPrimitive("e1")),
                )
                val approved = confirmations.awaitConfirmation(call, background = true)
                Timber.tag("GATE").i("background ask answered approved=%s", approved)
            }
            return
        }
        if (intent.action == "com.jeeves.debug.APP_SESSION") {
            if (intent.getBooleanExtra("clear", false)) appSession.clear()
            else intent.getStringExtra("package")?.let(appSession::authorize)
            Timber.tag("GATE").i("app session driving=%s", appSession.driving.value)
            return
        }
        val action = intent.getStringExtra("action") ?: return
        if (action !in setOf("open", "snapshot", "back", "close")) {
            Timber.tag("GATE").w("browser %s refused: not offered by the debug seam", action)
            return
        }
        val args = buildMap {
            put("action", JsonPrimitive(action))
            intent.getStringExtra("url")?.let { put("url", JsonPrimitive(it)) }
        }
        val pending = goAsync()
        scope.launch {
            try {
                val result = browser.execute(args)
                Timber.tag("GATE").i(
                    "browser %s success=%s %s",
                    action,
                    result.success,
                    (if (result.success) result.output else result.errorMessage).orEmpty().take(200).replace('\n', ' '),
                )
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
