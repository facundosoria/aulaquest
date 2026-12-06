import { DestroyRef, inject, signal, Signal } from '@angular/core';

export interface MarketCelebration<T> {
  readonly active: Signal<ReadonlySet<T>>;
  play(id: T): void;
}

/** One brief publication celebration shared by auctions, goals and chests. */
export function createMarketCelebration<T extends string | number>(): MarketCelebration<T> {
  const active = signal<ReadonlySet<T>>(new Set());
  const timers = new Map<T, ReturnType<typeof setTimeout>>();
  inject(DestroyRef).onDestroy(() => timers.forEach(timer => clearTimeout(timer)));
  return {
    active: active.asReadonly(),
    play(id: T): void {
      clearTimeout(timers.get(id));
      active.update(ids => new Set([...ids, id]));
      timers.set(
        id,
        setTimeout(() => {
          active.update(ids => new Set([...ids].filter(value => value !== id)));
          timers.delete(id);
        }, 600),
      );
    },
  };
}
