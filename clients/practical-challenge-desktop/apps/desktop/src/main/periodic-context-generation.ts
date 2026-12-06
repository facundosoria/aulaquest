import type { PeriodicPush } from '@tpi/core';

export interface PeriodicContextGeneration {
  begin(): number;
  invalidate(): void;
  isCurrent(generation: number): boolean;
}

export interface PairedPeriodicSession {
  readonly sessionId: string;
  readonly attemptId?: string | undefined;
  readonly repo: { readonly branch: string };
}

export interface ActivePeriodicSession {
  readonly kind: 'active';
  readonly sessionId: string;
}

export interface ActivePeriodicPushContext {
  readonly sessionId: string;
  readonly attemptId: string;
  readonly branch: string;
  readonly active: true;
}

export function createPeriodicContextLifecycle(
  coordinator: PeriodicPush,
  setContext: (context: ActivePeriodicPushContext | undefined) => void,
  lookupPairedSession: () => Promise<PairedPeriodicSession | undefined>,
  reportError: (error: unknown) => void = (error) => {
    const errorName = error instanceof Error ? error.name : 'NonError';
    console.error(`Periodic session lookup failed (${errorName}).`);
  },
) {
  const generation = createPeriodicContextGeneration();

  const stop = (): void => {
    invalidatePeriodicContextAndStop(generation, () => {
      setContext(undefined);
      coordinator.stop();
    });
  };

  return {
    onActive(view: ActivePeriodicSession): void {
      const lookupGeneration = generation.begin();
      setContext(undefined);
      coordinator.stop();
      void lookupPairedSession().then(
        (paired) => {
          if (!generation.isCurrent(lookupGeneration)) return;
          if (
            paired === undefined ||
            paired.sessionId !== view.sessionId ||
            paired.attemptId === undefined
          ) {
            setContext(undefined);
            coordinator.refresh();
            return;
          }
          setContext({
            sessionId: paired.sessionId,
            attemptId: paired.attemptId,
            branch: paired.repo.branch,
            active: true,
          });
          coordinator.refresh();
        },
        (error: unknown) => {
          if (!generation.isCurrent(lookupGeneration)) return;
          setContext(undefined);
          coordinator.stop();
          reportError(error);
        },
      );
    },
    onInactive(): void {
      generation.invalidate();
      setContext(undefined);
      coordinator.refresh();
    },
    stop,
  };
}

export function invalidatePeriodicContextAndStop(
  generation: PeriodicContextGeneration,
  stop: () => void,
): void {
  generation.invalidate();
  stop();
}

export function createPeriodicContextGeneration(): PeriodicContextGeneration {
  let current = 0;
  return {
    begin: () => ++current,
    invalidate: () => {
      current += 1;
    },
    isCurrent: (generation) => generation === current,
  };
}
