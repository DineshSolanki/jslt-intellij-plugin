# JSLT Studio — Freemium & 2.0 Pro Roadmap

This plan splits upcoming work into a **1.1 Free** release (implementing Section 3.2 of [AI_INTEGRATION_PLAN.md](AI_INTEGRATION_PLAN.md)) and a **2.0 Freemium ("JSLT Studio Pro")** release designed to deliver clear, high-ROI value for JVM, Apache Camel, Apache NiFi, and Kafka Connect teams.

---

## Phase 1: JSLT Studio 1.1 (Free)

**Goal:** Maximize adoption, reviews, and community growth while keeping every existing feature 100% free.

### Scope
- **Section 3.2 — "Copy AI Prompt" Action in JSLT Preview**
  - Add `JsltAiPromptBuilder.kt` (pure Kotlin, unit-tested via `JsltAiPromptBuilderTest.kt`).
  - Add **Copy AI Prompt** toolbar button in `JsltPreviewToolWindowFactory.kt` (`AllIcons.Actions.IntentionBulb`).
  - Copies a structured Markdown prompt containing:
    - Active `.jslt` source + last `JsltException` error (if any)
    - Sample `JSON Input` + `External Vars` (if non-`{}`) + `Expected Output` (if provided)
    - JSLT 0.2.0 gotcha guardrails (`format-time` epoch seconds, `fallback()` falsy rules, left-biased `+` merge, `\\` regex escaping, `let parent = .` before `for`).
- **Marketplace Polish**
  - Configure Marketplace Resource links (Source Code, Issue Tracker, Documentation, License, JSLT Tutorial, Function Reference).
  - Add `<resources>` / Links section to `plugin.xml` `<description>` so links appear inside IntelliJ **Settings → Plugins**.

---

## Phase 2: JSLT Studio 2.0 (Freemium — Pro Tier)

**Goal:** Keep all 1.x language, Preview, IntelliSense, Inspections, and Templates **Free forever**, while offering a high-value **Pro** tier for teams and power users.

### Packaging & Licensing Architecture
- **Freemium Descriptor (`plugin.xml`):**
  - Add `<product-descriptor code="PJSLTSTUDIO" release-date="..." release-version="200" optional="true"/>` (`optional="true"` ensures Free features always work without a license).
  - Gate Pro actions/panels behind a `JsltLicenseManager` wrapping `LicensingFacade.getInstance()` + JetBrains Marketplace license verification.
- **Repo Split:**
  - Keep core IDE support Apache 2.0 in this repository.
  - Place Pro-only implementation + license verification in a separate private module/repository bundled at build time for Marketplace releases.
- **Value Positioning:**
  - Target an accessible price point (e.g., **$4–$5/mo or $49/yr** individual, **$99/yr** organization) with a 30-day free trial via JetBrains Marketplace.

### Pro Feature Bundle (Best Value for Money)

| # | Feature | Why Teams Pay For It |
|---|---------|----------------------|
| 1 | **MCP Server (`3.1`) + In-IDE AI Auto-Fix** | Exposes `execute_jslt`, `validate_jslt`, `list_jslt_functions` over stdio MCP for Junie / AI Assistant / Claude, **plus** one-click **Fix with AI** / **Generate from Expected JSON** right inside the Preview panel (BYOK: OpenAI, Anthropic, Azure OpenAI, or local Ollama). |
| 2 | **Custom Java Function & Classpath Loader** | Automatically discovers and loads custom `com.schibsted.spt.data.jslt.Function` classes from the project's Gradle/Maven build output or external JARs—so Preview & Run Configurations execute **exact production functions**, not stubs. |
| 3 | **Batch Fixture & Regression Runner** | Run a `.jslt` against a folder of `input-*.json` / `expected-*.json` fixtures in one click, inspect per-case diffs, and export a parameterized JUnit 5 test suite. |
| 4 | **Target-JSON → JSLT Scaffolding** | Given Sample Input JSON + Target Output JSON, automatically generates a starter `.jslt` mapping (field paths, `for (...)` array loops, and type conversions). |
| 5 | **Camel / NiFi / Kafka Connect Presets** | One-click External Vars presets (`$headers`, `$exchange`, `$attributes`, `$record`) and copyable integration snippets for Apache Camel routes, NiFi processors, and Kafka Connect SMTs. |

---

## Suggested Implementation Order

1. **Now (1.0.x):** Publish clean, verifier-passing `1.0.x` build to JetBrains Marketplace + add Resource links.
2. **Next (1.1 Free):** Implement Section `3.2` (`JsltAiPromptBuilder` + toolbar action + tests).
3. **2.0 Milestone 1:** Custom Java Function loader + Batch Fixture Runner (highest immediate team value).
4. **2.0 Milestone 2:** MCP Server (`3.1`) + BYOK In-IDE AI Auto-Fix + Target-JSON Scaffolding.
5. **2.0 Milestone 3:** JetBrains Marketplace Vendor billing setup, `<product-descriptor optional="true">`, `JsltLicenseManager`, and 2.0 launch.
