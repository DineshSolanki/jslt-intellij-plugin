import * as fs from 'fs';
import * as path from 'path';

export interface BuiltinParam {
  name: string;
  optional?: boolean;
  variadic?: boolean;
}

export interface BuiltinFunctionSpec {
  name: string;
  category: string;
  params: BuiltinParam[];
  returnType: string;
  description: string;
  example?: string;
  gotcha?: string;
}

export const JSLT_KEYWORDS = [
  'if', 'else', 'for', 'let', 'def', 'import', 'as', 'and', 'or', 'not', 'true', 'false', 'null'
];

function loadBuiltins(): BuiltinFunctionSpec[] {
  const candidates = [
    path.resolve(__dirname, '../shared/builtins.json'),
    path.resolve(__dirname, '../../shared/builtins.json')
  ];
  for (const filePath of candidates) {
    if (fs.existsSync(filePath)) {
      return JSON.parse(fs.readFileSync(filePath, 'utf8')) as BuiltinFunctionSpec[];
    }
  }
  return [];
}

export const JSLT_BUILTINS: BuiltinFunctionSpec[] = loadBuiltins();

export function formatSignature(spec: BuiltinFunctionSpec): string {
  const params = spec.params
    .map((p) => `${p.variadic ? '...' : ''}${p.name}${p.optional ? '?' : ''}`)
    .join(', ');
  return `${spec.name}(${params}) -> ${spec.returnType}`;
}
