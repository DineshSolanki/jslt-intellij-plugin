import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { runTests } from '@vscode/test-electron';

async function main() {
  try {
    const extensionDevelopmentPath = path.resolve(__dirname, '../../');
    const extensionTestsPath = path.resolve(__dirname, './suite/index');
    const insidersPath = path.join(
      process.env.LOCALAPPDATA || '',
      'Programs',
      'Microsoft VS Code Insiders',
      'Code - Insiders.exe'
    );
    const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'jslt-vscode-test-profile-'));

    await runTests({
      extensionDevelopmentPath,
      extensionTestsPath,
      vscodeExecutablePath: fs.existsSync(insidersPath) ? insidersPath : undefined,
      launchArgs: ['--user-data-dir', userDataDir, '--disable-extensions']
    });
  } catch (err) {
    console.error('Failed to run VS Code E2E tests:', err);
    process.exit(1);
  }
}

main();
