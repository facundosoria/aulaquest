import { signal, untracked } from '@angular/core';

/** What a probe of a photo url found. */
type PhotoState = 'ok' | 'failed';

/**
 * Which photo urls really load. Profile photos are presigned urls that expire after about an hour,
 * so an `<img>` bound straight to one ends up broken. The screen asks {@link preload} for the urls
 * it is about to draw and binds {@link srcFor}, which gives the url only once it is known to load;
 * until then, and for a failed one, it gives `undefined` and the avatar shows the initials.
 *
 * The state is keyed by url, not by account: a renewed url is a different key and is probed on its
 * own, and a late answer about an old url cannot mark the new one. Each url is probed once.
 */
export class PhotoLoadState {
  private readonly states = signal<ReadonlyMap<string, PhotoState>>(new Map());
  private readonly pending = new Set<string>();

  /**
   * @param url the photo url of an account, if it has one
   * @returns the url once it is known to load, or `undefined` while it loads, failed or is absent
   */
  srcFor(url: string | null | undefined): string | undefined {
    return url && this.states().get(url) === 'ok' ? url : undefined;
  }

  /**
   * Probes a url unless it was already probed or is being probed. Safe to call from an effect: it
   * does not read the state reactively. Without `Image` (no browser) nothing loads and every
   * avatar keeps its initials.
   * @param url the photo url of an account, if it has one
   */
  preload(url: string | null | undefined): void {
    if (!url || this.pending.has(url) || untracked(this.states).has(url)) return;
    if (typeof Image === 'undefined') return;
    this.pending.add(url);
    const done = (state: PhotoState): void => {
      this.pending.delete(url);
      this.states.update(map => new Map(map).set(url, state));
    };
    const probe = new Image();
    probe.onload = (): void => done('ok');
    probe.onerror = (): void => done('failed');
    probe.src = url;
  }
}
