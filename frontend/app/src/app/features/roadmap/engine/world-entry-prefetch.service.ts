import { Injectable } from '@angular/core';

/**
 * Animation rigs Adventure Mode needs as soon as it opens: the running takes of the loading screen
 * and the idle/general ones of the world's character. They are plain static files of the app, so
 * they are warmed with `fetch` and left in the HTTP cache — no three.js loader, no parse, and no
 * cache of `AssetCacheService` is shared across pages.
 *
 * The page still loads them itself: this only removes the wait from the critical path.
 */
const PREFETCH_URLS: readonly string[] = [
  '/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb',
  '/assets/roadmap/world/characters/Rig_Medium_General.glb',
];

/**
 * Warms the heavy static files of Adventure Mode while the student is on the worlds hub, so the
 * 3D world and its loading screen do not start from a cold cache. It runs once per session and a
 * failure is silent: prefetching is never a reason to break the navigation that asked for it.
 */
@Injectable({ providedIn: 'root' })
export class WorldEntryPrefetch {
  private warmed = false;

  /** Starts the warm-up. Repeated calls (several entry points) do nothing. */
  warm(): void {
    if (this.warmed) return;
    this.warmed = true;
    for (const url of PREFETCH_URLS) void this.warmOne(url);
  }

  private async warmOne(url: string): Promise<void> {
    try {
      const response = await fetch(url);
      if (!response.ok) return;
      // The body must be consumed for the browser to keep the file: the bytes are the point.
      await response.arrayBuffer();
    } catch {
      // Offline, a cancelled navigation or a 404: the page will ask for the file itself.
    }
  }
}
