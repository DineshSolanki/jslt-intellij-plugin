import * as assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { buildAiPrompt, buildJUnit5Test, extractJsonSuggestions, findDefinitionTarget, findGotchaIssues, formatJslt, parseJsltSymbols, resolveQuickFixesForLine } from '../analysis';
import { formatSignature, JSLT_BUILTINS } from '../builtins';

describe('JSLT VS Code Core Analysis', () => {
  it('extracts nested and array JSON field suggestions', () => {
    const json = JSON.stringify({
      user: { name: 'Ada', age: 30 },
      orders: [{ id: 'ORD-1', total: 99.5 }]
    });

    const root = extractJsonSuggestions(json, []);
    assert.deepEqual(
      root.map((s) => s.name),
      ['user', 'orders']
    );

    const orderFields = extractJsonSuggestions(json, ['orders']);
    assert.equal(orderFields[0].name, 'id');
    assert.equal(orderFields[0].typeText, 'string');
    assert.equal(orderFields[0].samplePreview, '"ORD-1"');
  });

  it('detects JSLT gotchas and provides quick-fix replacements', () => {
    const jslt = [
      'let unusedVar = 42',
      'let x = test(.id, "\\d+")',
      'let b = if (.active) true else false',
      'let e = size(.items) == 0',
      '{"a": 1} + {"a": 2}',
      '{"u": $someMissingVar, "x": $x, "b": $b, "e": $e}'
    ].join('\n');

    const issues = findGotchaIssues(jslt);
    const codes = issues.map((i) => i.code);
    assert.ok(codes.includes('unescaped-regex'));
    assert.ok(codes.includes('simplify-boolean'));
    assert.ok(codes.includes('simplify-not'));
    assert.ok(codes.includes('left-biased-merge'));
    assert.ok(codes.includes('undefined-variable'));
    assert.ok(codes.includes('unused-variable'));

    // Verify line-level quick fix resolution for every fixable rule
    assert.equal(resolveQuickFixesForLine(jslt, 0)[0]?.editKind, 'deleteLine');
    assert.equal(resolveQuickFixesForLine(jslt, 1)[0]?.replacement, '"\\\\d+"');
    assert.equal(resolveQuickFixesForLine(jslt, 2)[0]?.replacement, 'boolean(.active)');
    assert.equal(resolveQuickFixesForLine(jslt, 3)[0]?.replacement, 'not(.items)');
    assert.equal(resolveQuickFixesForLine(jslt, 4)[0]?.replacement, '{"a": 2} + {"a": 1}');
    assert.equal(resolveQuickFixesForLine(jslt, 5)[0]?.editKind, 'insertTop');
  });

  it('builds AI prompt and JUnit 5 test snippets', () => {
    const prompt = buildAiPrompt({
      jsltText: '{"id": .id}',
      inputJson: '{"id": 1}',
      externalVarsJson: '{"tenant": "acme"}',
      expectedOutputJson: '{"id": 1}'
    });
    assert.ok(prompt.includes('### Current JSLT'));
    assert.ok(prompt.includes('### External Runtime Variables'));
    assert.ok(prompt.includes('### JSLT 0.2.0 Guardrails'));

    const junit = buildJUnit5Test('{"id": .id}', '{"id": 1}', '{"id": 1}');
    assert.ok(junit.includes('Parser.compileString(jslt)'));
  });

  it('includes format-time gotcha in built-in catalog', () => {
    const ft = JSLT_BUILTINS.find((b) => b.name === 'format-time');
    assert.ok(ft);
    assert.ok(formatSignature(ft).startsWith('format-time('));
    assert.ok(ft.gotcha?.includes('SECONDS'));
  });

  it('parses Outline symbols, resolves Go to Definition, and formats JSLT', () => {
    const jslt = [
      'import "lib/common.jslt" as common',
      'let prefix = "Hi "',
      'def greet(name)',
      '  $prefix + $name',
      '{',
      '"msg": greet(.user)',
      '}'
    ].join('\n');

    const symbols = parseJsltSymbols(jslt);
    assert.equal(symbols.length, 4);
    assert.equal(symbols[0].kind, 'import');
    assert.equal(symbols[1].name, '$prefix');
    assert.equal(symbols[2].name, 'greet');
    assert.equal(symbols[3].name, 'msg');

    const varTarget = findDefinitionTarget(jslt, 3, 4);
    assert.deepEqual(varTarget, { type: 'symbol', line: 1, col: 4 });

    const fnTarget = findDefinitionTarget(jslt, 5, 9);
    assert.deepEqual(fnTarget, { type: 'symbol', line: 2, col: 4 });

    const importTarget = findDefinitionTarget(jslt, 0, 12);
    assert.deepEqual(importTarget, { type: 'importFile', relativePath: 'lib/common.jslt' });

    const formatted = formatJslt('{\n"a": {\n"b": 1\n}\n}');
    assert.equal(formatted, '{\n  "a": {\n    "b": 1\n  }\n}\n');
  });
});
