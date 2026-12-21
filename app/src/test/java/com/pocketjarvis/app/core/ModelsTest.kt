package com.pocketjarvis.app.core

import com.pocketjarvis.app.core.TaskStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModelsTest {

    @Test
    fun newTaskIdIsUniqueAndNonEmpty() {
        val a = newTaskId()
        val b = newTaskId()
        assertFalse(a.isBlank())
        assertNotEquals(a, b)
    }

    @Test
    fun taskProgressAndSummary() {
        val task = AgentTask(
            id = "t1",
            title = "Buy milk",
            goal = "buy milk",
            status = TaskStatus.PENDING,
            steps = listOf(
                TaskStep(1, "step one", "tool_a", emptyMap(), StepStatus.DONE),
                TaskStep(2, "step two", "tool_b", emptyMap())
            )
        )
        assertEquals(50, task.progress())
        assertTrue(task.summary().contains("1/2 steps done"))
    }

    @Test
    fun argsJsonRoundTrip() {
        val step = TaskStep(1, "x", "send_sms", mapOf("phoneOrName" to "99999", "message" to "hi there"))
        val json = step.argsJson()
        val parsed = TaskStep.Companion.fromRow(1, "x", "send_sms", json, "DONE", null, null)
        assertEquals("99999", parsed.args["phoneOrName"])
        assertEquals("hi there", parsed.args["message"])
        assertEquals(StepStatus.DONE, parsed.status)
    }

    @Test
    fun parseStatusDefaultsToPending() {
        val parsed = TaskStep.Companion.fromRow(1, "x", null, null, "bogus", null, null)
        assertEquals(StepStatus.PENDING, parsed.status)
    }
}
