import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseGradeAttempt, CourseGradeChallenge } from '../../data-access/cohort-grades.models';
import { CohortAttemptsCardsComponent } from './cohort-attempts-cards.component';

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

describe('CohortAttemptsCardsComponent', () => {
  let fixture: ComponentFixture<CohortAttemptsCardsComponent>;
  let host: HTMLElement;

  const cards = (): HTMLElement[] =>
    Array.from(host.querySelectorAll<HTMLElement>('ul.cards > li'));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortAttemptsCardsComponent],
      providers: [provideRouter([]), provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortAttemptsCardsComponent);
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('challenges', [
      challenge({ challengeId: 'c1', xpReward: 100, coinsReward: 50 }),
      challenge({
        challengeId: 'c2',
        title: 'Quiz de teoría',
        contentType: 'THEORETICAL',
        mandatory: false,
        bestScore: 45,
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

  it('renders one card per challenge with its modality, score, state and attempts', () => {
    const [first, second] = cards();

    expect(cards()).toHaveLength(2);
    expect(host.querySelectorAll('h3')).toHaveLength(2);
    expect(text(first)).toContain('Challenge c1');
    expect(text(first)).toContain('Práctico');
    expect(text(first)).toContain('Obligatorio');
    expect(text(first)).toContain('+100 XP');
    expect(text(first)).toContain('En curso');
    expect(text(first)).toContain('1 de 2 intentos');

    expect(text(second)).toContain('Quiz de teoría');
    expect(text(second)).toContain('Teórico');
    expect(text(second)).toContain('Optativo');
    expect(text(second)).toContain('45');
    expect(text(second)).toContain('Desaprobado');
    expect(text(second)).toContain('Mejor nota');
    expect(text(second)).toContain('42 min');
    expect(second.querySelector('.score')?.classList.contains('failed')).toBe(true);
  });

  it('opens the history from the card and never grows it in place', () => {
    const picked: string[] = [];
    fixture.componentInstance.viewAttempts.subscribe(id => picked.push(id));

    const history = cards()[0].querySelector<HTMLButtonElement>('button[aria-haspopup="dialog"]');
    expect(text(history)).toBe('Historial de intentos');
    expect(history?.getAttribute('aria-label')).toBe('Ver historial de intentos de Challenge c1');

    history?.click();
    expect(picked).toEqual(['c1']);
  });

  it('links the contextual action to the attempt with the course in the query', () => {
    const link = cards()[0].querySelector<HTMLAnchorElement>('a');
    expect(text(link)).toBe('Continuar');
    // A practical attempt keeps its challenge id in the link: the launch page reads it on reload.
    expect(link?.getAttribute('href')).toBe(
      '/challenges/practical/attempts/a1?desafioId=c1&courseId=course-1',
    );
    expect(text(cards()[1].querySelector('a'))).toBe('Revisar respuestas');
  });
});
