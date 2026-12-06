import { provideHttpClient } from '@angular/common/http';
import { formatDate, formatNumber } from '@angular/common';
import { ApplicationInitStatus } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TRANSLOCO_LOADER, Translation } from '@jsverse/transloco';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, describe, expect, it } from 'vitest';

import { LangCode } from './i18n.models';
import { I18nPort } from './i18n.port';
import { BROWSER_LANG } from './lang-preference';
import { provideI18n } from './provide-i18n';

const DICTIONARIES: Record<string, Translation> = { es: { hi: 'Hola' }, en: { hi: 'Hello' } };

/** `browserLang` is the supported language the browser reports; `null` means none is supported. */
async function setup(
  failing: readonly string[] = [],
  browserLang: LangCode | null = null,
): Promise<I18nPort> {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideI18n(),
      { provide: BROWSER_LANG, useValue: (): LangCode | null => browserLang },
      {
        provide: TRANSLOCO_LOADER,
        useValue: {
          getTranslation: (lang: string): Observable<Translation> =>
            failing.includes(lang)
              ? throwError(() => new Error(`404 ${lang}`))
              : of(DICTIONARIES[lang]),
        },
      },
    ],
  });
  await TestBed.inject(ApplicationInitStatus).donePromise;
  return TestBed.inject(I18nPort);
}

describe('provideI18n initializer', () => {
  afterEach(() => {
    localStorage.clear();
    document.documentElement.lang = '';
    TestBed.resetTestingModule();
  });

  it('defaults to Spanish and sets <html lang>', async () => {
    const i18n = await setup();
    TestBed.tick();

    expect(i18n.lang()).toBe('es');
    expect(document.documentElement.lang).toBe('es-AR');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('starts in the supported language of the browser when nothing was saved', async () => {
    const i18n = await setup([], 'en');
    TestBed.tick();

    expect(i18n.lang()).toBe('en');
    expect(document.documentElement.lang).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('prefers the saved language over the one of the browser', async () => {
    localStorage.setItem('tpi.lang', 'es');
    const i18n = await setup([], 'en');
    TestBed.tick();

    expect(i18n.lang()).toBe('es');
  });

  it('restores the saved language', async () => {
    localStorage.setItem('tpi.lang', 'en');
    const i18n = await setup();
    TestBed.tick();

    expect(i18n.lang()).toBe('en');
    expect(i18n.t('hi')).toBe('Hello');
    expect(document.documentElement.lang).toBe('en');
  });

  it('persists the language the user picks afterwards', async () => {
    // GIVEN
    const i18n = await setup();
    TestBed.tick();

    // WHEN
    await i18n.selectLang('en');
    TestBed.tick();

    // THEN
    expect(localStorage.getItem('tpi.lang')).toBe('en');
    expect(document.documentElement.lang).toBe('en');
  });

  it('does not remember a language the app applies on its own, but still syncs <html lang>', async () => {
    // GIVEN
    const i18n = await setup();
    TestBed.tick();

    // WHEN
    await i18n.setLang('en');
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
    expect(document.documentElement.lang).toBe('en');
  });

  it('does not remember a pick whose dictionary fails to load', async () => {
    // GIVEN
    const i18n = await setup(['en']);
    TestBed.tick();

    // WHEN
    await i18n.selectLang('en').catch(() => undefined);
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('es');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('finishes booting when the saved dictionary fails to load, so the app never stays blank', async () => {
    localStorage.setItem('tpi.lang', 'en');

    await expect(setup(['en'])).resolves.toBeDefined();
  });

  it('registers the es-AR locale so numbers and dates follow the Spanish language', async () => {
    const i18n = await setup();
    TestBed.tick();

    expect(formatNumber(1234.5, i18n.locale(), '1.1-1')).toBe('1.234,5');
    expect(formatDate('2026-10-10T12:00:00Z', 'dd/MM/yyyy', i18n.locale(), 'UTC')).toBe(
      '10/10/2026',
    );

    await i18n.setLang('en');

    expect(formatNumber(1234.5, i18n.locale(), '1.1-1')).toBe('1,234.5');
  });
});
