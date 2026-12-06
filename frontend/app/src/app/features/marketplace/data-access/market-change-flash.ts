import { DOCUMENT } from '@angular/common';
import { DestroyRef, Signal, effect, inject, signal, untracked } from '@angular/core';

/** How long a changed value stays tinted: the fade of `market-change-flash` in `styles.css`. */
export const CHANGE_FLASH_MS = 1600;

/** With reduced motion the tint does not fade: it stays still for this long, then goes. */
export const CHANGE_FLASH_REDUCED_MS = 3000;

/** A value a screen shows and may flash: compared with `Object.is`. */
export type FlashValue = string | number | boolean | null | undefined;

export interface MarketChangeFlashOptions<K extends string> {
  /**
   * What the screen shows now, one value per key (`<auctionId>:bid`, `standing`...), or `null` while
   * there is nothing to compare (loading, failed). The first snapshot never flashes.
   */
  readonly snapshot: () => ReadonlyMap<K, FlashValue> | null;
  /** Whether the read that brought the current snapshot ran in the background (a poll tick). */
  readonly fromBackground: () => boolean;
  /**
   * What the snapshot is about (the course, the auction). When it changes the next snapshot is a
   * first load again: another auction is not a change of this one.
   */
  readonly scope?: () => string;
  /** Also flash keys that were not in the previous snapshot (a new bid in a table). */
  readonly includeAdded?: boolean;
  /**
   * How long a key stays active when the mark is not the fade (a kit `rowTone`, which does not
   * move): the same with or without reduced motion.
   */
  readonly holdMs?: number;
  /**
   * Called once per background read that changed something, with both snapshots: where a change
   * must also be told to a screen reader (a rank change), the screen announces it here.
   */
  readonly changed?: (
    keys: readonly K[],
    previous: ReadonlyMap<K, FlashValue>,
    next: ReadonlyMap<K, FlashValue>,
  ) => void;
}

export interface MarketChangeFlash<K extends string> {
  /** Keys that changed in a background read, while their flash lasts. */
  readonly active: Signal<ReadonlySet<K>>;
}

/** Keys whose value differs between two snapshots; with `includeAdded`, also the new keys. */
export function changedKeys<K extends string>(
  previous: ReadonlyMap<K, FlashValue>,
  next: ReadonlyMap<K, FlashValue>,
  includeAdded = false,
): K[] {
  const changed: K[] = [];
  for (const [key, value] of next) {
    if (previous.has(key) ? !Object.is(previous.get(key), value) : includeAdded) changed.push(key);
  }
  return changed;
}

/**
 * Tints the values that changed in a background read of a live screen, so a bid of someone else or
 * a close by the professor does not go unnoticed. Neither the first load, nor a read the person
 * caused (their own bid, a command), nor a value that came back equal flashes. The screen draws
 * `data-flash` on the element of each active key; `styles.css` fades it, or holds it still with
 * reduced motion. Call it in an injection context.
 */
export function createMarketChangeFlash<K extends string>(
  options: MarketChangeFlashOptions<K>,
): MarketChangeFlash<K> {
  const view = inject(DOCUMENT).defaultView;
  const active = signal<ReadonlySet<K>>(new Set());
  const timers = new Map<K, ReturnType<typeof setTimeout>>();
  inject(DestroyRef).onDestroy(() => timers.forEach(timer => clearTimeout(timer)));

  let previous: ReadonlyMap<K, FlashValue> | null = null;
  let previousScope: string | undefined;

  const reducedMotion = (): boolean =>
    view?.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;

  const flash = (keys: readonly K[]): void => {
    // Both durations are shorter than the fastest poll (5 s), so a flash is over before the next
    // read can bring another change of the same value.
    const duration =
      options.holdMs ?? (reducedMotion() ? CHANGE_FLASH_REDUCED_MS : CHANGE_FLASH_MS);
    active.update(current => new Set([...current, ...keys]));
    for (const key of keys) {
      clearTimeout(timers.get(key));
      timers.set(
        key,
        setTimeout(() => {
          active.update(current => new Set([...current].filter(value => value !== key)));
          timers.delete(key);
        }, duration),
      );
    }
  };

  effect(() => {
    const next = options.snapshot();
    const scope = options.scope?.();
    untracked(() => {
      if (scope !== previousScope) {
        timers.forEach(timer => clearTimeout(timer));
        timers.clear();
        active.set(new Set());
        previous = null;
        previousScope = scope;
      }
      if (next === null) return;
      const last = previous;
      previous = next;
      if (!last || !options.fromBackground()) return;
      const keys = changedKeys(last, next, options.includeAdded);
      if (keys.length === 0) return;
      flash(keys);
      options.changed?.(keys, last, next);
    });
  });

  return { active: active.asReadonly() };
}
