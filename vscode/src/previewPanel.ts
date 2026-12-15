import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';
import { buildAiPrompt, buildJUnit5Test } from './analysis';
import { executeJslt } from './jsltRunner';

const FRAMEWORK_PRESETS: Record<string, string> = {
  camel: JSON.stringify({ headers: { CamelHttpMethod: 'POST', tenant: 'acme' }, exchange: { exchangeId: 'ex-1001' } }, null, 2),
  nifi: JSON.stringify({ attributes: { filename: 'events.json', uuid: '550e8400-e29b-41d4-a716-446655440000' } }, null, 2),
  kafka: JSON.stringify({ record: { topic: 'orders-v1', partition: 0, offset: 1024 } }, null, 2)
};

export class JsltPreviewManager {
  private panel: vscode.WebviewPanel | undefined;
  private currentJsltUri: vscode.Uri | undefined;
  private pairedJsonByJslt = new Map<string, string>();
  private inlineJsonByJslt = new Map<string, string>();
  private extVarsByJslt = new Map<string, string>();
  private expectedByJslt = new Map<string, string>();
  private experimentalOverride: boolean | undefined;
  private lastOutput = '';
  private lastError: string | undefined;
  private timer: NodeJS.Timeout | undefined;
  private statusListeners: Array<(info: { jsltName?: string; pairedName?: string; statusText: string; isError: boolean }) => void> = [];

  constructor(private readonly context: vscode.ExtensionContext) {}

  onStatusChange(cb: (info: { jsltName?: string; pairedName?: string; statusText: string; isError: boolean }) => void): void {
    this.statusListeners.push(cb);
  }

  private emitStatus(statusText: string, isError: boolean): void {
    const uri = this.currentJsltUri;
    const jsltName = uri ? path.basename(uri.fsPath) : undefined;
    const pairedName = uri ? this.getPairedJsonName(uri) : undefined;
    this.statusListeners.forEach((cb) => cb({ jsltName, pairedName, statusText, isError }));
  }

  getPairedJsonName(jsltUri: vscode.Uri): string | undefined {
    const p = this.pairedJsonByJslt.get(jsltUri.toString());
    return p ? path.basename(p) : undefined;
  }

  getActiveJsltUri(): vscode.Uri | undefined {
    return this.currentJsltUri;
  }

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
        {
          enableScripts: true,
          retainContextWhenHidden: true,
          localResourceRoots: []
        }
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
        } else if (msg.type === 'toggleExperimental') {
          this.experimentalOverride = Boolean(msg.value);
          this.scheduleRun();
        } else if (msg.type === 'choosePreset') {
          const picked = await vscode.window.showQuickPick(
            [
              { label: 'Apache Camel ($headers, $exchange)', id: 'camel' },
              { label: 'Apache NiFi ($attributes)', id: 'nifi' },
              { label: 'Kafka Connect ($record)', id: 'kafka' }
            ],
            { placeHolder: 'Select External Vars Preset' }
          );
          if (picked && FRAMEWORK_PRESETS[picked.id]) {
            this.extVarsByJslt.set(key, FRAMEWORK_PRESETS[picked.id]);
            this.syncStateToWebview();
            this.scheduleRun();
          }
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
        } else if (msg.type === 'copyOutput') {
          await vscode.env.clipboard.writeText(this.lastOutput || '');
          vscode.window.showInformationMessage('Copied JSON output to clipboard.');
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
    const experimental =
      this.experimentalOverride ??
      vscode.workspace.getConfiguration('jslt').get<boolean>('experimentalModule', false);

    const res = await executeJslt({
      extensionPath: this.context.extensionPath,
      jsltText: doc.getText(),
      inputJson: this.getSampleJsonText(uri) || '{}',
      externalVarsJson: this.extVarsByJslt.get(key) || '{}',
      experimental,
      baseDir: path.dirname(uri.fsPath),
      sourceName: path.basename(uri.fsPath)
    });

    if (res.ok) {
      this.lastOutput = res.formattedJson;
      this.lastError = undefined;
      const status = `OK • ${res.elapsedMs} ms`;
      this.panel.webview.postMessage({
        type: 'result',
        ok: true,
        output: res.formattedJson,
        status
      });
      this.emitStatus(status, false);
    } else {
      const isLibraryModuleEof =
        res.message.includes('<EOF>') &&
        /\bdef\s+[A-Za-z_][A-Za-z0-9_-]*\s*\(/.test(doc.getText());
      const displayMsg = isLibraryModuleEof
        ? 'Library module (def-only) — import this file from a .jslt template to execute.'
        : res.message;
      this.lastError = displayMsg;
      this.panel.webview.postMessage({
        type: 'result',
        ok: false,
        status: displayMsg
      });
      this.emitStatus(isLibraryModuleEof ? 'Module' : 'Error', !isLibraryModuleEof);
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
    const experimental =
      this.experimentalOverride ??
      vscode.workspace.getConfiguration('jslt').get<boolean>('experimentalModule', false);
    this.panel.webview.postMessage({
      type: 'init',
      fileName: path.basename(this.currentJsltUri.fsPath),
      pairedName: this.getPairedJsonName(this.currentJsltUri) || 'Inline JSON',
      inputJson: this.getSampleJsonText(this.currentJsltUri) || '{}',
      extVars: this.extVarsByJslt.get(key) || '{}',
      expected: this.expectedByJslt.get(key) || '',
      experimental
    });
  }

  private getHtml(): string {
    return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8" />
<style>
  * { box-sizing: border-box; }
  body {
    font-family: var(--vscode-font-family);
    color: var(--vscode-foreground);
    background: var(--vscode-editor-background);
    margin: 0;
    padding: 12px;
    display: flex;
    flex-direction: column;
    height: 100vh;
    gap: 10px;
  }
  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding-bottom: 8px;
    border-bottom: 1px solid var(--vscode-panel-border);
  }
  .title-group { display: flex; align-items: center; gap: 8px; min-width: 0; }
  .file-badge {
    font-weight: 600;
    font-size: 13px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .pill {
    font-size: 11px;
    padding: 2px 8px;
    border-radius: 999px;
    background: var(--vscode-badge-background);
    color: var(--vscode-badge-foreground);
    white-space: nowrap;
  }
  .toolbar { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
  button, select {
    background: var(--vscode-button-secondaryBackground);
    color: var(--vscode-button-secondaryForeground);
    border: 1px solid var(--vscode-panel-border);
    padding: 5px 10px;
    cursor: pointer;
    border-radius: 4px;
    font-size: 12px;
    font-family: inherit;
  }
  button.primary {
    background: var(--vscode-button-background);
    color: var(--vscode-button-foreground);
    border-color: transparent;
    font-weight: 500;
  }
  button.toggle.active {
    background: var(--vscode-button-background);
    color: var(--vscode-button-foreground);
  }
  button:hover { opacity: 0.9; }
  .tabs {
    display: flex;
    gap: 2px;
    border-bottom: 1px solid var(--vscode-panel-border);
  }
  .tab {
    background: transparent;
    border: none;
    border-bottom: 2px solid transparent;
    border-radius: 0;
    color: var(--vscode-foreground);
    padding: 6px 12px;
    opacity: 0.7;
    font-weight: 500;
  }
  .tab.active {
    opacity: 1;
    border-bottom-color: var(--vscode-focusBorder);
  }
  .split { display: flex; flex-direction: column; flex: 1; gap: 8px; min-height: 0; }
  textarea, pre {
    width: 100%;
    font-family: var(--vscode-editor-font-family);
    font-size: 13px;
    line-height: 1.5;
    background: var(--vscode-input-background);
    color: var(--vscode-input-foreground);
    border: 1px solid var(--vscode-input-border, var(--vscode-panel-border));
    border-radius: 4px;
    padding: 10px;
  }
  textarea { flex: 1; resize: none; min-height: 110px; outline: none; }
  textarea:focus { border-color: var(--vscode-focusBorder); }
  .output-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    font-size: 12px;
    font-weight: 600;
    opacity: 0.9;
  }
  pre { flex: 1.2; overflow: auto; margin: 0; white-space: pre-wrap; }
  .status {
    font-size: 12px;
    padding: 6px 10px;
    border-radius: 4px;
    background: var(--vscode-editorWidget-background);
    border: 1px solid var(--vscode-panel-border);
    white-space: pre-wrap;
    word-break: break-word;
  }
  .status.ok { border-left: 3px solid var(--vscode-testing-iconPassed, #2ea043); }
  .status.err { border-left: 3px solid var(--vscode-errorForeground, #f85149); color: var(--vscode-errorForeground); }
  .hidden { display: none; }
</style>
</head>
<body>
  <div class="header">
    <div class="title-group">
      <span class="file-badge" id="fileName">transform.jslt</span>
      <span class="pill" id="pairedPill">Inline JSON</span>
    </div>
    <button id="expBtn" class="toggle" title="Toggle JSLT ExperimentalModule (group-by)">Experimental</button>
  </div>

  <div class="toolbar">
    <button id="runBtn" class="primary">▶ Run</button>
    <button id="pickBtn">Pick JSON...</button>
    <button id="presetBtn">Presets ▾</button>
    <button id="diffBtn">Diff Expected</button>
    <button id="junitBtn">Copy JUnit 5</button>
    <button id="aiBtn">Copy AI Prompt</button>
  </div>

  <div class="tabs">
    <button class="tab active" data-tab="input">JSON Input</button>
    <button class="tab" data-tab="vars">External Vars</button>
    <button class="tab" data-tab="expected">Expected Output</button>
  </div>

  <div class="split">
    <textarea id="inputEditor" spellcheck="false">{}</textarea>
    <textarea id="varsEditor" class="hidden" spellcheck="false">{}</textarea>
    <textarea id="expectedEditor" class="hidden" spellcheck="false" placeholder="Paste expected JSON output for diffing..."></textarea>

    <div class="output-header">
      <span>Output JSON</span>
      <button id="copyOutBtn">Copy Output</button>
    </div>
    <pre id="outputView">{}</pre>
  </div>

  <div id="statusBar" class="status">Ready</div>

<script>
  const vscode = acquireVsCodeApi();
  const fileEl = document.getElementById('fileName');
  const pillEl = document.getElementById('pairedPill');
  const expBtn = document.getElementById('expBtn');
  const inputEl = document.getElementById('inputEditor');
  const varsEl = document.getElementById('varsEditor');
  const expEl = document.getElementById('expectedEditor');
  const outEl = document.getElementById('outputView');
  const statusEl = document.getElementById('statusBar');
  let expActive = false;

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

  expBtn.onclick = () => {
    expActive = !expActive;
    expBtn.classList.toggle('active', expActive);
    vscode.postMessage({ type: 'toggleExperimental', value: expActive });
  };
  document.getElementById('presetBtn').onclick = () => vscode.postMessage({ type: 'choosePreset' });
  document.getElementById('runBtn').onclick = () => vscode.postMessage({ type: 'runNow' });
  document.getElementById('pickBtn').onclick = () => vscode.postMessage({ type: 'pickJson' });
  document.getElementById('diffBtn').onclick = () => vscode.postMessage({ type: 'showDiff' });
  document.getElementById('copyOutBtn').onclick = () => vscode.postMessage({ type: 'copyOutput' });
  document.getElementById('junitBtn').onclick = () => vscode.postMessage({ type: 'copyJUnit' });
  document.getElementById('aiBtn').onclick = () => vscode.postMessage({ type: 'copyAiPrompt' });

  window.addEventListener('message', (event) => {
    const msg = event.data;
    if (msg.type === 'init') {
      fileEl.textContent = msg.fileName || 'transform.jslt';
      pillEl.textContent = msg.pairedName || 'Inline JSON';
      inputEl.value = msg.inputJson || '{}';
      varsEl.value = msg.extVars || '{}';
      expEl.value = msg.expected || '';
      expActive = Boolean(msg.experimental);
      expBtn.classList.toggle('active', expActive);
    } else if (msg.type === 'result') {
      if (msg.ok) {
        outEl.textContent = msg.output;
        statusEl.className = 'status ok';
      } else {
        statusEl.className = 'status err';
      }
      statusEl.textContent = msg.status;
    }
  });
</script>
</body>
</html>`;
  }
}
