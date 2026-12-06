import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseGradeAttempt, CourseGradeChallenge } from '../../data-access/cohort-grades.models';
import { CohortAttemptsTableComponent } from './cohort-attempts-table.component';

registerLocaleData(localeEsAr);

const attempt = (overrides: Partial<CourseGradeAttempt> = {}): CourseGradeAttempt => ({
  attemptId: 'a1',
  attemptNumber: 1,
  category: 'NORMAL',
  status: 'STARTED',
  score: null,
  verdict: null,
  late: false,
  closureReason: null,
  startedAt: '2026-10-20T10:00:00Z',
  submittedAt: null,
  completedAt: null,
  evaluatedAt: null,
  durationMinutes: null,
  resolutionDurationSeconds: null,
  ...overrides,
});

const challenge = (
  overrides: Partial<CourseGradeChallenge> & { challengeId: string },
): CourseGradeChallenge => ({
  title: `Challenge ${overrides.challengeId}`,
  contentType: 'PRACTICAL',
  mandatory: true,
  weight: null,
  approvalThreshold: 60,
  bestScore: null,
  countedScore: null,
  countedAttemptId: null,
  verdict: null,
  status: 'IN_PROGRESS',
  attemptsUsed: 1,
  attemptsLeft: 1,
  pendingCorrection: false,
  attempts: [attempt()],
  ...overrides,
});

const text = (element: Element | null): string =>
  (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

describe('CohortAttemptsTableComponent', () => {
  let fixture: ComponentFixture<CohortAttemptsTableComponent>;
  let host: HTMLElement;

  const rows = (): HTMLElement[] => Array.from(host.querySelectorAll<HTMLElement>('tbody tr'));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortAttemptsTableComponent],
      providers: [provideRouter([]), provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortAttemptsTableComponent);
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('challenges', [
      challenge({ challengeId: 'c1' }),
      challenge({
        challengeId: 'c2',
        title: 'Quiz de teoría',
        contentType: 'THEORETICAL',
        mandatory: false,
        countedScore: 45,
        countedAttemptId: 'a2',
        verdict: 'FAILED',
        status: 'FAILED',
        attemptsUsed: 2,
        attemptsLeft: 0,
        attempts: [
          attempt({ attemptId: 'a1' }),
          attempt({
            attemptId: 'a2',
            attemptNumber: 2,
            status: 'COMPLETED',
            submittedAt: '2026-10-21T14:30:00Z',
            score: 45,
            verdict: 'FAILED',
            durationMinutes: 42,
          }),
        ],
      }),
    ]);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  it('lists one row per challenge with its state, score, threshold and attempts', () => {
    const [first, second] = rows();

    expect(rows()).toHaveLength(2);
    expect(text(first)).toContain('Challenge c1');
    expect(text(first)).toContain('En curso');
    expect(text(first)).toContain('Sin nota');
    expect(text(first)).toContain('Aprueba con más de 60');
    expect(text(first)).toContain('1 de 2 intentos');

    expect(text(second)).toContain('Quiz de teoría');
    expect(text(second)).toContain('Desaprobado');
    expect(text(second)).toContain('45');
    expect(text(second)).toContain('2 de 2 intentos');
    expect(second.querySelector('.score-value')?.classList.contains('failed')).toBe(true);
    expect(text(second.querySelector('.submission'))).toMatch(/\d{2}\/\d{2}\/\d{4}/);
  });

  it('names the table for screen readers and marks the challenge whose drawer is open', () => {
    expect(text(host.querySelector('caption'))).toBe(
      'Desafíos del curso con su estado, calificación e intentos',
    );

    fixture.componentRef.setInput('selectedChallengeId', 'c2');
    fixture.detectChanges();
    expect(rows()[1].getAttribute('aria-current')).toBe('true');
    expect(rows()[0].getAttribute('aria-current')).toBeNull();
  });

  it('offers the contextual action of the student and asks the page for the history drawer', () => {
    const picked: string[] = [];
    fixture.componentInstance.viewAttempts.subscribe(id => picked.push(id));

    const [firstRow, secondRow] = rows();
    const continueLink = firstRow.querySelector<HTMLAnchorElement>('a');
    expect(text(continueLink)).toBe('Continuar');
    expect(continueLink?.getAttribute('href')).toBe(
      // A practical attempt keeps its challenge id in the link: the launch page reads it on reload.
      '/challenges/practical/attempts/a1?desafioId=c1&courseId=course-1',
    );

    const reviewLink = secondRow.querySelector<HTMLAnchorElement>('a');
    expect(text(reviewLink)).toBe('Revisar respuestas');
    expect(reviewLink?.getAttribute('href')).toBe(
      '/challenges/theoretical/attempts/a2?courseId=course-1',
    );

    const history = firstRow.querySelector<HTMLButtonElement>('button[aria-haspopup="dialog"]');
    expect(history?.getAttribute('aria-label')).toBe('Ver historial de intentos de Challenge c1');
    history?.click();
    expect(picked).toEqual(['c1']);
  });

  it('opens the same history with a click anywhere on the row', () => {
    const picked: string[] = [];
    fixture.componentInstance.viewAttempts.subscribe(id => picked.push(id));

    // Anywhere on the row opens it, which is how the whole row reads as one target.
    rows()[1].querySelector<HTMLElement>('.challenge-name')!.click();
    expect(picked).toEqual(['c2']);

    // Its own controls do not fire twice: the history button stops the click there.
    const history = rows()[0].querySelector<HTMLButtonElement>('button[aria-haspopup="dialog"]');
    history!.click();
    expect(picked).toEqual(['c2', 'c1']);
  });

  it('says there were no submissions instead of leaving the cell empty', () => {
    expect(text(rows()[0].querySelector('.submission.missing'))).toBe('—');
    expect(text(rows()[0])).toContain('Sin entregas');
  });
});
