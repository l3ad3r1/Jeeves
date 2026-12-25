package com.hermes.agent.data.jotter

import com.hermes.agent.domain.llm.LlmMessage
import com.hermes.agent.domain.llm.LlmStreamChunk
import com.hermes.agent.data.llm.LocalLlmManager
import com.hermes.agent.data.voice.VoiceOutputManager
import com.jeeves.core.settings.ai.JotterAiProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JotterAiProviderImpl @Inject constructor(
    private val cloudLlmProvider: com.hermes.agent.domain.llm.LlmProvider,
    private val localLlmManager: LocalLlmManager,
    private val voiceOutputManager: VoiceOutputManager
) : JotterAiProvider {


    /** Streams a cloud answer, and says so when it fails: an error used to leave an empty window. */
    private suspend fun FlowCollector<String>.streamCloud(messages: List<LlmMessage>) {
        cloudLlmProvider.stream(messages).collect { chunk ->
            when (chunk) {
                is LlmStreamChunk.Delta -> emit(chunk.text)
                is LlmStreamChunk.Error -> emit("\n\n[Error] ${chunk.message}")
                else -> Unit
            }
        }
    }

    override fun generateSummary(noteContent: String): Flow<String> = flow {
        val system = "You are a highly analytical AI assistant. Create a comprehensive markdown summary of the following note. Include key takeaways and action items."
        if (localLlmManager.isModelDownloaded()) {
            localLlmManager.generateResponse(system, noteContent).collect { emit(it) }
        } else {
            val messages = listOf(
                LlmMessage(role = "system", content = system),
                LlmMessage(role = "user", content = noteContent)
            )
            streamCloud(messages)
        }
    }

    override fun generateFlashcards(noteContent: String): Flow<String> = flow {
        val system = "You are a study guide generator. Create a series of Q&A flashcards based on the provided note. Format as Markdown lists."
        if (localLlmManager.isModelDownloaded()) {
            localLlmManager.generateResponse(system, noteContent).collect { emit(it) }
        } else {
            val messages = listOf(
                LlmMessage(role = "system", content = system),
                LlmMessage(role = "user", content = noteContent)
            )
            streamCloud(messages)
        }
    }

    override fun generateAudioOverview(noteContent: String): Flow<String> {
        return flow {
            emit("Generating audio overview...")
            val system = "Summarize this note into a highly conversational, engaging podcast script for a single host. Keep it under 100 words so it can be quickly read aloud."
            
            var script = ""
            if (localLlmManager.isModelDownloaded()) {
                localLlmManager.generateResponse(system, noteContent).collect { chunk ->
                    script += chunk
                }
            } else {
                val messages = listOf(
                    LlmMessage(role = "system", content = system),
                    LlmMessage(role = "user", content = noteContent)
                )
                script = cloudLlmProvider.complete(messages).content
            }
            
            if (script.isBlank()) {
                script = "Unable to generate audio script."
            }
            
            emit("Playing audio overview...")
            if (!voiceOutputManager.isAvailable()) {
                voiceOutputManager.initialize()
                // basic wait, ideally we listen for ready state
                kotlinx.coroutines.delay(1000)
            }
            voiceOutputManager.speak(script).collect {
                // Ignore events for simple flow
            }
            emit("Finished audio overview.")
        }
    }

    override fun chatWithNote(noteContent: String, userMessage: String): Flow<String> = flow {
        val system = "You are a helpful AI assistant answering questions STRICTLY based on the provided note context.\n\nContext:\n$noteContent"
        if (localLlmManager.isModelDownloaded()) {
            // The on-device model reads only about 1,100 words (the start and the end) of what it is given.
            if (noteContent.length > LOCAL_NOTE_CHARS) emit(PARTIAL_NOTE_NOTICE)
            localLlmManager.generateResponse(system, userMessage).collect { emit(it) }
        } else {
            val messages = listOf(
                LlmMessage(role = "system", content = system),
                LlmMessage(role = "user", content = userMessage)
            )
            streamCloud(messages)
        }
    }

    companion object {
        /** About where the on-device model's 1,536-token prompt cap starts to cut a note. */
        const val LOCAL_NOTE_CHARS = 5_000
        const val PARTIAL_NOTE_NOTICE =
            "(Only part of this note was read: the on-device model sees the start and the end of a long note.)\n\n"
    }
}
