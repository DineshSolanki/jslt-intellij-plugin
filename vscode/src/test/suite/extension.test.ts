import * as assert from 'assert';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';

suite('JSLT Extension Host E2E Suite', () => {
  test('activates and provides diagnostics + quick fixes for every gotcha', async () => {
    const ext = vscode.extensions.getExtension('dineshsolanki.jslt-language-support');
    assert.ok(ext, 'Extension dineshsolanki.jslt-language-support must be loaded');
    await ext.activate();

    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'jslt-e2e-'));
    const jsltPath = path.join(tmpDir, 'inspections.jslt');
    const content = [
      'let unusedVar = 42',
      '{',
      '  "re": test(.id, "\\d+"),',
      '  "bool": if (.flag) true else false,',
      '  "empty": size(.orders) == 0,',
      '  "merge": {"a": 1} + {"a": 2},',
      '  "missing": $someMissingVar',
      '}'
    ].join('\n');
    fs.writeFileSync(jsltPath, content, 'utf8');

    const doc = await vscode.workspace.openTextDocument(jsltPath);
    await vscode.window.showTextDocument(doc);

    // Wait briefly for diagnostic collection update
    await new Promise((r) => setTimeout(r, 250));
    const diags = vscode.languages.getDiagnostics(doc.uri);
    assert.ok(diags.length >= 6, `Expected >= 6 diagnostics, got ${diags.length}`);

    // Verify Quick Fix CodeActions at column 0 of each issue line (real Alt+Enter / Ctrl+.)
    const expectedLineFixes = [
      { line: 0, substr: 'Remove unused' },
      { line: 2, substr: 'Single backslash' },
      { line: 3, substr: 'boolean(.flag)' },
      { line: 4, substr: 'not(.orders)' },
      { line: 5, substr: 'Swap merge order' },
      { line: 6, substr: "Declare 'let someMissingVar" }
    ];

    for (const check of expectedLineFixes) {
      const actions = await vscode.commands.executeCommand<vscode.CodeAction[]>(
        'vscode.executeCodeActionProvider',
        doc.uri,
        new vscode.Range(check.line, 0, check.line, 0)
      );
      assert.ok(
        actions && actions.some((a) => a.title.includes(check.substr)),
        `Line ${check.line} missing quick fix containing "${check.substr}". Got: ${actions?.map((a) => a.title).join(', ')}`
      );
    }

    // Verify Hover, Document Symbols, and Formatter
    const symbols = await vscode.commands.executeCommand<vscode.DocumentSymbol[]>(
      'vscode.executeDocumentSymbolProvider',
      doc.uri
    );
    assert.ok(symbols && symbols.some((s) => s.name === '$unusedVar'));

    const edits = await vscode.commands.executeCommand<vscode.TextEdit[]>(
      'vscode.executeFormatDocumentProvider',
      doc.uri,
      { tabSize: 2, insertSpaces: true }
    );
    assert.ok(edits && edits.length > 0);
  });
});
