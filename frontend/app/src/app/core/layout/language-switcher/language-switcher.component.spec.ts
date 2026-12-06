import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../i18n';
import { provideFakeI18n } from '../../i18n/i18n-testing';
import { LoggerService } from '../../logger/logger.service';
import { LanguageSwitcherComponent } from './language-switcher.component';

describe('LanguageSwitcherComponent', () => {
  let fixture: ComponentFixture<LanguageSwitcherComponent>;
  let i18n: I18nPort;

  function getSelect(): HTMLSelectElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLSelectElement>('select')!;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LanguageSwitcherComponent],
      providers: [
        provideFakeI18n({
          'navbar.language': 'Idioma',
          'navbar.languages.es': 'Español',
          'navbar.languages.en': 'Inglés',
          'navbar.languages.pt': 'Portugués',
        }),
      ],
    });
    fixture = TestBed.createComponent(LanguageSwitcherComponent);
    i18n = TestBed.inject(I18nPort);
    fixture.detectChanges();
  });

  afterEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('names each language in full, in the active language, with the active one selected', () => {
    const labels = Array.from(getSelect().options).map(option => option.textContent?.trim());

    expect(labels).toEqual(['Español', 'Inglés', 'Portugués']);
    expect(getSelect().value).toBe('es');
  });

  it('names the select itself instead of a wrapping group', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(getSelect().getAttribute('aria-label')).toBe('Idioma');
    expect(host.querySelector('[role="group"]')).toBeNull();
  });

  it('changes the application language when the user picks another one', async () => {
    getSelect().value = 'en';
    getSelect().dispatchEvent(new Event('change'));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(i18n.lang()).toBe('en');
    expect(getSelect().value).toBe('en');
  });

  it('remembers the picked language as the person preference', async () => {
    // GIVEN
    const select = vi.spyOn(i18n, 'selectLang');

    // WHEN
    getSelect().value = 'en';
    getSelect().dispatchEvent(new Event('change'));
    await fixture.whenStable();

    // THEN
    expect(select).toHaveBeenCalledWith('en');
    expect(localStorage.getItem('tpi.lang')).toBe('en');
  });

  it('keeps the current language and logs when the picked dictionary fails to load', async () => {
    // GIVEN
    const logger = TestBed.inject(LoggerService);
    const error = vi.spyOn(logger, 'error').mockImplementation(() => undefined);
    vi.spyOn(i18n, 'selectLang').mockRejectedValue(new Error('404 en'));

    // WHEN
    getSelect().value = 'en';
    getSelect().dispatchEvent(new Event('change'));
    await fixture.whenStable();

    // THEN: no unhandled rejection, the language stays and the failure is logged
    expect(i18n.lang()).toBe('es');
    expect(error).toHaveBeenCalledTimes(1);
  });
});
