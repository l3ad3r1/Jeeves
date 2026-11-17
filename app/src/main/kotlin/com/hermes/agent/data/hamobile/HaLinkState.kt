package com.hermes.agent.data.hamobile

/**
 * What the Home Assistant push link is doing right now. In memory only: a process that dies is, by
 * definition, not connected, so every new process starts at [Stopped].
 */
sealed interface HaLinkState {
    /** Opening the socket / waiting to be subscribed. */
    object Connecting : HaLinkState

    /** The WebSocket is open and `push_notification_channel` is subscribed. */
    object Connected : HaLinkState

    /** The last attempt ended; the next one starts at [retryAtMs] (epoch ms). */
    data class Reconnecting(val retryAtMs: Long) : HaLinkState

    /** Not running, with the reason. */
    data class Stopped(val reason: String) : HaLinkState
}

/** The status every new process starts with, until the service says otherwise. */
internal const val HA_LINK_NOT_RUNNING = "service not running"

/** Shown when Android refused to (re)start the link service from the background. */
const val HA_LINK_STOPPED_OPEN_JEEVES = "Home Assistant link stopped — open Jeeves to reconnect"

/** One line for the ongoing notification and the settings screen, from the live state. */
fun haLinkText(state: HaLinkState, now: Long): String = when (state) {
    HaLinkState.Connecting -> "Connecting..."
    HaLinkState.Connected -> "Connected: notifications will arrive"
    is HaLinkState.Reconnecting -> {
        val seconds = ((state.retryAtMs - now + 999) / 1000).coerceAtLeast(0)
        if (seconds == 0L) "Reconnecting..." else "Reconnecting in ${seconds}s"
    }
    is HaLinkState.Stopped -> "Stopped: ${state.reason}"
}

/** Why a start of the link service failed, for the log and the status line. */
enum class HaStartFailureKind { BACKGROUND_NOT_ALLOWED, NOT_PERMITTED, OTHER }

data class HaStartFailure(val kind: HaStartFailureKind, val status: String)

/**
 * Classifies whatever `startForegroundService` / `startForeground` threw. Matched by class name so
 * it is testable off-device (ForegroundServiceStartNotAllowedException is API 31+); on Android 11
 * and below the background restriction is a plain IllegalStateException.
 */
fun haStartFailure(error: Throwable): HaStartFailure {
    val name = error.javaClass.name
    val kind = when {
        name.endsWith("ForegroundServiceStartNotAllowedException") -> HaStartFailureKind.BACKGROUND_NOT_ALLOWED
        error is IllegalStateException && error.message.orEmpty().contains("background", ignoreCase = true) ->
            HaStartFailureKind.BACKGROUND_NOT_ALLOWED
        error is SecurityException || name.endsWith("ForegroundServiceTypeNotAllowedException") ||
            name.endsWith("MissingForegroundServiceTypeException") -> HaStartFailureKind.NOT_PERMITTED
        else -> HaStartFailureKind.OTHER
    }
    return HaStartFailure(kind, HA_LINK_STOPPED_OPEN_JEEVES)
}

/** The hint under the permission line; null when location is fully allowed. */
fun haLocationHint(fineGranted: Boolean, backgroundGranted: Boolean): String? = when {
    !fineGranted -> "Location is not allowed, so Jeeves cannot report where you are. Home Assistant notifications still arrive. " +
        "Choose Allow all the time in Jeeves's location permission, not Only this time."
    !backgroundGranted -> "Location is allowed only while Jeeves is open (or Only this time), and Android withdraws it when the app goes to the background. " +
        "Choose Allow all the time in Jeeves's location permission, not Only this time. Notifications are not affected."
    else -> null
}
