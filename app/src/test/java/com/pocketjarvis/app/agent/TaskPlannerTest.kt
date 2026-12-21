package com.pocketjarvis.app.agent

import com.pocketjarvis.app.core.Risk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TaskPlannerTest {

    @Test
    fun plansReminder() {
        val steps = TaskPlanner.plan("remind me in 10 minutes to drink water")
        assertNotNull(steps.find { it.tool == "set_reminder" })
    }

    @Test
    fun plansSms() {
        val steps = TaskPlanner.plan("send sms to 9876543210 saying hello there")
        val sms = steps.find { it.tool == "send_sms" }
        assertNotNull(sms)
        assertEquals("9876543210", sms!!.args["phoneOrName"])
        assertEquals("hello there", sms.args["message"])
        assertEquals(Risk.HIGH, sms.risk)
    }

    @Test
    fun plansWhatsApp() {
        val steps = TaskPlanner.plan("whatsapp message to Mom call me back")
        assertNotNull(steps.find { it.tool == "send_whatsapp" })
    }

    @Test
    fun plansYoutube() {
        val steps = TaskPlanner.plan("search youtube for loose women music")
        assertNotNull(steps.find { it.tool == "search_youtube" })
    }

    @Test
    fun plansWebSearch() {
        val steps = TaskPlanner.plan("search the weather in Delhi")
        assertNotNull(steps.find { it.tool == "web_search" })
    }

    @Test
    fun plansCodeCreate() {
        val steps = TaskPlanner.plan("create a python script to add two numbers")
        assertNotNull(steps.find { it.tool == "code_create" })
    }

    @Test
    fun planReturnsEmptyForUnrecognized() {
        val steps = TaskPlanner.plan("who is the prime minister of india")
        assertTrue(steps.isEmpty())
    }

    @Test
    fun sensitiveToolsRequireApproval() {
        val steps = TaskPlanner.plan("send sms to 99999 hi")
        val sms = steps.find { it.tool == "send_sms" }!!
        assertTrue(sms.risk == Risk.HIGH)
    }
}
