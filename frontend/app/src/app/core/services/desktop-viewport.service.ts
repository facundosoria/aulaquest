import { DOCUMENT, Injectable, inject, signal } from '@angular/core';

/**
 * A wide screen with a precise pointer: leaves out phones, tablets and small windows. The practical
 * challenges have their own `ViewportService` because a mouse is enough for them at any width.
 */
export const DESKTOP_MEDIA_QUERY = '(min-width: 1024px) and (pointer: fine)';

/** Tells the screens that need a computer, such as the 3D views, whether this device is one. */
@Injectable({ providedIn: 'root' })
export class DesktopViewportService {
  private readonly view = inject(DOCUMENT).defaultView;
  private readonly query =
    typeof this.view?.matchMedia === 'function' ? this.view.matchMedia(DESKTOP_MEDIA_QUERY) : null;
  private readonly desktop = signal(this.query?.matches ?? true);

  /** Follows resizes and rotations. It is `true` when the browser cannot answer the query. */
  readonly isDesktop = this.desktop.asReadonly();

  constructor() {
    this.query?.addEventListener('change', event => this.desktop.set(event.matches));
  }
}
