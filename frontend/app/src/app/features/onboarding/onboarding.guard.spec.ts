import { TestBed } from '@angular/core/testing';
import { UrlTree, provideRouter } from '@angular/router';

import { TokenStoreService } from '../../core/services/token-store.service';
import { onboardingGuard } from './onboarding.guard';

function setup(
  claims: Record<string, unknown> | null,
  onboardingPending: boolean,
  termsOwed = false,
  passwordDue = false,
): void {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: TokenStoreService,
        useValue: {
          claims: (): Record<string, unknown> | null => claims,
          onboardingPending: (): boolean => onboardingPending,
          termsReacceptanceRequired: (): boolean => termsOwed,
          mustChangePassword: (): boolean => passwordDue,
        },
      },
    ],
  });
}

function run(url: string): unknown {
  return TestBed.runInInjectionContext(() => onboardingGuard({} as never, { url } as never));
}

describe('onboardingGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lets a pending onboarding through', () => {
    setup({ onb: true }, true);

    expect(run('/onboarding/github')).toBe(true);
  });

  it('sends an account that still owes the terms to them first', () => {
    setup({ onb: true }, true, true);

    const result = run('/onboarding');

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/accept-terms');
  });

  it('lets an unknown session through: the backend is the real gate', () => {
    setup(null, false);

    expect(run('/onboarding/github')).toBe(true);
  });

  it('sends a completed account to the dashboard', () => {
    setup({ onb: false }, false);

    const result = run('/onboarding/github');

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/dashboard');
  });

  it('returns a completed organization account to its scoped dashboard', () => {
    setup({ onb: false }, false);

    const result = run('/o/tup/onboarding/github');

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/o/tup/dashboard');
  });

  it('returns a completed platform account to the platform home', () => {
    setup({ onb: false }, false);

    const result = run('/platform/onboarding');

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/platform');
  });

  it('sends an account that owes the terms to them even if its onboarding is already done', () => {
    setup({ onb: false }, false, true);

    expect(String(run('/onboarding'))).toBe('/accept-terms');
  });

  it('keeps the terms inside the organization namespace', () => {
    setup({ onb: true }, true, true);

    expect(String(run('/o/tup/onboarding'))).toBe('/o/tup/accept-terms');
  });

  it('lets an unknown session through even if the terms would be owed: the backend refuses', () => {
    setup(null, true, true);

    expect(run('/onboarding')).toBe(true);
  });

  it('asks for the password change before the terms when the account owes both', () => {
    setup({ onb: true }, true, true, true);

    expect(String(run('/onboarding'))).toBe('/change-password');
  });

  it('keeps the password change inside the organization namespace', () => {
    setup({ onb: true }, true, true, true);

    expect(String(run('/o/tup/onboarding'))).toBe('/o/tup/change-password');
  });

  it('goes on to the terms once the password is changed', () => {
    setup({ onb: true }, true, true, false);

    expect(String(run('/o/tup/onboarding'))).toBe('/o/tup/accept-terms');
  });

  it('reaches the onboarding once the password and the terms are done', () => {
    setup({ onb: true }, true, false, false);

    expect(run('/o/tup/onboarding')).toBe(true);
  });

  it('keeps the OAuth callback reachable with the gates pending', () => {
    setup({ onb: true }, true, true, true);

    expect(run('/onboarding/github/callback?code=c&state=s')).toBe(true);
  });

  it('keeps the scoped OAuth callback reachable with the gates pending', () => {
    setup({ onb: true }, true, true, true);

    expect(run('/o/tup/onboarding/github/callback?code=c&state=s')).toBe(true);
  });

  it('keeps the equipment step open after the link has closed the onboarding', () => {
    setup({ onb: false }, false);

    expect(run('/onboarding/equipo')).toBe(true);
    expect(run('/o/tup/onboarding/equipo')).toBe(true);
  });

  it('takes only the exact equipment path for the equipment step', () => {
    setup({ onb: false }, false);

    expect(run('/onboarding/equipo?x=1')).toBe(true);
    // Any other path that merely starts with it is a completed account's way into the onboarding.
    expect(String(run('/onboarding/equipoX'))).toBe('/dashboard');
  });

  it('sends a pending onboarding to the wizard before the equipment step', () => {
    setup({ onb: true }, true);

    const result = run('/onboarding/equipo');

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/onboarding');
  });

  it('keeps the password and the terms ahead of the equipment step', () => {
    setup({ onb: false }, false, false, true);
    expect(String(run('/onboarding/equipo'))).toBe('/change-password');

    TestBed.resetTestingModule();
    setup({ onb: false }, false, true);
    expect(String(run('/onboarding/equipo'))).toBe('/accept-terms');
  });

  it('exempts the OAuth callback so a profile re-link can finish', () => {
    setup({ onb: false }, false);

    expect(run('/onboarding/github/callback?code=c&state=s')).toBe(true);
  });
});
