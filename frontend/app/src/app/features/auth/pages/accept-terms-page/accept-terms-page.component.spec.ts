import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { SafeResource } from '../../../../core/http';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { TermsService } from '../../data-access/terms.service';
import { AcceptTermsPageComponent } from './accept-terms-page.component';

const CURRENT_TERMS: TermsOfServiceDocument = {
  versionCode: 'v3',
  effectiveFrom: '2026-01-01T00:00:00Z',
  enforcementDate: '2026-02-01T00:00:00Z',
  changeSummary: 'Resumen de cambios.',
  sections: {
    STUDENT: 'Texto vigente para estudiantes.',
    PROFESSOR: 'Texto vigente para profesores.',
    GESTOR: 'Texto vigente para gestores.',
    ADMIN: 'Texto vigente para administradores.',
  },
  upcoming: null,
};

interface HistoryEvent {
  eventType: 'ACCEPTED' | 'REVOKED';
  versionCode: string;
  occurredAt: string;
}

function stubTermsService(
  history: HistoryEvent[] = [
    { eventType: 'ACCEPTED', versionCode: 'v2', occurredAt: '2026-01-01T00:00:00Z' },
  ],
  historyError?: Error,
  termsError?: Error,
): TermsService {
  const resource = {
    value: (): TermsOfServiceDocument | undefined => (termsError ? undefined : CURRENT_TERMS),
    isLoading: (): boolean => false,
    error: (): unknown => termsError,
    reload: vi.fn(() => true),
  };
  const historyResource = {
    value: (): {
      content: HistoryEvent[];
    } => {
      if (historyError) throw historyError;
      return { content: history };
    },
    isLoading: (): boolean => false,
    error: (): unknown => historyError,
  };
  return {
    currentTermsResource: (): SafeResource<TermsOfServiceDocument> =>
      resource as unknown as SafeResource<TermsOfServiceDocument>,
    acceptTerms: vi.fn(() => of(undefined)),
    rejectTerms: vi.fn(() => of(undefined)),
    acceptedTermsHistoryResource: vi.fn(() => historyResource),
  } as unknown as TermsService;
}

describe('AcceptTermsPageComponent', () => {
  let fixture: ComponentFixture<AcceptTermsPageComponent>;
  let terms: TermsService;
  let authServiceSpy: { logout: ReturnType<typeof vi.fn> };
  let router: Router;

  function create(history?: HistoryEvent[], historyError?: Error, termsError?: Error): void {
    terms = stubTermsService(history, historyError, termsError);
    authServiceSpy = { logout: vi.fn(() => of(undefined)) };
    TestBed.configureTestingModule({
      imports: [AcceptTermsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: TermsService, useValue: terms },
        { provide: AuthService, useValue: authServiceSpy },
        {
          provide: TokenStoreService,
          useValue: { roles: (): string[] => ['STUDENT'], patchClaims: vi.fn() },
        },
      ],
    });
    fixture = TestBed.createComponent(AcceptTermsPageComponent);
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  function findButton(text: string): HTMLButtonElement | undefined {
    return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  /** Opens the drawer by touching the box that shows the current version. */
  function openDrawer(): HTMLElement {
    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLElement>('.title')?.click();
    fixture.detectChanges();
    return host.querySelector<HTMLElement>('generic-drawer')!;
  }

  function findButtonIn(root: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  it('shows the role section in a drawer from one clickable box, with no checkbox', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-checkbox')).toBeFalsy();
    expect(host.querySelector('generic-drawer')).toBeNull();
    const current = host.querySelector('.current-terms')?.textContent;
    expect(current).toContain('Versión vigente');
    expect(current).toContain('v3');

    expect(openDrawer().textContent).toContain('Texto vigente para estudiantes.');
  });

  it('opens the drawer from a press anywhere on the card, outside its own controls', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLElement>('.title')?.click();
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')?.textContent).toContain(
      'Texto vigente para estudiantes.',
    );
  });

  it('labels the change summary when the account accepted another version before', () => {
    create([
      { eventType: 'ACCEPTED', versionCode: 'v2', occurredAt: '2026-01-01T00:00:00Z' },
      { eventType: 'REVOKED', versionCode: 'v2', occurredAt: '2026-01-02T00:00:00Z' },
    ]);
    const summary = (fixture.nativeElement as HTMLElement).querySelector('.change-summary');
    expect(summary?.textContent).toContain('Resumen de cambios:');
    expect(summary?.textContent).toContain('Resumen de cambios.');
  });

  it('shows the summary with no label when there is no other version it accepted (first acceptance, or back to the same one)', () => {
    create([
      { eventType: 'ACCEPTED', versionCode: 'v3', occurredAt: '2026-01-01T00:00:00Z' },
      { eventType: 'REVOKED', versionCode: 'v3', occurredAt: '2026-01-02T00:00:00Z' },
    ]);
    const summary = (fixture.nativeElement as HTMLElement).querySelector('.change-summary');
    expect(summary?.querySelector('.summary-label')).toBeNull();
    expect(summary?.textContent).toContain('Resumen de cambios.');
  });

  it('loads the optional account history through a resource for the resolved version', () => {
    create();
    expect(terms.acceptedTermsHistoryResource).toHaveBeenCalledWith(expect.any(Function));
  });

  it('does not label an account with an empty acceptance history', () => {
    create([]);
    expect((fixture.nativeElement as HTMLElement).querySelector('.summary-label')).toBeNull();
  });

  it('does not count a revocation of another version without an acceptance', () => {
    create([{ eventType: 'REVOKED', versionCode: 'v2', occurredAt: '2026-01-01T00:00:00Z' }]);
    expect((fixture.nativeElement as HTMLElement).querySelector('.summary-label')).toBeNull();
  });

  it('keeps the terms gate usable when the optional acceptance history fails', () => {
    create(undefined, new Error('history unavailable'));

    expect((fixture.nativeElement as HTMLElement).querySelector('.summary-label')).toBeNull();
    findButton('Aceptar')?.click();
    fixture.detectChanges();

    expect(terms.acceptTerms).toHaveBeenCalledWith('v3');
  });

  it('shows one error with a retry when the current terms cannot be read, and blocks accepting', () => {
    create(undefined, undefined, new Error('terms unavailable'));
    const host = fixture.nativeElement as HTMLElement;
    const callouts = host.querySelectorAll('generic-callout[tone="danger"]');
    expect(callouts).toHaveLength(1);
    expect(callouts[0].textContent).toContain('No pudimos cargar los términos vigentes');
    expect(findButton('Aceptar')?.disabled).toBe(true);

    findButton('Reintentar')?.click();
    expect(terms.currentTermsResource().reload).toHaveBeenCalledOnce();
  });

  it('is a tab stop: Enter or Space on the focused card opens the drawer', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    const card = host.querySelector<HTMLElement>('.accept-terms-card')!;
    expect(card.tabIndex).toBe(0);
    expect(card.getAttribute('aria-label')).toBeTruthy();

    card.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).not.toBeNull();
  });

  it('leaves Enter on the buttons inside the card to the buttons', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    const reject = Array.from(host.querySelectorAll<HTMLButtonElement>('.actions button')).find(
      button => button.textContent?.trim() === 'No acepto',
    )!;
    reject.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).toBeNull();
  });

  it('does not open the drawer when pressing Aceptar or No acepto on the page', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    findButton('No acepto')?.click();
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).toBeNull();
  });

  it('does not reopen the drawer when a press inside it closes it', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    openDrawer();
    host.querySelector<HTMLButtonElement>('generic-drawer button')?.click();
    fixture.detectChanges();
    expect(host.querySelector('generic-drawer')).toBeNull();
  });

  it('answers from inside the drawer: Aceptar accepts the version and closes it', () => {
    create();
    const drawer = openDrawer();

    findButtonIn(drawer, 'Aceptar')?.click();
    fixture.detectChanges();

    expect(terms.acceptTerms).toHaveBeenCalledWith('v3');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-drawer')).toBeNull();
  });

  it('answers from inside the drawer: No acepto asks before logging out, like the page does', () => {
    create();
    const drawer = openDrawer();

    findButtonIn(drawer, 'No acepto')?.click();
    fixture.detectChanges();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-drawer')).toBeNull();
    const dialog = host.querySelector('[role="alertdialog"]');
    expect(dialog).not.toBeNull();
    expect(authServiceSpy.logout).not.toHaveBeenCalled();
    expect(dialog?.contains(document.activeElement)).toBe(true);

    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Rechazar y cerrar sesión')
      ?.click();
    fixture.detectChanges();

    expect(authServiceSpy.logout).toHaveBeenCalled();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('titles the screen as the terms, and asks for the current version in the banner', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    const title = host.querySelector('.title')?.textContent ?? '';
    expect(title).toContain('Términos y Condiciones');
    expect(title).not.toContain('vigentes');
    expect(host.querySelector('.notice')?.textContent).toContain('Aceptá la versión vigente');
  });

  it('accepts the resolved version and goes to the dashboard', () => {
    create();
    findButton('Aceptar')?.click();
    fixture.detectChanges();

    expect(terms.acceptTerms).toHaveBeenCalledWith('v3');
    expect(router.navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });

  it('shows an error and stays put when accepting fails', () => {
    create();
    (terms.acceptTerms as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new Error('down')),
    );
    findButton('Aceptar')?.click();
    fixture.detectChanges();

    expect(router.navigateByUrl).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No pudimos registrar tu aceptación',
    );
  });

  function confirmReject(): void {
    findButton('No acepto')?.click();
    fixture.detectChanges();
    const dialog = (fixture.nativeElement as HTMLElement).querySelector('[role="alertdialog"]');
    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Rechazar y cerrar sesión')
      ?.click();
    fixture.detectChanges();
  }

  it('asks before rejecting and keeps the session when cancelled', () => {
    create();
    findButton('No acepto')?.click();
    fixture.detectChanges();
    const dialog = (fixture.nativeElement as HTMLElement).querySelector('[role="alertdialog"]');
    expect(dialog).not.toBeNull();
    expect(authServiceSpy.logout).not.toHaveBeenCalled();

    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Cancelar')
      ?.click();
    fixture.detectChanges();

    expect(authServiceSpy.logout).not.toHaveBeenCalled();
  });

  it('rejecting logs out and goes to /login (DEC-T03)', () => {
    create();
    confirmReject();

    expect(authServiceSpy.logout).toHaveBeenCalledTimes(1);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('leaves the trace of declining before the session ends, so admins can tell who said no', () => {
    create();
    const order: string[] = [];
    (terms.rejectTerms as ReturnType<typeof vi.fn>).mockImplementation(() => {
      order.push('reject');
      return of(undefined);
    });
    authServiceSpy.logout.mockImplementation(() => {
      order.push('logout');
      return of(undefined);
    });

    confirmReject();

    expect(order).toEqual(['reject', 'logout']);
  });

  it('logs out all the same when the trace could not be left', () => {
    create();
    (terms.rejectTerms as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new Error('down')),
    );

    confirmReject();

    expect(authServiceSpy.logout).toHaveBeenCalledTimes(1);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('goes to /login even when logout fails', () => {
    create();
    authServiceSpy.logout.mockReturnValue(throwError(() => new Error('down')));
    confirmReject();

    expect(router.navigateByUrl).toHaveBeenCalledWith('/login');
  });
});
