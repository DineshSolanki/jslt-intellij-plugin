import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';
import { registerLanguageFeatures } from './languageFeatures';
import { JsltPreviewManager } from './previewPanel';

export function activate(context: vscode.ExtensionContext): void {
  const preview = new JsltPreviewManager(context);

  registerLanguageFeatures(context, {
    getSampleJsonText: (uri) => preview.getSampleJsonText(uri),
    getExternalVarsText: (uri) => preview.getExternalVarsText(uri)
  });

  context.subscriptions.push(
    vscode.workspace.onDidChangeTextDocument((e) => preview.onJsltSavedOrChanged(e.document)),
    vscode.commands.registerCommand('jslt.openPreview', (uri?: vscode.Uri) => {
      const target = uri ?? vscode.window.activeTextEditor?.document.uri;
      if (target) preview.openPreview(target);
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
      const doc = await vscode.workspace.openTextDocument(jsltUri);
      await vscode.window.showTextDocument(doc, vscode.ViewColumn.One);
      preview.openPreview(jsltUri);
    })
  );
}

export function deactivate(): void {}
