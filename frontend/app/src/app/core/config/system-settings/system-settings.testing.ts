import { Provider, WritableSignal, signal } from '@angular/core';
import { Observable, of } from 'rxjs';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SYSTEM_SETTING_KEYS,
  SystemSetting,
  SystemSettingKey,
  SystemSettingValueMap,
  SystemSettings,
  TypedSystemSetting,
} from './system-settings.models';
import { SystemSettingsService } from './system-settings.service';

/** Stand-in for `SystemSettingsService` in specs: no HTTP, settings set by hand. */
export interface SystemSettingsStub extends Pick<SystemSettingsService, 'reload' | 'update'> {
  /** Writable so a spec can change the settings and check that its subject reacts. */
  settings: WritableSignal<SystemSettings>;
  /** Writable so a spec can set the versions a settings screen shows. */
  entries: WritableSignal<readonly SystemSetting[]>;
  /** Writable so a spec can show the loading and error states. */
  isLoaded: WritableSignal<boolean>;
  isLoading: WritableSignal<boolean>;
  hasLoadError: WritableSignal<boolean>;
}

/**
 * Builds a stub that answers the defaults merged with `overrides`, and `entries` as the raw
 * list. `update` applies the value to `settings` and to `entries`, answering it with the next
 * version of that key (1 when the key was not in `entries`).
 */
export function createSystemSettingsStub(
  overrides: Partial<SystemSettings> = {},
  initialEntries: readonly SystemSetting[] = [],
): SystemSettingsStub {
  const merged: SystemSettings = { ...DEFAULT_SYSTEM_SETTINGS, ...overrides };
  if (overrides.institutionalDomains && !overrides.institutionalDomain) {
    merged.institutionalDomain =
      overrides.institutionalDomains[0] ?? DEFAULT_SYSTEM_SETTINGS.institutionalDomain;
  } else if (overrides.institutionalDomain && !overrides.institutionalDomains) {
    merged.institutionalDomains = [overrides.institutionalDomain];
  }
  const settings = signal<SystemSettings>(merged);
  const entries = signal<readonly SystemSetting[]>(initialEntries);
  const fieldByKey = Object.fromEntries(
    Object.entries(SYSTEM_SETTING_KEYS).map(([field, key]) => [key, field]),
  ) as Record<SystemSettingKey, keyof SystemSettings>;

  return {
    settings,
    entries,
    isLoaded: signal(true),
    isLoading: signal(false),
    hasLoadError: signal(false),
    reload: () => undefined,
    update: <K extends SystemSettingKey>(
      key: K,
      value: SystemSettingValueMap[K],
    ): Observable<TypedSystemSetting<K>> => {
      const held = entries().find(entry => entry.key === key);
      const updated: TypedSystemSetting<K> = { key, value, version: (held?.version ?? 0) + 1 };
      settings.update(current => {
        const next = { ...current, [fieldByKey[key]]: value };
        if (key === SYSTEM_SETTING_KEYS.institutionalDomain && Array.isArray(value)) {
          next.institutionalDomains = value;
          next.institutionalDomain = value[0] ?? '';
        }
        return next;
      });
      entries.update(current =>
        held ? current.map(entry => (entry.key === key ? updated : entry)) : [...current, updated],
      );
      return of(updated);
    },
  };
}

/** Provides `createSystemSettingsStub(overrides, entries)` in place of the real service. */
export function provideSystemSettingsTesting(
  overrides: Partial<SystemSettings> = {},
  entries: readonly SystemSetting[] = [],
): Provider {
  return { provide: SystemSettingsService, useValue: createSystemSettingsStub(overrides, entries) };
}
