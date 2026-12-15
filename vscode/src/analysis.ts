import * as fs from 'fs';
import * as path from 'path';

export interface JsonFieldSuggestion {
  name: string;
  typeText: string;
  samplePreview?: string;
}

export interface JsltGotchaIssue {
  line: number;
  startCol: number;
  endCol: number;
  code: 'unescaped-regex' | 'left-biased-merge' | 'simplify-boolean' | 'simplify-not' | 'undefined-variable' | 'unused-variable';
  severity: 'error' | 'warning' | 'info';
  message: string;
  replacement?: string;
  fixTitle?: string;
  replaceLine?: number;
}

export function extractJsonSuggestions(jsonText: string, pathSegments: string[]): JsonFieldSuggestion[] {
  let current: unknown;
  try {
    current = JSON.parse(jsonText);
  } catch {
    return [];
  }

  for (const seg of pathSegments) {
    if (Array.isArray(current)) {
      current = current.length > 0 ? current[0] : null;
    }
    if (current && typeof current === 'object' && !Array.isArray(current)) {
      current = (current as Record<string, unknown>)[seg];
    } else {
      return [];
    }
  }

  if (Array.isArray(current)) {
    current = current.length > 0 ? current[0] : null;
  }
  if (!current || typeof current !== 'object' || Array.isArray(current)) {
    return [];
  }

  const obj = current as Record<string, unknown>;
  return Object.keys(obj).map((key) => {
    const val = obj[key];
    let typeText = 'json';
    let samplePreview: string | undefined;
    if (val === null) {
      typeText = 'null';
      samplePreview = 'null';
    } else if (Array.isArray(val)) {
      typeText = `array[${val.length}]`;
    } else if (typeof val === 'object') {
      typeText = 'object';
    } else if (typeof val === 'string') {
      typeText = 'string';
      samplePreview = `"${val.slice(0, 24)}"`;
    } else if (typeof val === 'number') {
      typeText = 'number';
      samplePreview = String(val);
    } else if (typeof val === 'boolean') {
      typeText = 'boolean';
      samplePreview = String(val);
    }
    return { name: key, typeText, samplePreview };
  });
}

export function findGotchaIssues(jsltText: string, externalVarNames: string[] = []): JsltGotchaIssue[] {
  const issues: JsltGotchaIssue[] = [];
  const lines = jsltText.split(/\r?\n/);

  const declaredVars = new Map<string, { line: number; col: number; lineLen: number }>();
  const paramNames = new Set<string>(externalVarNames);

  lines.forEach((lineText, idx) => {
    if (lineText.trim().startsWith('//')) return;
    const letMatch = /^\s*let\s+([A-Za-z_][A-Za-z0-9_-]*)\s*=/.exec(lineText);
    if (letMatch) {
      declaredVars.set(letMatch[1], {
        line: idx,
        col: lineText.indexOf(letMatch[1]),
        lineLen: lineText.length
      });
    }
    const defMatch = /^\s*def\s+[A-Za-z_][A-Za-z0-9_-]*\s*\(([^)]*)\)/.exec(lineText);
    if (defMatch) {
      defMatch[1].split(',').map((p) => p.trim()).filter(Boolean).forEach((p) => paramNames.add(p));
    }
  });

  const usedVars = new Set<string>();

  lines.forEach((lineText, lineIdx) => {
    const trimmed = lineText.trim();
    if (trimmed.startsWith('//')) return;

    // Track variable usages ($var) excluding inside string literals
    const withoutStrings = lineText.replace(/"(?:[^"\\]|\\.)*"/g, (m) => ' '.repeat(m.length));
    for (const varMatch of withoutStrings.matchAll(/\$([A-Za-z_][A-Za-z0-9_-]*)/g)) {
      const name = varMatch[1];
      usedVars.add(name);
      if (!declaredVars.has(name) && !paramNames.has(name)) {
        const col = varMatch.index ?? 0;
        issues.push({
          line: lineIdx,
          startCol: col,
          endCol: col + name.length + 1,
          code: 'undefined-variable',
          severity: 'error',
          message: `Undefined variable '$${name}'.`,
          fixTitle: `Declare 'let ${name} = null' at top`,
          replacement: `let ${name} = null\n`,
          replaceLine: 0
        });
      }
    }

    // 1. Unescaped backslash in regex functions
    const regexCall = /\b(?:test|capture|replace|split)\s*\([^,]+,\s*"((?:[^"\\]|\\.)*)"/.exec(lineText);
    if (regexCall) {
      const pattern = regexCall[1];
      if (/(?<!\\)\\[dwsDWSbB]/.test(pattern)) {
        const startCol = lineText.indexOf(`"${pattern}"`);
        const fixed = pattern.replace(/(?<!\\)\\([dwsDWSbB])/g, '\\\\$1');
        issues.push({
          line: lineIdx,
          startCol,
          endCol: startCol + pattern.length + 2,
          code: 'unescaped-regex',
          severity: 'warning',
          message: 'Single backslash in JSLT regex literal; escape as \\\\ (e.g. "\\\\d+").',
          replacement: `"${fixed}"`
        });
      }
    }

    // 2. Simplify `if (expr) true else false` -> `boolean(expr)`
    const boolIf = /if\s*\(([^)]+)\)\s*true\s+else\s+false/.exec(lineText);
    if (boolIf) {
      const startCol = boolIf.index;
      issues.push({
        line: lineIdx,
        startCol,
        endCol: startCol + boolIf[0].length,
        code: 'simplify-boolean',
        severity: 'info',
        message: `Can be simplified to boolean(${boolIf[1].trim()}).`,
        replacement: `boolean(${boolIf[1].trim()})`
      });
    }

    // 3. Simplify `size(expr) == 0` -> `not(expr)`
    const emptySize = /size\s*\(([^)]+)\)\s*==\s*0/.exec(lineText);
    if (emptySize) {
      const startCol = emptySize.index;
      issues.push({
        line: lineIdx,
        startCol,
        endCol: startCol + emptySize[0].length,
        code: 'simplify-not',
        severity: 'info',
        message: `Can be simplified to not(${emptySize[1].trim()}).`,
        replacement: `not(${emptySize[1].trim()})`
      });
    }

    // 4. Left-biased `+` object merge hint
    const mergeMatch = /(\{[^}]*\})\s*\+\s*(\{[^}]*\})/.exec(lineText);
    if (mergeMatch) {
      const startCol = mergeMatch.index;
      issues.push({
        line: lineIdx,
        startCol,
        endCol: startCol + mergeMatch[0].length,
        code: 'left-biased-merge',
        severity: 'info',
        message: 'JSLT object + merge is left-biased: the left-hand key wins on collision.',
        fixTitle: 'Swap merge order (right-hand object becomes primary)',
        replacement: `${mergeMatch[2]} + ${mergeMatch[1]}`
      });
    }
  });

  // Unused `let` declarations
  for (const [name, pos] of declaredVars.entries()) {
    if (!usedVars.has(name)) {
      issues.push({
        line: pos.line,
        startCol: pos.col,
        endCol: pos.col + name.length,
        code: 'unused-variable',
        severity: 'warning',
        message: `Unused variable '${name}'.`,
        fixTitle: `Remove unused 'let ${name}'`,
        replacement: '',
        replaceLine: pos.line
      });
    }
  }

  return issues;
}

export interface QuickFixPlan {
  issue: JsltGotchaIssue;
  title: string;
  editKind: 'insertTop' | 'deleteLine' | 'replaceRange';
  replacement: string;
}

export function resolveQuickFixesForLine(
  jsltText: string,
  line: number,
  externalVarNames: string[] = []
): QuickFixPlan[] {
  return findGotchaIssues(jsltText, externalVarNames)
    .filter((i) => i.line === line && i.replacement !== undefined)
    .map((issue) => ({
      issue,
      title: issue.fixTitle || `Fix: ${issue.message}`,
      editKind:
        issue.code === 'undefined-variable'
          ? 'insertTop'
          : issue.code === 'unused-variable'
          ? 'deleteLine'
          : 'replaceRange',
      replacement: issue.replacement as string
    }));
}

export function buildAiPrompt(params: {
  jsltText: string;
  inputJson: string;
  externalVarsJson?: string;
  expectedOutputJson?: string;
  lastError?: string;
}): string {
  const parts: string[] = [
    'Generate or fix a valid **Schibsted JSLT 0.2.0** (Jackson 3) transformation.',
    ''
  ];

  if (params.jsltText.trim()) {
    parts.push('### Current JSLT', '```jslt', params.jsltText.trimEnd(), '```', '');
  }
  if (params.lastError?.trim()) {
    parts.push('### Current Error', '```text', params.lastError.trim(), '```', '');
  }
  if (params.inputJson.trim()) {
    parts.push('### Sample Input JSON', '```json', params.inputJson.trimEnd(), '```', '');
  }
  const vars = params.externalVarsJson?.trim() ?? '';
  if (vars && vars !== '{}') {
    parts.push('### External Runtime Variables', '```json', vars, '```', '');
  }
  if (params.expectedOutputJson?.trim()) {
    parts.push('### Expected Output JSON', '```json', params.expectedOutputJson.trimEnd(), '```', '');
  }

  let guardrails: string[] = [];
  for (const p of [
    path.resolve(__dirname, '../shared/guardrails.json'),
    path.resolve(__dirname, '../../shared/guardrails.json')
  ]) {
    if (fs.existsSync(p)) {
      guardrails = JSON.parse(fs.readFileSync(p, 'utf8')) as string[];
      break;
    }
  }

  parts.push('### JSLT 0.2.0 Guardrails', ...guardrails.map((g) => `- ${g}`));

  return parts.join('\n');
}

export function buildJUnit5Test(jsltText: string, inputJson: string, expectedJson: string): string {
  return [
    '@Test',
    'void testJsltTransformation() {',
    '    String jslt = """',
    jsltText,
    '    """;',
    '    String inputJson = """',
    inputJson,
    '    """;',
    '    String expectedJson = """',
    expectedJson,
    '    """;',
    '',
    '    var mapper = tools.jackson.databind.json.JsonMapper.builder().build();',
    '    var expr = com.schibsted.spt.data.jslt.Parser.compileString(jslt);',
    '    var actual = expr.apply(mapper.readTree(inputJson));',
    '    assertEquals(mapper.readTree(expectedJson), actual);',
    '}'
  ].join('\n');
}

export interface JsltSymbol {
  name: string;
  kind: 'import' | 'variable' | 'function' | 'key';
  detail?: string;
  line: number;
  startCol: number;
  endCol: number;
}

export function parseJsltSymbols(jsltText: string): JsltSymbol[] {
  const symbols: JsltSymbol[] = [];
  const lines = jsltText.split(/\r?\n/);

  lines.forEach((lineText, lineIdx) => {
    const trimmed = lineText.trim();
    if (trimmed.startsWith('//')) return;

    const importMatch = /^\s*import\s+"([^"]+)"\s+as\s+([A-Za-z_][A-Za-z0-9_-]*)/.exec(lineText);
    if (importMatch) {
      const col = lineText.indexOf(importMatch[2]);
      symbols.push({
        name: importMatch[2],
        kind: 'import',
        detail: importMatch[1],
        line: lineIdx,
        startCol: col,
        endCol: col + importMatch[2].length
      });
      return;
    }

    const letMatch = /^\s*let\s+([A-Za-z_][A-Za-z0-9_-]*)\s*=/.exec(lineText);
    if (letMatch) {
      const col = lineText.indexOf(letMatch[1]);
      symbols.push({
        name: `$${letMatch[1]}`,
        kind: 'variable',
        line: lineIdx,
        startCol: col,
        endCol: col + letMatch[1].length
      });
      return;
    }

    const defMatch = /^\s*def\s+([A-Za-z_][A-Za-z0-9_-]*)\s*\(([^)]*)\)/.exec(lineText);
    if (defMatch) {
      const col = lineText.indexOf(defMatch[1]);
      symbols.push({
        name: defMatch[1],
        kind: 'function',
        detail: `(${defMatch[2]})`,
        line: lineIdx,
        startCol: col,
        endCol: col + defMatch[1].length
      });
      return;
    }

    const keyMatch = /^\s*"([^"]+)"\s*:/.exec(lineText);
    if (keyMatch) {
      const col = lineText.indexOf(`"${keyMatch[1]}"`);
      symbols.push({
        name: keyMatch[1],
        kind: 'key',
        line: lineIdx,
        startCol: col,
        endCol: col + keyMatch[1].length + 2
      });
    }
  });

  return symbols;
}

export type DefinitionTarget =
  | { type: 'symbol'; line: number; col: number }
  | { type: 'importFile'; relativePath: string };

export function findDefinitionTarget(jsltText: string, line: number, col: number): DefinitionTarget | undefined {
  const lines = jsltText.split(/\r?\n/);
  const lineText = lines[line] ?? '';

  const importMatch = /^\s*import\s+"([^"]+)"/.exec(lineText);
  if (importMatch) {
    const start = lineText.indexOf(importMatch[1]);
    if (col >= start && col <= start + importMatch[1].length) {
      return { type: 'importFile', relativePath: importMatch[1] };
    }
  }

  // Extract token at cursor
  let start = col;
  let end = col;
  while (start > 0 && /[A-Za-z0-9_$-]/.test(lineText[start - 1])) start--;
  while (end < lineText.length && /[A-Za-z0-9_-]/.test(lineText[end])) end++;
  const token = lineText.slice(start, end);
  if (!token) return undefined;

  const symbols = parseJsltSymbols(jsltText);
  if (token.startsWith('$')) {
    const found = symbols.find((s) => s.kind === 'variable' && s.name === token);
    if (found) return { type: 'symbol', line: found.line, col: found.startCol };
  } else {
    const found = symbols.find((s) => s.kind === 'function' && s.name === token);
    if (found) return { type: 'symbol', line: found.line, col: found.startCol };
  }

  return undefined;
}

export function formatJslt(jsltText: string, indentSize = 2): string {
  const lines = jsltText.split(/\r?\n/);
  const out: string[] = [];
  let depth = 0;

  for (const raw of lines) {
    const trimmed = raw.trim();
    if (!trimmed) {
      if (out.length > 0 && out[out.length - 1] !== '') out.push('');
      continue;
    }

    const leadingCloses = (trimmed.match(/^[}\]]+/)?.[0] ?? '').length;
    const effectiveDepth = Math.max(0, depth - leadingCloses);
    out.push(`${' '.repeat(effectiveDepth * indentSize)}${trimmed}`);

    if (!trimmed.startsWith('//')) {
      let inStr = false;
      let esc = false;
      for (let i = 0; i < trimmed.length; i++) {
        const ch = trimmed[i];
        if (esc) {
          esc = false;
          continue;
        }
        if (ch === '\\' && inStr) {
          esc = true;
          continue;
        }
        if (ch === '"') {
          inStr = !inStr;
          continue;
        }
        if (inStr) continue;
        if (ch === '/' && trimmed[i + 1] === '/') break;
        if (ch === '{' || ch === '[') depth++;
        if (ch === '}' || ch === ']') depth = Math.max(0, depth - 1);
      }
    }
  }

  return `${out.join('\n').trimEnd()}\n`;
}
