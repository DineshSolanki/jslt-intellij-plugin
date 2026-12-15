import * as path from 'path';
import * as vscode from 'vscode';
import { BuiltinFunctionSpec, formatSignature, JSLT_BUILTINS } from './builtins';

export class JsltWorkspaceTreeProvider implements vscode.TreeDataProvider<vscode.TreeItem> {
  private readonly _onDidChangeTreeData = new vscode.EventEmitter<void>();
  readonly onDidChangeTreeData = this._onDidChangeTreeData.event;

  constructor(private readonly getPairedName: (jsltUri: vscode.Uri) => string | undefined) {}

  refresh(): void {
    this._onDidChangeTreeData.fire();
  }

  getTreeItem(element: vscode.TreeItem): vscode.TreeItem {
    return element;
  }

  async getChildren(): Promise<vscode.TreeItem[]> {
    const jsltFiles = await vscode.workspace.findFiles('**/*.jslt', '**/node_modules/**');
    const items: vscode.TreeItem[] = [];

    for (const uri of jsltFiles.sort((a, b) => a.fsPath.localeCompare(b.fsPath))) {
      const item = new vscode.TreeItem(path.basename(uri.fsPath), vscode.TreeItemCollapsibleState.None);
      const paired = this.getPairedName(uri);
      item.description = paired ? `← ${paired}` : vscode.workspace.asRelativePath(path.dirname(uri.fsPath));
      item.tooltip = uri.fsPath;
      item.iconPath = new vscode.ThemeIcon('file-code');
      item.contextValue = 'jsltFile';
      item.resourceUri = uri;
      item.command = {
        command: 'jslt.openAndPreview',
        title: 'Open & Preview JSLT',
        arguments: [uri]
      };
      items.push(item);
    }

    if (items.length === 0) {
      const empty = new vscode.TreeItem('No .jslt files in workspace', vscode.TreeItemCollapsibleState.None);
      empty.iconPath = new vscode.ThemeIcon('info');
      return [empty];
    }

    return items;
  }
}

export class JsltFunctionsTreeProvider implements vscode.TreeDataProvider<vscode.TreeItem> {
  getTreeItem(element: vscode.TreeItem): vscode.TreeItem {
    return element;
  }

  getChildren(element?: vscode.TreeItem): vscode.TreeItem[] {
    if (!element) {
      const categories = Array.from(new Set(JSLT_BUILTINS.map((b) => b.category)));
      return categories.map((cat) => {
        const item = new vscode.TreeItem(cat, vscode.TreeItemCollapsibleState.Collapsed);
        item.iconPath = new vscode.ThemeIcon('symbol-namespace');
        item.contextValue = 'category';
        return item;
      });
    }

    const cat = typeof element.label === 'string' ? element.label : '';
    return JSLT_BUILTINS.filter((b) => b.category === cat).map((spec: BuiltinFunctionSpec) => {
      const item = new vscode.TreeItem(spec.name, vscode.TreeItemCollapsibleState.None);
      item.description = spec.returnType;
      item.tooltip = new vscode.MarkdownString(
        `**${formatSignature(spec)}**\n\n${spec.description}${spec.gotcha ? `\n\n*Gotcha:* ${spec.gotcha}` : ''}`
      );
      item.iconPath = new vscode.ThemeIcon('symbol-function');
      item.command = {
        command: 'jslt.insertBuiltin',
        title: 'Insert Function',
        arguments: [spec]
      };
      return item;
    });
  }
}
