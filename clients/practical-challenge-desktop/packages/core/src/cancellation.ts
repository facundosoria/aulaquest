/**
 * Minimal cancellation primitive for the ports: `@tpi/core` is platform-free (no DOM and no Node
 * lib), so it cannot use `AbortController`/`AbortSignal`. The app adapter bridges this token to
 * the platform signal where it needs one.
 */
export interface CancellationToken {
  readonly aborted: boolean;
  /** Registers a listener that runs once on abort; runs immediately when already aborted. */
  onAbort(listener: () => void): void;
  abort(): void;
}

export function createCancellationToken(): CancellationToken {
  const listeners = new Set<() => void>();
  let aborted = false;
  return {
    get aborted() {
      return aborted;
    },
    onAbort(listener) {
      if (aborted) {
        listener();
        return;
      }
      listeners.add(listener);
    },
    abort() {
      if (aborted) return;
      aborted = true;
      for (const listener of [...listeners]) listener();
      listeners.clear();
    },
  };
}
