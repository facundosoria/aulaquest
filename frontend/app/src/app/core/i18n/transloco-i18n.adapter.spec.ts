// @vitest-environment jsdom
import '@angular/compiler';
import { computed } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { TRANSLOCO_LOADER, Translation } from '@jsverse/transloco';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Observable, Subject, of } from 'rxjs';

import { provideHttpClient } from '@angular/common/http';

import { I18nPort } from './i18n.port';
import { provideI18n } from './provide-i18n';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

const DICTIONARIES: Record<string, Translation> = {
  es: { navbar: { home: 'Inicio' }, greeting: 'Hola {{ name }}', only_es: 'Solo en español' },
  en: { navbar: { home: 'Home' }, greeting: 'Hello {{ name }}' },
  pt: { navbar: { home: 'Início' }, greeting: 'Olá {{ name }}', only_pt: 'Apenas em português' },
};

describe('TranslocoI18nAdapter (through I18nPort)', () => {
  let i18n: I18nPort;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideI18n(),
        {
          provide: TRANSLOCO_LOADER,
          useValue: {
            getTranslation: (lang: string): Observable<Translation> => of(DICTIONARIES[lang]),
          },
        },
      ],
    });
    i18n = TestBed.inject(I18nPort);
    await i18n.setLang('es');
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('starts in Spanish and exposes the supported languages', () => {
    expect(i18n.lang()).toBe('es');
    expect(i18n.availableLangs).toEqual(['es', 'en', 'pt']);
  });

  it('translates nested keys with params', () => {
    expect(i18n.t('navbar.home')).toBe('Inicio');
    expect(i18n.t('greeting', { name: 'Ana' })).toBe('Hola Ana');
  });

  it('switches language and updates reactive translations', async () => {
    const home = i18n.translate('navbar.home');
    expect(home()).toBe('Inicio');

    await i18n.setLang('en');

    expect(i18n.lang()).toBe('en');
    expect(home()).toBe('Home');
  });

  it('makes a computed that calls t() follow the language', async () => {
    const home = computed(() => i18n.t('navbar.home'));
    expect(home()).toBe('Inicio');

    await i18n.setLang('en');

    expect(home()).toBe('Home');
  });

  it('exposes the locale of the active language for numbers and dates', async () => {
    expect(i18n.locale()).toBe('es-AR');

    await i18n.setLang('en');

    expect(i18n.locale()).toBe('en');
  });

  it('falls back to the default language for keys missing in the active one', async () => {
    await i18n.setLang('en');
    expect(i18n.t('only_es')).toBe('Solo en español');
  });

  it('updates the default fallback language when setDefaultLang is called', async () => {
    expect(i18n.defaultLang()).toBe('es');
    await i18n.setDefaultLang('en');
    expect(i18n.defaultLang()).toBe('en');
  });

  it('falls back to Spanish when a key is missing in active language and in SYS-01 default language', async () => {
    await i18n.setLang('en');
    await i18n.setDefaultLang('pt');

    expect(i18n.t('only_es')).toBe('Solo en español');
    expect(i18n.has('only_es')).toBe(true);
  });

  it('falls back to SYS-01 default language before falling back to Spanish', async () => {
    await i18n.setLang('en');
    await i18n.setDefaultLang('pt');

    expect(i18n.t('only_pt')).toBe('Apenas em português');
    expect(i18n.has('only_pt')).toBe(true);
  });

  it('updates computed translations when setDefaultLang changes without changing active language', async () => {
    await i18n.setLang('en');
    const ptKey = i18n.translate('only_pt');
    expect(ptKey()).toBe('only_pt');

    await i18n.setDefaultLang('pt');

    expect(ptKey()).toBe('Apenas em português');
  });

  it('answers has() without warning about a missing key', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

    expect(i18n.has('errors.byCode.UNKNOWN_CODE')).toBe(false);
    expect(warn).not.toHaveBeenCalled();
    warn.mockRestore();
  });

  it('reports has() true for a key only the fallback language defines', async () => {
    await i18n.setLang('en');

    expect(i18n.has('only_es')).toBe(true);
    expect(i18n.has('navbar.home')).toBe(true);
  });

  it('returns the key and reports has() false for unknown keys', () => {
    expect(i18n.t('does.not.exist')).toBe('does.not.exist');
    expect(i18n.has('does.not.exist')).toBe(false);
    expect(i18n.has('navbar.home')).toBe(true);
  });
});

describe('TranslocoI18nAdapter.setLang ordering', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('keeps the latest language when an older call finishes loading last', async () => {
    // GIVEN: the English dictionary answers only after the Spanish one
    const english = new Subject<Translation>();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideI18n(),
        {
          provide: TRANSLOCO_LOADER,
          useValue: {
            getTranslation: (lang: string): Observable<Translation> =>
              lang === 'en' ? english : of(DICTIONARIES[lang]),
          },
        },
      ],
    });
    const i18n = TestBed.inject(I18nPort);
    await i18n.setLang('es');

    // WHEN: English is asked first, Spanish second, and English finishes loading last
    const first = i18n.setLang('en');
    await i18n.setLang('es');
    english.next(DICTIONARIES['en']);
    english.complete();
    await first;

    // THEN
    expect(i18n.lang()).toBe('es');
  });
});
