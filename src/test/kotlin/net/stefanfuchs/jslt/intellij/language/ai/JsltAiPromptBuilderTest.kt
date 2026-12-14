package net.stefanfuchs.jslt.intellij.language.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JsltAiPromptBuilderTest {

    @Test
    fun `builds prompt with all sections when present`() {
        val prompt = JsltAiPromptBuilder.buildPrompt(
            jsltText = "{ \"id\": .id }",
            inputJson = "{ \"id\": 42 }",
            externalVarsJson = "{ \"tenant\": \"acme\" }",
            expectedOutputJson = "{ \"id\": 42, \"tenant\": \"acme\" }",
            lastError = "Compile Error: unexpected token"
        )

        assertTrue(prompt.contains("### Current JSLT"))
        assertTrue(prompt.contains("{ \"id\": .id }"))
        assertTrue(prompt.contains("### Current Error"))
        assertTrue(prompt.contains("Compile Error: unexpected token"))
        assertTrue(prompt.contains("### Sample Input JSON"))
        assertTrue(prompt.contains("### External Runtime Variables"))
        assertTrue(prompt.contains("\"tenant\": \"acme\""))
        assertTrue(prompt.contains("### Expected Output JSON"))
        assertTrue(prompt.contains("### JSLT 0.2.0 Guardrails"))
        assertTrue(prompt.contains("format-time"))
    }

    @Test
    fun `omits empty error, default external vars, and blank expected output`() {
        val prompt = JsltAiPromptBuilder.buildPrompt(
            jsltText = "",
            inputJson = "{ \"name\": \"ada\" }",
            externalVarsJson = "{}",
            expectedOutputJson = "",
            lastError = null
        )

        assertFalse(prompt.contains("### Current JSLT"))
        assertFalse(prompt.contains("### Current Error"))
        assertFalse(prompt.contains("### External Runtime Variables"))
        assertFalse(prompt.contains("### Expected Output JSON"))
        assertTrue(prompt.contains("### Sample Input JSON"))
        assertTrue(prompt.contains("### JSLT 0.2.0 Guardrails"))
    }
}
