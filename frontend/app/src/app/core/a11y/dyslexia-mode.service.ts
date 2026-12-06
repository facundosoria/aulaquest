import { Injectable, signal } from '@angular/core';

/** Same key the inline script of `index.html` reads, so the font is on before Angular boots. */
const STORAGE_KEY = 'tpi-dyslexia-mode';

/**
 * Dyslexia-friendly reading mode.
 *
 * While on, `<html data-dyslexia="on">` makes `styles.css` swap every font of the
 * platform for OpenDyslexic. The choice is persisted in `localStorage`.
 */
@Injectable({ providedIn: 'root' })
export class DyslexiaModeService {
  /** Whether the dyslexia font is active. */
  readonly enabled = signal(this.read());

  constructor() {
    this.apply(this.enabled());
  }

  /** Turns the mode on or off and saves the choice in this browser. */
  set(enabled: boolean): void {
    this.enabled.set(enabled);
    this.apply(enabled);
    this.write(enabled);
  }

  private apply(enabled: boolean): void {
    if (typeof document === 'undefined') return;
    const root = document.documentElement;
    if (enabled) root.setAttribute('data-dyslexia', 'on');
    else root.removeAttribute('data-dyslexia');
  }

  private read(): boolean {
    try {
      return localStorage.getItem(STORAGE_KEY) === 'on';
    } catch {
      return false;
    }
  }

  private write(enabled: boolean): void {
    try {
      if (enabled) localStorage.setItem(STORAGE_KEY, 'on');
      else localStorage.removeItem(STORAGE_KEY);
    } catch {
      /* storage blocked: the mode still applies for this session */
    }
  }
}
