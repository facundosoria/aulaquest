import { Injectable, signal } from '@angular/core';
import { PaletteName } from '../types';
import { readStored, writeStored } from './storage';

const STORAGE_KEY = 'generic-ui-palette';
const PALETTES: readonly PaletteName[] = ['electric', 'neon'];

/**
 * Manages the accent palette of the arcade appearance (`electric` or `neon`).
 *
 * Reflects the active palette as a `data-palette` attribute on `<html>` so CSS
 * tokens can switch accents, and persists the choice in `localStorage`.
 * Safe to use during server-side rendering.
 *
 * Fabio (`data-appearance="sober"`) keeps its own palette and is unaffected.
 *
 * @example
 * ```ts
 * private readonly palette = inject(PaletteService);
 * this.palette.set('neon');
 * ```
 */
@Injectable({ providedIn: 'root' })
export class PaletteService {
  /** Current palette. Defaults to `electric` when nothing is stored. */
  readonly palette = signal<PaletteName>(this.readPalette());

  constructor() {
    this.apply(this.palette());
  }

  /**
   * Sets the palette, applies it to the document and persists it.
   * @param palette The palette to activate.
   */
  set(palette: PaletteName): void {
    this.palette.set(palette);
    this.apply(palette);
    writeStored(STORAGE_KEY, palette);
  }

  private readPalette(): PaletteName {
    const stored = readStored(STORAGE_KEY);
    return PALETTES.includes(stored as PaletteName) ? (stored as PaletteName) : 'electric';
  }

  private apply(palette: PaletteName): void {
    if (typeof document === 'undefined') return;
    document.documentElement.setAttribute('data-palette', palette);
  }
}
