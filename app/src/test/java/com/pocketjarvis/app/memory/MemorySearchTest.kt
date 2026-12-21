package com.pocketjarvis.app.memory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MemorySearchTest {

    @Test
    fun ranksExactKeyHighest() {
        val hits = MemorySearch.rank("email", listOf("email" to "a@b.com", "name" to "Alice"))
        assertNotNull(hits.firstOrNull { it.key == "email" })
        assertEquals("email", hits.first().key)
    }

    @Test
    fun containsMatchScores() {
        val hits = MemorySearch.rank("ali", listOf("name" to "Alice", "city" to "Delhi"))
        assertTrue(hits.isNotEmpty())
    }

    @Test
    fun nonMatchingReturnsEmpty() {
        val hits = MemorySearch.rank("xyz", listOf("foo" to "bar"))
        assertTrue(hits.isEmpty())
    }

    @Test
    fun tokenizeSplitsAndFiltersShort() {
        assertEquals(listOf("hello", "world"), MemorySearch.tokenize("Hello, world!"))
        assertEquals(emptyList(), MemorySearch.tokenize("a b c"))
    }

    @Test
    fun limitRespected() {
        val facts = (1..20).map { "note$it" to "v$it" }
        val hits = MemorySearch.rank("note", facts, limit = 5)
        assertEquals(5, hits.size)
    }
}
