import { ChildProcessWithoutNullStreams, spawn } from 'child_process';
import * as path from 'path';
import * as readline from 'readline';
import * as vscode from 'vscode';

export type JsltExecutionResult =
  | { ok: true; formattedJson: string; elapsedMs: number }
  | { ok: false; message: string };

interface PendingRequest {
  resolve: (res: JsltExecutionResult) => void;
  timer: NodeJS.Timeout;
}

class PersistentJsltWorker {
  private proc: ChildProcessWithoutNullStreams | undefined;
  private nextId = 1;
  private pending = new Map<number, PendingRequest>();

  constructor(private readonly extensionPath: string) {}

  private ensureStarted(): ChildProcessWithoutNullStreams {
    if (this.proc && !this.proc.killed && this.proc.exitCode === null) {
      return this.proc;
    }
    const runnerOut = path.join(this.extensionPath, 'runner', 'out');
    const runnerLib = path.join(this.extensionPath, 'runner', 'lib', '*');
    const cpSep = process.platform === 'win32' ? ';' : ':';
    const javaPath = vscode.workspace.getConfiguration('jslt').get<string>('javaPath', 'java');

    const proc = spawn(javaPath, ['-cp', `${runnerOut}${cpSep}${runnerLib}`, 'JsltCliRunner', '--server'], {
      stdio: ['pipe', 'pipe', 'pipe']
    });

    const rl = readline.createInterface({ input: proc.stdout });
    rl.on('line', (line) => {
      if (!line.trim()) return;
      try {
        const msg = JSON.parse(line) as { id: number; ok: boolean; formattedJson?: string; elapsedMs?: number; message?: string };
        const req = this.pending.get(msg.id);
        if (!req) return;
        this.pending.delete(msg.id);
        clearTimeout(req.timer);
        if (msg.ok) {
          req.resolve({ ok: true, formattedJson: msg.formattedJson ?? '', elapsedMs: msg.elapsedMs ?? 1 });
        } else {
          req.resolve({ ok: false, message: msg.message ?? 'JSLT execution failed' });
        }
      } catch {
        // ignore malformed line
      }
    });

    proc.on('exit', () => {
      this.proc = undefined;
      for (const [id, req] of this.pending.entries()) {
        clearTimeout(req.timer);
        req.resolve({ ok: false, message: 'JSLT worker exited unexpectedly (is Java 11+ installed?).' });
        this.pending.delete(id);
      }
    });

    this.proc = proc;
    return proc;
  }

  execute(params: {
    jsltText: string;
    inputJson: string;
    externalVarsJson: string;
    experimental: boolean;
    baseDir: string;
    sourceName: string;
  }): Promise<JsltExecutionResult> {
    const proc = this.ensureStarted();
    const id = this.nextId++;

    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        resolve({ ok: false, message: 'JSLT execution timed out.' });
      }, 10000);

      this.pending.set(id, { resolve, timer });
      const payload = JSON.stringify({
        id,
        jslt: params.jsltText,
        inputJson: params.inputJson || '{}',
        extVarsJson: params.externalVarsJson || '{}',
        experimental: params.experimental,
        baseDir: params.baseDir,
        sourceName: params.sourceName
      });
      proc.stdin.write(`${payload}\n`, 'utf8');
    });
  }

  dispose(): void {
    this.proc?.kill();
    this.proc = undefined;
  }
}

let sharedWorker: PersistentJsltWorker | undefined;

export async function executeJslt(params: {
  extensionPath: string;
  jsltText: string;
  inputJson: string;
  externalVarsJson: string;
  experimental: boolean;
  baseDir: string;
  sourceName?: string;
}): Promise<JsltExecutionResult> {
  if (!sharedWorker) {
    sharedWorker = new PersistentJsltWorker(params.extensionPath);
  }
  return sharedWorker.execute({
    jsltText: params.jsltText,
    inputJson: params.inputJson,
    externalVarsJson: params.externalVarsJson,
    experimental: params.experimental,
    baseDir: params.baseDir,
    sourceName: params.sourceName || '<preview>'
  });
}

export function disposeJsltWorker(): void {
  sharedWorker?.dispose();
  sharedWorker = undefined;
}
