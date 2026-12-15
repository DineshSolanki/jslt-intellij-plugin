<img src="resources/logo.png" alt="JSLT Language Support Logo" width="88" height="88" />

# JSLT Language Support for VS Code

First-class **Schibsted JSLT 0.2.0** (Jackson 3) tooling for Visual Studio Code.

## Features
- **Official JSLT 0.2.0 Execution:** Powered by bundled `com.schibsted.spt.data:jslt:0.2.0` + Jackson 3 (`runner/JsltCliRunner`) with relative & `classpath:` imports, External Vars, and `ExperimentalModule` (`group-by`).
- **Live Preview Panel:** Auto-runs on edit (`150ms`), with **JSON Input**, **External Vars**, **Expected Output**, **Diff Expected** (`vscode.diff`), **Copy JUnit 5**, and **Copy AI Prompt**.
- **JSON-First Workflow:** Right-click any `.json` file → **JSLT: Transform with JSLT...** to create or pair a `.jslt` file and open Live Preview.
- **Context-Aware JSON IntelliSense:** `.field` and `$extVar.` completion with types and sample previews, plus `let` variables, `def` functions, and 49+ built-ins.
- **Hover Docs, Signature Help, Gotcha Diagnostics & Quick Fixes:** Flags unescaped regex `\`, `if (...) true else false`, `size(...) == 0`, and left-biased `+` merges.
- **12 Snippets:** `let`, `def`, `for`, `forobj`, `ife`, `match`, `merge`, `omit`, `parent`, `nullsafe`, `pipe`, `tsms`.

## Development
```bash
npm install
npm test
```
Press `F5` in VS Code to launch the Extension Development Host.
