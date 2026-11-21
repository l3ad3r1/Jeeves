package com.hermes.agent.data.plugin

import com.hermes.agent.domain.plugin.LogLevel
import com.hermes.agent.domain.plugin.PluginContext
import com.hermes.agent.domain.settings.SettingsRepository
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Default [PluginContext] implementation given to every loaded plugin.
 *
 * Provides plugins with controlled access to host services without
 * exposing the Android [android.content.Context] directly — that would
 * let them escape the sandbox (file system, shared prefs, system
 * services, etc.).
 */
@Singleton
class HostPluginContext @Inject constructor(
    private val settings: SettingsRepository,
) : PluginContext {

    override fun log(tag: String, level: LogLevel, message: String, throwable: Throwable?) {
        val t = Timber.tag("Plugin:$tag")
        when (level) {
            // Throwable first: `t.v(message, throwable)` passed it as a format argument, so the
            // exception was dropped and the plugin's text went through String.format — a message
            // like "100% done" threw from inside the logger.
            LogLevel.VERBOSE -> t.v(throwable, message)
            LogLevel.DEBUG -> t.d(throwable, message)
            LogLevel.INFO -> t.i(throwable, message)
            LogLevel.WARN -> t.w(throwable, message)
            LogLevel.ERROR -> t.e(throwable, message)
        }
    }

    override suspend fun hostSetting(key: String): String? = when (key) {
        "cloud_enabled" -> settings.current().cloudEnabled.toString()
        "cloud_model" -> settings.current().cloudModel
        else -> null
    }

    override fun hostAppVersion(): Int = com.hermes.agent.BuildConfig.VERSION_CODE
}
