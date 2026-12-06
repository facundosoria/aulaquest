import { Injectable, signal } from '@angular/core';
import { AppearanceName } from '../types';
import { readStored, writeStored } from './storage';

const STORAGE_KEY = 'generic-ui-appearance';
const ARCADE_FONTS_LINK_ID = 'tpi-arcade-fonts';

/**
 * Google Fonts stylesheet with the families every appearance needs (Inter and
 * IBM Plex Mono). Consumers add it as a `<link rel="stylesheet">` in `index.html`.
 *
 * Keep in sync: the same URL is written by hand in the README "Fuentes" snippet
 * and in `projects/showcase/src/index.html`, because `index.html` can't import it.
 */
export const TPI_BASE_FONTS_URL =
  'https://fonts.googleapis.com/css2?family=IBM+Plex+Mono:wght@400;600&family=Inter:wght@400;500;600;700&display=swap';

/**
 * Google Fonts stylesheet with the arcade-only families (Chakra Petch and
 * Press Start 2P). `AppearanceService` injects it only while the appearance is
 * `arcade`, so sober never downloads it.
 *
 * Keep in sync: the README inline script and `projects/showcase/src/index.html`
 * repeat this URL by hand.
 */
export const TPI_ARCADE_FONTS_URL =
  'https://fonts.googleapis.com/css2?family=Chakra+Petch:wght@400;500;600;700&family=Press+Start+2P&display=swap';

/**
 * Manages the visual appearance of the UI kit (`arcade` or `sober`).
 *
 * Reflects the active appearance as a `data-appearance` attribute on `<html>`
 * so CSS tokens can switch styles, and persists the choice in `localStorage`.
 * In `arcade` it also ensures the arcade fonts stylesheet (`TPI_ARCADE_FONTS_URL`)
 * is present in `<head>`. Safe to use during server-side rendering.
 *
 * @example
 * ```ts
 * private readonly appearance = inject(AppearanceService);
 * this.appearance.toggle();
 * ```
 */
@Injectable({ providedIn: 'root' })
export class AppearanceService {
  /** Current appearance. Defaults to `arcade` when nothing is stored. */
  readonly appearance = signal<AppearanceName>(this.readAppearance());

  constructor() {
    this.apply(this.appearance());
  }

  /**
   * Sets the appearance, applies it to the document and persists it.
   * @param appearance The appearance to activate.
   */
  set(appearance: AppearanceName): void {
    this.appearance.set(appearance);
    this.apply(appearance);
    writeStored(STORAGE_KEY, appearance);
  }

  /** Switches between `arcade` and `sober`. */
  toggle(): void {
    this.set(this.appearance() === 'arcade' ? 'sober' : 'arcade');
  }

  private readAppearance(): AppearanceName {
    const stored = readStored(STORAGE_KEY);
    return stored === 'arcade' || stored === 'sober' ? stored : 'arcade';
  }

  private apply(appearance: AppearanceName): void {
    if (typeof document === 'undefined') return;
    document.documentElement.setAttribute('data-appearance', appearance);
    // Not removed on sober: already-downloaded fonts stay cached, so removal gains nothing.
    if (appearance === 'arcade' && !document.getElementById(ARCADE_FONTS_LINK_ID)) {
      const link = document.createElement('link');
      link.id = ARCADE_FONTS_LINK_ID;
      link.rel = 'stylesheet';
      link.href = TPI_ARCADE_FONTS_URL;
      document.head.appendChild(link);
    }
  }
}
