import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';
import { BuiltinFunctionSpec } from './builtins';
import { disposeJsltWorker } from './jsltRunner';
import { registerLanguageFeatures } from './languageFeatures';
import { JsltPreviewManager } from './previewPanel';
import { JsltFunctionsTreeProvider, JsltWorkspaceTreeProvider } from './sidebarProvider';

export function activate(context: vscode.ExtensionContext): void {
  const preview = new JsltPreviewManager(context);
  const workspaceTree = new JsltWorkspaceTreeProvider((uri) => preview.getPairedJsonName(uri));
  const functionsTree = new JsltFunctionsTreeProvider();

  const statusBar = vscode.window.createStatusBarItem(vscode.StatusBarAlignment.Right, 100);
  statusBar.command = 'jslt.openPreview';
  context.subscriptions.push(statusBar);

  const updateStatusBar = (editor?: vscode.TextEditor) => {
    const doc = editor?.document;
    if (doc && doc.languageId === 'jslt') {
      const paired = preview.getPairedJsonName(doc.uri) || 'Inline JSON';
      statusBar.text = `$(json) JSLT: ${paired}`;
      statusBar.tooltip = 'Click to open JSLT Live Preview';
      statusBar.show();
    } else {
      statusBar.hide();
    }
  };

  preview.onStatusChange((info) => {
    const active = vscode.window.activeTextEditor?.document;
    if (active?.languageId === 'jslt' || info.jsltName) {
      statusBar.text = info.isError
        ? `$(error) JSLT: ${info.pairedName || 'Inline'} • Error`
        : `$(pass) JSLT: ${info.pairedName || 'Inline'} • ${info.statusText}`;
      statusBar.show();
    }
  });

  updateStatusBar(vscode.window.activeTextEditor);

  registerLanguageFeatures(context, {
    getSampleJsonText: (uri) => preview.getSampleJsonText(uri),
    getExternalVarsText: (uri) => preview.getExternalVarsText(uri)
  });

  context.subscriptions.push(
    vscode.window.registerWebviewPanelSerializer('jsltPreview', {
      async deserializeWebviewPanel(panel: vscode.WebviewPanel) {
        panel.dispose();
      }
    }),
    vscode.window.registerTreeDataProvider('jsltExplorer', workspaceTree),
    vscode.window.registerTreeDataProvider('jsltFunctions', functionsTree),
    vscode.window.onDidChangeActiveTextEditor(updateStatusBar),
    vscode.workspace.onDidChangeTextDocument((e) => preview.onJsltSavedOrChanged(e.document)),
    vscode.workspace.onDidCreateFiles(() => workspaceTree.refresh()),
    vscode.workspace.onDidDeleteFiles(() => workspaceTree.refresh()),
    vscode.commands.registerCommand('jslt.refreshExplorer', () => workspaceTree.refresh()),
    vscode.commands.registerCommand('jslt.openPreview', (uri?: vscode.Uri) => {
      const target = uri ?? vscode.window.activeTextEditor?.document.uri;
      if (target) preview.openPreview(target);
    }),
    vscode.commands.registerCommand('jslt.openAndPreview', async (uri: vscode.Uri) => {
      const doc = await vscode.workspace.openTextDocument(uri);
      await vscode.window.showTextDocument(doc, vscode.ViewColumn.One);
      preview.openPreview(uri);
    }),
    vscode.commands.registerCommand('jslt.insertBuiltin', (spec: BuiltinFunctionSpec) => {
      const editor = vscode.window.activeTextEditor;
      if (!editor) return;
      const snippet = spec.params.length === 0 ? `${spec.name}()` : `${spec.name}($1)`;
      editor.insertSnippet(new vscode.SnippetString(snippet));
    }),
    vscode.commands.registerCommand('jslt.copyAiPrompt', async (uri?: vscode.Uri) => {
      const target = uri ?? vscode.window.activeTextEditor?.document.uri;
      if (target) await preview.copyAiPrompt(target);
    }),
    vscode.commands.registerCommand('jslt.transformJson', async (uri?: vscode.Uri) => {
      const jsonUri = uri ?? vscode.window.activeTextEditor?.document.uri;
      if (!jsonUri) return;

      const jsltFiles = await vscode.workspace.findFiles('**/*.jslt', '**/node_modules/**');
      const items: Array<vscode.QuickPickItem & { fileUri?: vscode.Uri }> = [
        { label: '$(add) Create New JSLT File...', description: 'Create and pair a new .jslt file' },
        ...jsltFiles
          .sort((a, b) => a.fsPath.localeCompare(b.fsPath))
          .map((u) => ({
            label: path.basename(u.fsPath),
            description: vscode.workspace.asRelativePath(u),
            fileUri: u
          }))
      ];

      const picked = await vscode.window.showQuickPick(items, {
        placeHolder: `Transform ${path.basename(jsonUri.fsPath)} with JSLT`
      });
      if (!picked) return;

      let jsltUri = picked.fileUri;
      if (!jsltUri) {
        const defaultName = `${path.basename(jsonUri.fsPath, path.extname(jsonUri.fsPath))}.jslt`;
        const entered = await vscode.window.showInputBox({
          prompt: 'Enter new JSLT file name',
          value: defaultName
        });
        if (!entered) return;
        const fileName = entered.toLowerCase().endsWith('.jslt') ? entered : `${entered}.jslt`;
        const newPath = path.join(path.dirname(jsonUri.fsPath), fileName);
        if (!fs.existsSync(newPath)) {
          fs.writeFileSync(newPath, '// Transform paired JSON input\n{\n  "result": .\n}\n', 'utf8');
        }
        jsltUri = vscode.Uri.file(newPath);
      }

      preview.pairJson(jsltUri, jsonUri);
      workspaceTree.refresh();
      const doc = await vscode.workspace.openTextDocument(jsltUri);
      await vscode.window.showTextDocument(doc, vscode.ViewColumn.One);
      preview.openPreview(jsltUri);
    })
  );
}

export function deactivate(): void {
  disposeJsltWorker();
}
