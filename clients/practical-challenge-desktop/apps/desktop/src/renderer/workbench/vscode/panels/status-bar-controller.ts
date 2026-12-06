import type { WorkbenchTransport } from '../workbench-transport';
import type { GitSyncStatusModel } from '../git/git-sync-status';

export interface LspMessage {
  readonly jsonrpc?: string;
  readonly id?: number | string;
  readonly method?: string;
  readonly params?: unknown;
  readonly result?: unknown;
  readonly error?: unknown;
}

export type LspStatus = 'disconnected' | 'connecting' | 'connected' | 'idle' | 'error';

export interface StatusBarModel {
  readonly lspStatus: LspStatus;
  readonly currentLanguage: string;
  readonly isReadOnly: boolean;
  readonly readOnlyReason?: 'submitted' | 'deadline';
  readonly lastRunStatus?: 'running' | 'success' | 'failed';
  readonly tutorStatusKey?: string;
  readonly gitSyncStatus?: GitSyncStatusModel;
}

export interface StatusBarControllerOptions {
  readonly transport: WorkbenchTransport;
  readonly defaultLanguage?: string;
  readonly onStatusChange?: (model: StatusBarModel) => void;
}

export class VscodeStatusBarController {
  private model: StatusBarModel;
  private unsubscribeRun: (() => void) | null = null;
  private unsubscribeOutput: (() => void) | null = null;

  constructor(private readonly options: StatusBarControllerOptions) {
    this.model = {
      lspStatus: 'idle',
      currentLanguage: options.defaultLanguage ?? 'Java',
      isReadOnly: false,
      tutorStatusKey: 'workbench.tutor.status.ready',
    };
  }

  public getModel(): StatusBarModel {
    return { ...this.model };
  }

  public start(): void {
    if (this.unsubscribeOutput) return;

    this.unsubscribeOutput = this.options.transport.onOutput((event: unknown) => {
      if (typeof event !== 'object' || event === null) return;
      const ev = event as { readonly t?: unknown; readonly exitCode?: unknown };
      if (ev.t === 'run-output') {
        if (this.model.lastRunStatus !== 'running') {
          this.model = { ...this.model, lastRunStatus: 'running' };
          this.options.onStatusChange?.(this.model);
        }
      } else if (ev.t === 'run-done') {
        const status = ev.exitCode === 0 ? 'success' : 'failed';
        this.model = { ...this.model, lastRunStatus: status };
        this.options.onStatusChange?.(this.model);
      }
    });
  }

  public stop(): void {
    if (this.unsubscribeOutput) {
      this.unsubscribeOutput();
      this.unsubscribeOutput = null;
    }
    if (this.unsubscribeRun) {
      this.unsubscribeRun();
      this.unsubscribeRun = null;
    }
  }

  public setLanguage(language: string): void {
    this.model = { ...this.model, currentLanguage: language };
    this.options.onStatusChange?.(this.model);
  }

  public setReadOnly(readOnly: boolean, reason?: 'submitted' | 'deadline'): void {
    if (readOnly) {
      this.model = {
        ...this.model,
        isReadOnly: true,
        readOnlyReason: reason ?? 'submitted',
      };
    } else {
      const next: StatusBarModel = {
        lspStatus: this.model.lspStatus,
        currentLanguage: this.model.currentLanguage,
        isReadOnly: false,
        ...(this.model.lastRunStatus !== undefined
          ? { lastRunStatus: this.model.lastRunStatus }
          : {}),
      };
      this.model = next;
    }
    this.options.onStatusChange?.(this.model);
  }

  public setLspStatus(status: LspStatus): void {
    this.model = { ...this.model, lspStatus: status };
    this.options.onStatusChange?.(this.model);
  }

  public setTutorStatusKey(key: string): void {
    this.model = { ...this.model, tutorStatusKey: key };
    this.options.onStatusChange?.(this.model);
  }

  public setGitSyncStatus(status: GitSyncStatusModel): void {
    this.model = { ...this.model, gitSyncStatus: status };
    this.options.onStatusChange?.(this.model);
  }

  /**
   * Plumbing method to send an LSP message via WorkbenchTransport.
   * If JDT LS is absent or returns null/void, gracefully reports idle/connected status.
   */
  public async sendLspMessage(message: LspMessage): Promise<unknown> {
    try {
      this.setLspStatus('connecting');
      const response = await this.options.transport.lsp(message);
      this.setLspStatus('connected');
      return response;
    } catch (err: unknown) {
      this.setLspStatus('error');
      throw err;
    }
  }
}
