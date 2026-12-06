import { CommandsRegistry } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands';
import {
  MenuRegistry,
  MenuId,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/actions/common/actions';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import type { WorkbenchTransport } from '../workbench-transport';
import { GitSyncStatusController, type GitSyncState } from './git-sync-status';
import { saveOpenEditors } from '../editor-saver';

export const GIT_SYNC_COMMAND_ID = 'tpi.git.sync';
export const GIT_SYNC_COMMAND_LABEL = 'Commit y subir cambios';
const COMMIT_RETRYABLE = /busy|ocupado|rate.?limit|too many|in progress/i;
const COMMIT_RETRY_LIMIT_MS = 10_000;

export interface GitSyncOptions {
  readonly transport: WorkbenchTransport;
  readonly pushRelay: () => Promise<boolean>;
  readonly statusController?: GitSyncStatusController | undefined;
  readonly onStatusChange?: ((state: GitSyncState, message?: string) => void) | undefined;
}

export interface GitSyncResult {
  readonly ok: boolean;
  readonly step: 'commit' | 'push' | 'idle';
  readonly commitOid?: string | undefined;
  readonly error?: string | undefined;
}

/** Translates known error codes from the guest git commit contract into clean Spanish copy. */
export function formatGitCommitError(rawStderr: string): string {
  const trimmed = rawStderr.trim();
  if (trimmed === 'sin-cambios') {
    return 'No hay cambios para guardar.';
  }
  if (trimmed === 'rama-no-permitida') {
    return 'No está permitido realizar cambios en esta rama.';
  }
  if (trimmed === 'error-git') {
    return 'Ocurrió un error al guardar los cambios locales.';
  }
  return 'No se pudieron guardar los cambios.';
}

function parseExecId(value: unknown): string | null {
  return typeof value === 'string' || typeof value === 'number' ? String(value) : null;
}

export class GitSyncController implements IDisposable {
  private readonly transport: WorkbenchTransport;
  private readonly pushRelay: () => Promise<boolean>;
  public readonly statusController: GitSyncStatusController;
  private readonly disposables: IDisposable[] = [];
  private inFlight = false;
  private unsubscribeOutput: (() => void) | undefined;

  constructor(options: GitSyncOptions) {
    this.transport = options.transport;
    this.pushRelay = options.pushRelay;
    this.statusController = options.statusController ?? new GitSyncStatusController('synced');

    if (options.onStatusChange) {
      const unsub = this.statusController.subscribe((model) => {
        options.onStatusChange?.(model.state, model.error);
      });
      this.disposables.push({ dispose: unsub });
    }

    this.registerCommandsAndPalette();
    this.listenWorkspaceChanges();
  }

  private registerCommandsAndPalette(): void {
    const cmdDisposable = CommandsRegistry.registerCommand({
      id: GIT_SYNC_COMMAND_ID,
      handler: () => {
        void this.sync();
      },
    });
    this.disposables.push(cmdDisposable);

    const paletteDisposable = MenuRegistry.appendMenuItem(MenuId.CommandPalette, {
      command: {
        id: GIT_SYNC_COMMAND_ID,
        title: GIT_SYNC_COMMAND_LABEL,
      },
    });
    this.disposables.push(paletteDisposable);
  }

  private listenWorkspaceChanges(): void {
    this.unsubscribeOutput = this.transport.onOutput((event: unknown) => {
      if (typeof event !== 'object' || event === null) return;
      const ev = event as {
        readonly s?: unknown;
        readonly t?: unknown;
        readonly stream?: unknown;
        readonly data?: unknown;
      };
      if (ev.s === 'runner' && (ev.t === 'run-done' || ev.t === 'exec-done')) {
        // Runner executions might modify project files
      }
    });
  }

  /** Mark working tree as dirty (e.g. from git status decorations or file system changes) */
  public markDirty(): void {
    if (this.statusController.getState() === 'synced') {
      this.statusController.setState('dirty');
    }
  }

  /**
   * Executes 'Commit y subir cambios'.
   *
   * Flow:
   * 1. If currently in 'pending_push', we only retry the push (do not commit again).
   * 2. Otherwise:
   *    a. Execute 'git commit' in guest via terminalExec.
   *       - Stderr 'sin-cambios': fails with friendly Spanish error, does not push.
   *       - Stderr 'rama-no-permitida': fails with friendly Spanish error, does not push.
   *       - Stderr 'error-git': fails with friendly Spanish error.
   *       - Exit 0 + stdout "<oid>\n": commit succeeded.
   * 3. Trigger push relay:
   *    - Set state 'pushing'.
   *    - If push fails: commit remains local, state transitions to 'pending_push'.
   *    - If push succeeds: state transitions to 'synced'.
   */
  public async sync(): Promise<GitSyncResult> {
    if (this.inFlight) {
      return { ok: false, step: 'idle', error: 'Ya hay una sincronización en curso.' };
    }

    this.inFlight = true;

    try {
      // The commit takes the files from the guest disk: write the editors' unsaved changes first.
      await saveOpenEditors();
      const currentState = this.statusController.getState();

      // If we are in pending_push, retry only the push
      if (currentState === 'pending_push') {
        return await this.executePushOnly();
      }

      // Step 1: Run 'git commit' in the guest
      const commitRes = await this.executeGitCommit();
      if (!commitRes.ok) {
        if (commitRes.error === 'No hay cambios para guardar.') {
          this.statusController.setState('synced');
          return { ok: true, step: 'idle' };
        }
        this.statusController.setState(currentState === 'dirty' ? 'dirty' : 'synced', {
          error: commitRes.error,
        });
        return {
          ok: false,
          step: 'commit',
          error: commitRes.error,
        };
      }

      // Step 2: Push commit
      return await this.executePushOnly(commitRes.oid);
    } finally {
      this.inFlight = false;
    }
  }

  private async executePushOnly(commitOid?: string): Promise<GitSyncResult> {
    this.statusController.setState('pushing', { lastCommitOid: commitOid });

    try {
      const pushOk = await this.pushRelay();
      if (!pushOk) {
        const error =
          'No se pudieron subir los cambios al servidor. Se vuelven a intentar solos cada minuto.';
        this.statusController.setState('pending_push', {
          lastCommitOid: commitOid,
          error,
        });
        return {
          ok: false,
          step: 'push',
          commitOid,
          error,
        };
      }

      this.statusController.setState('synced', { lastCommitOid: commitOid });
      return {
        ok: true,
        step: 'push',
        commitOid,
      };
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : String(err);
      const friendly = COMMIT_RETRYABLE.test(msg)
        ? 'Hay un comando en curso. Esperá a que termine y probá de nuevo.'
        : 'No se pudieron subir los cambios al servidor. Se vuelven a intentar solos cada minuto.';
      this.statusController.setState('pending_push', {
        lastCommitOid: commitOid,
        error: friendly,
      });
      return {
        ok: false,
        step: 'push',
        commitOid,
        error: friendly,
      };
    }
  }

  private async executeGitCommit(): Promise<{ ok: boolean; oid?: string; error?: string }> {
    const terminalExec = this.transport.terminalExec;
    if (!terminalExec) {
      return { ok: false, error: 'No se pudieron guardar los cambios.' };
    }

    return new Promise<{ ok: boolean; oid?: string; error?: string }>((resolve) => {
      let stdoutBuffer = '';
      let stderrBuffer = '';
      let resolved = false;
      let activeExecId: string | null = null;

      const cleanup = (): void => {
        clearTimeout(timeout);
        unsub();
      };

      const finish = (result: { ok: boolean; oid?: string; error?: string }): void => {
        if (resolved) return;
        resolved = true;
        cleanup();
        resolve(result);
      };

      const timeout = setTimeout(() => {
        finish({ ok: false, error: 'Tiempo de espera agotado al guardar cambios.' });
      }, 15_000);

      const unsub = this.transport.onOutput((event: unknown) => {
        const ev = event as
          | {
              s?: unknown;
              t?: unknown;
              stream?: unknown;
              data?: unknown;
              exitCode?: unknown;
              execId?: unknown;
            }
          | null
          | undefined;
        if (ev?.s === 'runner') {
          const currentExecId = parseExecId(ev.execId);
          if (ev.t === 'exec-output') {
            if (activeExecId === null && currentExecId !== null) {
              activeExecId = currentExecId;
            }
            if (activeExecId !== null && currentExecId !== null && currentExecId !== activeExecId) {
              return;
            }
            if (ev.stream === 'stdout' && typeof ev.data === 'string') {
              stdoutBuffer += ev.data;
            } else if (ev.stream === 'stderr' && typeof ev.data === 'string') {
              stderrBuffer += ev.data;
            }
          } else if (ev.t === 'exec-done') {
            if (activeExecId !== null && currentExecId !== null && currentExecId !== activeExecId) {
              return;
            }
            if (ev.exitCode === 0) {
              const oid = stdoutBuffer.trim();
              finish({ ok: true, oid });
            } else {
              const friendlyError = formatGitCommitError(
                typeof stderrBuffer === 'string' ? stderrBuffer : '',
              );
              finish({ ok: false, error: friendlyError });
            }
          }
        }
      });

      const startedAt = Date.now();
      const attempt = (delay: number): void => {
        setTimeout(() => {
          if (resolved) return;
          terminalExec('git commit').catch((err: unknown) => {
            const msg = err instanceof Error ? err.message : String(err);
            if (COMMIT_RETRYABLE.test(msg) && Date.now() - startedAt < COMMIT_RETRY_LIMIT_MS) {
              attempt(Math.min(delay === 0 ? 600 : delay * 2, 2_400));
              return;
            }
            finish({
              ok: false,
              error: COMMIT_RETRYABLE.test(msg)
                ? 'Hay un comando en curso. Esperá a que termine y probá de nuevo.'
                : 'No se pudieron guardar los cambios.',
            });
          });
        }, delay);
      };
      attempt(0);
    });
  }

  public dispose(): void {
    if (this.unsubscribeOutput) {
      this.unsubscribeOutput();
      this.unsubscribeOutput = undefined;
    }
    for (const d of this.disposables) {
      d.dispose();
    }
    this.disposables.length = 0;
  }
}
