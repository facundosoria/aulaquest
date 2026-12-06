import { Injectable, computed, inject, signal } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';

/** Public endpoint that returns the one-line macOS VM installer command. */
export const practicalInstallCommandEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/public/assessment/launch/install-command`;

/**
 * Reads the public macOS installer command before a pairing code is requested. Nothing is asked
 * until a screen calls {@link enable} (the student is on macOS); the answer is then cached for the
 * session, since the command only changes when the team publishes a new installer. It carries the
 * active language (`lang`), so the installer speaks the language of the page; a change of language
 * reads it again.
 */
@Injectable({ providedIn: 'root' })
export class PracticalInstallCommandService {
  private readonly http = inject(HttpGenericService);
  /** Optional so a screen without i18n still reads the command; the backend then answers in English. */
  private readonly i18n = inject(I18nPort, { optional: true });
  private readonly wanted = signal(false);
  private readonly resource = this.http.textResource(() => {
    if (!this.wanted()) return undefined;
    const lang = this.i18n?.lang();
    return {
      url: practicalInstallCommandEndpoint(),
      context: skipErrorToast(),
      ...(lang ? { params: { lang } } : {}),
    };
  });

  /** The command, or null while unread, not published, or when the public endpoint is unavailable. */
  readonly command = computed(() =>
    this.resource.hasValue() ? this.resource.value().trim() || null : null,
  );

  /** Starts reading the command; repeating it is a no-op. */
  enable(): void {
    this.wanted.set(true);
  }
}
