import * as assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { buildAiPrompt, buildJUnit5Test, extractJsonSuggestions, findGotchaIssues } from '../analysis';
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
      'let x = test(.id, "\\d+")',
      'let b = if (.active) true else false',
      'let e = size(.items) == 0',
      '{"a": 1} + {"a": 2}'
    ].join('\n');

    const issues = findGotchaIssues(jslt);
    assert.equal(issues.length, 4);
    assert.equal(issues[0].code, 'unescaped-regex');
    assert.equal(issues[0].replacement, '"\\\\d+"');
    assert.equal(issues[1].code, 'simplify-boolean');
    assert.equal(issues[1].replacement, 'boolean(.active)');
    assert.equal(issues[2].code, 'simplify-not');
    assert.equal(issues[2].replacement, 'not(.items)');
    assert.equal(issues[3].code, 'left-biased-merge');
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
});
