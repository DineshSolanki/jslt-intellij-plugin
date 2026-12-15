<div style="text-align: center">

<img src="docs/assets/intellij_logo.png" alt="JSLT Language Support Logo" width="88" height="88" />

# JSLT Language Support

**First-class [Schibsted JSLT](https://github.com/schibsted/jslt) (`0.2.0` / Jackson 3) tooling for JetBrains IDEs.**  
Live preview, context-aware JSON IntelliSense, external runtime variables, `classpath:` imports, gotcha inspections, and multi-language injection.

[![CI](https://github.com/DineshSolanki/jslt-intellij-plugin/actions/workflows/ci.yml/badge.svg)](https://github.com/DineshSolanki/jslt-intellij-plugin/actions/workflows/ci.yml)
[![Visual Studio Marketplace Version (short)](https://vsmarketplacebadges.dev/version-short/dineshsolanki.jslt-language-support.svg)](https://marketplace.visualstudio.com/items?itemName=dineshsolanki.jslt-language-support)
[![IntelliJ](https://img.shields.io/jetbrains/plugin/v/19257-jslt-language-support?label=IntelliJ&logo=intellijidea)](https://plugins.jetbrains.com/plugin/19257-jslt-language-support)
![JetBrains Plugin Downloads](https://img.shields.io/jetbrains/plugin/d/19257-jslt-language-support?label=Intellij%20Downloads&link=https%3A%2F%2Fplugins.jetbrains.com%2Fplugin%2F19257-jslt-language-support)
[![Website](https://img.shields.io/badge/docs-GitHub%20Pages-7c5cff)](https://dineshsolanki.github.io/jslt-intellij-plugin/)
[![JSLT](https://img.shields.io/badge/JSLT-0.2.0%20(Jackson%203)-21d789)](https://github.com/schibsted/jslt/releases/tag/0.2.0)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

[Marketplace](https://plugins.jetbrains.com/plugin/19257-jslt-language-support) • [Website](https://dineshsolanki.github.io/jslt-intellij-plugin/) • [Screenshots](#-screenshots) • [Features](#-features) • [Shortcuts & Templates](#-shortcuts--templates) • [Install](#-installation)

</div>

---

## ✨ Why JSLT Language Support?

| Capability | What You Get |
| :--- | :--- |
| **Live Preview & Diff** | Dockable split-view tool window with `150 ms` auto-run, **External Vars**, **Expected Output Diff**, **Copy JUnit 5 Test**, **Copy AI Prompt**, and **Experimental (`group-by`)** toggle |
| **JSON-First Workflow** | Right-click any `.json` file → **Transform with JSLT...** to create or pair a `.jslt` file and launch Live Preview immediately |
| **JSON IntelliSense** | Auto-suggests `.field` keys with types & sample previews from **paired**, **inline Preview**, or **sibling `.json`** files — even inside `for` loops, `\|` pipes, `let` aliases, and `$extVar.` |
| **Camel / NiFi / Spring Ready** | Resolves `classpath:...` imports across resource roots and supports runtime variables (`$headers`, `$exchange`, `$properties`, `$variables`) + custom Java functions |
| **Gotcha Inspections** | Catches unescaped regex `\`, left-biased object `+` merges, variable shadowing, redundant `if`/`size`, arity mismatches, and circular imports |
| **4-Language Injection** | Syntax highlighting & editing inside **YAML** (`>`), **Java** (`"` / `"""`), **Kotlin** (`"""`, K2-ready), and **Scala** (`"""`) strings starting with `// JSLT` |
| **VS Code Companion (`vscode/`)** | Official JSLT 0.2.0 persistent `--server` worker, Activity Bar Explorer & Functions sidebar, Outline, Go to Definition, Formatter, Status Bar, and shared [`builtins.json`](shared/builtins.json) / [`guardrails.json`](shared/guardrails.json) |

---

## 📸 Screenshots

<table>
  <tr>
    <td style="width: 50%;">
      <strong>Live Preview Tool Window</strong><br/>
      <sub>Split-view with JSON Input, External Vars, Expected Output Diff, Copy JUnit 5 Test &amp; Experimental <code>group-by</code>.</sub>
      <br/><br/>
      <img src="docs/screenshots/preview-tool-window.png" alt="JSLT Preview Tool Window" />
    </td>
    <td style="width: 50%;">
      <strong>Transformation Executor Dialog</strong><br/>
      <sub>Instant async execution on open/edit with line-numbered JSLT &amp; JSON editors.</sub>
      <br/><br/>
      <img src="docs/screenshots/execution-dialog.png" alt="JSLT Execution Dialog" />
    </td>
  </tr>
  <tr>
    <td style="width: 50%;">
      <strong>Project Settings (Kotlin UI DSL v2)</strong><br/>
      <sub>Configure external runtime variables (Apache Camel preset), custom Java functions &amp; <code>ExperimentalModule</code>.</sub>
      <br/><br/>
      <img src="docs/screenshots/settings-page.png" alt="JSLT Settings Page" />
    </td>
    <td style="width: 50%;">
      <strong>Run Configuration Editor</strong><br/>
      <sub>Save JSLT + JSON + External Vars pairs as Run Configurations or run from the green ▶ gutter icon.</sub>
      <br/><br/>
      <img src="docs/screenshots/run-configuration.png" alt="JSLT Run Configuration" />
    </td>
  </tr>
</table>

---

## 🚀 Features

### 1. Live Preview, Run Configurations & Execution
* **JSLT Preview Tool Window:** Native `SimpleToolWindowPanel` with `ActionToolbar`, `OnePixelSplitter`, **JSON Input / External Vars / Expected Output** tabs, one-click **Copy**, timing badge, and **Diff** against expected output.
* **Relative & `classpath:` Imports:** Resolves both relative file paths and `classpath:...` across project resource/source roots.
* **Run Configurations & Gutter Icons:** Save reusable `.jslt` + `.json` + External Vars configurations or click the ▶ gutter icon in any `.jslt` file.
* **Context Menu Actions:** *"Execute JSLT Transformation"* and *"Execute JSLT With..."* (grouped by directory).

### 2. Context-Aware Code Intelligence
* **JSON Path Completion:** Suggests fields with JSON types (`string`, `number`, `array[N]`, `object`) and sample values inside root expressions, `[for (.orders) .<caret>]`, `.customer | .<caret>`, `let` aliases, and `$headers.<caret>`.
* **Function & Keyword Completion:** Keywords, 49+ built-in functions (plus `group-by`) with `()` auto-insertion, custom Java functions, local `def` functions, and imported `alias:func` calls.
* **Quick Documentation (`Ctrl+Q` / Hover):** Built-in docs with common JSLT gotchas (`format-time` epoch **seconds**, `parse-time` UTC default, `fallback` treating `0`/`false` as valid, `boolean` falsy values), plus `//` doc comments on `def` functions and `let` variables.
* **Parameter Info (`Ctrl+P`) & Inlay Hints:** Active argument highlighting and inline parameter name hints at call sites.

### 3. Gotcha Inspections, Quick Fixes & Refactoring
* **Quick Fixes (`Alt+Enter`):**
  * Escape regex backslashes (`\` → `\\`) with double-escaping explanation.
  * Simplify `if (cond) true else false` → `boolean(cond)` and `size(arr) == 0` → `not(arr)`.
  * Remove unused variables, functions, and import aliases.
  * Create `let` variable or `def` function stubs for undefined references.
* **Static Checks:** Left-biased object `+` merge warning, variable shadowing in nested scopes, circular import detection, function arity validation, and duplicate keys/declarations.
* **Navigation & Refactoring:** Safe rename refactoring, Code Outline, Go to Declaration / Imported File, and Find Usages.

### 4. Multi-Language Injection & Code Style
* Injects JSLT highlighting and completion into **YAML** (`>`), **Java** (`"` / `"""`), **Kotlin** (`"""`, K2 mode), and **Scala** (`"""`) strings whose content starts with `// JSLT`.
* Full formatter (`Ctrl+Alt+L`), brace matching, code folding, line commenting, and indent/tab options (`SmartIndentOptionsEditor`).

---

## ⌨️ Shortcuts & Templates

| Feature | Trigger / Shortcut | Description |
| :--- | :--- | :--- |
| **Quick Documentation** | <kbd>Ctrl</kbd>+<kbd>Q</kbd> / Hover | Signature, examples, gotcha notes, and `//` doc comments |
| **Parameter Info** | <kbd>Ctrl</kbd>+<kbd>P</kbd> | Highlights active parameter in function calls |
| **Quick Fixes** | <kbd>Alt</kbd>+<kbd>Enter</kbd> | Escape `\\`, simplify `if`/`size`, remove unused, create `let`/`def` |
| **Format Code** | <kbd>Ctrl</kbd>+<kbd>Alt</kbd>+<kbd>L</kbd> | Reformat JSLT with configurable indent & tab settings |
| **Live Templates** | `let`, `def`, `for`, `forobj`, `ife`, `match`, `merge`, `omit`, `parent`, `nullsafe`, `pipe`, `tsms` | Expand JSLT idioms (including `let parent = .` in loops and ms-to-sec timestamps) |
| **Postfix Templates** | `.for`, `.if`, `.size`, `.str`, `.fallback`, `.notnull` | Wrap expressions into comprehensions, fallbacks, or null guards |
| **New → JSLT File** | Project Tree / `Alt+Insert` | Starter templates: *Empty*, *Object Transform*, *Apache Camel*, *Filter & Omit* |

---

## 📦 Installation

### Option 1: From JetBrains Marketplace (Recommended)
1. Open **Settings → Plugins → Marketplace** in your JetBrains IDE and search for **JSLT Language Support** — or install directly from [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/19257-jslt-language-support).

### Option 2: From GitHub Releases
1. Download the latest `.zip` from [**Releases**](https://github.com/DineshSolanki/jslt-intellij-plugin/releases).
2. In your JetBrains IDE, open **Settings → Plugins → ⚙ → Install Plugin from Disk...** and select the `.zip`.

### Option 3: Build from Source (JDK 21)
```bash
git clone https://github.com/DineshSolanki/jslt-intellij-plugin.git
cd jslt-intellij-plugin
./gradlew test buildPlugin
```
The distributable plugin ZIP is generated in `build/distributions/`.

> **Grammar-Kit Note:** Generated parser/lexer sources in `src/main/gen` are checked into Git. If you edit `src/main/grammar/jslt.bnf` or `jslt.flex`, regenerate them in IntelliJ IDEA using the **Grammar-Kit** plugin.

### Option 4: VS Code Extension (`vscode/`)
1. Download the `.vsix` from [**Releases**](https://github.com/DineshSolanki/jslt-intellij-plugin/releases) (or run `npm install && npm test` inside [`vscode/`](vscode/)).
2. Install via **Extensions → ⋯ → Install from VSIX...** or press `F5` in VS Code to launch the Extension Development Host.

---

## 📄 License & Attribution

Licensed under the [MIT License](LICENSE).  
Originally created by [Stefan Fuchs](https://github.com/fuchsst) ([`fuchsst/jslt-intellij-plugin`](https://github.com/fuchsst/jslt-intellij-plugin)); actively maintained and extended by [@DineshSolanki](https://github.com/DineshSolanki).
