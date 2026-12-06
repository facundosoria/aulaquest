import { Provider, Signal, WritableSignal, computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import {
  LanguageCatalogService,
  LanguageCatalogState,
  UnavailableLanguage,
} from './language-catalog.service';
import { JAVA_LANGUAGE, LanguageDescriptor, languageDefinition } from './language-registry';
import { TechnologyOption } from './technology-selection.models';

export interface FakeLanguageCatalogOptions {
  readonly state?: LanguageCatalogState;
  readonly unavailable?: readonly UnavailableLanguage[];
  /** Selector entries; defaults to one available backend option per language. */
  readonly options?: readonly TechnologyOption[];
}

/** What `provideFakeLanguageCatalog` registers: the service surface plus signals a spec can drive. */
export interface FakeLanguageCatalog {
  readonly languages: WritableSignal<readonly LanguageDescriptor[]>;
  readonly unavailable: WritableSignal<readonly UnavailableLanguage[]>;
  readonly state: WritableSignal<LanguageCatalogState>;
  readonly options: WritableSignal<readonly TechnologyOption[]>;
  /** How many times a consumer asked for a retry. */
  readonly reloads: Signal<number>;
}

/** Ready catalog with Java only; tests expose other enabled, unavailable or failed catalogs explicitly. */
export function provideFakeLanguageCatalog(
  entries: readonly LanguageDescriptor[] = [JAVA_LANGUAGE],
  options: FakeLanguageCatalogOptions = {},
): Provider {
  const languages = signal(entries);
  const unavailable = signal(options.unavailable ?? []);
  const state = signal<LanguageCatalogState>(options.state ?? 'ready');
  const reloads = signal(0);
  const selectorOptions = signal<readonly TechnologyOption[]>(
    options.options ??
      entries.map(entry => ({
        id: entry.code.toLowerCase(),
        name: entry.name,
        language: entry.code,
        kind: 'backend' as const,
        available: true,
        reason: null,
        combinations: [],
      })),
  );
  return {
    provide: LanguageCatalogService,
    useValue: {
      languages,
      options: selectorOptions,
      unavailable,
      state,
      reloads: reloads.asReadonly(),
      ready: computed(() => state() === 'ready'),
      failed: computed(() => state() === 'error'),
      loading: computed(() => state() === 'loading'),
      reload: () => reloads.update(count => count + 1),
      descriptor: (code: string) => languages().find(entry => entry.code === code),
      definition: (code: string) =>
        languageDefinition(
          code,
          languages().find(entry => entry.code === code),
        ),
    },
  };
}

/**
 * An available catalog entry for a language whose `challenge_types` publish the given types as
 * accepted (no frontend, no persistence), the way the backend describes a language.
 */
export function publishingOption(
  code: string,
  name: string,
  challengeTypes: readonly string[],
): TechnologyOption {
  return {
    id: code.toLowerCase(),
    name,
    language: code,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: challengeTypes.map(challengeType => ({
      challengeType,
      frontendKind: 'none',
      persistenceKind: 'none',
      available: true,
      reason: null,
    })),
  };
}

/** The fake registered by `provideFakeLanguageCatalog`, typed for the signals a spec drives. */
export function fakeLanguageCatalog(): FakeLanguageCatalog {
  return TestBed.inject(LanguageCatalogService) as unknown as FakeLanguageCatalog;
}
