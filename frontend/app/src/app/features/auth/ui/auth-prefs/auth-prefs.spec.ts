import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { AppearanceService, ThemeService } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n/i18n.port';
import { provideSpanishI18n, provideSwitchableI18n } from '../../../../core/i18n/i18n-testing';
import { AuthPrefs } from './auth-prefs';

describe('AuthPrefs', () => {
  const render = (): HTMLElement => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(AuthPrefs);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  /** The option of a switch that is not selected yet: clicking it is a change, whatever state the singleton services kept from other specs. */
  const unselectedOption = (root: HTMLElement, switchIndex: number): HTMLButtonElement =>
    root
      .querySelectorAll('generic-segmented')
      [switchIndex].querySelector<HTMLButtonElement>('button[aria-pressed="false"]')!;

  it('render_beforeSigningIn_showsLabelledGroupWithTwoOptionsPerSwitch', () => {
    // GIVEN
    const root = render();

    // WHEN
    const switches = root.querySelectorAll('generic-segmented');

    // THEN
    expect(root.getAttribute('role')).toBe('group');
    expect(root.getAttribute('aria-label')).toBeTruthy();
    expect(switches.length).toBe(2);
    switches.forEach(item => expect(item.querySelectorAll('button').length).toBe(2));
  });

  it('render_beforeSigningIn_offersTheLanguageSwitch', () => {
    // GIVEN
    const root = render();

    // THEN
    expect(root.querySelector('app-language-switcher generic-select')).not.toBeNull();
  });

  it('render_whenLanguageChanges_labelsTheGroupAsPreferencesInThatLanguage', async () => {
    // GIVEN
    TestBed.configureTestingModule({ providers: [provideSwitchableI18n()] });
    const fixture = TestBed.createComponent(AuthPrefs);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    // THEN
    expect(root.getAttribute('aria-label')).toBe('Preferencias');

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    // THEN
    expect(root.getAttribute('aria-label')).toBe('Preferences');
  });

  it('setTheme_whenUnselectedOptionClicked_updatesAppTheme', () => {
    // GIVEN
    const root = render();
    const theme = TestBed.inject(ThemeService);
    const setTheme = vi.spyOn(theme, 'set');
    const next = theme.theme() === 'light' ? 'dark' : 'light';

    // WHEN
    unselectedOption(root, 0).click();

    // THEN
    expect(setTheme).toHaveBeenCalledWith(next);
  });

  it('setAppearance_whenUnselectedOptionClicked_updatesAppAppearance', () => {
    // GIVEN
    const root = render();
    const appearance = TestBed.inject(AppearanceService);
    const setAppearance = vi.spyOn(appearance, 'set');
    const next = appearance.appearance() === 'sober' ? 'arcade' : 'sober';

    // WHEN
    unselectedOption(root, 1).click();

    // THEN
    expect(setAppearance).toHaveBeenCalledWith(next);
  });
});
