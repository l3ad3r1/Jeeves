package com.hermes.agent.ui.chat

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeeves.core.settings.JeevesSettings

/**
 * How the chat looks and behaves (Settings → Chat). App-wide, unlike a chat's own Options sheet;
 * kept in the shared settings file so the screen and every chat see a change at once.
 */
object ChatDisplay {
    enum class Pref(val key: String, val default: Boolean) {
        /** Follow a reply as it streams in. Off: the list stays where you scrolled it. */
        STICK_TO_BOTTOM("chat_stick_to_bottom", true),
        /** The "Thought for 6s" chip above a reply that has reasoning. */
        SHOW_THINKING("chat_show_thinking", true),
        /** A light buzz when you tap a message and when a reply finishes. */
        HAPTICS("chat_haptics", true),
        /** No sliding or animated scrolling: things appear and jump instead. */
        REDUCE_MOTION("chat_reduce_motion", false),
        /**
         * Speak each chat reply aloud as it arrives. Off by default, including for installs that
         * updated from a version that always did: voice chat and the agent's `speak` tool are
         * not affected by it.
         */
        READ_REPLIES_ALOUD("chat_read_replies_aloud", false),
    }

    fun get(context: Context, pref: Pref): Boolean = JeevesSettings.prefs(context).getBoolean(pref.key, pref.default)

    fun set(context: Context, pref: Pref, value: Boolean) =
        JeevesSettings.prefs(context).edit().putBoolean(pref.key, value).apply()

    @Composable
    fun state(pref: Pref): Boolean {
        val context = LocalContext.current
        val flow = remember(context, pref) { JeevesSettings.booleanFlow(context, pref.key, pref.default) }
        val value by flow.collectAsStateWithLifecycle(initialValue = get(context, pref))
        return value
    }
}

/** Whether typed chats read their replies aloud (the "Read replies aloud" setting). */
@javax.inject.Singleton
class ChatReadAloud @javax.inject.Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
) {
    fun enabled(): Boolean = ChatDisplay.get(context, ChatDisplay.Pref.READ_REPLIES_ALOUD)
}
