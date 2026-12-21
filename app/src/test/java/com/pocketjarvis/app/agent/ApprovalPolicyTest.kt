package com.pocketjarvis.app.agent

import com.pocketjarvis.app.core.Risk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ApprovalPolicyTest {

    @Test
    fun sensitiveToolsRequireApproval() {
        assertTrue(ApprovalPolicy.requiresApproval("send_sms", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("make_call", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("send_whatsapp", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("set_reminder", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("click_text", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("clear_memory", emptyMap()))
        assertTrue(ApprovalPolicy.requiresApproval("delete_workspace_project", emptyMap()))
    }

    @Test
    fun readOnlyToolsDoNotRequireApproval() {
        assertFalse(ApprovalPolicy.requiresApproval("recall_memory", emptyMap()))
        assertFalse(ApprovalPolicy.requiresApproval("list_memory", emptyMap()))
        assertFalse(ApprovalPolicy.requiresApproval("web_search", emptyMap()))
        assertFalse(ApprovalPolicy.requiresApproval("offline_status", emptyMap()))
    }

    @Test
    fun requestForBuildsApprovalRequest() {
        val req = ApprovalPolicy.requestFor("send_sms", mapOf("phoneOrName" to "Mom", "message" to "hi"))
        assertNotNull(req)
        assertEquals("send_sms", req!!.tool)
        assertEquals(Risk.HIGH, req.risk)
        assertTrue(req.detail.contains("hi"))
    }

    @Test
    fun requestForReturnsNullWhenNotSensitive() {
        assertNotNull(ApprovalPolicy.requestFor("make_call", mapOf("phoneOrName" to "99999")))
        assertEquals(null, ApprovalPolicy.requestFor("list_memory", emptyMap()))
    }
}
