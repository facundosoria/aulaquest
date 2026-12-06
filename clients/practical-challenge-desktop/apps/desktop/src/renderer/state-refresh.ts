// Loads the page's initial state and reloads it later (for example after the event stream
// reconnected). Each loader is independent: one failing call never stops the others. Concurrent
// refreshes are allowed; every loader just writes the latest answer it got.

/** Loads one piece of state and renders it. */
export type StateLoader = () => Promise<void>;

export interface StateRefreshSummary {
  readonly succeeded: readonly string[];
  readonly failed: readonly string[];
}

export interface StateRefresher {
  refresh(): Promise<StateRefreshSummary>;
}

export interface StateRefresherDeps {
  /** Named loaders, started together in declaration order. */
  readonly loaders: Readonly<Record<string, StateLoader>>;
  /** Called for each loader that failed; the failure never reaches the caller of `refresh`. */
  readonly onError: (name: string, error: unknown) => void;
}

export const createStateRefresher = (deps: StateRefresherDeps): StateRefresher => ({
  refresh: async (): Promise<StateRefreshSummary> => {
    const entries = Object.entries(deps.loaders);
    // An async wrapper also turns a synchronous throw into a rejection.
    const results = await Promise.allSettled(entries.map(async ([, load]) => load()));
    const succeeded: string[] = [];
    const failed: string[] = [];
    results.forEach((result, index) => {
      const name = entries[index]?.[0] ?? '';
      if (result.status === 'fulfilled') {
        succeeded.push(name);
        return;
      }
      failed.push(name);
      deps.onError(name, result.reason);
    });
    return { succeeded, failed };
  },
});
