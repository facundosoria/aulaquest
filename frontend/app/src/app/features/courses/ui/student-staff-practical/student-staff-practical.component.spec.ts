import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';

import {
  PracticalAttemptRow,
  PracticalChallengeAttempts,
  ProgressBlockState,
} from '../../data-access/student-progress.view';
import { StudentStaffPracticalComponent } from './student-staff-practical.component';

const attempt = (overrides: Partial<PracticalAttemptRow> = {}): PracticalAttemptRow => ({
  attemptId: 'a1',
  number: 1,
  category: 'NORMAL',
  status: 'COMPLETED',
  score: 80,
  verdict: 'PASSED',
  late: false,
  closureReason: null,
  // With its offset: 10:30 in the zone the app writes dates in (SYS-02, UTC-3), on any runner.
  submittedAt: '2026-10-20T10:30:00-03:00',
  counted: false,
  ...overrides,
});

const challenge = (
  overrides: Partial<PracticalChallengeAttempts> = {},
): PracticalChallengeAttempts => ({
  challengeId: 'p1',
  title: 'Proyecto integrador',
  mandatory: true,
  attempts: [attempt()],
  ...overrides,
});

describe('StudentStaffPracticalComponent', () => {
  let fixture: ComponentFixture<StudentStaffPracticalComponent>;
  let canReviewEvidence: boolean;

  const render = (
    state: ProgressBlockState,
    challenges: readonly PracticalChallengeAttempts[] | null,
    canReview = true,
  ): HTMLElement => {
    canReviewEvidence = canReview;
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('challenges', challenges);
    fixture.componentRef.setInput('canReviewEvidence', canReview);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const attempts = (root: HTMLElement): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('li.attempt'));
  const clean = (element: Element | null): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  beforeEach(() => {
    canReviewEvidence = true;
    TestBed.configureTestingModule({
      imports: [StudentStaffPracticalComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => canReviewEvidence } },
      ],
    });
    fixture = TestBed.createComponent(StudentStaffPracticalComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('studentName', 'Ana Lopez');
  });

  it('is a section the professor opens, named and summed up in one line while closed', () => {
    const root = render('ready', [challenge(), challenge({ challengeId: 'p2' })]);
    const disclosure = root.querySelector('generic-disclosure');

    expect(disclosure?.textContent).toContain('Entregas prácticas');
    expect(disclosure?.textContent).toContain('Desafíos: 2 · Intentos: 2');
  });

  it('groups the attempts under the title of their challenge', () => {
    const root = render('ready', [
      challenge({ challengeId: 'p1', title: 'Proyecto integrador' }),
      challenge({ challengeId: 'p2', title: 'Ejercicio de SQL', attempts: [attempt()] }),
    ]);
    const titles = Array.from(root.querySelectorAll('.challenge generic-title')).map(item =>
      clean(item),
    );

    expect(titles).toEqual(['Proyecto integrador', 'Ejercicio de SQL']);
  });

  it('names a challenge without a title', () => {
    const root = render('ready', [challenge({ title: null })]);

    expect(clean(root.querySelector('.challenge generic-title'))).toBe('Desafío sin título');
  });

  it('writes out the attempt: number, status, score and verdict', () => {
    const root = render('ready', [challenge()]);
    const text = clean(attempts(root)[0]);

    expect(text).toContain('Intento 1');
    expect(text).toContain('Corregido');
    expect(text).toContain('80');
    expect(text).toContain('Aprobado');
  });

  it('marks the attempt that counts, a late delivery and a closed attempt in words', () => {
    const root = render('ready', [
      challenge({
        attempts: [
          attempt({ attemptId: 'a2', number: 2, counted: true, late: true }),
          attempt({
            attemptId: 'a1',
            number: 1,
            status: 'FAILED',
            score: null,
            verdict: null,
            closureReason: 'CANCELLED',
          }),
        ],
      }),
    ]);
    const [second, first] = attempts(root).map(clean);

    expect(second).toContain('Cuenta para la nota');
    expect(second).toContain('Entregado tarde');
    expect(first).toContain('Anulado');
    expect(first).toContain('Cerrado sin nota');
    expect(first).not.toContain('Cuenta para la nota');
  });

  it('shows a dash for an attempt without score and says it is not corrected', () => {
    const root = render('ready', [
      challenge({ attempts: [attempt({ score: null, verdict: null })] }),
    ]);
    const text = clean(attempts(root)[0]);

    expect(text).toContain('–');
    expect(text).toContain('Sin corregir');
  });

  it('shows the instant of the delivery, and nothing when there is none', () => {
    const root = render('ready', [
      challenge({
        attempts: [
          attempt({ attemptId: 'a2', number: 2 }),
          attempt({ attemptId: 'a1', number: 1, submittedAt: null }),
        ],
      }),
    ]);
    const [delivered, notDelivered] = attempts(root).map(clean);

    expect(delivered).toMatch(/Entrega: .*10:30/);
    expect(notDelivered).not.toContain('Entrega:');
  });

  it('calls an attempt Motor did not number an extra attempt, as the rest of the app does', () => {
    const root = render('ready', [challenge({ attempts: [attempt({ number: null })] })]);

    expect(clean(attempts(root)[0])).toContain('Intento extra');
  });

  describe('for the professor of the course', () => {
    it('offers to open the delivery of every attempt, named for a screen reader', () => {
      const root = render('ready', [
        challenge({
          attempts: [attempt({ attemptId: 'a2', number: 2 }), attempt({ attemptId: 'a1' })],
        }),
      ]);
      const buttons = Array.from(root.querySelectorAll('app-evidence-entry-link button'));

      expect(buttons.length).toBe(2);
      expect(buttons[0].getAttribute('aria-label')).toBe('Ver entrega de Ana Lopez');
      expect(root.querySelector('generic-callout')).toBeNull();
    });

    it('opens the review of that attempt, with its challenge and its course', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const root = render('ready', [challenge({ attempts: [attempt({ attemptId: 'a7' })] })]);

      root.querySelector<HTMLButtonElement>('app-evidence-entry-link button')?.click();

      expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'a7', 'review'], {
        queryParams: { challengeId: 'p1', cohortId: 'cohort-1' },
      });
    });
  });

  describe('for someone who is not the professor', () => {
    it('lists the attempts, offers no way into the evidence and says why', () => {
      const root = render('ready', [challenge()], false);

      expect(attempts(root).length).toBe(1);
      expect(root.querySelector('app-evidence-entry-link')).toBeNull();
      expect(clean(root.querySelector('generic-callout'))).toContain(
        'Solo el profesor del curso puede abrir la entrega y la evidencia',
      );
    });
  });

  it('says the student has no practical deliveries when the list is empty', () => {
    const root = render('ready', []);

    expect(clean(root)).toContain('Todavía no hay entregas prácticas de este alumno.');
    expect(root.querySelector('li.attempt')).toBeNull();
  });

  it('shows the same message when the state is empty', () => {
    const root = render('empty', null);

    expect(clean(root)).toContain('Todavía no hay entregas prácticas de este alumno.');
  });

  it('shows a loading state without content', () => {
    const root = render('loading', null);

    expect(root.querySelector('generic-skeleton')).not.toBeNull();
    expect(root.querySelector('li.attempt')).toBeNull();
  });

  it('offers a retry on error and asks the page to reload', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => (retries += 1));
    const root = render('error', null);

    root
      .querySelector('generic-button button')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(clean(root)).toContain('No pudimos cargar esta sección');
    expect(retries).toBe(1);
  });

  it('says the reader may not see it and offers no retry', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => (retries += 1));
    const root = render('forbidden', null);

    // A 403 is a permission answer, not a failure: it says so and asks for no retry.
    expect(root.querySelector('app-error-state')).not.toBeNull();
    expect(clean(root)).toContain('No tenés acceso a esta sección');
    expect(root.querySelector('app-error-state button')).toBeNull();
    expect(retries).toBe(0);
  });
});
