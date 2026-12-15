import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';
import { buildAiPrompt, buildJUnit5Test } from './analysis';
import { executeJslt } from './jsltRunner';

export class JsltPreviewManager {
  private panel: vscode.WebviewPanel | undefined;
  private currentJsltUri: vscode.Uri | undefined;
  private pairedJsonByJslt = new Map<string, string>();
  private inlineJsonByJslt = new Map<string, string>();
  private extVarsByJslt = new Map<string, string>();
  private expectedByJslt = new Map<string, string>();
  private lastOutput = '';
  private lastError: string | undefined;
  private timer: NodeJS.Timeout | undefined;

  constructor(private readonly context: vscode.ExtensionContext) {}

  pairJson(jsltUri: vscode.Uri, jsonUri: vscode.Uri): void {
    this.pairedJsonByJslt.set(jsltUri.toString(), jsonUri.fsPath);
    try {
      const content = fs.readFileSync(jsonUri.fsPath, 'utf8');
      this.inlineJsonByJslt.set(jsltUri.toString(), content);
    } catch {
      // ignore read failure
    }
    if (this.currentJsltUri?.toString() === jsltUri.toString() && this.panel) {
      this.syncStateToWebview();
      this.scheduleRun();
    }
  }

  getSampleJsonText(jsltUri: vscode.Uri): string | undefined {
    const key = jsltUri.toString();
    const inline = this.inlineJsonByJslt.get(key);
    if (inline) return inline;
    const pairedPath = this.pairedJsonByJslt.get(key);
    if (pairedPath && fs.existsSync(pairedPath)) {
      return fs.readFileSync(pairedPath, 'utf8');
    }
    return undefined;
  }

  getExternalVarsText(jsltUri: vscode.Uri): string | undefined {
    return this.extVarsByJslt.get(jsltUri.toString());
  }

  openPreview(jsltUri: vscode.Uri): void {
    this.currentJsltUri = jsltUri;
    if (this.panel) {
      this.panel.reveal(vscode.ViewColumn.Beside);
    } else {
      this.panel = vscode.window.createWebviewPanel(
        'jsltPreview',
        'JSLT Preview',
        vscode.ViewColumn.Beside,
        { enableScripts: true, retainContextWhenHidden: true }
      );
      this.panel.onDidDispose(() => {
        this.panel = undefined;
      });
      this.panel.webview.html = this.getHtml();
      this.panel.webview.onDidReceiveMessage(async (msg) => {
        const uri = this.currentJsltUri;
        if (!uri) return;
        const key = uri.toString();
        if (msg.type === 'updateInput') {
          this.inlineJsonByJslt.set(key, msg.value);
          this.scheduleRun();
        } else if (msg.type === 'updateExtVars') {
          this.extVarsByJslt.set(key, msg.value);
          this.scheduleRun();
        } else if (msg.type === 'updateExpected') {
          this.expectedByJslt.set(key, msg.value);
        } else if (msg.type === 'pickJson') {
          const picked = await vscode.window.showOpenDialog({
            canSelectMany: false,
            filters: { JSON: ['json'] }
          });
          if (picked && picked[0]) {
            this.pairJson(uri, picked[0]);
          }
        } else if (msg.type === 'runNow') {
          this.runNow();
        } else if (msg.type === 'showDiff') {
          await this.showDiff();
        } else if (msg.type === 'copyJUnit') {
          const doc = await vscode.workspace.openTextDocument(uri);
          const snippet = buildJUnit5Test(
            doc.getText(),
            this.getSampleJsonText(uri) || '{}',
            this.expectedByJslt.get(key) || this.lastOutput || '{}'
          );
          await vscode.env.clipboard.writeText(snippet);
          vscode.window.showInformationMessage('Copied JUnit 5 test to clipboard.');
        } else if (msg.type === 'copyAiPrompt') {
          await this.copyAiPrompt(uri);
        }
      });
    }

    this.syncStateToWebview();
    this.runNow();
  }

  async copyAiPrompt(jsltUri: vscode.Uri): Promise<void> {
    const doc = await vscode.workspace.openTextDocument(jsltUri);
    const key = jsltUri.toString();
    const prompt = buildAiPrompt({
      jsltText: doc.getText(),
      inputJson: this.getSampleJsonText(jsltUri) || '{}',
      externalVarsJson: this.extVarsByJslt.get(key) || '{}',
      expectedOutputJson: this.expectedByJslt.get(key) || '',
      lastError: this.lastError
    });
    await vscode.env.clipboard.writeText(prompt);
    vscode.window.showInformationMessage('Copied AI prompt to clipboard.');
  }

  onJsltSavedOrChanged(doc: vscode.TextDocument): void {
    if (doc.languageId !== 'jslt') return;
    if (this.currentJsltUri?.toString() === doc.uri.toString() && this.panel) {
      this.scheduleRun();
    }
  }

  private scheduleRun(): void {
    if (this.timer) clearTimeout(this.timer);
    const delay = vscode.workspace.getConfiguration('jslt').get<number>('autoRunDelayMs', 150);
    this.timer = setTimeout(() => {
      this.runNow();
    }, delay);
  }

  private async runNow(): Promise<void> {
    const uri = this.currentJsltUri;
    if (!uri || !this.panel) return;
    const doc = await vscode.workspace.openTextDocument(uri);
    const key = uri.toString();
    const experimental = vscode.workspace.getConfiguration('jslt').get<boolean>('experimentalModule', false);

    const res = await executeJslt({
      extensionPath: this.context.extensionPath,
      jsltText: doc.getText(),
      inputJson: this.getSampleJsonText(uri) || '{}',
      externalVarsJson: this.extVarsByJslt.get(key) || '{}',
      experimental,
      baseDir: path.dirname(uri.fsPath)
    });

    if (res.ok) {
      this.lastOutput = res.formattedJson;
      this.lastError = undefined;
      this.panel.webview.postMessage({
        type: 'result',
        ok: true,
        output: res.formattedJson,
        status: `${path.basename(uri.fsPath)} — OK (${res.elapsedMs} ms)`
      });
    } else {
      this.lastError = res.message;
      this.panel.webview.postMessage({
        type: 'result',
        ok: false,
        status: res.message
      });
    }
  }

  private async showDiff(): Promise<void> {
    const uri = this.currentJsltUri;
    if (!uri) return;
    const expected = this.expectedByJslt.get(uri.toString()) || '{}';
    const tmpDir = await fs.promises.mkdtemp(path.join(os.tmpdir(), 'jslt-diff-'));
    const expPath = path.join(tmpDir, 'expected.json');
    const actPath = path.join(tmpDir, 'actual.json');
    await fs.promises.writeFile(expPath, expected, 'utf8');
    await fs.promises.writeFile(actPath, this.lastOutput || '{}', 'utf8');
    await vscode.commands.executeCommand(
      'vscode.diff',
      vscode.Uri.file(expPath),
      vscode.Uri.file(actPath),
      `JSLT Diff (${path.basename(uri.fsPath)})`
    );
  }

  private syncStateToWebview(): void {
    if (!this.panel || !this.currentJsltUri) return;
    const key = this.currentJsltUri.toString();
    this.panel.webview.postMessage({
      type: 'init',
      fileName: path.basename(this.currentJsltUri.fsPath),
      pairedPath: this.pairedJsonByJslt.get(key) || '',
      inputJson: this.getSampleJsonText(this.currentJsltUri) || '{}',
      extVars: this.extVarsByJslt.get(key) || '{}',
      expected: this.expectedByJslt.get(key) || ''
    });
  }

  private getHtml(): string {
    return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8" />
<style>
  body { font-family: var(--vscode-font-family); color: var(--vscode-foreground); background: var(--vscode-editor-background); margin: 0; padding: 10px; display: flex; flex-direction: column; height: 100vh; box-sizing: border-box; gap: 8px; }
  .toolbar { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
  button { background: var(--vscode-button-background); color: var(--vscode-button-foreground); border: none; padding: 5px 10px; cursor: pointer; border-radius: 3px; font-size: 12px; }
  button.secondary { background: var(--vscode-button-secondaryBackground); color: var(--vscode-button-secondaryForeground); }
  .tabs { display: flex; gap: 4px; border-bottom: 1px solid var(--vscode-panel-border); }
  .tab { background: transparent; color: var(--vscode-foreground); padding: 6px 10px; opacity: 0.7; border-bottom: 2px solid transparent; }
  .tab.active { opacity: 1; border-bottom-color: var(--vscode-focusBorder); }
  textarea, pre { width: 100%; box-sizing: border-box; font-family: var(--vscode-editor-font-family); font-size: 13px; background: var(--vscode-input-background); color: var(--vscode-input-foreground); border: 1px solid var(--vscode-input-border, transparent); border-radius: 3px; padding: 8px; }
  textarea { flex: 1; resize: none; min-height: 120px; }
  pre { flex: 1; overflow: auto; margin: 0; white-space: pre-wrap; }
  .status { font-size: 12px; padding: 4px 6px; border-radius: 3px; background: var(--vscode-editorWidget-background); }
  .status.err { color: var(--vscode-errorForeground); }
  .hidden { display: none; }
</style>
</head>
<body>
  <div class="toolbar">
    <button id="runBtn">Run</button>
    <button id="pickBtn" class="secondary">Pick JSON...</button>
    <button id="diffBtn" class="secondary">Diff Expected</button>
    <button id="junitBtn" class="secondary">Copy JUnit 5</button>
    <button id="aiBtn" class="secondary">Copy AI Prompt</button>
  </div>
  <div class="tabs">
    <button class="tab active" data-tab="input">JSON Input</button>
    <button class="tab" data-tab="vars">External Vars</button>
    <button class="tab" data-tab="expected">Expected Output</button>
  </div>
  <textarea id="inputEditor" spellcheck="false">{}</textarea>
  <textarea id="varsEditor" class="hidden" spellcheck="false">{}</textarea>
  <textarea id="expectedEditor" class="hidden" spellcheck="false"></textarea>
  <div><strong>Output JSON</strong></div>
  <pre id="outputView"></pre>
  <div id="statusBar" class="status">Ready</div>
<script>
  const vscode = acquireVsCodeApi();
  const inputEl = document.getElementById('inputEditor');
  const varsEl = document.getElementById('varsEditor');
  const expEl = document.getElementById('expectedEditor');
  const outEl = document.getElementById('outputView');
  const statusEl = document.getElementById('statusBar');

  document.querySelectorAll('.tab').forEach(btn => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.tab').forEach(b => b.classList.remove('active'));
      btn.classList.add('active');
      const t = btn.dataset.tab;
      inputEl.classList.toggle('hidden', t !== 'input');
      varsEl.classList.toggle('hidden', t !== 'vars');
      expEl.classList.toggle('hidden', t !== 'expected');
    });
  });

  inputEl.addEventListener('input', () => vscode.postMessage({ type: 'updateInput', value: inputEl.value }));
  varsEl.addEventListener('input', () => vscode.postMessage({ type: 'updateExtVars', value: varsEl.value }));
  expEl.addEventListener('input', () => vscode.postMessage({ type: 'updateExpected', value: expEl.value }));

  document.getElementById('runBtn').onclick = () => vscode.postMessage({ type: 'runNow' });
  document.getElementById('pickBtn').onclick = () => vscode.postMessage({ type: 'pickJson' });
  document.getElementById('diffBtn').onclick = () => vscode.postMessage({ type: 'showDiff' });
  document.getElementById('junitBtn').onclick = () => vscode.postMessage({ type: 'copyJUnit' });
  document.getElementById('aiBtn').onclick = () => vscode.postMessage({ type: 'copyAiPrompt' });

  window.addEventListener('message', (event) => {
    const msg = event.data;
    if (msg.type === 'init') {
      inputEl.value = msg.inputJson || '{}';
      varsEl.value = msg.extVars || '{}';
      expEl.value = msg.expected || '';
    } else if (msg.type === 'result') {
      if (msg.ok) {
        outEl.textContent = msg.output;
        statusEl.classList.remove('err');
      } else {
        statusEl.classList.add('err');
      }
      statusEl.textContent = msg.status;
    }
  });
</script>
</body>
</html>`;
  }
}
