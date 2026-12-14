# JSLT Studio — AI Integration Plan

This document outlines the roadmap for integrating **JSLT Studio** with **JetBrains AI Assistant**, **Junie**, and any MCP-compatible AI coding agent without coupling to proprietary `com.intellij.ml.llm` internals.

---

## 3.1 MCP (Model Context Protocol) Server Integration

Expose JSLT Studio's execution and validation engine (`JsltRunner` + `jslt:0.2.0` + Jackson 3) as a lightweight MCP server so JetBrains AI Assistant, Junie, and other MCP clients can test and verify JSLT transformations autonomously.

### Tools to Expose
1. **`execute_jslt`**
   - **Inputs:**
     - `jslt` (string, required): JSLT transformation source
     - `inputJson` (string, required): JSON input payload
     - `externalVarsJson` (string, optional): JSON object of external variables (e.g., `{"headers": {"tenant": "acme"}}`)
     - `enableExperimental` (boolean, optional): Enables `ExperimentalModule` (`http://jslt.schibsted.com/2018/experimental`)
     - `baseDir` (string, optional): Base directory for resolving relative `import` statements
   - **Outputs:** Pretty-printed JSON output, elapsed time in ms, or structured `JsltException` error details.
2. **`validate_jslt`**
   - **Inputs:** `jslt` (string), `baseDir` (string, optional), `enableExperimental` (boolean, optional)
   - **Outputs:** Compilation status (`valid: true/false`), parse/compile error message + line/column if invalid.
3. **`list_jslt_functions`**
   - **Inputs:** `category` (string, optional)
   - **Outputs:** Built-in function signatures, descriptions, and gotcha notes from `JsltBuiltinFunctions`.

### Architecture & Implementation Steps
1. **Standalone MCP Entrypoint:** Add a lightweight stdio JSON-RPC 2.0 MCP server class (e.g., `JsltMcpServer.kt`) using `JsltRunner` and Jackson 3 (`JsonMapper`) so it has zero extra runtime dependencies.
2. **IDE Action / Settings Helper:** Add a **"Copy MCP Server Config"** button in `JsltConfigurable` (`Settings -> Tools -> JSLT Language Support`) that outputs the ready-to-paste JSON snippet for JetBrains AI Assistant / Junie MCP settings (`java -cp ... JsltMcpServerKt`).
3. **Tests:** Add unit tests verifying `initialize`, `tools/list`, and `tools/call` (`execute_jslt`, `validate_jslt`, `list_jslt_functions`) JSON-RPC responses.

---

## 3.2 "Copy AI Prompt" Action in JSLT Preview

Add a one-click toolbar action in `JsltPreviewToolWindowFactory` that builds a structured, high-signal prompt for any AI assistant (JetBrains AI Chat, Junie, Copilot, Claude, etc.) to generate or fix a JSLT transformation.

### Prompt Contents
When clicked, the action copies a Markdown prompt to the system clipboard containing:
1. **Goal:** Generate or fix a valid **Schibsted JSLT 0.2.0** transformation.
2. **Current JSLT** (if non-empty) and **Current Error** (if the last execution failed).
3. **Sample Input JSON** (from the `JSON Input` tab).
4. **External Runtime Variables** (from `External Vars` tab, if non-`{}`).
5. **Expected Output JSON** (from `Expected Output` tab, if provided).
6. **JSLT 0.2.0 Guardrails:**
   - `format-time` expects epoch **seconds** (divide ms by `1000`).
   - `fallback()` treats `0` and `false` as valid (only `null`, `[]`, `{}` fall back).
   - Object `+` merge is **left-biased** (left key wins).
   - Regex escapes in strings require double backslashes (e.g., `"\\d+"`).
   - Parent fields inside `for` loops require binding `let parent = .` beforehand.

### Implementation Steps
1. **Prompt Builder:** Extract `JsltAiPromptBuilder.kt` (pure Kotlin, easily unit-testable) to format the prompt cleanly, omitting empty sections.
2. **Toolbar Action:** Add `Copy AI Prompt` (`AllIcons.Actions.IntentionBulb` or `AllIcons.Actions.Copy`) to `JsltPreviewPanel.createToolbarPanel()`, updating the status bar with `"Copied AI prompt to clipboard"`.
3. **Tests:** Add `JsltAiPromptBuilderTest.kt` verifying prompt formatting with/without errors, external vars, and expected output.
