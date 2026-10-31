package com.hermes.agent.debug

import com.hermes.agent.data.llm.ToolCallerLlmProvider
import com.hermes.agent.data.llm.ToolEmbeddingIndex
import com.hermes.agent.domain.tool.ToolRegistry
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Debug builds only: lets an instrumented test drive the real on-device tool caller. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ToolCallerDebugEntryPoint {
    fun toolCaller(): ToolCallerLlmProvider
    fun toolIndex(): ToolEmbeddingIndex
    fun toolRegistry(): ToolRegistry
}
