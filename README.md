# JSLT Language Support (IntelliJ Plugin)

[![CI](https://github.com/DineshSolanki/jslt-intellij-plugin/actions/workflows/ci.yml/badge.svg)](https://github.com/DineshSolanki/jslt-intellij-plugin/actions/workflows/ci.yml)

Full-featured JetBrains IDE plugin for [Schibsted JSLT](https://github.com/schibsted/jslt) (**v0.2.0** / Jackson 3) — a complete query and transformation language for JSON.

> **Maintained Fork:** This repository (`DineshSolanki/jslt-intellij-plugin`) is the actively maintained fork of [`fuchsst/jslt-intellij-plugin`](https://github.com/fuchsst/jslt-intellij-plugin).
> **Website:** [dineshsolanki.github.io/jslt-intellij-plugin](https://dineshsolanki.github.io/jslt-intellij-plugin/)

---

## Screenshots

### Live Preview Tool Window (External Vars, Expected Output Diff & Experimental `group-by`)
![JSLT Preview Tool Window](docs/screenshots/preview-tool-window.png)

### JSLT Transformation Executor Dialog
![JSLT Execution Dialog](docs/screenshots/execution-dialog.png)

### Project Settings (External Variables, Apache Camel Preset & Custom Functions)
![JSLT Settings Page](docs/screenshots/settings-page.png)

### Run Configuration Editor
![JSLT Run Configuration](docs/screenshots/run-configuration.png)

---

## Features

### Live Preview & Execution (JSLT 0.2.0)
* **JSLT Preview Tool Window:** Dockable split-view panel with debounced auto-run on edits, per-file paired JSON persistence, inline error reporting, and viewer-mode JSON output.
* **Relative `import` Resolution:** Executes multi-file JSLT transformations by resolving `import` statements relative to the active `.jslt` file.
* **Run Configurations & Gutter Icons:** Save `.jslt` + `.json` pairs as IntelliJ Run Configurations or click the green ▶ gutter icon to run transformations.
* **Context Menu Actions:** *"Execute JSLT Transformation"* and *"Execute JSLT With..."* (grouped by project directory).

### Code Intelligence
* **Smart Code Completion:**
  * Keywords (`let`, `if`, `else`, `for`, `import`, `def`, `true`, `false`, `null`).
  * 49+ built-in functions with `()` auto-insertion and smart caret placement.
  * User-defined `def` functions and imported `alias:func` functions.
  * **JSON Path Completion:** Suggests `.field` keys from the paired sample JSON file.
* **Quick Documentation (`Ctrl+Q` / Hover):** Rich HTML docs for built-in functions (with examples), `def` functions (including preceding `//` comments), `let` variables, and parameters.
* **Parameter Info (`Ctrl+P`):** Highlights active parameters inside built-in and user-defined function calls.
* **Parameter Name Inlay Hints:** Inline parameter name hints at function call sites.

### Quick Fixes, Templates & Refactoring
* **Quick Fixes (`Alt+Enter`):**
  * Remove unused variables, functions, and import aliases.
  * Create `let` variable or `def` function stubs for undefined references.
* **Live Templates:** `let`, `def`, `for`, `forobj`, `ife`, `match`.
* **Postfix Completion:** `.for`, `.if`, `.size`, `.str`.
* **Rename & Navigation:** Safe rename refactoring, Code Outline, Go to Declaration / Imported File, Find Usages.

### Validations & Language Injection
* **Semantic Checks:** Arity validation for built-in and user-defined functions, duplicate declarations/keys, undefined symbols, unused declarations, and **circular import detection**.
* **Language Injection:**
  * **YAML:** Multiline text blocks (`>`) starting with `// JSLT`.
  * **Java:** String literals and text blocks (`"""`) starting with `// JSLT`.
* **Editing Polish:** Syntax highlighting (global/local/parameter variables, built-in vs. user functions), line commenting, brace matching, code folding, and auto-formatting (`Ctrl+Alt+L`).

---

## Building & Testing

```bash
# Run unit & platform tests
./gradlew test

# Build distributable plugin ZIP (build/distributions/)
./gradlew buildPlugin
```

### Build Notes
* The generated parser/lexer in `src/main/gen` is checked into Git. If you modify `src/main/grammar/jslt.bnf` or `jslt.flex`, regenerate the parser/lexer from IntelliJ IDEA using the **Grammar-Kit** plugin.
* Minimum supported IDE version: **2025.1** (`sinceBuild = 251`).
