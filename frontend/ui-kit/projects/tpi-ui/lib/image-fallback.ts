import { Signal, computed, linkedSignal } from '@angular/core';

/** Image URL to draw plus the hook to call from the `<img>` `(error)` event. */
export interface ImageFallback {
  /** URL to draw, or `null` when there is none or it failed to load (draw the fallback instead). */
  readonly image: Signal<string | null>;
  /** Marks the current URL as broken. Wire it to the `<img>` `(error)` event. */
  readonly fail: () => void;
}

/**
 * Tracks whether an image URL failed to load. The failure resets whenever `src` changes, so a new
 * URL, or one that failed before and comes back after another, is tried again.
 */
export function imageFallback(src: Signal<string | null | undefined>): ImageFallback {
  const failed = linkedSignal({ source: src, computation: () => false });
  const image = computed(() => {
    const url = src();
    return url && !failed() ? url : null;
  });
  return { image, fail: () => failed.set(true) };
}
