import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { AppearanceService, GenericInput, GenericSegmented, ThemeService } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { MascotKind } from '../../../../core/mascot/mascot.models';
import { OrganizationBrandAccentClaims } from '../../../../core/organization/organization-brand-accent';
import { OrganizationContextService } from '../../../../core/organization/organization-context.service';
import { PublicOrganization } from '../../../../core/organization/organization.models';
import { PlatformMascotComponent } from '../../../../core/ui/mascot/platform-mascot.component';
import { AuthStage } from './auth-stage';
import { AuthStageController } from './auth-stage.controller';

@Component({
  standalone: true,
  imports: [GenericInput],
  template: `
    <input id="email" type="email" />
    <generic-input
      type="password"
      label="Password"
      [revealable]="true"
      revealLabel="Show password"
      hideLabel="Hide password"
    />
  `,
})
class StepStub {}

describe('AuthStage', () => {
  let fixture: ComponentFixture<AuthStage>;
  let host: HTMLElement;
  let controller: AuthStageController;

  const mood = (): string | null =>
    host.querySelector('generic-mascot [data-mood]')?.getAttribute('data-mood') ?? null;
  const field = (id: string): HTMLInputElement =>
    id === 'password'
      ? host.querySelector<HTMLInputElement>('generic-input input')!
      : host.querySelector<HTMLInputElement>(`#${id}`)!;
  const eye = (): HTMLButtonElement => host.querySelector<HTMLButtonElement>('button.reveal')!;
  const focusIn = (el: Element): void => {
    el.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
  };
  const focusOut = (el: Element, relatedTarget: Element | null = null): void => {
    el.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget }));
    fixture.detectChanges();
  };
  async function toggleEye(): Promise<void> {
    eye().click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** `signInMascot` is what the public context of the organization says; null is no organization. */
  async function create(signInMascot: MascotKind | null = 'ROBOT'): Promise<void> {
    TestBed.configureTestingModule({
      imports: [AuthStage],
      providers: [
        provideRouter([{ path: 'step', component: StepStub }]),
        provideSpanishI18n(),
        {
          provide: OrganizationContextService,
          useValue: {
            organization: (): Partial<PublicOrganization> | null =>
              signInMascot ? { slug: 'tup', name: 'TUP', signInMascot } : null,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(AuthStage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await TestBed.inject(Router).navigateByUrl('/step');
    fixture.detectChanges();
    controller = fixture.debugElement.injector.get(AuthStageController);
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('renders the active step inside the card', async () => {
    await create();

    expect(host.querySelector('section.card #email')).not.toBeNull();
    expect(host.querySelector('generic-mascot')).not.toBeNull();
  });

  it('asks for the organization colour while it is on screen and stops when it goes away', async () => {
    await create();
    const claims = TestBed.inject(OrganizationBrandAccentClaims);
    expect(claims.active()).toBe(true);

    fixture.destroy();

    expect(claims.active()).toBe(false);
  });

  it('reserves room above the card only while there is a mascot to peek over it', async () => {
    await create('ROBOT');

    expect(host.querySelector('.rig')?.classList).toContain('has-mascot');
    expect(host.querySelector('app-platform-mascot')).not.toBeNull();
  });

  it('draws no mascot and keeps the card at the top when the organization has none', async () => {
    await create('NONE');

    expect(host.querySelector('generic-mascot')).toBeNull();
    expect(host.querySelector('app-platform-mascot')).toBeNull();
    expect(host.querySelector('.rig')?.classList).not.toContain('has-mascot');
    expect(host.querySelector('section.card #email')).not.toBeNull();
  });

  it('draws no mascot on the platform sign-in, where there is no organization', async () => {
    await create(null);

    expect(host.querySelector('generic-mascot')).toBeNull();
    expect(host.querySelector('.rig')?.classList).not.toContain('has-mascot');
  });

  it('still spins the card between steps when there is no mascot', async () => {
    vi.useFakeTimers();
    await create('NONE');

    controller.turn(() => undefined);
    fixture.detectChanges();

    expect(host.querySelector('.rig')?.classList).toContain('spin');
  });

  it('offers the language switch next to the theme and appearance ones', async () => {
    await create();

    expect(
      host.querySelector('app-auth-prefs app-language-switcher generic-select'),
    ).not.toBeNull();
  });

  it('shows the organization display name and logo on its sign-in screen', async () => {
    TestBed.configureTestingModule({
      imports: [AuthStage],
      providers: [
        provideRouter([{ path: 'o/:slug/login', component: StepStub }]),
        provideSpanishI18n(),
        {
          provide: OrganizationContextService,
          useValue: {
            organization: (): PublicOrganization => ({
              slug: 'tup',
              name: 'TUP',
              displayName: 'UTN FRC',
              logoUrl: '/assets/tup-logo.svg',
              primaryColor: null,
              accessMethods: ['PASSWORD'],
              selfRegistration: false,
            }),
          },
        },
        {
          provide: SystemSettingsService,
          useValue: createSystemSettingsStub(),
        },
      ],
    });
    fixture = TestBed.createComponent(AuthStage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await TestBed.inject(Router).navigateByUrl('/o/tup/login');
    fixture.detectChanges();

    expect(host.querySelector('.organization-brand')?.textContent).toContain('UTN FRC');
    expect(
      host.querySelector<HTMLImageElement>('.organization-brand img')?.getAttribute('src'),
    ).toBe('/assets/tup-logo.svg');
    expect(host.querySelector('.organization-brand a')?.getAttribute('href')).toBe('/o/tup/login');
  });

  it('keeps the eyes open while the typed password is hidden', async () => {
    await create();

    focusIn(field('password'));

    expect(mood()).toBe('idle');
  });

  it('looks at a hidden password when it gets the focus and follows it while it is typed', async () => {
    await create();
    const lookAt = vi.spyOn(PlatformMascotComponent.prototype, 'lookAtField');

    focusIn(field('password'));
    expect(lookAt).toHaveBeenCalledTimes(1);

    field('password').dispatchEvent(new Event('input', { bubbles: true }));
    expect(lookAt).toHaveBeenCalledTimes(2);
    expect(lookAt).toHaveBeenLastCalledWith(field('password'));
  });

  it('looks at the next field when the focus moves to it', async () => {
    await create();
    const lookAt = vi.spyOn(PlatformMascotComponent.prototype, 'lookAtField');

    focusIn(field('email'));
    focusIn(field('password'));

    expect(lookAt.mock.calls.map(([target]) => target)).toEqual([
      field('email'),
      field('password'),
    ]);
  });

  it('covers the eyes only while the password is revealed and has the focus', async () => {
    await create();
    field('password').focus();
    focusIn(field('password'));

    await toggleEye();
    expect(field('password').type).toBe('text');
    expect(mood()).toBe('shy');

    await toggleEye();
    expect(field('password').type).toBe('password');
    expect(mood()).toBe('idle');
  });

  it('keeps the eyes covered when the focus moves from the revealed field to its eye button', async () => {
    await create();
    field('password').focus();
    await toggleEye();

    focusOut(field('password'), eye());
    focusIn(eye());

    expect(mood()).toBe('shy');
  });

  it('reopens the eyes when the focus leaves a revealed password', async () => {
    await create();
    field('password').focus();
    await toggleEye();
    expect(mood()).toBe('shy');

    focusOut(field('password'), field('email'));
    focusIn(field('email'));

    expect(mood()).toBe('idle');
  });

  it('reopens the eyes when the focus leaves the page from the eye button', async () => {
    await create();
    field('password').focus();
    await toggleEye();

    focusOut(eye());

    expect(mood()).toBe('idle');
  });

  it('keeps the focus in the field when the eye button is pressed with the mouse', async () => {
    await create();

    const down = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    eye().dispatchEvent(down);

    expect(down.defaultPrevented).toBe(true);
  });

  it('does not cover its eyes for other fields', async () => {
    await create();

    field('email').dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();

    expect(mood()).toBe('idle');
  });

  it('lets a reaction of the step win over the focus', async () => {
    await create();
    field('password').focus();
    await toggleEye();

    controller.react('oops');
    fixture.detectChanges();

    expect(mood()).toBe('oops');
  });

  it('makes the mascot hang on the card while it spins', async () => {
    vi.useFakeTimers();
    await create();

    controller.turn(() => undefined);
    fixture.detectChanges();

    expect(host.querySelector('.rig')?.classList).toContain('spin');
    expect(host.querySelector('generic-mascot [data-pose]')?.getAttribute('data-pose')).toBe(
      'hang',
    );
  });

  it('focuses the first field of the new step once the spin ends', async () => {
    vi.useFakeTimers();
    await create();

    controller.turn(() => undefined);
    fixture.detectChanges();
    vi.advanceTimersByTime(1300);
    fixture.detectChanges();

    expect(document.activeElement).toBe(field('email'));
  });

  it('switches the theme and the appearance of the app', async () => {
    await create();
    const theme = TestBed.inject(ThemeService);
    const appearance = TestBed.inject(AppearanceService);
    const setTheme = vi.spyOn(theme, 'set');
    const setAppearance = vi.spyOn(appearance, 'set');
    const [themeSwitch, appearanceSwitch] = fixture.debugElement
      .queryAll(By.directive(GenericSegmented))
      .map(element => element.componentInstance as GenericSegmented);

    // A model only emits on a change, and both services keep their state between specs.
    const nextTheme = theme.theme() === 'light' ? 'dark' : 'light';
    const nextAppearance = appearance.appearance() === 'sober' ? 'arcade' : 'sober';

    themeSwitch.value.set(nextTheme);
    appearanceSwitch.value.set(nextAppearance);

    expect(setTheme).toHaveBeenCalledWith(nextTheme);
    expect(setAppearance).toHaveBeenCalledWith(nextAppearance);
  });
});
