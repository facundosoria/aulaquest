import { DOCUMENT } from '@angular/common';
import { Injectable, computed, effect, inject, signal } from '@angular/core';

import { SystemSettingsService } from '../config/system-settings/system-settings.service';

/** Default fallback favicon shipped with the app bundle. */
export const DEFAULT_FAVICON_SVG = 'assets/favicon.svg';
export const DEFAULT_FAVICON_ICO = 'favicon.ico';

/**
 * Dynamically manages the browser tab favicon according to the active organization
 * platform system settings (SYS-08 organizationFavicon, with fallback to the
 * institutional assets; the logo SYS-07 never feeds the favicon).
 */
@Injectable({ providedIn: 'root' })
export class FaviconService {
  private readonly document = inject(DOCUMENT);
  private readonly settingsService = inject(SystemSettingsService);

  /** Active favicon URL currently applied to the document head. */
  private readonly _currentFavicon = signal<string>(DEFAULT_FAVICON_SVG);
  readonly currentFavicon = this._currentFavicon.asReadonly();

  /** Whether a custom organization favicon/logo is currently active. */
  readonly isCustom = computed(() => this._currentFavicon() !== DEFAULT_FAVICON_SVG);

  constructor() {
    effect(() => {
      this.applyFavicon(this.settingsService.settings().organizationFavicon);
    });
  }

  /**
   * Updates the `<link rel="icon">` and `<link rel="alternate icon">` elements in document `<head>`.
   *
   * @param iconUrl Base64 data URL, image path, or null/empty to revert to institutional defaults.
   */
  applyFavicon(iconUrl: string | null | undefined): void {
    if (!this.document?.head) return;

    const trimmed = typeof iconUrl === 'string' ? iconUrl.trim() : '';
    if (trimmed.length > 0) {
      this.setLinkIcon(trimmed);
      this._currentFavicon.set(trimmed);
    } else {
      this.resetToDefault();
      this._currentFavicon.set(DEFAULT_FAVICON_SVG);
    }
  }

  private setLinkIcon(url: string): void {
    let iconLink = this.document.querySelector<HTMLLinkElement>("link[rel='icon']");
    if (!iconLink) {
      iconLink = this.document.createElement('link');
      iconLink.rel = 'icon';
      this.document.head.appendChild(iconLink);
    }

    iconLink.href = url;
    if (url.startsWith('data:image/svg+xml')) {
      iconLink.type = 'image/svg+xml';
    } else if (url.startsWith('data:image/png')) {
      iconLink.type = 'image/png';
    } else if (url.startsWith('data:image/webp')) {
      iconLink.type = 'image/webp';
    } else if (
      url.startsWith('data:image/x-icon') ||
      url.startsWith('data:image/vnd.microsoft.icon')
    ) {
      iconLink.type = 'image/x-icon';
    } else {
      iconLink.removeAttribute('type');
    }

    // Update alternate icon if present so modern and legacy browsers stay synchronized
    const altLink = this.document.querySelector<HTMLLinkElement>("link[rel='alternate icon']");
    if (altLink) {
      altLink.href = url;
    }
  }

  private resetToDefault(): void {
    let iconLink = this.document.querySelector<HTMLLinkElement>("link[rel='icon']");
    if (!iconLink) {
      iconLink = this.document.createElement('link');
      iconLink.rel = 'icon';
      this.document.head.appendChild(iconLink);
    }
    iconLink.type = 'image/svg+xml';
    iconLink.href = DEFAULT_FAVICON_SVG;

    const altLink = this.document.querySelector<HTMLLinkElement>("link[rel='alternate icon']");
    if (altLink) {
      altLink.type = 'image/x-icon';
      altLink.href = DEFAULT_FAVICON_ICO;
    }
  }
}
