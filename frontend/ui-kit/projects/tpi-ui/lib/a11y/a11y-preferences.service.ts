import { DestroyRef, DOCUMENT, inject, Injectable, InjectionToken, signal } from '@angular/core';
import { readStored, writeStored } from '../theme/storage';

/** Layout density requested by the user. `default` leaves the kit's own spacing untouched. */
export type A11yDensity = 'compact' | 'default' | 'comfortable';

/** Motion preference. `system` follows the operating system's `prefers-reduced-motion`. */
export type A11yMotion = 'system' | 'reduce';

/** Colour vision mode. `colorblind` switches on the kit's `data-vision="colorblind"` palette. */
export type A11yVision = 'default' | 'colorblind';

/** User accessibility preferences handled by {@link A11yPreferencesService}. */
export interface A11yPreferences {
  /** Dyslexia-friendly text: wider letter, word and line spacing and a readable font stack. */
  readonly dyslexia: boolean;
  /** Colour vision mode. */
  readonly vision: A11yVision;
  /** Motion preference. */
  readonly motion: A11yMotion;
  /** Text scale between {@link A11Y_FONT_SCALE_MIN} and {@link A11Y_FONT_SCALE_MAX}; `1` is normal. */
  readonly fontScale: number;
  /** Layout density. */
  readonly density: A11yDensity;
}

/**
 * Minimal storage the service persists to. `localStorage` and `sessionStorage` satisfy it. The
 * service tolerates a storage that throws, so a blocked one never breaks the preferences.
 */
export interface A11yPreferencesStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

/**
 * Storage used by {@link A11yPreferencesService}. Defaults to `localStorage` guarded against
 * blocked or missing storage (private mode, sandboxed iframes, server-side rendering). Provide
 * another implementation, or `null` to disable persistence.
 */
export const A11Y_PREFERENCES_STORAGE = new InjectionToken<A11yPreferencesStorage | null>(
  'A11Y_PREFERENCES_STORAGE',
  {
    providedIn: 'root',
    factory: () => ({
      getItem: readStored,
      setItem: (key, value) => writeStored(key, value),
      removeItem: key => writeStored(key, null),
    }),
  },
);

/** Key the preferences are stored under. */
export const A11Y_PREFERENCES_STORAGE_KEY = 'generic-ui-a11y';
/** Lowest accepted text scale. */
export const A11Y_FONT_SCALE_MIN = 0.85;
/** Highest accepted text scale (WCAG 1.4.4 asks for text that can grow to 200%). */
export const A11Y_FONT_SCALE_MAX = 2;

/** Preferences applied when nothing is stored: the kit's normal look. */
export const DEFAULT_A11Y_PREFERENCES: A11yPreferences = {
  dyslexia: false,
  vision: 'default',
  motion: 'system',
  fontScale: 1,
  density: 'default',
};

const REDUCED_MOTION_QUERY = '(prefers-reduced-motion: reduce)';

function clampScale(value: unknown): number {
  const scale = typeof value === 'number' && Number.isFinite(value) ? value : 1;
  return Math.min(A11Y_FONT_SCALE_MAX, Math.max(A11Y_FONT_SCALE_MIN, scale));
}

function oneOf<T extends string>(value: unknown, allowed: readonly T[], fallback: T): T {
  return allowed.includes(value as T) ? (value as T) : fallback;
}

/** Turns anything (stored JSON, a partial patch) into a complete, valid preferences object. */
function normalize(raw: unknown, base: A11yPreferences): A11yPreferences {
  const source = (raw && typeof raw === 'object' ? raw : {}) as Partial<
    Record<keyof A11yPreferences, unknown>
  >;
  return {
    dyslexia: typeof source.dyslexia === 'boolean' ? source.dyslexia : base.dyslexia,
    vision: oneOf(source.vision ?? base.vision, ['default', 'colorblind'], base.vision),
    motion: oneOf(source.motion ?? base.motion, ['system', 'reduce'], base.motion),
    fontScale: clampScale(source.fontScale ?? base.fontScale),
    density: oneOf(
      source.density ?? base.density,
      ['compact', 'default', 'comfortable'],
      base.density,
    ),
  };
}

/**
 * Keeps the user's accessibility preferences: dyslexia-friendly text, colour vision mode, motion,
 * text scale and density.
 *
 * Preferences are a signal. Every change is applied to `<html>` and persisted through
 * {@link A11Y_PREFERENCES_STORAGE}. Values at their default remove their attribute, so a user who
 * never touches a setting sees the kit unchanged, and `motion: 'system'` keeps honouring the
 * operating system's `prefers-reduced-motion`. Safe to use during server-side rendering and with
 * blocked storage. It makes no HTTP calls.
 *
 * Applied to `<html>`:
 *
 * | Preference  | Output                                                         |
 * | ----------- | -------------------------------------------------------------- |
 * | `dyslexia`  | `data-a11y-dyslexia="true"`                                    |
 * | `vision`    | `data-vision="colorblind"` (the kit's existing palette hook)   |
 * | `motion`    | `data-a11y-motion="reduce"`                                    |
 * | `fontScale` | `--tpi-font-scale` custom property (only when not `1`)         |
 * | `density`   | `data-a11y-density="compact"` or `"comfortable"`               |
 *
 * @example
 * ```ts
 * private readonly a11y = inject(A11yPreferencesService);
 * this.a11y.update({ dyslexia: true, fontScale: 1.25 });
 * this.a11y.preferences().fontScale; // 1.25
 * ```
 */
@Injectable({ providedIn: 'root' })
export class A11yPreferencesService {
  private readonly document = inject(DOCUMENT);
  private readonly storage = inject(A11Y_PREFERENCES_STORAGE);
  private readonly state = signal<A11yPreferences>(this.read());
  private readonly systemReduced = signal(false);

  /** Current preferences. */
  readonly preferences = this.state.asReadonly();

  /**
   * Whether motion should be reduced: the user asked for it, or the operating system did.
   * Use it for motion that CSS cannot switch off, such as scripted scrolling.
   */
  readonly reducedMotion = (): boolean => this.state().motion === 'reduce' || this.systemReduced();

  constructor() {
    this.apply(this.state());
    this.watchSystemMotion();
  }

  /**
   * Merges `patch` into the current preferences, applies and persists the result. Invalid values
   * fall back to the current ones and the text scale is clamped.
   */
  update(patch: Partial<A11yPreferences>): void {
    this.commit(normalize({ ...this.state(), ...patch }, this.state()));
  }

  /** Restores the defaults and clears the stored preferences. */
  reset(): void {
    this.state.set(DEFAULT_A11Y_PREFERENCES);
    this.apply(DEFAULT_A11Y_PREFERENCES);
    try {
      this.storage?.removeItem(A11Y_PREFERENCES_STORAGE_KEY);
    } catch {
      // Persistence is best effort.
    }
  }

  private commit(next: A11yPreferences): void {
    this.state.set(next);
    this.apply(next);
    try {
      this.storage?.setItem(A11Y_PREFERENCES_STORAGE_KEY, JSON.stringify(next));
    } catch {
      // Persistence is best effort: the preference still applies for this session.
    }
  }

  private read(): A11yPreferences {
    try {
      const stored = this.storage?.getItem(A11Y_PREFERENCES_STORAGE_KEY);
      if (stored) return normalize(JSON.parse(stored), DEFAULT_A11Y_PREFERENCES);
    } catch {
      // Unavailable storage or corrupt JSON: use the defaults.
    }
    return DEFAULT_A11Y_PREFERENCES;
  }

  private apply(preferences: A11yPreferences): void {
    const root = this.document?.documentElement;
    if (!root) return;
    const toggle = (name: string, value: string | null) =>
      value === null ? root.removeAttribute(name) : root.setAttribute(name, value);
    toggle('data-a11y-dyslexia', preferences.dyslexia ? 'true' : null);
    toggle('data-vision', preferences.vision === 'colorblind' ? 'colorblind' : null);
    toggle('data-a11y-motion', preferences.motion === 'reduce' ? 'reduce' : null);
    toggle('data-a11y-density', preferences.density === 'default' ? null : preferences.density);
    if (preferences.fontScale === 1) root.style.removeProperty('--tpi-font-scale');
    else root.style.setProperty('--tpi-font-scale', String(preferences.fontScale));
  }

  private watchSystemMotion(): void {
    const query = this.document?.defaultView?.matchMedia?.(REDUCED_MOTION_QUERY);
    if (!query) return;
    this.systemReduced.set(query.matches);
    const listener = (event: MediaQueryListEvent) => this.systemReduced.set(event.matches);
    query.addEventListener?.('change', listener);
    inject(DestroyRef).onDestroy(() => query.removeEventListener?.('change', listener));
  }
}
