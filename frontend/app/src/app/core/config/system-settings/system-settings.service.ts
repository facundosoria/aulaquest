import { Injectable, Signal, computed, inject } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../http';
import { TokenStoreService } from '../../services/token-store.service';
import {
  SystemSetting,
  SystemSettingKey,
  SystemSettingValueMap,
  SystemSettings,
  TypedSystemSetting,
  toSystemSettings,
} from './system-settings.models';

/** Endpoint of the system settings owned by the Backoffice (HU19). */
export const SYSTEM_SETTINGS_ENDPOINT = '/backoffice/system-settings';

/**
 * Active system settings (SYS-01..07) for the whole front.
 *
 * The settings load once the user is signed in and stay in memory; nothing has to
 * start them at bootstrap. Until they arrive, or if the request fails, `settings()`
 * answers the defaults, so a consumer such as a format pipe never waits nor breaks.
 */
@Injectable({ providedIn: 'root' })
export class SystemSettingsService {
  private readonly httpService = inject(HttpGenericService);
  private readonly tokenStore = inject(TokenStoreService);

  // Settings belong to an organization: a platform account has none and the Gateway answers 404,
  // so it keeps the defaults without asking. The request is an object, not the bare URL, so a
  // change of organization asks again instead of keeping the settings of the previous one. It is
  // a background read: a failure only keeps the defaults (the settings screen shows
  // `hasLoadError` itself), so it is never toasted.
  private readonly settingsResource = this.httpService.resource<SystemSetting[]>(() =>
    this.tokenStore.isAuthenticated() && this.tokenStore.organizationId()
      ? { url: SYSTEM_SETTINGS_ENDPOINT, context: skipErrorToast() }
      : undefined,
  );

  /**
   * Raw list as the backend returned it, for the settings screen (it needs each version).
   * Signed out, the request goes idle and the resource drops its value, so this is empty.
   */
  readonly entries: Signal<readonly SystemSetting[]> = computed(() =>
    this.settingsResource.hasValue() ? (this.settingsResource.value() ?? []) : [],
  );

  /** Typed settings, with the default of every key that has not arrived or is invalid. */
  readonly settings: Signal<SystemSettings> = computed(() => toSystemSettings(this.entries()));

  /** Whether the settings came from the backend (false while they are the defaults). */
  readonly isLoaded: Signal<boolean> = computed(() => this.settingsResource.hasValue());

  /** Whether the settings are being fetched (first load or reload). */
  readonly isLoading: Signal<boolean> = computed(() => this.settingsResource.isLoading());

  /** Whether the last fetch failed; `settings()` keeps answering the defaults meanwhile. */
  readonly hasLoadError: Signal<boolean> = computed(
    () => this.settingsResource.status() === 'error',
  );

  /** Fetches the settings again, e.g. after another tab changed them. */
  reload(): void {
    this.settingsResource.reload();
  }

  /**
   * Saves a new value for one setting (ADMIN only) and, when it succeeds, applies it
   * to `settings()` right away, so every screen picks the change up without reloading.
   * The settings page shows a failure next to its field, so no global toast or banner.
   *
   * @param key setting identifier, e.g. "SYS-03"
   * @param value new value; its type depends on the key
   * @returns the setting with its new version, its value typed by the key
   */
  update<K extends SystemSettingKey>(
    key: K,
    value: SystemSettingValueMap[K],
  ): Observable<TypedSystemSetting<K>> {
    return this.httpService
      .put<TypedSystemSetting<K>, { value: SystemSettingValueMap[K] }>(
        `${SYSTEM_SETTINGS_ENDPOINT}/${encodeURIComponent(key)}`,
        { value },
        { context: skipErrorToast() },
      )
      .pipe(tap(updated => this.replaceEntry(updated)));
  }

  /**
   * Puts the saved setting in the list. An answer older than the version already held is
   * dropped, so two updates that resolve out of order never bring an old value back.
   * While the list has not arrived (loading or failed) the whole list is fetched again
   * instead: setting a one-item list would cancel the load and hide the other keys.
   */
  private replaceEntry(updated: SystemSetting): void {
    if (!this.settingsResource.hasValue()) {
      this.settingsResource.reload();
      return;
    }
    const current = this.entries();
    const held = current.find(entry => entry.key === updated.key);
    if (held && updated.version < held.version) return;
    const next = held
      ? current.map(entry => (entry.key === updated.key ? updated : entry))
      : [...current, updated];
    this.settingsResource.set(next);
  }
}
