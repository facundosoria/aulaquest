import { Injectable, InjectionToken, inject, signal } from '@angular/core';

/**
 * Media query that reports a fine (precise) pointer, typical of mice and most
 * touch-capable laptops.
 */
export const FINE_POINTER_QUERY = '(pointer: fine)';

/**
 * Media query that reports a coarse (imprecise) pointer, typical of touch-only
 * phones and tablets.
 */
export const COARSE_POINTER_QUERY = '(pointer: coarse)';

/**
 * Media query used as a width fallback when the environment does not report
 * pointer capabilities.
 */
export const DESKTOP_WIDTH_QUERY = '(min-width: 1024px)';

/**
 * Media queries that drive the desktop/mobile decision, in evaluation order.
 */
export const VIEWPORT_QUERIES = [FINE_POINTER_QUERY, COARSE_POINTER_QUERY, DESKTOP_WIDTH_QUERY];

/**
 * Time between the last resize/orientation event and the re-evaluation of the
 * device capabilities.
 */
export const DESKTOP_REFRESH_DEBOUNCE_MS = 120;

/**
 * Pointer and width capabilities of the current device.
 */
export interface PointerCapabilities {
  readonly hasFinePointer: boolean;
  readonly hasCoarsePointer: boolean;
  readonly hasDesktopWidth: boolean;
}

/**
 * Decides whether a device can host the desktop-only practical resolution
 * space.
 *
 * A coarse pointer always means mobile, even when a fine pointer is also
 * reported by hybrid devices. Without any pointer signal (unsupported or
 * unavailable media queries), the viewport width is used as a fallback.
 * @param capabilities capabilities reported by the device
 * @returns whether the device is treated as a desktop device
 */
export const resolveIsDesktop = (capabilities: PointerCapabilities): boolean => {
  if (capabilities.hasCoarsePointer) {
    return false;
  }
  if (capabilities.hasFinePointer) {
    return true;
  }
  return capabilities.hasDesktopWidth;
};

/**
 * Combined coarse-pointer signal used by the service before delegating to
 * `resolveIsDesktop`.
 *
 * The pointer media query always wins. The touch-points count only acts as a
 * fallback when the environment reports no pointer capability at all, covering
 * touch-only devices rendered by old webviews and browsers (e.g. Android/iOS
 * TV boxes) that never answer `(pointer: coarse)`.
 * @param hasFinePointer whether a fine pointer is reported
 * @param hasCoarsePointer whether a coarse pointer is reported
 * @param maxTouchPoints maximum simultaneous touch points of the display
 * @returns whether the device must be treated as coarse (mobile)
 */
export const coarsePointerFrom = (
  hasFinePointer: boolean,
  hasCoarsePointer: boolean,
  maxTouchPoints: number,
): boolean => hasCoarsePointer || (!hasFinePointer && maxTouchPoints > 0);

/**
 * Evaluates a single media query against the current window, when available.
 */
export type MatchMedia = (query: string) => MediaQueryList | null;

/**
 * Provider token for the media-query factory, so tests can substitute the
 * reported device capabilities without touching the global environment.
 */
export const MATCH_MEDIA = new InjectionToken<MatchMedia>('MATCH_MEDIA', {
  providedIn: 'root',
  factory: () => {
    if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
      return (query: string): MediaQueryList => window.matchMedia(query);
    }
    return (): null => null;
  },
});

/**
 * Provider token for the maximum simultaneous touch points reported by the
 * display, so tests can substitute the device capabilities deterministically.
 */
export const MAX_TOUCH_POINTS = new InjectionToken<number>('MAX_TOUCH_POINTS', {
  providedIn: 'root',
  factory: (): number => (typeof navigator !== 'undefined' ? (navigator.maxTouchPoints ?? 0) : 0),
});

/**
 * Exposes the current viewport as a signal so components can gate the
 * desktop-only practical resolution space. The signal reacts to pointer
 * capability changes and to debounced resize/orientation events. It defaults
 * to desktop when the viewport API is unavailable.
 */
@Injectable({ providedIn: 'root' })
export class ViewportService {
  private readonly matchMedia = inject(MATCH_MEDIA);
  private readonly maxTouchPoints = inject(MAX_TOUCH_POINTS);

  /**
   * Whether the current viewport belongs to a desktop device.
   */
  readonly isDesktop = signal(this.readCurrentIsDesktop());

  /**
   * Media query lists that must be watched for pointer capability changes.
   */
  private readonly watchedMediaQueries = VIEWPORT_QUERIES.map(query =>
    this.matchMedia(query),
  ).filter((mql): mql is MediaQueryList => mql !== null);

  private refreshTimer: number | undefined;

  constructor() {
    for (const mql of this.watchedMediaQueries) {
      mql.addEventListener('change', this.onMediaQueryChange);
    }
    if (typeof window !== 'undefined') {
      window.addEventListener('resize', this.scheduleRefresh);
      window.addEventListener('orientationchange', this.scheduleRefresh);
    }
  }

  /**
   * Re-evaluates the device capabilities when a watched media query changes.
   */
  private readonly onMediaQueryChange = (): void => {
    this.isDesktop.set(this.readCurrentIsDesktop());
  };

  /**
   * Schedules a debounced re-evaluation after a resize or orientation change,
   * so rapid events collapse into a single evaluation.
   */
  private readonly scheduleRefresh = (): void => {
    if (this.refreshTimer !== undefined) {
      clearTimeout(this.refreshTimer);
    }
    this.refreshTimer = setTimeout(() => {
      this.refreshTimer = undefined;
      this.isDesktop.set(this.readCurrentIsDesktop());
    }, DESKTOP_REFRESH_DEBOUNCE_MS);
  };

  private readCurrentIsDesktop(): boolean {
    const results = VIEWPORT_QUERIES.map(query => this.matchMedia(query));
    if (results.every(mql => mql === null)) {
      return true;
    }
    const hasFinePointer = results[0]?.matches ?? false;
    const hasCoarsePointer = results[1]?.matches ?? false;
    return resolveIsDesktop({
      hasFinePointer,
      hasCoarsePointer: coarsePointerFrom(hasFinePointer, hasCoarsePointer, this.maxTouchPoints),
      hasDesktopWidth: results[2]?.matches ?? false,
    });
  }
}
