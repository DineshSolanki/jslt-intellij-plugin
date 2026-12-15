import { execFile } from 'child_process';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';

export type JsltExecutionResult =
  | { ok: true; formattedJson: string; elapsedMs: number }
  | { ok: false; message: string };

export async function executeJslt(params: {
  extensionPath: string;
  jsltText: string;
  inputJson: string;
  externalVarsJson: string;
  experimental: boolean;
  baseDir: string;
}): Promise<JsltExecutionResult> {
  const runnerOut = path.join(params.extensionPath, 'runner', 'out');
  const runnerLib = path.join(params.extensionPath, 'runner', 'lib', '*');
  const javaPath = vscode.workspace.getConfiguration('jslt').get<string>('javaPath', 'java');

  const tmpDir = await fs.promises.mkdtemp(path.join(os.tmpdir(), 'jslt-vscode-'));
  const jsltFile = path.join(tmpDir, 'transform.jslt');
  const inputFile = path.join(tmpDir, 'input.json');
  const varsFile = path.join(tmpDir, 'vars.json');

  await Promise.all([
    fs.promises.writeFile(jsltFile, params.jsltText, 'utf8'),
    fs.promises.writeFile(inputFile, params.inputJson || '{}', 'utf8'),
    fs.promises.writeFile(varsFile, params.externalVarsJson || '{}', 'utf8')
  ]);

  const start = Date.now();
  const cpSep = process.platform === 'win32' ? ';' : ':';
  const classpath = `${runnerOut}${cpSep}${runnerLib}`;

  return new Promise<JsltExecutionResult>((resolve) => {
    execFile(
      javaPath,
      [
        '-cp',
        classpath,
        'JsltCliRunner',
        jsltFile,
        inputFile,
        varsFile,
        String(params.experimental),
        params.baseDir || tmpDir
      ],
      { timeout: 10000, maxBuffer: 4 * 1024 * 1024 },
      (err, stdout, stderr) => {
        fs.promises.rm(tmpDir, { recursive: true, force: true }).catch(() => undefined);
        if (err) {
          resolve({ ok: false, message: (stderr || err.message || 'JSLT execution failed').trim() });
          return;
        }
        resolve({ ok: true, formattedJson: stdout, elapsedMs: Date.now() - start });
      }
    );
  });
}
