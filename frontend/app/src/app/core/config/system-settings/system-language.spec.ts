// @vitest-environment jsdom
import '@angular/compiler';
import { ApplicationInitStatus } from '@angular/core';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { BROWSER_LANG, I18nPort, LangCode } from '../../i18n';
import { provideFakeI18n } from '../../i18n/i18n-testing';
import { DeferredI18n, provideDeferredI18n } from '../../i18n/i18n-deferred-testing';
import { LoggerService } from '../../logger/logger.service';
import { SystemLanguage } from './system-settings.models';
import { SystemSettingsService } from './system-settings.service';
import { SystemSettingsStub, createSystemSettingsStub } from './system-settings.testing';
import { provideSystemLanguage } from './system-language';

interface Setup {
  i18n: I18nPort;
  settings: SystemSettingsStub;
}

/**
 * Boots the SYS-01 initializer over a fake i18n port and a settings stub.
 * @param language SYS-01 value the backend answers
 * @param options `loaded` false starts signed out (defaults); `active` is the language restored
 * at boot, as `provideI18n()` would from `tpi.lang` or from the browser's language
 */
async function setup(
  language: SystemLanguage,
  options: { loaded?: boolean; active?: LangCode } = {},
): Promise<Setup> {
  const settings = createSystemSettingsStub({ language });
  settings.isLoaded.set(options.loaded ?? true);
  TestBed.configureTestingModule({
    providers: [
      provideFakeI18n(),
      { provide: SystemSettingsService, useValue: settings },
      provideSystemLanguage(),
    ],
  });
  const i18n = TestBed.inject(I18nPort);
  if (options.active) await i18n.setLang(options.active);
  await TestBed.inject(ApplicationInitStatus).donePromise;
  TestBed.tick();
  return { i18n, settings };
}

describe('provideSystemLanguage', () => {
  afterEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('applies SYS-01 = en once the settings load when the person has no preference', async () => {
    // GIVEN / WHEN
    const { i18n } = await setup('en');

    // THEN
    expect(i18n.lang()).toBe('en');
  });

  it('keeps Spanish when SYS-01 = es and the person has no preference', async () => {
    // GIVEN
    const { i18n } = await setup('es');
    const change = vi.spyOn(i18n, 'setLang');

    // WHEN
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('es');
    expect(change).not.toHaveBeenCalled();
  });

  it('keeps the saved preference es over SYS-01 = en', async () => {
    // GIVEN
    localStorage.setItem('tpi.lang', 'es');

    // WHEN
    const { i18n } = await setup('en', { active: 'es' });

    // THEN
    expect(i18n.lang()).toBe('es');
  });

  it('keeps the saved preference en over SYS-01 = es', async () => {
    // GIVEN
    localStorage.setItem('tpi.lang', 'en');

    // WHEN
    const { i18n } = await setup('es', { active: 'en' });

    // THEN
    expect(i18n.lang()).toBe('en');
  });

  it('ignores an unsupported language value from backend settings and keeps default', async () => {
    // GIVEN: backend returns an invalid language code
    const { i18n, settings } = await setup('es');
    const setDefaultLangSpy = vi.spyOn(i18n, 'setDefaultLang');
    const setLangSpy = vi.spyOn(i18n, 'setLang');

    // WHEN
    settings.settings.update(s => ({ ...s, language: 'fr' as unknown as SystemLanguage }));
    TestBed.tick();

    // THEN
    expect(setDefaultLangSpy).not.toHaveBeenCalledWith('fr');
    expect(setLangSpy).not.toHaveBeenCalledWith('fr');
    expect(i18n.defaultLang()).toBe('es');
  });

  it('does not save SYS-01 as the person preference', async () => {
    // GIVEN / WHEN
    await setup('en');

    // THEN
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('waits for the settings: signed out it keeps the default, then applies SYS-01 when they arrive', async () => {
    // GIVEN
    const { i18n, settings } = await setup('en', { loaded: false });
    expect(i18n.lang()).toBe('es');

    // WHEN
    settings.isLoaded.set(true);
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('en');
  });

  it('does not override a later pick when the settings reload with the same SYS-01', async () => {
    // GIVEN
    const { i18n, settings } = await setup('en');
    await i18n.selectLang('es');

    // WHEN: a reload brings a new list with the same language
    settings.settings.update(current => ({ ...current, numberLocale: 'en-US' }));
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('es');
    expect(localStorage.getItem('tpi.lang')).toBe('es');
  });

  it('does not fight the admin preview on the settings screen while SYS-01 stays the same', async () => {
    // GIVEN
    const { i18n } = await setup('es');

    // WHEN: the settings screen previews English without saving
    await i18n.setLang('en');
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('applies a saved SYS-01 to the session of whoever has no preference, without saving it', async () => {
    // GIVEN
    const { i18n, settings } = await setup('es');

    // WHEN
    await firstValueFrom(settings.update('SYS-01', 'en'));
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('leaves the preference of whoever saves SYS-01 for their next visit', async () => {
    // GIVEN: an admin who picked Spanish previews and saves English
    localStorage.setItem('tpi.lang', 'es');
    const { i18n, settings } = await setup('es', { active: 'es' });
    await i18n.setLang('en');

    // WHEN
    await firstValueFrom(settings.update('SYS-01', 'en'));
    TestBed.tick();

    // THEN: the session shows the saved language and the preference is untouched
    expect(i18n.lang()).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBe('es');
  });

  it('applies SYS-01 only once per value, without repeated language changes', async () => {
    // GIVEN
    const { i18n, settings } = await setup('es');
    const change = vi.spyOn(i18n, 'setLang');

    // WHEN
    await firstValueFrom(settings.update('SYS-01', 'en'));
    TestBed.tick();
    settings.settings.update(current => ({ ...current, numberLocale: 'en-US' }));
    TestBed.tick();
    TestBed.tick();

    // THEN
    expect(change).toHaveBeenCalledTimes(1);
    expect(change).toHaveBeenCalledWith('en');
  });

  it('applies SYS-01 over the browser language the app booted in when the person has no preference', async () => {
    // GIVEN: no stored preference; the app booted in the browser's English before signing in
    // WHEN: the settings load with SYS-01 = pt
    const { i18n } = await setup('pt', { active: 'en' });

    // THEN: the organization's language replaces the browser's, without being remembered
    expect(i18n.lang()).toBe('pt');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('keeps the saved preference over SYS-01 and still uses SYS-01 as the fallback', async () => {
    // GIVEN: the person picked English; SYS-01 is Portuguese
    localStorage.setItem('tpi.lang', 'en');

    // WHEN
    const { i18n } = await setup('pt', { active: 'en' });

    // THEN
    expect(i18n.lang()).toBe('en');
    expect(i18n.defaultLang()).toBe('pt');
  });

  it('updates the default fallback language when SYS-01 changes', async () => {
    // GIVEN
    const { i18n, settings } = await setup('es');
    expect(i18n.defaultLang()).toBe('es');

    // WHEN
    await firstValueFrom(settings.update('SYS-01', 'en'));
    TestBed.tick();

    // THEN
    expect(i18n.defaultLang()).toBe('en');
  });
});

describe('provideSystemLanguage against a human pick still loading', () => {
  let dictionaries: DeferredI18n;

  /** Boots the real i18n layer (Spanish) with the `en` and `pt` downloads held until released. */
  async function bootReal(language: SystemLanguage): Promise<Setup> {
    dictionaries = provideDeferredI18n(
      { es: { hi: 'Hola' }, en: { hi: 'Hello' }, pt: { hi: 'Ola' } },
      ['en', 'pt'],
    );
    const settings = createSystemSettingsStub({ language });
    settings.isLoaded.set(false);
    TestBed.configureTestingModule({
      providers: [
        ...dictionaries.providers,
        { provide: BROWSER_LANG, useValue: (): LangCode | null => null },
        { provide: SystemSettingsService, useValue: settings },
        provideSystemLanguage(),
      ],
    });
    await TestBed.inject(ApplicationInitStatus).donePromise;
    TestBed.tick();
    return { i18n: TestBed.inject(I18nPort), settings };
  }

  const finish = (lang: LangCode): void => dictionaries.finish(lang);

  afterEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('keeps the human pick when SYS-01 arrives while its dictionary downloads and it finishes last', async () => {
    // GIVEN: the person picked Portuguese, which is still downloading
    const { i18n, settings } = await bootReal('en');

    const pick = i18n.selectLang('pt');
    const apply = vi.spyOn(i18n, 'setLang');

    // WHEN: the settings load with SYS-01 = en, then the dictionaries arrive
    settings.isLoaded.set(true);
    TestBed.tick();
    finish('en');
    finish('pt');
    await pick;
    TestBed.tick();

    // THEN: SYS-01 stood down and the pick is the active and remembered language
    expect(apply).not.toHaveBeenCalled();
    expect(i18n.lang()).toBe('pt');
    expect(localStorage.getItem('tpi.lang')).toBe('pt');
  });

  it('keeps the human pick when its dictionary finishes before SYS-01 would have', async () => {
    // GIVEN
    const { i18n, settings } = await bootReal('en');

    const pick = i18n.selectLang('pt');

    // WHEN
    settings.isLoaded.set(true);
    TestBed.tick();
    finish('pt');
    await pick;
    finish('en');
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('pt');
    expect(localStorage.getItem('tpi.lang')).toBe('pt');
  });

  it('keeps the human pick over a SYS-01 that was already downloading when the person picked', async () => {
    // GIVEN: SYS-01 = en started first and is still downloading
    const { i18n, settings } = await bootReal('en');

    settings.isLoaded.set(true);
    TestBed.tick();

    // WHEN: the person picks Portuguese and English finishes after it
    const pick = i18n.selectLang('pt');
    finish('pt');
    await pick;
    finish('en');
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('pt');
    expect(localStorage.getItem('tpi.lang')).toBe('pt');
  });

  it('does not remember a failed pick and lets SYS-01 apply afterwards', async () => {
    // GIVEN: the person picked Portuguese while the settings were not loaded yet
    const { i18n, settings } = await bootReal('en');

    const pick = i18n.selectLang('pt');
    settings.isLoaded.set(true);
    TestBed.tick();

    // WHEN: the Portuguese dictionary fails to download
    dictionaries.fail('pt');
    await pick.catch(() => undefined);
    TestBed.tick();
    finish('en');
    await Promise.resolve();
    await Promise.resolve();
    TestBed.tick();

    // THEN: nothing was remembered and SYS-01 took over
    expect(localStorage.getItem('tpi.lang')).toBeNull();
    expect(i18n.lang()).toBe('en');
  });

  it('applies SYS-01 when there is no stored preference and no pick', async () => {
    // GIVEN
    const { i18n, settings } = await bootReal('en');

    // WHEN
    settings.isLoaded.set(true);
    TestBed.tick();
    finish('en');
    await Promise.resolve();
    await Promise.resolve();
    TestBed.tick();

    // THEN
    expect(i18n.lang()).toBe('en');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('boots in the browser language while signed out, then switches to SYS-01 when the settings load', async () => {
    // GIVEN: a browser in English, no stored preference, Portuguese held until released
    dictionaries = provideDeferredI18n(
      { es: { hi: 'Hola' }, en: { hi: 'Hello' }, pt: { hi: 'Ola' } },
      ['pt'],
    );
    const settings = createSystemSettingsStub({ language: 'pt' });
    settings.isLoaded.set(false);
    TestBed.configureTestingModule({
      providers: [
        ...dictionaries.providers,
        { provide: BROWSER_LANG, useValue: (): LangCode | null => 'en' },
        { provide: SystemSettingsService, useValue: settings },
        provideSystemLanguage(),
      ],
    });
    await TestBed.inject(ApplicationInitStatus).donePromise;
    TestBed.tick();
    const i18n = TestBed.inject(I18nPort);
    expect(i18n.lang()).toBe('en');

    // WHEN: the person signs in and SYS-01 = pt arrives
    settings.isLoaded.set(true);
    TestBed.tick();
    finish('pt');
    await Promise.resolve();
    await Promise.resolve();
    TestBed.tick();

    // THEN: the organization's language wins over the browser's, without being remembered
    expect(i18n.lang()).toBe('pt');
    expect(i18n.defaultLang()).toBe('pt');
    expect(localStorage.getItem('tpi.lang')).toBeNull();
  });

  it('logs a SYS-01 dictionary that fails to load and keeps the current language', async () => {
    // GIVEN
    const { i18n, settings } = await bootReal('en');
    const warn = vi
      .spyOn(TestBed.inject(LoggerService), 'warn')
      .mockImplementation(() => undefined);

    // WHEN: the settings load with SYS-01 = en and its dictionary fails
    settings.isLoaded.set(true);
    TestBed.tick();
    dictionaries.fail('en');
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    TestBed.tick();

    // THEN
    expect(warn).toHaveBeenCalledWith(
      'Could not apply the system language (SYS-01)',
      expect.anything(),
    );
    expect(i18n.lang()).toBe('es');
    expect(i18n.defaultLang()).toBe('es');
  });
});
