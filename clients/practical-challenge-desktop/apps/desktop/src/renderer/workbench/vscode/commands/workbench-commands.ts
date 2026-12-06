import { WORKBENCH_COMMAND_ALLOWLIST, type WorkbenchAllowedCommand } from '@tpi/contracts';
import type { WorkbenchTransport } from '../workbench-transport';

export type WorkbenchCommandId = WorkbenchAllowedCommand | 'tpi.tutor.focus' | 'tpi.run.run';

export interface CommandExecutionResult {
  readonly ok: boolean;
  readonly command: WorkbenchCommandId;
  readonly payload?: unknown;
  readonly error?: string;
}

export interface WorkbenchCommandRegistryOptions {
  readonly transport: WorkbenchTransport;
  readonly submitAttempt?: (() => Promise<unknown>) | undefined;
  readonly isReadOnly?: (() => boolean) | undefined;
  readonly onLockRequested?: (() => void) | undefined;
  readonly focusTutor?: (() => void | Promise<void>) | undefined;
  /**
   * Runs a line in the bounded terminal so its output is shown there; false when no terminal is
   * mounted. Compilar and Probar use it and fall back to a plain exec.
   */
  readonly runInTerminal?: ((line: string) => Promise<boolean>) | undefined;
}

export class WorkbenchCommandRegistry {
  private readonly allowedCommands = new Set<string>([
    ...WORKBENCH_COMMAND_ALLOWLIST,
    'tpi.tutor.focus',
    'tpi.run.run',
  ]);

  constructor(private readonly options: WorkbenchCommandRegistryOptions) {}

  public isCommandAllowed(commandId: string): boolean {
    return this.allowedCommands.has(commandId);
  }

  public getAllowedCommands(): readonly WorkbenchCommandId[] {
    return [...WORKBENCH_COMMAND_ALLOWLIST, 'tpi.tutor.focus', 'tpi.run.run'];
  }

  public async execute(commandId: string): Promise<CommandExecutionResult> {
    if (!this.isCommandAllowed(commandId)) {
      throw new Error(`Unauthorized workbench command rejected: ${commandId}`);
    }

    const command = commandId as WorkbenchCommandId;

    // Check read-only state
    if (this.options.isReadOnly?.()) {
      return {
        ok: false,
        command,
        error: 'Workbench is in read-only mode.',
      };
    }

    try {
      switch (command) {
        case 'tpi.tutor.focus': {
          await this.options.focusTutor?.();
          return { ok: true, command };
        }
        case 'tpi.run.build': {
          if (await this.options.runInTerminal?.('tpi-run build')) {
            return { ok: true, command };
          }
          if (!this.options.transport.terminalExec)
            throw new Error('Terminal execution unavailable.');
          const res = await this.options.transport.terminalExec('tpi-run build');
          return { ok: true, command, payload: res };
        }
        case 'tpi.run.test': {
          if (await this.options.runInTerminal?.('tpi-run test')) {
            return { ok: true, command };
          }
          if (!this.options.transport.terminalExec)
            throw new Error('Terminal execution unavailable.');
          const res = await this.options.transport.terminalExec('tpi-run test');
          return { ok: true, command, payload: res };
        }
        case 'tpi.run.run': {
          if (await this.options.runInTerminal?.('tpi-run run')) return { ok: true, command };
          if (!this.options.transport.terminalExec)
            throw new Error('Terminal execution unavailable.');
          const res = await this.options.transport.terminalExec('tpi-run run');
          return { ok: true, command, payload: res };
        }
        case 'tpi.session.submit': {
          let res: unknown;
          if (this.options.submitAttempt) {
            res = await this.options.submitAttempt();
          } else {
            // Default submit via runner / session
            res = await this.options.transport.run('submit');
          }
          this.options.onLockRequested?.();
          return { ok: true, command, payload: res };
        }
        case 'workbench.action.files.save':
        case 'workbench.action.findInFiles':
        case 'workbench.action.showCommands':
        case 'workbench.action.formatDocument':
        case 'workbench.action.quickOpen': {
          return { ok: true, command };
        }
        default: {
          return { ok: true, command };
        }
      }
    } catch (err: unknown) {
      const error = err instanceof Error ? err.message : String(err);
      return { ok: false, command, error };
    }
  }
}
