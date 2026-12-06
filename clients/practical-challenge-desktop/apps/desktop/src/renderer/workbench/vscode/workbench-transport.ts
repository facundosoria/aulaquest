import type { TpiApi, WorkbenchStateView } from '../../../shared/ipc';

/** Narrow renderer seam used by the VS Code workbench adapters. */
export interface WorkbenchTransport {
  readonly listFiles: () => Promise<readonly string[]>;
  readonly readFile: (path: string) => Promise<string>;
  readonly writeFile: (path: string, content: string) => Promise<void>;
  readonly renameFile: (oldPath: string, newPath: string) => Promise<void>;
  readonly deleteFile: (path: string) => Promise<void>;
  readonly run: (command?: unknown) => Promise<unknown>;
  readonly terminalExec?: (line: string) => Promise<unknown>;
  readonly lsp: (message: unknown) => Promise<unknown>;
  readonly capture: (event: unknown) => Promise<void>;
  readonly onRun: (listener: (run: unknown) => void) => () => void;
  readonly onOutput: (listener: (output: unknown) => void) => () => void;
  readonly state: () => Promise<WorkbenchStateView>;
  readonly onState: (listener: (state: WorkbenchStateView) => void) => () => void;
}

export function createWorkbenchTransport(api: TpiApi): WorkbenchTransport {
  return {
    listFiles: () => api.workbench.listFiles(),
    readFile: (path) => api.workbench.readFile(path),
    writeFile: (path, content) => api.workbench.writeFile(path, content),
    renameFile: (oldPath, newPath) => api.workbench.renameFile(oldPath, newPath),
    deleteFile: (path) => api.workbench.deleteFile(path),
    run: (command) => api.workbench.run(command),
    terminalExec: (line) => api.workbench.terminal.exec(line),
    lsp: (message) => api.workbench.lsp(message),
    capture: (event) => api.workbench.capture(event),
    onRun: (listener) => api.workbench.onRun(listener),
    onOutput: (listener) => api.workbench.onOutput(listener),
    state: () => api.workbench.state(),
    onState: (listener) => api.workbench.onState(listener),
  };
}
