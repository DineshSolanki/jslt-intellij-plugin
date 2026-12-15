import { ChildProcessWithoutNullStreams, spawn } from 'child_process';
import * as fs from 'fs';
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

function resolveJavaExecutable(): string {
  const configured = vscode.workspace.getConfiguration('jslt').get<string>('javaPath', 'java').trim();
  if (configured && configured !== 'java') return configured;

  const javaHome = process.env.JAVA_HOME;
  if (javaHome) {
    const exe = process.platform === 'win32' ? 'java.exe' : 'java';
    const candidate = path.join(javaHome, 'bin', exe);
    if (fs.existsSync(candidate)) return candidate;
  }
  return configured || 'java';
}

class PersistentJsltWorker {
  private proc: ChildProcessWithoutNullStreams | undefined;
  private nextId = 1;
  private pending = new Map<number, PendingRequest>();
  private stderrBuffer = '';

  constructor(private readonly extensionPath: string) {}

  private failAll(message: string): void {
    for (const [id, req] of this.pending.entries()) {
      clearTimeout(req.timer);
      req.resolve({ ok: false, message });
      this.pending.delete(id);
    }
  }

  private ensureStarted(): ChildProcessWithoutNullStreams {
    if (this.proc && !this.proc.killed && this.proc.exitCode === null) {
      return this.proc;
    }
    const runnerOut = path.join(this.extensionPath, 'runner', 'out');
    const runnerLib = path.join(this.extensionPath, 'runner', 'lib', '*');
    const cpSep = process.platform === 'win32' ? ';' : ':';
    const javaExe = resolveJavaExecutable();
    this.stderrBuffer = '';

    const proc = spawn(javaExe, ['-cp', `${runnerOut}${cpSep}${runnerLib}`, 'JsltCliRunner', '--server'], {
      stdio: ['pipe', 'pipe', 'pipe']
    });

    proc.on('error', (err) => {
      this.proc = undefined;
      this.failAll(`Failed to start Java (${javaExe}): ${err.message}. Set jslt.javaPath in Settings.`);
    });

    proc.stderr.on('data', (chunk: Buffer) => {
      this.stderrBuffer += chunk.toString('utf8');
      if (this.stderrBuffer.length > 2000) {
        this.stderrBuffer = this.stderrBuffer.slice(-2000);
      }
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

    proc.on('exit', (code) => {
      this.proc = undefined;
      const errDetail = this.stderrBuffer.trim();
      this.failAll(
        errDetail
          ? `JSLT worker exited (${code}): ${errDetail}`
          : `JSLT worker exited (${code}). Ensure Java 11+ is installed or configure jslt.javaPath.`
      );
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
    let proc: ChildProcessWithoutNullStreams;
    try {
      proc = this.ensureStarted();
    } catch (err) {
      return Promise.resolve({ ok: false, message: String(err) });
    }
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
