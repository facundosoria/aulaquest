import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ActivatePageComponent } from './activate-page.component';

describe('ActivatePageComponent', () => {
  async function create(
    token: string | null,
    activate = vi.fn(),
  ): Promise<ComponentFixture<ActivatePageComponent>> {
    await TestBed.configureTestingModule({
      imports: [ActivatePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { activate } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(token ? { token } : {}) } },
        },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(ActivatePageComponent);
    fixture.detectChanges();
    return fixture;
  }

  const alert = (fixture: ComponentFixture<ActivatePageComponent>): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('[role="alert"]');

  it('announces right away that the link has no token, as an alert', async () => {
    const fixture = await create(null);

    expect(alert(fixture)?.textContent?.trim()).toBe('El enlace no tiene un token válido.');
  });

  it('shows nothing urgent before the person asks to activate', async () => {
    const fixture = await create('abc');

    expect(alert(fixture)).toBeNull();
  });

  it('announces a failed activation as an alert, once', async () => {
    const activate = vi.fn().mockReturnValue(throwError(() => new Error('boom')));
    const fixture = await create('abc', activate);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('generic-button')?.click();
    fixture.detectChanges();

    expect(activate).toHaveBeenCalledTimes(1);
    const alerts = (fixture.nativeElement as HTMLElement).querySelectorAll('[role="alert"]');
    expect(alerts.length).toBe(1);
    expect(alerts[0].textContent?.trim()).toBe('No pudimos activar la cuenta. Probá de nuevo.');
  });

  it('shows a spinner after a successful activation and opens the login by itself', async () => {
    vi.useFakeTimers();
    try {
      const fixture = await create('abc', vi.fn().mockReturnValue(of(undefined)));
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const host = fixture.nativeElement as HTMLElement;

      host.querySelector<HTMLElement>('generic-button')?.click();
      fixture.detectChanges();

      expect(host.querySelector('generic-spinner')).not.toBeNull();
      expect(host.textContent).toContain('Te llevamos al inicio de sesión');
      expect(host.querySelector('generic-button')).toBeNull();
      // A link stays as a way out in case the automatic redirect does not happen.
      expect(host.querySelector('a[href$="/login"]')?.textContent?.trim()).toBe('Iniciar sesión');
      expect(navigate).not.toHaveBeenCalled();

      vi.advanceTimersByTime(2000);

      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/\/login$/));
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('ActivatePageComponent in English', () => {
  async function createEnglish(token: string | null): Promise<HTMLElement> {
    await TestBed.configureTestingModule({
      imports: [ActivatePageComponent],
      providers: [
        provideRouter([]),
        provideEnglishI18n(),
        { provide: AuthService, useValue: { activate: vi.fn() } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(token ? { token } : {}) } },
        },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(ActivatePageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('writes the prompt and the button in English', async () => {
    const page = await createEnglish('abc');

    expect(page.textContent).toContain('Press the button to activate your account.');
    expect(page.textContent).toContain('Activate my account');
    expect(page.textContent).not.toContain('Activar');
  });

  it('writes the missing token error in English', async () => {
    const page = await createEnglish(null);

    expect(page.querySelector('[role="alert"]')?.textContent?.trim()).toBe(
      'The link has no valid token.',
    );
  });
});
