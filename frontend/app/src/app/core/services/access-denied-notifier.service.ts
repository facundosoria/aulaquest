import { inject, Injectable } from '@angular/core';

import { I18nPort } from '../i18n';
import { ToastService } from './toast.service';

/** The router can try the same denial more than once in one navigation: say it once. */
const DENIED_TOAST_DEDUPE_MS = 2_000;
const NO_ACCESS_KEY = 'guards.noAccessToScreen';

/**
 * Tells the person, once per burst, that the screen they tried to open is not theirs.
 * Lives in the injector (not in module state) so each app instance, and each test, has its own clock.
 */
@Injectable({ providedIn: 'root' })
export class AccessDeniedNotifierService {
  private readonly toast = inject(ToastService);
  // Optional: without the i18n layer, or while the dictionary loads, the toast is skipped.
  private readonly i18n = inject(I18nPort, { optional: true });
  private lastToastAt: number | null = null;

  notify(): void {
    const now = Date.now();
    if (!this.i18n?.has(NO_ACCESS_KEY)) return;
    if (this.lastToastAt !== null && now - this.lastToastAt <= DENIED_TOAST_DEDUPE_MS) return;
    this.lastToastAt = now;
    this.toast.info(this.i18n.t(NO_ACCESS_KEY));
  }
}
