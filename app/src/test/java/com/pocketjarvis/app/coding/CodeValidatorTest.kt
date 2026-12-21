package com.pocketjarvis.app.coding

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeValidatorTest {

    @Test
    fun validHtmlPasses() {
        val result = CodeValidator.validateFile("index.html", """
            <!DOCTYPE html>
            <html><head></head><body><button id="x">hi</button></body></html>
        """.trimIndent())
        assertEquals(0, result.errors)
        assertTrue(result.ok)
    }

    @Test
    fun missingDoctypeIsWarning() {
        val result = CodeValidator.validateFile("index.html", "<html><head></head><body>hi</body></html>")
        assertEquals(0, result.errors)
        assertEquals(1, result.warnings)
    }

    @Test
    fun unclosedTagIsError() {
        val result = CodeValidator.validateFile("index.html", "<div>unclosed")
        assertTrue(result.errors > 0)
        assertFalse(result.ok)
    }

    @Test
    fun pythonMixedIndentIsError() {
        val result = CodeValidator.validateFile("main.py", "def f():\n    print(1)\n \tprint(2)\n")
        assertTrue(result.errors > 0)
        assertFalse(result.ok)
    }

    @Test
    fun validPythonPasses() {
        val result = CodeValidator.validateFile("main.py", "def add(a: int, b: int) -> int:\n    return a + b\n")
        assertEquals(0, result.errors)
        assertTrue(result.ok)
    }

    @Test
    fun jsonMustStartWithBracket() {
        val result = CodeValidator.validateFile("data.json", "hello world")
        assertTrue(result.errors > 0)
    }

    @Test
    fun projectWithoutEntryPointWarns() {
        val result = CodeValidator.validateProject(mapOf("readme.md" to "# hi"))
        assertEquals(1, result.warnings)
    }
}
