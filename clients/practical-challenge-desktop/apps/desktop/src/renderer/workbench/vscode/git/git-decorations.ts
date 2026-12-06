import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { Emitter, type Event } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import type {
  IDecorationsProvider,
  IDecorationData,
} from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations';
import type { IDecorationsService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations.service';
import {
  chartsYellow,
  chartsGreen,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/theme/common/colors/chartsColors';
import { listWarningForeground } from '@codingame/monaco-vscode-api/vscode/vs/platform/theme/common/colors/listColors';
import type { WorkbenchTransport } from '../workbench-transport';
import { resolveWorkspaceRelativePath, WORKSPACE_ROOT, DEFAULT_SCHEME } from '../fs/index';

export type GitFileStatus = 'M' | 'A' | 'U';

export const GIT_MODIFIED_COLOR = chartsYellow || listWarningForeground;
export const GIT_ADDED_COLOR = chartsGreen;
export const GIT_UNTRACKED_COLOR = chartsGreen;

export interface GitStatusEntry {
  readonly path: string;
  readonly status: GitFileStatus;
}

export interface GitDecorationsOptions {
  readonly transport: WorkbenchTransport;
  readonly decorationsService?: IDecorationsService | undefined;
  readonly pollIntervalMs?: number | undefined;
  readonly throttleMs?: number | undefined;
  readonly scheme?: string | undefined;
  readonly rootPath?: string | undefined;
}

/**
 * Parses git status lines into structured entries with status 'M', 'A', or 'U'.
 * Git status matrix / porcelain v1 outputs lines like:
 * ' M file.ts', 'M  file.ts' -> 'M' (Modified)
 * 'A  file.ts' -> 'A' (Added / Staged)
 * '?? file.ts' -> 'U' (Untracked)
 * ' D file.ts', 'D  file.ts' -> 'M' / deleted
 */
export function parseGitStatusOutput(output: string): Map<string, GitFileStatus> {
  const result = new Map<string, GitFileStatus>();
  const lines = output.split('\n');

  for (const rawLine of lines) {
    const line = rawLine.replace(/\r$/, '');
    if (line.length < 4) continue;

    const x = line[0];
    const y = line[1];
    const filepath = line.slice(3).trim();
    if (!filepath) continue;

    if (x === '?' && y === '?') {
      result.set(filepath, 'U');
    } else if (x === 'A' || y === 'A') {
      result.set(filepath, 'A');
    } else if (x === 'M' || y === 'M') {
      result.set(filepath, 'M');
    } else if (x === 'D' || y === 'D') {
      result.set(filepath, 'M');
    }
  }

  return result;
}

export class GitDecorationsProvider implements IDecorationsProvider, IDisposable {
  readonly label = 'Git';
  private readonly _onDidChange = new Emitter<readonly URI[]>();
  readonly onDidChange: Event<readonly URI[]> = this._onDidChange.event;
  private readonly _onDidRefresh = new Emitter<void>();
  /** Fires after every completed status query, even when nothing changed. */
  readonly onDidRefresh: Event<void> = this._onDidRefresh.event;

  private statuses = new Map<string, GitFileStatus>();
  private readonly transport: WorkbenchTransport;
  private readonly decorationsService: IDecorationsService | undefined;
  private readonly pollIntervalMs: number;
  private readonly throttleMs: number;
  private readonly scheme: string;
  private readonly rootPath: string;

  private pollTimer: ReturnType<typeof setInterval> | undefined;
  private throttleTimer: ReturnType<typeof setTimeout> | undefined;
  private unsubscribeOutput: (() => void) | undefined;
  private serviceRegistration: IDisposable | undefined;
  private isDisposed = false;
  private inFlight = false;
  private pendingRefresh = false;
  private lastExecTime = 0;

  constructor(options: GitDecorationsOptions) {
    this.transport = options.transport;
    this.decorationsService = options.decorationsService;
    this.pollIntervalMs = options.pollIntervalMs ?? 10_000;
    this.throttleMs = options.throttleMs ?? 2_000;
    this.scheme = options.scheme ?? DEFAULT_SCHEME;
    this.rootPath = options.rootPath ?? WORKSPACE_ROOT;

    if (this.decorationsService) {
      this.serviceRegistration = this.decorationsService.registerDecorationsProvider(this);
    }

    this.unsubscribeOutput = this.transport.onOutput((event: unknown) => {
      const ev = event as
        { s?: string; t?: string; line?: string; command?: string } | null | undefined;
      // Check for terminal execution done or run output that may modify files
      // While a query is in flight the only command running is its own `git status` (the main
      // process runs one at a time): refreshing on its end would poll in a loop.
      if (ev?.s === 'runner' && !this.inFlight) {
        if (ev.t === 'exec-done' || ev.t === 'run-done') {
          this.triggerRefresh();
        }
      }
    });

    if (this.pollIntervalMs > 0) {
      this.pollTimer = setInterval(() => {
        this.triggerRefresh();
      }, this.pollIntervalMs);
    }

    // Initial query
    void this.refresh();
  }

  public getStatus(relPath: string): GitFileStatus | undefined {
    return this.statuses.get(relPath);
  }

  public getStatuses(): ReadonlyMap<string, GitFileStatus> {
    return new Map(this.statuses);
  }

  public triggerRefresh(): void {
    if (this.isDisposed) return;

    if (this.inFlight) {
      this.pendingRefresh = true;
      return;
    }

    const now = Date.now();
    const timeSinceLast = now - this.lastExecTime;

    if (timeSinceLast < this.throttleMs) {
      if (!this.throttleTimer) {
        this.throttleTimer = setTimeout(() => {
          this.throttleTimer = undefined;
          void this.refresh();
        }, this.throttleMs - timeSinceLast);
      }
      return;
    }

    if (this.throttleTimer) {
      clearTimeout(this.throttleTimer);
      this.throttleTimer = undefined;
    }

    void this.refresh();
  }

  public async refresh(): Promise<void> {
    if (this.isDisposed) return;
    if (this.inFlight) {
      this.pendingRefresh = true;
      return;
    }

    this.inFlight = true;

    try {
      const output = await this.queryGitStatus();
      this.lastExecTime = Date.now();

      const newStatuses = parseGitStatusOutput(output);
      const changedUris = this.computeChangedUris(newStatuses);
      this.statuses = newStatuses;

      if (changedUris.length > 0) {
        this._onDidChange.fire(changedUris);
      }
      this._onDidRefresh.fire();
    } catch {
      // Best-effort in guest communication
    } finally {
      this.inFlight = false;
      if (this.pendingRefresh) {
        this.pendingRefresh = false;
        void this.refresh();
      }
    }
  }

  private async queryGitStatus(): Promise<string> {
    const terminalExec = this.transport.terminalExec;
    if (!terminalExec) {
      return '';
    }

    return new Promise<string>((resolve) => {
      let buffer = '';
      let activeExecId: string | null = null;

      const cleanup = (): void => {
        clearTimeout(timeout);
        unsub();
      };

      const timeout = setTimeout(() => {
        cleanup();
        resolve(buffer);
      }, 5_000);

      const unsub = this.transport.onOutput((event: unknown) => {
        const ev = event as
          | { s?: string; t?: string; stream?: string; data?: string; execId?: string }
          | null
          | undefined;
        if (ev?.s === 'runner') {
          if (ev.t === 'exec-output') {
            if (activeExecId === null && typeof ev.execId === 'string') {
              activeExecId = ev.execId;
            }
            if (activeExecId && ev.execId && ev.execId !== activeExecId) {
              return;
            }
            if (ev.stream === 'stdout' && typeof ev.data === 'string') {
              buffer += ev.data;
            }
          } else if (ev.t === 'exec-done') {
            if (activeExecId && ev.execId && ev.execId !== activeExecId) {
              return;
            }
            cleanup();
            resolve(buffer);
          }
        }
      });

      terminalExec('git status').catch(() => {
        cleanup();
        resolve(buffer);
      });
    });
  }

  private computeChangedUris(newStatuses: Map<string, GitFileStatus>): URI[] {
    const affected = new Set<string>();

    for (const [path, status] of newStatuses) {
      if (this.statuses.get(path) !== status) {
        affected.add(path);
      }
    }

    for (const path of this.statuses.keys()) {
      if (!newStatuses.has(path)) {
        affected.add(path);
      }
    }

    return Array.from(affected).map((relPath) =>
      URI.from({
        scheme: this.scheme,
        path: `${this.rootPath}/${relPath}`.replace(/\/+/g, '/'),
      }),
    );
  }

  provideDecorations(uri: URI): IDecorationData | undefined {
    let relPath: string;
    try {
      relPath = resolveWorkspaceRelativePath(uri, this.rootPath);
    } catch {
      return undefined;
    }

    const status = this.statuses.get(relPath);
    if (!status) {
      return undefined;
    }

    switch (status) {
      case 'M':
        return {
          letter: 'M',
          color: GIT_MODIFIED_COLOR,
          tooltip: 'Modificado',
          weight: 1,
        };
      case 'A':
        return {
          letter: 'A',
          color: GIT_ADDED_COLOR,
          tooltip: 'Agregado',
          weight: 2,
        };
      case 'U':
        return {
          letter: 'U',
          color: GIT_UNTRACKED_COLOR,
          tooltip: 'Sin seguimiento',
          weight: 3,
        };
      default:
        return undefined;
    }
  }

  dispose(): void {
    if (this.isDisposed) return;
    this.isDisposed = true;

    if (this.pollTimer) {
      clearInterval(this.pollTimer);
      this.pollTimer = undefined;
    }
    if (this.throttleTimer) {
      clearTimeout(this.throttleTimer);
      this.throttleTimer = undefined;
    }
    if (this.unsubscribeOutput) {
      this.unsubscribeOutput();
      this.unsubscribeOutput = undefined;
    }
    if (this.serviceRegistration) {
      this.serviceRegistration.dispose();
      this.serviceRegistration = undefined;
    }

    this._onDidChange.dispose();
  }
}
