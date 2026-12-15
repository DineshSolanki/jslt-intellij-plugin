import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const snippets = JSON.parse(fs.readFileSync(path.join(root, 'shared', 'snippets.json'), 'utf8'));

function escapeXmlAttr(str) {
  return str
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/\n/g, '&#10;');
}

// 1. Generate IntelliJ liveTemplates/Jslt.xml
const xmlTemplates = snippets.map((s) => {
  const vars = s.variables
    .map(
      (v) =>
        `        <variable name="${v.name}" expression="" defaultValue="${escapeXmlAttr(`"${v.default}"`)}" alwaysStopAt="true"/>`
    )
    .join('\n');
  return [
    `    <template name="${escapeXmlAttr(s.name)}"`,
    `              value="${escapeXmlAttr(s.intellij)}"`,
    `              description="${escapeXmlAttr(s.description)}"`,
    `              toReformat="true"`,
    `              toShortenFQNames="false">`,
    vars,
    `        <context>`,
    `            <option name="JSLT" value="true"/>`,
    `        </context>`,
    `    </template>`
  ].join('\n');
});

const xml = `<templateSet group="JSLT">\n${xmlTemplates.join('\n\n')}\n</templateSet>\n`;
fs.writeFileSync(path.join(root, 'src', 'main', 'resources', 'liveTemplates', 'Jslt.xml'), xml, 'utf8');

// 2. Generate vscode/snippets/jslt.json
const vscodeSnippets = {};
for (const s of snippets) {
  vscodeSnippets[s.title] = {
    prefix: s.name,
    body: s.vscode,
    description: s.description
  };
}
fs.writeFileSync(
  path.join(root, 'vscode', 'snippets', 'jslt.json'),
  `${JSON.stringify(vscodeSnippets, null, 2)}\n`,
  'utf8'
);

console.log(`Synced ${snippets.length} shared snippets to IntelliJ Jslt.xml and VS Code jslt.json.`);
