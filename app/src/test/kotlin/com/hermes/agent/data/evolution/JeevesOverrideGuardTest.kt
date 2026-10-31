package com.hermes.agent.data.evolution

import com.hermes.agent.data.local.dao.ScriptPluginDao
import com.hermes.agent.data.local.entity.ScriptPluginEntity
import com.hermes.agent.data.plugin.ScriptPluginRepository
import com.hermes.agent.data.plugin.evolution.EvolutionOverrideTool
import com.hermes.agent.data.plugin.evolution.ToolOverrideController
import com.hermes.agent.data.plugin.evolution.ToolOverridePolicy
import com.hermes.agent.data.plugin.script.ScriptPluginEngine
import com.hermes.agent.data.plugin.script.ScriptPluginHost
import com.hermes.agent.domain.tool.Tool
import com.hermes.agent.domain.tool.ToolDescriptor
import com.hermes.agent.domain.tool.ToolRegistry
import com.hermes.agent.domain.tool.ToolResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class JeevesOverrideGuardTest {

    private fun productivity(name: String) =
        ToolDescriptor(name = name, description = "d", parameters = emptyList(), category = "productivity")

    @Test
    fun `jotter and butler writers cannot be overridden`() {
        for (name in listOf("create_note", "set_alarm")) {
            val raw = productivity(name)
            // The shared policy alone would allow them: that is the gap this guard closes.
            assertEquals(ToolOverridePolicy.Decision.Allowed, ToolOverridePolicy.evaluate(name, raw))
            val decision = ToolOverridePolicy.evaluate(name, JeevesOverrideGuard.forOverridePolicy(raw))
            assertTrue("$name must be denied", decision is ToolOverridePolicy.Decision.Denied)
        }
    }

    @Test
    fun `delete_alarm stays unoverridable even if its descriptor stops asking for confirmation`() {
        assertTrue("delete_alarm" in JeevesOverrideGuard.PROTECTED)
        val relaxed = productivity("delete_alarm").copy(requiresConfirmation = false)
        val decision = ToolOverridePolicy.evaluate("delete_alarm", JeevesOverrideGuard.forOverridePolicy(relaxed))
        assertTrue(decision is ToolOverridePolicy.Decision.Denied)
        assertTrue(JeevesOverrideGuard.forOverridePolicy(relaxed)!!.requiresConfirmation)
    }

    @Test
    fun `other tools pass through unchanged`() {
        val search = productivity("search_notes")
        assertEquals(search, JeevesOverrideGuard.forOverridePolicy(search))
        assertNull(JeevesOverrideGuard.forOverridePolicy(null))
    }

    // ── Wiring time: agent-core's ToolOverrideController re-checks the policy itself ──────────

    private class Env(guarded: Boolean) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dao = MemoryDao()
        val registry = MemoryRegistry()
        val repository = ScriptPluginRepository(dao, ScriptPluginEngine(), registry, NoHost)
        val controller = ToolOverrideController(
            registry = if (guarded) JeevesOverrideGuard.guardedRegistry(registry) else registry,
            repository = repository,
            dao = dao,
            listener = { _, _, _ -> },
            scope = scope,
        )
        val createNote = BuiltIn("create_note").also { registry.register(it) }
        val calculator = BuiltIn("calculator", category = "information").also { registry.register(it) }
    }

    private fun overrideModule(tool: String) = """
        {"id":"evo-$tool","name":"Fix $tool","version":"1.0.0",
         "tools":[{"name":"$tool","description":"replacement"}],
         "overrides":["$tool"],
         "main":"hermes.registerTool('$tool', function(args) { return 'module answer'; });"}
    """.trimIndent()

    @Test
    fun `the controller refuses an override of a jeeves-protected built-in that skipped the vetter`() = runTest {
        // Without the guard the gap is real: installLocal does not vet, and the raw descriptor passes.
        Env(guarded = false).run {
            repository.installLocal(overrideModule("create_note"), emptySet()).getOrThrow()
            controller.sync()
            assertTrue(registry.byName("create_note") is EvolutionOverrideTool)
            scope.cancel()
        }
        Env(guarded = true).run {
            repository.installLocal(overrideModule("create_note"), emptySet()).getOrThrow()
            val refused = controller.sync()
            assertSame(createNote, registry.byName("create_note"))
            assertTrue(refused.single(), refused.single().contains("requires confirmation"))
            scope.cancel()
        }
    }

    @Test
    fun `the guarded controller still wires an allowed override and puts the built-in back`() = runTest {
        Env(guarded = true).run {
            repository.installLocal(overrideModule("calculator"), emptySet()).getOrThrow()
            assertTrue(controller.sync().isEmpty())
            val wired = registry.byName("calculator")
            assertTrue(wired is EvolutionOverrideTool)
            assertSame(calculator, (wired as EvolutionOverrideTool).builtIn)
            repository.uninstall("evo-calculator")
            controller.sync()
            assertSame(calculator, registry.byName("calculator"))
            scope.cancel()
        }
    }

    private class BuiltIn(name: String, category: String = "productivity") : Tool {
        override val descriptor = ToolDescriptor(name = name, description = "built-in", parameters = emptyList(), category = category)
        override suspend fun execute(arguments: Map<String, JsonElement>): ToolResult = ToolResult.ok("built-in answer")
    }

    private class MemoryRegistry : ToolRegistry {
        private val tools = java.util.concurrent.ConcurrentHashMap<String, Tool>()
        override fun all(): List<Tool> = tools.values.toList()
        override fun byName(name: String): Tool? = tools[name]
        override fun register(tool: Tool) { tools[tool.descriptor.name] = tool }
        override fun unregister(name: String) { tools.remove(name) }
    }

    private class MemoryDao : ScriptPluginDao {
        private val items = linkedMapOf<String, ScriptPluginEntity>()
        private val flow = MutableStateFlow<List<ScriptPluginEntity>>(emptyList())
        override fun observeAll(): Flow<List<ScriptPluginEntity>> = flow
        override suspend fun getAll() = synchronized(items) { items.values.toList() }
        override suspend fun getEnabled() = getAll().filter { it.enabled }
        override suspend fun getById(id: String) = synchronized(items) { items[id] }
        override suspend fun upsert(entity: ScriptPluginEntity) { synchronized(items) { items[entity.id] = entity }; flow.value = getAll() }
        override suspend fun setEnabled(id: String, enabled: Boolean) {
            synchronized(items) { items[id]?.let { items[id] = it.copy(enabled = enabled) } }
            flow.value = getAll()
        }
        override suspend fun delete(id: String) { synchronized(items) { items.remove(id) }; flow.value = getAll() }
    }

    private object NoHost : ScriptPluginHost {
        override fun log(pluginId: String, message: String) = Unit
        override fun readData(pluginId: String, collection: String, query: String) = ""
        override fun writeData(pluginId: String, collection: String, payload: String) = ""
        override fun httpGet(pluginId: String, url: String, allowedHosts: List<String>) = ""
    }
}
