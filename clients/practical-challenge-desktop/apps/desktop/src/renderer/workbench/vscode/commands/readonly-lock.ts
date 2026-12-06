export type ReadOnlyReason = 'submitted' | 'deadline';

export interface ReadOnlyLockState {
  readonly isLocked: boolean;
  readonly reason?: ReadOnlyReason;
  readonly lockedAt?: number;
}

export interface ReadOnlyLockOptions {
  readonly onLockStateChange?: (state: ReadOnlyLockState) => void;
  readonly onModificationAttempt?: () => void;
}

export class ReadOnlyLockManager {
  private state: ReadOnlyLockState = {
    isLocked: false,
  };

  constructor(private readonly options: ReadOnlyLockOptions = {}) {}

  public isLocked(): boolean {
    return this.state.isLocked;
  }

  public getLockReason(): ReadOnlyReason | undefined {
    return this.state.reason;
  }

  public getState(): ReadOnlyLockState {
    return { ...this.state };
  }

  public lockAfterSubmit(): void {
    this.lock('submitted');
  }

  public lockAfterDeadline(): void {
    this.lock('deadline');
  }

  public lock(reason: ReadOnlyReason): void {
    if (this.state.isLocked) return;

    this.state = {
      isLocked: true,
      reason,
      lockedAt: Date.now(),
    };
    this.options.onLockStateChange?.(this.state);
  }

  public checkCanModify(): boolean {
    if (this.state.isLocked) {
      this.options.onModificationAttempt?.();
      return false;
    }
    return true;
  }
}
