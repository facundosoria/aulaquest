import { LSP_METHOD_ALLOWLIST, type LspAllowlistedMethod, type VmLspMessage } from '@tpi/contracts';

export class FakeLsp {
  private isInitialized = false;

  handleMessage(msg: VmLspMessage): VmLspMessage | undefined {
    const { id, method } = msg;

    // Check allowlist
    if (method !== undefined && !LSP_METHOD_ALLOWLIST.includes(method as LspAllowlistedMethod)) {
      return {
        jsonrpc: '2.0',
        id: id ?? null,
        error: {
          code: -32601,
          message: `LSP method '${method}' is not in the approved workbench allowlist (WBK-009).`,
        },
      };
    }

    switch (method) {
      case 'initialize': {
        this.isInitialized = true;
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: {
            capabilities: {
              textDocumentSync: 1, // Full
              completionProvider: { resolveProvider: false, triggerCharacters: ['.'] },
              hoverProvider: true,
              definitionProvider: true,
              documentFormattingProvider: true,
            },
            serverInfo: {
              name: 'Eclipse JDT Language Server (Fake Double)',
              version: '1.38.0',
            },
          },
        };
      }

      case 'initialized': {
        return undefined; // Notification, no response
      }

      case 'textDocument/hover': {
        // Return sanitized markdown without scripts or raw html tags (WBK-009)
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: {
            contents: {
              kind: 'markdown',
              value:
                '```java\npublic class App\n```\nMain application entry point for TPI challenge.',
            },
          },
        };
      }

      case 'textDocument/completion': {
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: {
            isIncomplete: false,
            items: [
              {
                label: 'main(String[] args)',
                kind: 2, // Method
                detail: 'public static void main(String[] args)',
                insertText: 'public static void main(String[] args) {\n\t$0\n}',
              },
              {
                label: 'println(String x)',
                kind: 2,
                detail: 'void java.io.PrintStream.println(String x)',
                insertText: 'println($0);',
              },
            ],
          },
        };
      }

      case 'textDocument/definition': {
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: [
            {
              uri: 'file:///workspace/src/App.java',
              range: {
                start: { line: 0, character: 13 },
                end: { line: 0, character: 16 },
              },
            },
          ],
        };
      }

      case 'textDocument/formatting': {
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: [],
        };
      }

      case 'textDocument/didOpen':
      case 'textDocument/didChange':
      case 'textDocument/didClose': {
        // Notifications, return undefined
        return undefined;
      }

      case 'shutdown': {
        this.isInitialized = false;
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          result: null,
        };
      }

      case 'exit': {
        return undefined;
      }

      default: {
        return {
          jsonrpc: '2.0',
          id: id ?? null,
          error: {
            code: -32601,
            message: 'Method not found',
          },
        };
      }
    }
  }

  createDiagnosticsNotification(
    path: string,
    message = 'Syntax error on token',
    line = 1,
  ): VmLspMessage {
    return {
      jsonrpc: '2.0',
      method: 'textDocument/publishDiagnostics',
      params: {
        uri: `file:///workspace/${path}`,
        diagnostics: [
          {
            range: {
              start: { line: line - 1, character: 0 },
              end: { line: line - 1, character: 10 },
            },
            severity: 1, // Error
            code: '16777218',
            source: 'Java',
            message,
          },
        ],
      },
    };
  }
}
