package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class AssistantActivationTest {
    @Test fun assistantInvocationExpiresAndCannotBeFromTheFuture() {
        assertTrue(AssistantCommandActivity.fresh(1000L, 1000L))
        assertTrue(AssistantCommandActivity.fresh(1000L, 6000L))
        assertFalse(AssistantCommandActivity.fresh(1000L, 6001L))
        assertFalse(AssistantCommandActivity.fresh(-1L, 0L))
        assertFalse(AssistantCommandActivity.fresh(2000L, 1000L))
    }
}
