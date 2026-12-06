import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';

import { environment } from '../../../environments/environment';
import { DEFAULT_LANG } from '../i18n/i18n.models';

/** Text Google writes on its own button. */
export type GoogleButtonText = 'continue_with' | 'signin_with';

interface GoogleCredentialResponse {
  credential?: string;
}

interface GoogleIdApi {
  initialize(config: {
    client_id: string;
    callback: (response: GoogleCredentialResponse) => void;
  }): void;
  renderButton(parent: HTMLElement, options: Record<string, unknown>): void;
}

declare global {
  interface Window {
    google?: { accounts?: { id?: GoogleIdApi } };
  }
}

/** Address of Google's sign-in script. It is loaded from the button, never from `index.html`. */
export const GOOGLE_SCRIPT_URL = 'https://accounts.google.com/gsi/client';

/**
 * Loads Google's sign-in script on demand and draws its official button. The
 * button hands back a signed ID token (the "credential"); the backend is the
 * one that verifies it. The client id is public: it only says which
 * application the token has to be issued for.
 */
@Injectable({ providedIn: 'root' })
export class GoogleIdentityService {
  private readonly document = inject(DOCUMENT);
  private script: Promise<GoogleIdApi> | null = null;
  private readonly sizeWatchers = new WeakMap<HTMLElement, ResizeObserver>();

  /** Whether a client id is configured for this build. */
  get configured(): boolean {
    return environment.googleClientId.trim().length > 0;
  }

  /**
   * Draws Google's button inside `host`.
   *
   * @param host element that receives the button
   * @param text what Google writes on it
   * @param onCredential called with the ID token when the person picks an account
   * @param locale language Google writes its button in (the app's language code)
   */
  async render(
    host: HTMLElement,
    text: GoogleButtonText,
    onCredential: (credential: string) => void,
    locale: string = DEFAULT_LANG,
  ): Promise<void> {
    const api = await this.load();
    api.initialize({
      client_id: environment.googleClientId.trim(),
      callback: response => {
        if (response.credential) onCredential(response.credential);
      },
    });
    const draw = (): void => {
      host.replaceChildren();
      api.renderButton(host, {
        type: 'standard',
        theme: 'outline',
        size: 'large',
        text,
        locale,
        // Google's button is a fixed-width iframe: size it to the button it covers (400px at most).
        width: this.widthOf(host),
      });
    };
    draw();
    this.watchWidth(host, draw);
  }

  private widthOf(host: HTMLElement): number | undefined {
    return Math.min(400, Math.round(host.clientWidth)) || undefined;
  }

  /** The iframe does not resize by itself: draw it again when the button it covers changes width. */
  private watchWidth(host: HTMLElement, draw: () => void): void {
    this.sizeWatchers.get(host)?.disconnect();
    if (typeof ResizeObserver === 'undefined') return;
    let drawn = this.widthOf(host);
    const watcher = new ResizeObserver(() => {
      const width = this.widthOf(host);
      if (width === drawn) return;
      drawn = width;
      draw();
    });
    watcher.observe(host);
    this.sizeWatchers.set(host, watcher);
  }

  private load(): Promise<GoogleIdApi> {
    if (!this.configured) {
      return Promise.reject(new Error('Google sign-in is not configured'));
    }
    const ready = this.document.defaultView?.google?.accounts?.id;
    if (ready) return Promise.resolve(ready);
    this.script ??= new Promise<GoogleIdApi>((resolve, reject) => {
      const tag = this.document.createElement('script');
      tag.src = GOOGLE_SCRIPT_URL;
      tag.async = true;
      tag.defer = true;
      tag.onload = (): void => {
        const api = this.document.defaultView?.google?.accounts?.id;
        if (api) resolve(api);
        else reject(new Error('Google script loaded without its API'));
      };
      tag.onerror = (): void => reject(new Error('Google script could not be loaded'));
      this.document.head.appendChild(tag);
    }).catch((error: unknown): never => {
      // A failure is not cached: the next attempt tries again.
      this.script = null;
      throw error;
    });
    return this.script;
  }
}
