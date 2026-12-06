import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { vi } from 'vitest';

import { ThemeService } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { AccountPreferencesComponent } from './account-preferences.component';

describe('AccountPreferencesComponent', () => {
  let fixture: ComponentFixture<AccountPreferencesComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [AccountPreferencesComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(AccountPreferencesComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  const segmentButtons = (index: number): HTMLButtonElement[] =>
    Array.from(host.querySelectorAll('generic-segmented')[index].querySelectorAll('button'));

  it('offers the appearance and the theme switches, the language and the palette link', () => {
    expect(host.querySelectorAll('generic-segmented').length).toBe(2);
    expect(segmentButtons(0).map(button => button.textContent?.trim())).toEqual([
      'Arcade',
      'Sobrio',
    ]);
    expect(segmentButtons(1).map(button => button.textContent?.trim())).toEqual([
      'Oscuro',
      'Claro',
    ]);
    expect(host.querySelector('app-language-switcher')).not.toBeNull();
    expect(host.querySelector('a.pref-link')?.getAttribute('href')).toBe('/profile?tab=appearance');
  });

  it('switches between the light and the dark theme', () => {
    const theme = TestBed.inject(ThemeService);
    theme.set('dark');
    fixture.detectChanges();
    const [dark, light] = segmentButtons(1);
    expect(dark.getAttribute('aria-pressed')).toBe('true');

    light.click();
    fixture.detectChanges();

    expect(theme.theme()).toBe('light');
    expect(light.getAttribute('aria-pressed')).toBe('true');

    dark.click();
    fixture.detectChanges();
    expect(theme.theme()).toBe('dark');
  });

  it('leaves the color blind and dyslexia modes to the profile', () => {
    expect(host.querySelector('generic-switch')).toBeNull();
    expect(host.textContent).not.toContain('daltonismo');
    expect(host.textContent).not.toContain('dislexia');
  });

  it('tells its menu to close when the palette link is followed', () => {
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    let navigated = false;
    fixture.componentInstance.navigated.subscribe(() => (navigated = true));

    host.querySelector<HTMLAnchorElement>('a.pref-link')?.click();

    expect(navigated).toBe(true);
  });
});
