import { Injectable, signal } from '@angular/core';
import { WIDGET_ACCENT_NAMES, WidgetAccentName } from '../types';
import { readStored, writeStored } from './storage';

const STORAGE_KEY = 'generic-ui-widget-accent';
const DEFAULT_ACCENT: WidgetAccentName = 'blue';

/**
 * Manages the user-selected widget accent (`blue`, `indigo`, `violet`, `sky`, or `teal`).
 *
 * Reflects the active accent as a `data-accent` attribute on `<html>` so CSS tokens reassign
 * `--accent`, `--accent-ink`, and `--accent-soft` without touching status or course colours,
 * and persists the choice in `localStorage`. Safe to use during server-side rendering.
 *
 * @example
 * ```ts
 * private readonly widgetAccent = inject(WidgetAccentService);
 * this.widgetAccent.set('indigo');
 * ```
 */
@Injectable({ providedIn: 'root' })
export class WidgetAccentService {
  /** Active widget accent. Defaults to `'blue'` when nothing valid is stored. */
  readonly accent = signal<WidgetAccentName>(this.readAccent());

  constructor() {
    this.apply(this.accent());
  }

  /**
   * Activates `accent`, writes `data-accent` on `<html>`, and persists the preference.
   * Ignores values outside {@link WIDGET_ACCENT_NAMES}.
   * @param accent One of the five allowed widget accents.
   */
  set(accent: WidgetAccentName): void {
    if (!WIDGET_ACCENT_NAMES.includes(accent)) return;
    this.accent.set(accent);
    this.apply(accent);
    writeStored(STORAGE_KEY, accent);
  }

  /** Resets the widget accent back to the default `'blue'`. */
  reset(): void {
    this.set(DEFAULT_ACCENT);
  }

  private readAccent(): WidgetAccentName {
    const stored = readStored(STORAGE_KEY);
    return WIDGET_ACCENT_NAMES.includes(stored as WidgetAccentName)
      ? (stored as WidgetAccentName)
      : DEFAULT_ACCENT;
  }

  private apply(accent: WidgetAccentName): void {
    if (typeof document === 'undefined') return;
    document.documentElement.setAttribute('data-accent', accent);
  }
}
