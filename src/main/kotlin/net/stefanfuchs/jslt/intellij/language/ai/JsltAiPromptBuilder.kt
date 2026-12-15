package net.stefanfuchs.jslt.intellij.language.ai

import tools.jackson.databind.json.JsonMapper
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Builds a structured Markdown prompt for AI coding assistants (JetBrains AI, Junie, Copilot, Claude)
 * to generate, fix, or refine a Schibsted JSLT 0.2.0 transformation.
 */
object JsltAiPromptBuilder {

    private val guardrails: List<String> by lazy {
        val stream = JsltAiPromptBuilder::class.java.getResourceAsStream("/shared/guardrails.json")
            ?: return@lazy emptyList()
        val mapper = JsonMapper.builder().build()
        val root = stream.use { InputStreamReader(it, StandardCharsets.UTF_8).use { reader -> mapper.readTree(reader) } }
        (0 until root.size()).map { root.get(it).asString() }
    }

    fun buildPrompt(
        jsltText: String,
        inputJson: String,
        externalVarsJson: String = "{}",
        expectedOutputJson: String = "",
        lastError: String? = null
    ): String = buildString {
        appendLine("Generate or fix a valid **Schibsted JSLT 0.2.0** (Jackson 3) transformation.")
        appendLine()

        if (jsltText.isNotBlank()) {
            appendLine("### Current JSLT")
            appendLine("```jslt")
            appendLine(jsltText.trimEnd())
            appendLine("```")
            appendLine()
        }

        if (!lastError.isNullOrBlank()) {
            appendLine("### Current Error")
            appendLine("```text")
            appendLine(lastError.trim())
            appendLine("```")
            appendLine()
        }

        if (inputJson.isNotBlank()) {
            appendLine("### Sample Input JSON")
            appendLine("```json")
            appendLine(inputJson.trimEnd())
            appendLine("```")
            appendLine()
        }

        val trimmedVars = externalVarsJson.trim()
        if (trimmedVars.isNotEmpty() && trimmedVars != "{}") {
            appendLine("### External Runtime Variables")
            appendLine("```json")
            appendLine(externalVarsJson.trimEnd())
            appendLine("```")
            appendLine()
        }

        if (expectedOutputJson.isNotBlank()) {
            appendLine("### Expected Output JSON")
            appendLine("```json")
            appendLine(expectedOutputJson.trimEnd())
            appendLine("```")
            appendLine()
        }

        appendLine("### JSLT 0.2.0 Guardrails")
        guardrails.forEach { appendLine("- $it") }
    }.trimEnd()
}
