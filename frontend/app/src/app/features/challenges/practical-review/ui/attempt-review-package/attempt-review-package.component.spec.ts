import { HttpResourceRef } from '@angular/common/http';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import {
  AttemptReviewPackage,
  AttemptReviewSession,
} from '../../../practical-challenges/data-access/attempt-review-package.models';
import { AttemptReviewPackageService } from '../../../practical-challenges/data-access/attempt-review-package.service';
import { AssessmentDeepLinkService } from '../../../practical-challenges/data-access/assessment-deep-link.service';
import { AttemptReviewPackageComponent } from './attempt-review-package.component';

const PACKAGE: AttemptReviewPackage = {
  attemptId: 'a1',
  studentId: 's1',
  studentName: 'Test Student',
  studentNumber: '001',
  attemptNumber: 1,
  challengeId: 'challenge-1',
  challengeTitle: 'Test challenge',
  submittedSha: '0123456789abcdef0123456789abcdef01234567',
  submittedAt: '2026-10-10T10:30:00Z',
  reviewMode: 'PREVIEW_FRONT',
  archiveAvailable: true,
  correctionAvailable: true,
  files: null,
  filesTruncated: false,
  diff: null,
  tests: { total: 10, passed: 9, failed: 1, skipped: 0 },
  correction: null,
  sql: null,
};

const ACTIVE_SESSION = {
  active: true,
  expiresAt: '2099-01-01T02:00:00Z',
  extendableAt: '2099-01-01T01:45:00Z',
  canExtend: true,
  maxExpiresAt: '2099-01-01T04:00:00Z',
} as const;

const SESSION: AttemptReviewSession = {
  code: '7KQX-M2XP',
  expiresAt: '2099-01-01T00:00:00Z',
  launchUri: 'tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload',
  ticket: 'ticket.payload',
  downloadUrl: null,
  windowsLaunchCommand: null,
  unixLaunchCommand: null,
};

type FakeStatus = 'idle' | 'loading' | 'reloading' | 'error' | 'success';

describe('AttemptReviewPackageComponent', () => {
  let fixture: ComponentFixture<AttemptReviewPackageComponent>;
  let packageValue: WritableSignal<AttemptReviewPackage | null>;
  let status: WritableSignal<FakeStatus>;
  let reload: ReturnType<typeof vi.fn>;
  let createSession: ReturnType<typeof vi.fn>;
  let openDeepLink: ReturnType<typeof vi.fn>;
  let readId: () => string | undefined;

  beforeEach(async () => {
    packageValue = signal<AttemptReviewPackage | null>(PACKAGE);
    status = signal<FakeStatus>('success');
    reload = vi.fn();
    createSession = vi.fn((): Observable<AttemptReviewSession> => of(SESSION));
    openDeepLink = vi.fn(() => true);

    const resource = {
      status,
      value: packageValue,
      isLoading: () => false,
      reload,
    } as unknown as HttpResourceRef<AttemptReviewPackage | null | undefined>;

    await TestBed.configureTestingModule({
      imports: [AttemptReviewPackageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttemptReviewPackageService,
          useValue: {
            getReviewPackageResource: (
              id: () => string | undefined,
            ): HttpResourceRef<AttemptReviewPackage | null | undefined> => {
              readId = id;
              return resource;
            },
            createReviewSession: createSession,
          },
        },
        { provide: AssessmentDeepLinkService, useValue: { open: openDeepLink } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AttemptReviewPackageComponent);
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
  });

  function root(): HTMLElement {
    return elementOf(fixture);
  }

  it('reads the package only when the teacher opens it', () => {
    expect(readId()).toBeUndefined();

    root().querySelector<HTMLButtonElement>('generic-disclosure .toggle')?.click();
    fixture.detectChanges();

    expect(readId()).toBe('a1');
  });

  it('keeps the desktop action inside the package disclosure', () => {
    expect(root().querySelector('[data-testid="review-desktop-open"]')).toBeNull();
    expect(
      root().querySelector('generic-disclosure app-attempt-review-desktop-action'),
    ).not.toBeNull();
  });

  it('shows the live review bar inside the disclosure, above the code', () => {
    fixture.componentRef.setInput('sessionStatus', ACTIVE_SESSION);
    fixture.componentRef.setInput('sessionNow', Date.parse('2099-01-01T01:50:00Z'));
    const extended: void[] = [];
    fixture.componentInstance.extendSession.subscribe(() => extended.push(undefined));
    fixture.detectChanges();

    const bar = root().querySelector('generic-disclosure app-review-session-bar .session-bar');
    expect(bar).not.toBeNull();
    expect(bar?.textContent).toContain('Revisión abierta · vence en');
    expect(bar?.querySelector('.session-bar-action')).not.toBeNull();
    bar?.querySelector<HTMLElement>('.session-bar-action')?.click();
    expect(extended).toHaveLength(1);
  });

  it('hides the desktop action when the delivery cannot run in the desktop app', () => {
    packageValue.set({ ...PACKAGE, submittedSha: null });
    fixture.detectChanges();
    expect(root().querySelector('app-attempt-review-desktop-action')).toBeNull();

    packageValue.set({ ...PACKAGE, reviewMode: 'TESTS_ONLY' });
    fixture.detectChanges();
    expect(root().querySelector('app-attempt-review-desktop-action')).toBeNull();
  });

  it('summarizes the package without a second test breakdown', () => {
    expect(textOf(root())).toContain('Paquete de entrega');
    expect(textOf(root())).toContain('9 de 10 pruebas');
    expect(textOf(root())).toContain('Revisión en la app de escritorio');
    expect(root().querySelector('generic-data-list')).toBeNull();
    expect(textOf(root())).not.toContain('9 / 10');
  });

  it('offers the desktop run only for a review mode that can execute it', () => {
    expect(root().querySelector('app-attempt-review-desktop-action')).not.toBeNull();

    packageValue.set({ ...PACKAGE, reviewMode: 'TESTS_ONLY' });
    fixture.detectChanges();

    expect(root().querySelector('app-attempt-review-desktop-action')).toBeNull();
    expect(textOf(root())).not.toContain('Revisión en la app de escritorio');
  });

  it('tells the package failure in place and retries the read', () => {
    status.set('error');
    fixture.detectChanges();

    expect(textOf(root())).toContain('No pudimos cargar el paquete de la entrega');
    root().querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('shows a skeleton while the first read is in flight', () => {
    status.set('loading');
    packageValue.set(null);
    fixture.detectChanges();

    expect(root().querySelector('generic-skeleton')).not.toBeNull();
  });

  it('says there is no package when the attempt closed without a delivery', () => {
    packageValue.set({ ...PACKAGE, submittedSha: null });
    fixture.detectChanges();

    expect(textOf(root())).toContain('Todavía no hay una entrega para revisar');
  });

  it('does not open the desktop when the details close while the code is on its way', () => {
    const pendingSession = new Subject<AttemptReviewSession>();
    createSession.mockReturnValue(pendingSession.asObservable());

    fixture.componentInstance.prepareSession();
    fixture.detectChanges();
    expect(createSession).toHaveBeenCalledWith('a1');

    fixture.componentInstance.onOpenChange(false);
    fixture.detectChanges();

    pendingSession.next(SESSION);
    pendingSession.complete();
    fixture.detectChanges();

    expect(openDeepLink).not.toHaveBeenCalled();
    expect(textOf(root())).not.toContain('7KQX-M2XP');
  });

  it('asks for the one-time code again after closing and reopening the details', () => {
    const pendingSession = new Subject<AttemptReviewSession>();
    createSession.mockReturnValueOnce(pendingSession.asObservable());

    fixture.componentInstance.prepareSession();
    fixture.detectChanges();
    fixture.componentInstance.onOpenChange(false);
    fixture.detectChanges();
    pendingSession.next(SESSION);
    pendingSession.complete();
    fixture.detectChanges();

    fixture.componentInstance.prepareSession();
    fixture.detectChanges();

    expect(createSession).toHaveBeenCalledTimes(2);
    expect(openDeepLink).toHaveBeenCalledWith(SESSION.launchUri);
  });

  it('asks for the one-time code and hands its deep link to the operating system', () => {
    fixture.componentInstance.prepareSession();
    fixture.detectChanges();

    expect(createSession).toHaveBeenCalledWith('a1');
    expect(openDeepLink).toHaveBeenCalledWith(SESSION.launchUri);
    expect(textOf(root())).toContain('7KQX-M2XP');
  });

  it('explains a failed session request without the backend detail', () => {
    createSession.mockReturnValue(throwError(() => new Error('backend said no')));
    fixture.componentInstance.prepareSession();
    fixture.detectChanges();

    expect(textOf(root())).toContain('No pudimos preparar la revisión');
    expect(textOf(root())).toContain('Volvé a intentarlo en unos minutos.');
    expect(textOf(root())).not.toContain('backend said no');
  });
});
