import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RetestCandidate } from '../../data-access/challenge-retest.models';
import { RetestAttempt, RetestStudent } from '../../data-access/challenge-retest.view';
import { RetestCandidatesComponent } from './retest-candidates.component';

const candidate = (overrides: Partial<RetestCandidate> = {}): RetestCandidate => ({
  attemptId: 'attempt-1',
  studentId: 'student-uuid-1',
  gradingKind: 'ENGINE',
  courseCohortId: 'cohort-1',
  submittedSha: 'a'.repeat(40),
  testsShaUsed: null,
  currentQuality: 60,
  currentRevision: 1,
  outdated: false,
  eligible: true,
  skipReason: null,
  rubricOutdated: false,
  ...overrides,
});

describe('RetestCandidatesComponent', () => {
  let fixture: ComponentFixture<RetestCandidatesComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: RegionalFormatService, useValue: { date: (): string => '30/10/2026' } },
      ],
    });
  });

  function render(
    candidates: readonly RetestCandidate[],
    students: ReadonlyMap<string, RetestStudent>,
    attempts: ReadonlyMap<string, RetestAttempt>,
  ): string {
    fixture = TestBed.createComponent(RetestCandidatesComponent);
    fixture.componentRef.setInput('candidates', candidates);
    fixture.componentRef.setInput('students', students);
    fixture.componentRef.setInput('attempts', attempts);
    fixture.componentRef.setInput('selectedIds', new Set<string>());
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows the name and legajo of the student and which attempt it is, never the raw ids', () => {
    const text = render(
      [candidate()],
      new Map([['attempt-1', { name: 'Ana Pérez', studentNumber: '12345' }]]),
      new Map([
        [
          'attempt-1',
          {
            ordinal: 2,
            total: 2,
            submittedAt: '2026-10-20T10:00:00Z',
            countsForGrade: null,
          },
        ],
      ]),
    );

    expect(text).toContain('Ana Pérez');
    expect(text).toContain('Legajo 12345');
    expect(text).toContain('Intento 2 de 2');
    expect(text).toContain('entregado el 30/10/2026');
    expect(text).not.toContain('student-uuid-1');
    expect(text).not.toContain('attempt-1');
  });

  it('names each row checkbox with the student and the attempt, so two attempts never share a name', () => {
    render(
      [candidate(), candidate({ attemptId: 'attempt-2' })],
      new Map([
        ['attempt-1', { name: 'Ana Pérez', studentNumber: '12345' }],
        ['attempt-2', { name: 'Ana Pérez', studentNumber: '12345' }],
      ]),
      new Map([
        ['attempt-1', { ordinal: 1, total: 2, submittedAt: null, countsForGrade: null }],
        ['attempt-2', { ordinal: 2, total: 2, submittedAt: null, countsForGrade: null }],
      ]),
    );
    const names = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'input[type="checkbox"]',
      ),
    ).map(input => input.getAttribute('aria-label'));

    expect(names).toContain('Elegir todos los intentos visibles');
    expect(names).toContain('Elegir el intento de Ana Pérez, Intento 1 de 2');
    expect(names).toContain('Elegir el intento de Ana Pérez, Intento 2 de 2');
    expect(new Set(names).size).toBe(names.length);
  });

  it('degrades to a neutral student label and no attempt when the backend sends no names or ordinals', () => {
    const text = render([candidate()], new Map(), new Map());

    expect(text).toContain('Alumno sin identificar');
    expect(text).not.toContain('student-uuid-1');
    expect(text).not.toContain('Intento 1 de');
  });
});
