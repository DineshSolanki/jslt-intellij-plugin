import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';
import { extractJsonSuggestions, findDefinitionTarget, findGotchaIssues, formatJslt, parseJsltSymbols, resolveQuickFixesForLine } from './analysis';
import { formatSignature, JSLT_BUILTINS, JSLT_KEYWORDS } from './builtins';

export interface PairingResolver {
  getSampleJsonText(jsltUri: vscode.Uri): string | undefined;
  getExternalVarsText(jsltUri: vscode.Uri): string | undefined;
}

export function registerLanguageFeatures(
  context: vscode.ExtensionContext,
  pairing: PairingResolver
): void {
  const diagnostics = vscode.languages.createDiagnosticCollection('jslt');
  context.subscriptions.push(diagnostics);

  const getExternalVarNames = (uri: vscode.Uri): string[] => {
    const extJson = pairing.getExternalVarsText(uri);
    if (!extJson) return [];
    try {
      const parsed = JSON.parse(extJson);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return Object.keys(parsed);
      }
    } catch {
      // ignore invalid external vars json
    }
    return [];
  };

  const updateDiagnostics = (doc: vscode.TextDocument) => {
    if (doc.languageId !== 'jslt') return;
    const extVarNames = getExternalVarNames(doc.uri);
    const issues = findGotchaIssues(doc.getText(), extVarNames).map((issue) => {
      const range = new vscode.Range(issue.line, issue.startCol, issue.line, issue.endCol);
      const sev =
        issue.severity === 'error'
          ? vscode.DiagnosticSeverity.Error
          : issue.severity === 'warning'
          ? vscode.DiagnosticSeverity.Warning
          : vscode.DiagnosticSeverity.Information;
      const diag = new vscode.Diagnostic(range, issue.message, sev);
      diag.code = issue.code;
      diag.source = 'JSLT';
      return diag;
    });
    diagnostics.set(doc.uri, issues);
  };

  vscode.workspace.textDocuments.forEach(updateDiagnostics);
  context.subscriptions.push(
    vscode.workspace.onDidOpenTextDocument(updateDiagnostics),
    vscode.workspace.onDidChangeTextDocument((e) => updateDiagnostics(e.document)),
    vscode.workspace.onDidCloseTextDocument((doc) => diagnostics.delete(doc.uri))
  );

  // Quick Fixes
  context.subscriptions.push(
    vscode.languages.registerCodeActionsProvider(
      'jslt',
      {
        provideCodeActions(document, range, ctx) {
          const extVarNames = getExternalVarNames(document.uri);
          const targetLines = new Set<number>([range.start.line]);
          for (const d of ctx.diagnostics) {
            targetLines.add(d.range.start.line);
          }

          const actions: vscode.CodeAction[] = [];
          const seen = new Set<string>();

          for (const line of targetLines) {
            for (const plan of resolveQuickFixesForLine(document.getText(), line, extVarNames)) {
              const key = `${plan.issue.code}:${plan.issue.line}:${plan.issue.startCol}`;
              if (seen.has(key)) continue;
              seen.add(key);

              const fix = new vscode.CodeAction(plan.title, vscode.CodeActionKind.QuickFix);
              const matchingDiags = ctx.diagnostics.filter(
                (d) => d.code === plan.issue.code && d.range.start.line === plan.issue.line
              );
              if (matchingDiags.length > 0) {
                fix.diagnostics = matchingDiags;
              }
              fix.isPreferred = true;

              const edit = new vscode.WorkspaceEdit();
              if (plan.editKind === 'insertTop') {
                edit.insert(document.uri, new vscode.Position(0, 0), plan.replacement);
              } else if (plan.editKind === 'deleteLine') {
                edit.delete(document.uri, document.lineAt(plan.issue.line).rangeIncludingLineBreak);
              } else {
                const issueRange = new vscode.Range(
                  plan.issue.line,
                  plan.issue.startCol,
                  plan.issue.line,
                  plan.issue.endCol
                );
                edit.replace(document.uri, issueRange, plan.replacement);
              }
              fix.edit = edit;
              actions.push(fix);
            }
          }
          return actions;
        }
      },
      { providedCodeActionKinds: [vscode.CodeActionKind.QuickFix] }
    )
  );

  // Completions (JSON .field, $extVar., let vars, def functions, built-ins, keywords)
  context.subscriptions.push(
    vscode.languages.registerCompletionItemProvider(
      'jslt',
      {
        provideCompletionItems(document, position) {
          const linePrefix = document.lineAt(position).text.slice(0, position.character);
          const items: vscode.CompletionItem[] = [];

          // 1. $var.field completion from External Vars
          const extMatch = /\$([A-Za-z_][A-Za-z0-9_-]*)((?:\.[A-Za-z_][A-Za-z0-9_-]*)*)\.$/.exec(linePrefix);
          if (extMatch) {
            const extJson = pairing.getExternalVarsText(document.uri);
            if (extJson) {
              const segs = [extMatch[1], ...extMatch[2].split('.').filter(Boolean)];
              for (const s of extractJsonSuggestions(extJson, segs)) {
                const item = new vscode.CompletionItem(s.name, vscode.CompletionItemKind.Field);
                item.detail = s.samplePreview ? `${s.typeText} (${s.samplePreview})` : s.typeText;
                items.push(item);
              }
            }
            return items;
          }

          // 2. .field JSON IntelliSense
          const dotMatch = /(?:^|[^A-Za-z0-9_])((?:\.[A-Za-z_][A-Za-z0-9_-]*)*)\.$/.exec(linePrefix);
          if (dotMatch) {
            const jsonText = resolveJsonContext(document.uri, pairing);
            if (jsonText) {
              const segs = dotMatch[1].split('.').filter(Boolean);
              for (const s of extractJsonSuggestions(jsonText, segs)) {
                const item = new vscode.CompletionItem(s.name, vscode.CompletionItemKind.Field);
                item.detail = s.samplePreview ? `${s.typeText} (${s.samplePreview})` : s.typeText;
                items.push(item);
              }
            }
            return items;
          }

          // 3. let variables & def functions from current file
          const fullText = document.getText();
          for (const m of fullText.matchAll(/\blet\s+([A-Za-z_][A-Za-z0-9_-]*)\s*=/g)) {
            const item = new vscode.CompletionItem(`$${m[1]}`, vscode.CompletionItemKind.Variable);
            item.detail = 'let variable';
            items.push(item);
          }
          for (const m of fullText.matchAll(/\bdef\s+([A-Za-z_][A-Za-z0-9_-]*)\s*\(([^)]*)\)/g)) {
            const item = new vscode.CompletionItem(m[1], vscode.CompletionItemKind.Function);
            item.detail = `def ${m[1]}(${m[2]})`;
            item.insertText = new vscode.SnippetString(`${m[1]}(\${1})`);
            items.push(item);
          }

          // 4. Built-in functions
          for (const spec of JSLT_BUILTINS) {
            const item = new vscode.CompletionItem(spec.name, vscode.CompletionItemKind.Function);
            item.detail = formatSignature(spec);
            item.documentation = new vscode.MarkdownString(
              `${spec.description}${spec.gotcha ? `\n\n**Gotcha:** ${spec.gotcha}` : ''}`
            );
            item.insertText =
              spec.params.length === 0
                ? new vscode.SnippetString(`${spec.name}()`)
                : new vscode.SnippetString(`${spec.name}($1)`);
            items.push(item);
          }

          // 5. Keywords
          for (const kw of JSLT_KEYWORDS) {
            items.push(new vscode.CompletionItem(kw, vscode.CompletionItemKind.Keyword));
          }

          return items;
        }
      },
      '.',
      '$'
    )
  );

  // Hover Documentation
  context.subscriptions.push(
    vscode.languages.registerHoverProvider('jslt', {
      provideHover(document, position) {
        const range = document.getWordRangeAtPosition(position, /[A-Za-z_][A-Za-z0-9_-]*/);
        if (!range) return undefined;
        const word = document.getText(range);
        const spec = JSLT_BUILTINS.find((b) => b.name === word);
        if (!spec) return undefined;
        const md = new vscode.MarkdownString();
        md.appendCodeblock(formatSignature(spec), 'jslt');
        md.appendMarkdown(`\n\n${spec.description}`);
        if (spec.gotcha) {
          md.appendMarkdown(`\n\n**Gotcha:** ${spec.gotcha}`);
        }
        return new vscode.Hover(md, range);
      }
    })
  );

  // Signature Help
  context.subscriptions.push(
    vscode.languages.registerSignatureHelpProvider(
      'jslt',
      {
        provideSignatureHelp(document, position) {
          const linePrefix = document.lineAt(position).text.slice(0, position.character);
          const callMatch = /([A-Za-z_][A-Za-z0-9_-]*)\(([^()]*)$/.exec(linePrefix);
          if (!callMatch) return undefined;
          const spec = JSLT_BUILTINS.find((b) => b.name === callMatch[1]);
          if (!spec) return undefined;

          const sig = new vscode.SignatureInformation(formatSignature(spec), spec.description);
          sig.parameters = spec.params.map(
            (p) => new vscode.ParameterInformation(`${p.variadic ? '...' : ''}${p.name}${p.optional ? '?' : ''}`)
          );
          const help = new vscode.SignatureHelp();
          help.signatures = [sig];
          help.activeSignature = 0;
          help.activeParameter = Math.min(callMatch[2].split(',').length - 1, Math.max(0, spec.params.length - 1));
          return help;
        }
      },
      '(',
      ','
    )
  );

  // Document Symbols (Outline & Breadcrumbs)
  context.subscriptions.push(
    vscode.languages.registerDocumentSymbolProvider('jslt', {
      provideDocumentSymbols(document) {
        return parseJsltSymbols(document.getText()).map((sym) => {
          const range = new vscode.Range(sym.line, sym.startCol, sym.line, sym.endCol);
          const kind =
            sym.kind === 'function'
              ? vscode.SymbolKind.Function
              : sym.kind === 'variable'
              ? vscode.SymbolKind.Variable
              : sym.kind === 'import'
              ? vscode.SymbolKind.Namespace
              : vscode.SymbolKind.Property;
          return new vscode.DocumentSymbol(sym.name, sym.detail || '', kind, range, range);
        });
      }
    })
  );

  // Go to Definition (F12 / Ctrl+Click)
  context.subscriptions.push(
    vscode.languages.registerDefinitionProvider('jslt', {
      provideDefinition(document, position) {
        const target = findDefinitionTarget(document.getText(), position.line, position.character);
        if (!target) return undefined;
        if (target.type === 'symbol') {
          return new vscode.Location(document.uri, new vscode.Position(target.line, target.col));
        }
        const cp = target.relativePath.replace(/^classpath:\/?/, '');
        const resolved = path.resolve(path.dirname(document.uri.fsPath), cp);
        if (fs.existsSync(resolved)) {
          return new vscode.Location(vscode.Uri.file(resolved), new vscode.Position(0, 0));
        }
        return undefined;
      }
    })
  );

  // Document Formatter (Shift+Alt+F)
  context.subscriptions.push(
    vscode.languages.registerDocumentFormattingEditProvider('jslt', {
      provideDocumentFormattingEdits(document, options) {
        const fullRange = new vscode.Range(
          document.positionAt(0),
          document.positionAt(document.getText().length)
        );
        return [vscode.TextEdit.replace(fullRange, formatJslt(document.getText(), options.tabSize))];
      }
    })
  );
}

function resolveJsonContext(jsltUri: vscode.Uri, pairing: PairingResolver): string | undefined {
  const paired = pairing.getSampleJsonText(jsltUri);
  if (paired) return paired;

  const dir = path.dirname(jsltUri.fsPath);
  if (!fs.existsSync(dir)) return undefined;
  const sibling = fs.readdirSync(dir).find((f) => f.toLowerCase().endsWith('.json'));
  if (!sibling) return undefined;
  try {
    return fs.readFileSync(path.join(dir, sibling), 'utf8');
  } catch {
    return undefined;
  }
}
