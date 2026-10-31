package com.hermes.agent.tool

import android.content.Context
import com.hermes.agent.domain.tool.Tool
import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolParameter
import com.hermes.agent.domain.tool.ToolParameterType
import com.hermes.agent.domain.tool.ToolResult
import com.hermes.agent.ui.theme.SeedPreset
import com.jeeves.core.settings.JeevesSettings
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lets the agent restyle the app from chat ("make it violet", "switch to dark mode"), the
 * phone counterpart of upstream hermes-agent's `set_theme`. It writes the same settings the
 * Appearance screen does, so the change shows at once and stays.
 */
@Singleton
class ThemeTool @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : Tool {

    override val descriptor = ToolDescriptor(
        name = "set_theme",
        description = "Change how Jeeves looks: light, dark or follow-the-system mode, and the colour palette " +
            "(" + PALETTES.joinToString { "${it.storageKey}=${it.label}" } + ", or default for the standard look). " +
            "Map colour words to the closest palette (violet/purple -> lavender, blue -> ocean, green -> forest, " +
            "orange -> sunset, pink/red -> rose, grey -> slate, navy -> midnight). Call with no arguments to report the current theme.",
        parameters = listOf(
            ToolParameter(
                name = "mode",
                type = ToolParameterType.STRING,
                description = "system, light or dark.",
                enumValues = listOf(JeevesSettings.THEME_SYSTEM, JeevesSettings.THEME_LIGHT, JeevesSettings.THEME_DARK),
            ),
            ToolParameter(
                name = "palette",
                type = ToolParameterType.STRING,
                description = "Colour palette, or default.",
                enumValues = PALETTES.map { it.storageKey } + DEFAULT_PALETTE,
            ),
        ),
        category = "device",
        capabilities = setOf("appearance"),
    )

    override suspend fun execute(arguments: Map<String, JsonElement>): ToolResult {
        val start = System.currentTimeMillis()
        val mode = arguments.string("mode")?.lowercase()
        val palette = arguments.string("palette")?.lowercase()
        if (mode != null && mode !in setOf(JeevesSettings.THEME_SYSTEM, JeevesSettings.THEME_LIGHT, JeevesSettings.THEME_DARK)) {
            return ToolResult.error("mode must be system, light or dark, not '$mode'", System.currentTimeMillis() - start)
        }
        if (palette != null && palette != DEFAULT_PALETTE && SeedPreset.fromStorageKey(palette) == null) {
            return ToolResult.error(
                "unknown palette '$palette'; choose one of " + (PALETTES.map { it.storageKey } + DEFAULT_PALETTE).joinToString(),
                System.currentTimeMillis() - start,
            )
        }
        mode?.let { JeevesSettings.setThemeMode(context, it) }
        palette?.let { JeevesSettings.setColorPreset(context, if (it == DEFAULT_PALETTE) "" else it) }
        val currentPalette = SeedPreset.fromStorageKey(JeevesSettings.colorPreset(context))?.label ?: "default"
        val summary = "mode=${JeevesSettings.themeMode(context)}, palette=$currentPalette"
        val text = if (mode == null && palette == null) "Current theme: $summary" else "Theme updated: $summary"
        return ToolResult.ok(text, System.currentTimeMillis() - start)
    }

    private fun Map<String, JsonElement>.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val DEFAULT_PALETTE = "default"
        val PALETTES = SeedPreset.entries
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ThemeToolModule {
    @Binds
    @IntoSet
    abstract fun bindThemeTool(tool: ThemeTool): Tool
}
