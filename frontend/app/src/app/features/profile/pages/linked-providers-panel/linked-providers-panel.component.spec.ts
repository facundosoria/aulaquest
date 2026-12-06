import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NEVER, Observable, of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import {
  GitLinkService,
  GitProviderLinkView,
} from '../../../onboarding/data-access/git-link.service';
import { LinkedProvidersPanelComponent } from './linked-providers-panel.component';
import {
  mockOverlayLayout,
  press,
  settle,
} from '../../../../core/a11y/testing/overlay-focus-test-helpers';

function apiError(slug: ErrorTypeSlug): ApiError {
  const problem: ProblemDetails = {
    type: `https://example/${slug}`,
    title: slug,
    status: 400,
    detail: slug,
    instance: '/',
    requestId: 'r',
  };
  return new ApiError(problem, slug);
}

describe('LinkedProvidersPanelComponent', () => {
  let fixture: ComponentFixture<LinkedProvidersPanelComponent>;
  let host: HTMLElement;
  let toastError: ReturnType<typeof vi.fn>;
  let start: ReturnType<typeof vi.fn>;
  let unlink: ReturnType<typeof vi.fn>;
  let links: GitProviderLinkView[];

  beforeEach(() => {
    links = [];
    toastError = vi.fn();
    start = vi.fn((): Observable<never> => throwError(() => apiError('provider-not-supported')));
    unlink = vi.fn((): Observable<void> => of(undefined));

    TestBed.configureTestingModule({
      imports: [LinkedProvidersPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: GitLinkService,
          useValue: {
            list: (): Observable<GitProviderLinkView[]> => of(links),
            takeNotice: () => null,
            start,
            unlink,
          },
        },
        { provide: ToastService, useValue: { error: toastError, success: vi.fn() } },
      ],
    });
    fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function row(label: string): HTMLElement {
    const item = Array.from(host.querySelectorAll('li')).find(li =>
      li.textContent?.includes(label),
    );
    if (!item) throw new Error(`missing row ${label}`);
    return item;
  }

  it('says nothing is linked and offers every provider', () => {
    expect(host.textContent).toContain('No hay nada vinculado.');
    expect(row('GitHub').textContent).toContain('Vincular');
    expect(row('Bitbucket').textContent).toContain('Vincular');
    expect(row('GitLab').textContent).toContain('Vincular');
  });

  it('toasts and reports a provider that is turned off', () => {
    const unavailable: string[] = [];
    fixture.componentInstance.unavailable.subscribe(provider => unavailable.push(provider));

    row('GitHub').querySelector('button')?.click();
    fixture.detectChanges();

    expect(start).toHaveBeenCalledWith('GITHUB');
    expect(toastError).toHaveBeenCalledWith('GitHub no está disponible ahora.');
    expect(unavailable).toEqual(['GITHUB']);
  });

  it('uses the U8 copy when the provider account is already used by another account', () => {
    start.mockReturnValue(throwError(() => apiError('provider-account-taken')));

    row('GitHub').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith('Este GitHub ya está usado por otra cuenta.');
  });

  it('uses the U8 copy when this account already has that provider linked', () => {
    start.mockReturnValue(throwError(() => apiError('provider-already-linked')));

    row('GitHub').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith(
      'Ya tenés una cuenta de GitHub vinculada a esta cuenta.',
    );
  });

  it('re-enables the buttons when the page is restored from the back/forward cache', () => {
    start.mockReturnValue(NEVER);
    const pageShow = (persisted: boolean): void => {
      const event = new Event('pageshow');
      Object.defineProperty(event, 'persisted', { value: persisted });
      window.dispatchEvent(event);
      fixture.detectChanges();
    };
    const isDisabled = (): boolean => row('Bitbucket').querySelector('button')?.disabled ?? false;

    row('GitHub').querySelector('button')?.click();
    fixture.detectChanges();
    expect(isDisabled()).toBe(true);

    pageShow(false);
    expect(isDisabled()).toBe(true);

    pageShow(true);
    expect(isDisabled()).toBe(false);
  });

  it('asks before unlinking', () => {
    links = [{ provider: 'GITHUB', username: 'ada', linkedAt: '2026-01-01T00:00:00Z' }];
    fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();

    row('GitHub').querySelector('button')?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('¿Estás seguro de que querés desvincular GitHub?');
  });

  it('shows the rows in the agreed order: GitHub, Bitbucket, GitLab', () => {
    const labels = Array.from(host.querySelectorAll('li strong')).map(item =>
      item.textContent?.trim(),
    );

    expect(labels).toEqual(['GitHub', 'Bitbucket', 'GitLab']);
  });

  it('toasts and reports GitLab when it is turned off', () => {
    const unavailable: string[] = [];
    fixture.componentInstance.unavailable.subscribe(provider => unavailable.push(provider));

    row('GitLab').querySelector('button')?.click();
    fixture.detectChanges();

    expect(start).toHaveBeenCalledWith('GITLAB');
    expect(toastError).toHaveBeenCalledWith('GitLab no está disponible ahora.');
    expect(unavailable).toEqual(['GITLAB']);
  });

  it('uses the U8 copy when the GitLab account is already used by another account', () => {
    start.mockReturnValue(throwError(() => apiError('provider-account-taken')));

    row('GitLab').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith('Este GitLab ya está usado por otra cuenta.');
  });

  it('uses the U8 copy when this account already has GitLab linked', () => {
    start.mockReturnValue(throwError(() => apiError('provider-already-linked')));

    row('GitLab').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith(
      'Ya tenés una cuenta de GitLab vinculada a esta cuenta.',
    );
  });

  it('falls back to the generic message for an unexpected GitLab error', () => {
    start.mockReturnValue(throwError(() => apiError('provider-unavailable')));

    row('GitLab').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith(
      'No pudimos completar la acción con GitLab. Probá de nuevo más tarde.',
    );
  });

  it('does not read an inherited property as a message for a slug like "constructor"', () => {
    start.mockReturnValue(throwError(() => apiError('constructor' as ErrorTypeSlug)));

    row('GitLab').querySelector('button')?.click();
    fixture.detectChanges();

    expect(toastError).toHaveBeenCalledWith(
      'No pudimos completar la acción con GitLab. Probá de nuevo más tarde.',
    );
  });

  describe('with a GitLab account linked', () => {
    beforeEach(() => {
      links = [{ provider: 'GITLAB', username: 'ada-gl', linkedAt: '2026-01-01T00:00:00Z' }];
      fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
      host = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
    });

    it('shows the GitLab username and offers to unlink only that row', () => {
      expect(row('GitLab').textContent).toContain('ada-gl');
      expect(row('GitLab').textContent).toContain('Desvincular');
      expect(row('GitHub').textContent).toContain('No hay nada vinculado.');
      expect(row('Bitbucket').textContent).toContain('No hay nada vinculado.');
    });

    it('asks before unlinking GitLab and unlinks it once confirmed', () => {
      row('GitLab').querySelector('button')?.click();
      fixture.detectChanges();

      expect(host.textContent).toContain('¿Estás seguro de que querés desvincular GitLab?');
      expect(unlink).not.toHaveBeenCalled();

      const confirm = Array.from(
        host.querySelectorAll<HTMLButtonElement>(
          'generic-confirm-modal [role="alertdialog"] button',
        ),
      ).find(button => button.textContent?.trim() === 'Desvincular');
      confirm?.click();
      fixture.detectChanges();

      expect(unlink).toHaveBeenCalledWith('GITLAB');
    });

    it('does not unlink when the confirmation is cancelled', () => {
      row('GitLab').querySelector('button')?.click();
      fixture.detectChanges();

      const cancel = Array.from(host.querySelectorAll('button')).find(
        button => button.textContent?.trim() === 'Cancelar',
      );
      cancel?.click();
      fixture.detectChanges();

      expect(unlink).not.toHaveBeenCalled();
    });
  });

  // Keyboard-only pass over the real unlink confirmation (the kit GenericConfirmModal), per the
  // accessibility skill's DoD: open, focus inside on the safe button, Tab cycles, Esc closes
  // and returns focus to the trigger. jsdom has no layout, so the layout is mocked for the
  // focusable-element checks.
  describe('keyboard navigation', () => {
    beforeEach(() => {
      mockOverlayLayout();

      links = [{ provider: 'GITHUB', username: 'ada', linkedAt: '2026-01-01T00:00:00Z' }];
      fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
      host = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
      document.body.appendChild(host);
    });

    afterEach(() => {
      vi.restoreAllMocks();
      host.remove();
    });

    it('opens the unlink-confirmation modal with Enter, traps Tab, and Esc returns focus to the trigger', async () => {
      const trigger = row('GitHub').querySelector<HTMLButtonElement>('button')!;
      trigger.focus();
      trigger.click(); // Enter/Space on a focused native <button> activates it the same way.
      await settle(fixture);

      const panel = host.querySelector('generic-confirm-modal [role="alertdialog"]');
      expect(panel).not.toBeNull();
      // Destructive: the focus starts on Cancelar, so Enter does not unlink by accident.
      expect(document.activeElement?.textContent?.trim()).toBe('Cancelar');

      const buttons = Array.from(panel!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].focus();
      press('Tab');
      expect(document.activeElement).toBe(buttons[0]);

      press('Escape');
      await settle(fixture);

      expect(host.querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });
  });
});

describe('LinkedProvidersPanelComponent when the list cannot be read', () => {
  it('says so and retries, instead of showing every provider as not linked', () => {
    let fail = true;
    const list = vi.fn((_options?: { quiet?: boolean }): Observable<GitProviderLinkView[]> =>
      fail ? throwError(() => new Error('down')) : of([]),
    );
    TestBed.configureTestingModule({
      imports: [LinkedProvidersPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: GitLinkService,
          useValue: {
            list,
            takeNotice: (): null => null,
          },
        },
        { provide: ToastService, useValue: { error: vi.fn(), success: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
    const host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();

    expect(host.textContent).toContain('No pudimos consultar tus proveedores vinculados');
    expect(host.querySelector('.provider-list')).toBeNull();
    // The card explains the failure, so the interceptor must not toast it too.
    expect(list).toHaveBeenCalledWith({ quiet: true });

    fail = false;
    host.querySelector<HTMLElement>('generic-button')?.click();
    fixture.detectChanges();

    expect(host.querySelector('.provider-list')).not.toBeNull();
  });

  it('shows the spinner while the retry is on its way', () => {
    const answer = new Subject<GitProviderLinkView[]>();
    let calls = 0;
    TestBed.configureTestingModule({
      imports: [LinkedProvidersPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: GitLinkService,
          useValue: {
            list: (): Observable<GitProviderLinkView[]> =>
              ++calls === 1 ? throwError(() => new Error('down')) : answer,
            takeNotice: (): null => null,
          },
        },
        { provide: ToastService, useValue: { error: vi.fn(), success: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
    const host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();

    host.querySelector<HTMLElement>('generic-button')?.click();
    fixture.detectChanges();

    expect(host.querySelector('generic-spinner')).not.toBeNull();
    expect(host.textContent).not.toContain('No pudimos consultar tus proveedores vinculados');
  });
});

describe('LinkedProvidersPanelComponent reporting a link', () => {
  const ada: GitProviderLinkView = { provider: 'GITHUB', username: 'ada', linkedAt: '2026-01-01' };
  const adaGl: GitProviderLinkView = {
    provider: 'GITLAB',
    username: 'ada',
    linkedAt: '2026-01-01',
  };

  function create(options: {
    answers: GitProviderLinkView[][];
    notice?: { kind: 'success' | 'error'; message: string };
  }): { fixture: ComponentFixture<LinkedProvidersPanelComponent>; linked: () => number } {
    const answers = [...options.answers];
    TestBed.configureTestingModule({
      imports: [LinkedProvidersPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: GitLinkService,
          useValue: {
            list: (): Observable<GitProviderLinkView[]> => of(answers.shift() ?? []),
            takeNotice: (): { kind: 'success' | 'error'; message: string } | null =>
              options.notice ?? null,
            unlink: (): Observable<void> => of(undefined),
          },
        },
        { provide: ToastService, useValue: { error: vi.fn(), success: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(LinkedProvidersPanelComponent);
    let count = 0;
    fixture.componentInstance.linked.subscribe(() => count++);
    fixture.detectChanges();
    return { fixture, linked: () => count };
  }

  function unlinkFirstRow(fixture: ComponentFixture<LinkedProvidersPanelComponent>): void {
    const host = fixture.nativeElement as HTMLElement;
    const component = fixture.componentInstance as unknown as {
      askUnlink(provider: string): void;
      confirmUnlink(): void;
    };
    component.askUnlink('GITHUB');
    component.confirmUnlink();
    fixture.detectChanges();
    expect(host.querySelector('.provider-list')).not.toBeNull();
  }

  it('reports the links once they are read', () => {
    const { linked } = create({ answers: [[ada]] });

    expect(linked()).toBe(1);
  });

  it('reports nothing when no provider is linked', () => {
    const { linked } = create({ answers: [[]] });

    expect(linked()).toBe(0);
  });

  it('reports the links again after an unlink that leaves another one', () => {
    const { fixture, linked } = create({ answers: [[ada, adaGl], [adaGl]] });

    unlinkFirstRow(fixture);

    expect(linked()).toBe(2);
  });

  it('holds the first read after an error notice, so onboarding stays on it, and not later ones', () => {
    const { fixture, linked } = create({
      answers: [[ada, adaGl], [adaGl]],
      notice: { kind: 'error', message: 'No pudimos vincular' },
    });
    expect(linked()).toBe(0);

    unlinkFirstRow(fixture);

    expect(linked()).toBe(1);
  });
});
