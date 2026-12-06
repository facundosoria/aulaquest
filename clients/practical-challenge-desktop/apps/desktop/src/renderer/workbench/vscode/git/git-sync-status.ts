export type GitSyncState =
  | 'synced' // 'sincronizado'
  | 'dirty' // 'cambios sin commit'
  | 'pending_push' // 'pendiente de push' (commit hecho, push falló)
  | 'pushing'; // 'subiendo...'

export const GIT_SYNC_LABELS: Record<GitSyncState, string> = {
  synced: 'Sincronizado',
  dirty: 'Cambios sin commit',
  pending_push: 'Pendiente de push',
  pushing: 'Subiendo...',
};

export interface GitSyncStatusModel {
  readonly state: GitSyncState;
  readonly label: string;
  readonly error?: string | undefined;
  readonly lastCommitOid?: string | undefined;
}

export type GitSyncStatusListener = (model: GitSyncStatusModel) => void;

export class GitSyncStatusController {
  private model: GitSyncStatusModel;
  private readonly listeners = new Set<GitSyncStatusListener>();

  constructor(initialState: GitSyncState = 'synced') {
    this.model = {
      state: initialState,
      label: GIT_SYNC_LABELS[initialState],
    };
  }

  public getModel(): GitSyncStatusModel {
    return { ...this.model };
  }

  public getState(): GitSyncState {
    return this.model.state;
  }

  public setState(
    state: GitSyncState,
    meta?: { error?: string | undefined; lastCommitOid?: string | undefined },
  ): void {
    this.model = {
      state,
      label: GIT_SYNC_LABELS[state],
      error: meta?.error,
      lastCommitOid:
        meta?.lastCommitOid ?? (state === 'pending_push' ? this.model.lastCommitOid : undefined),
    };
    this.notify();
  }

  public subscribe(listener: GitSyncStatusListener): () => void {
    this.listeners.add(listener);
    listener(this.getModel());
    return () => {
      this.listeners.delete(listener);
    };
  }

  private notify(): void {
    const current = this.getModel();
    for (const listener of this.listeners) {
      listener(current);
    }
  }
}
