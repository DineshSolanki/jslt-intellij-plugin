package net.stefanfuchs.jslt.intellij.language.ai

/**
 * Builds a structured Markdown prompt for AI coding assistants (JetBrains AI, Junie, Copilot, Claude)
 * to generate, fix, or refine a Schibsted JSLT 0.2.0 transformation.
 */
object JsltAiPromptBuilder {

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
        appendLine("- `format-time` expects epoch **seconds** (divide millisecond timestamps by `1000`).")
        appendLine("- `fallback()` treats `0` and `false` as valid (only `null`, `[]`, and `{}` fall back).")
        appendLine("- Object `+` merge is **left-biased** (the left-hand key wins on collision).")
        appendLine("- Regex escapes inside string literals require double backslashes (e.g., `\"\\\\d+\"`).")
        appendLine("- To access outer fields inside `for` loops, bind `let parent = .` beforehand.")
    }.trimEnd()
}
