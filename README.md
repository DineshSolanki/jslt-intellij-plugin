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
* **JSLT Preview Tool Window:** Dockable `SimpleToolWindowPanel` with native `ActionToolbar`, `OnePixelSplitter`, debounced auto-run, **JSON Input / External Vars / Expected Output** tabs, **Diff** view (`DiffManager`), **Copy JUnit 5 Test**, and **Experimental (`group-by`)** toggle.
* **Relative & `classpath:` Import Resolution:** Executes multi-file JSLT transformations resolving both relative paths and `classpath:...` imports across project resource/source roots.
* **Run Configurations & Gutter Icons:** Save `.jslt` + `.json` + External Vars pairs as IntelliJ Run Configurations or click the green ▶ gutter icon to run transformations.
* **Context Menu Actions:** *"Execute JSLT Transformation"* and *"Execute JSLT With..."* (grouped by project directory).

### Context-Aware Code Intelligence
* **JSON IntelliSense:** Suggests `.field` keys with JSON types (`string`, `number`, `array[N]`, `object`) and sample value previews from **paired JSON files**, **inline Preview JSON**, or **sibling `.json` files** — including inside `[for (.orders) .<caret>]` loops, `.customer | .<caret>` pipes, `let` aliases, and `$extVar.<caret>` external variables.
* **Smart Completion:** Keywords, 49+ built-in functions (plus `group-by`) with `()` auto-insertion, custom Java functions from Settings, user-defined `def` functions, and imported `alias:func` calls.
* **Quick Documentation (`Ctrl+Q` / Hover):** Rich HTML docs for built-in functions (including common gotchas like `format-time` epoch seconds, `parse-time` UTC default, `fallback` with `0`/`false`, and `boolean` truthiness), `def` functions (with `//` doc comments), `let` variables, and parameters.
* **Parameter Info (`Ctrl+P`) & Inlay Hints:** Active parameter highlighting and inline parameter name hints at call sites.

### Quick Fixes, Inspections, Templates & Refactoring
* **Gotcha & Simplification Inspections (`Alt+Enter`):**
  * Unescaped backslash (`\`) error in regex strings with **`Escape backslash ('\\')`** quick fix.
  * Left-biased object `+` merge warning when two object literals share keys.
  * Simplify `if (cond) true else false` → `boolean(cond)` and `size(arr) == 0` → `not(arr)`.
  * Variable shadowing warning in nested scopes.
  * Remove unused variables/functions/imports, or create `let` / `def` stubs for undefined symbols.
  * Circular import detection, arity checks, duplicate declarations/keys.
* **Live Templates:** `let`, `def`, `for`, `forobj`, `ife`, `match`, `merge`, `omit`, `parent`, `nullsafe`, `pipe`, `tsms`.
* **Postfix Completion:** `.for`, `.if`, `.size`, `.str`, `.fallback`, `.notnull`.
* **New → JSLT File Starter Templates:** *Empty JSLT File*, *Object Transform*, *Apache Camel Transform*, and *Filter & Omit Fields*.
* **Rename & Navigation:** Safe rename refactoring, Code Outline, Go to Declaration / Imported File, Find Usages.

### Language Injection & Code Style
* **Language Injection:** Highlights and edits JSLT inside **YAML** (`>`), **Java** (`"` and `"""`), **Kotlin** (`"""`), and **Scala** (`"""`) strings starting with `// JSLT`.
* **Editing & Code Style:** Syntax highlighting, line commenting, brace matching, code folding, auto-formatting (`Ctrl+Alt+L`), and full indent/tab options (`SmartIndentOptionsEditor`).

---

## Building & Testing

```bash
# Run unit & platform tests (32 tests)
./gradlew test

# Build distributable plugin ZIP (build/distributions/)
./gradlew buildPlugin
```

### Build Notes
* The generated parser/lexer in `src/main/gen` is checked into Git. If you modify `src/main/grammar/jslt.bnf` or `jslt.flex`, regenerate the parser/lexer from IntelliJ IDEA using the **Grammar-Kit** plugin.
* Minimum supported IDE version: **2025.1** (`sinceBuild = 251`).
