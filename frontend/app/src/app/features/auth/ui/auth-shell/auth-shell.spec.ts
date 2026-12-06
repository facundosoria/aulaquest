import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OrganizationBrandAccentClaims } from '../../../../core/organization/organization-brand-accent';
import { AuthShell } from './auth-shell';

@Component({
  imports: [AuthShell],
  template: `
    <app-auth-shell title="Activate account" subtitle="Last step">
      <p class="body">Form</p>
    </app-auth-shell>
  `,
})
class Host {}

describe('AuthShell', () => {
  const render = (): HTMLElement => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('render_whileOnScreen_asksForTheOrganizationColourAndStopsWhenDestroyed', () => {
    // GIVEN
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(Host);
    const claims = TestBed.inject(OrganizationBrandAccentClaims);

    // WHEN
    fixture.detectChanges();
    const whileShown = claims.active();
    fixture.destroy();

    // THEN
    expect(whileShown).toBe(true);
    expect(claims.active()).toBe(false);
  });

  it('render_whenTitleAndSubtitleGiven_showsBoth', () => {
    // GIVEN
    const root = render();

    // WHEN
    const title = root.querySelector('generic-title')?.textContent;

    // THEN
    expect(title).toContain('Activate account');
    expect(root.textContent).toContain('Last step');
  });

  it('render_whenContentProjected_placesItInsideCard', () => {
    // GIVEN
    const root = render();

    // WHEN
    const body = root.querySelector('.card .body');

    // THEN
    expect(body?.textContent).toContain('Form');
  });

  it('render_beforeSigningIn_includesThemeAndAppearanceSwitches', () => {
    // GIVEN
    const root = render();

    // WHEN
    const prefs = root.querySelector('app-auth-prefs');

    // THEN
    expect(prefs?.querySelectorAll('generic-segmented').length).toBe(2);
  });

  it('render_beforeSigningIn_includesTheLanguageSwitch', () => {
    // GIVEN
    const root = render();

    // WHEN
    const prefs = root.querySelector('app-auth-prefs');

    // THEN
    expect(prefs?.querySelector('app-language-switcher generic-select')).not.toBeNull();
  });
});
