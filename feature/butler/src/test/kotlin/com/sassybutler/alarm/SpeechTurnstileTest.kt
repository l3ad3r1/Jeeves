package com.sassybutler.alarm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTurnstileTest {

    @Test
    fun `utterances run one at a time in call order`() = runTest {
        val gate = SpeechTurnstile()
        val log = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        launch { gate.take("x") { log += "a-start"; release.await(); log += "a-end"; "a" } }
        launch { gate.take("x") { log += "b-start"; log += "b-end"; "b" } }
        launch { gate.take("x") { log += "c-start"; log += "c-end"; "c" } }
        advanceUntilIdle()
        assertEquals(listOf("a-start"), log) // b and c wait while a plays
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("a-start", "a-end", "b-start", "b-end", "c-start", "c-end"), log)
    }

    @Test
    fun `interrupt voids queued utterances but not later ones`() = runTest {
        val gate = SpeechTurnstile()
        val ran = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val results = mutableMapOf<String, String>()
        launch { results["a"] = gate.take("stopped") { ran += "a"; release.await(); "spoken" } }
        launch { results["b"] = gate.take("stopped") { ran += "b"; "spoken" } }
        advanceUntilIdle()
        gate.interrupt()
        release.complete(Unit)
        advanceUntilIdle()
        launch { results["c"] = gate.take("stopped") { ran += "c"; "spoken" } }
        advanceUntilIdle()
        assertEquals(listOf("a", "c"), ran)
        assertEquals("stopped", results["b"])
        assertEquals("spoken", results["c"])
    }
}
