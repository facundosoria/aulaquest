import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { Observable, of, throwError } from 'rxjs';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AiEvaluationSummary } from '../../data-access/ai-grade-review.models';
import { AiGradeReviewService } from '../../data-access/ai-grade-review.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { CohortReviewQueuePageComponent } from './cohort-review-queue-page.component';

const endpoint = '/api/practical-challenge/courses/course-1/attempts/integrity';

const row = (
  attemptId: string,
  studentId: string | null,
  priorityCount: number,
  maxSimilarity: number | null,
  extra: Record<string, unknown> = {},
): Record<string, unknown> => ({
  attemptId,
  studentId,
  submitted: true,
  reviewSignalCount: priorityCount,
  integritySignalCount: 0,
  priorityCount,
  maxSimilarity,
  similarityStatus: 'DONE',
  origin: 'ENVIRONMENT',
  ...extra,
});

const board = (
  attempts: Record<string, unknown>[],
  nextCursor: string | null = null,
): Record<string, unknown> => ({
  courseId: 'course-1',
  challengeId: 'ch-1',
  generatedAt: '2026-10-30T12:00:00Z',
  nextCursor,
  attempts,
});

describe('CohortReviewQueuePageComponent', () => {
  let fixture: ComponentFixture<CohortReviewQueuePageComponent>;
  let http: HttpTestingController;
  let held: () => Observable<AiEvaluationSummary[]>;
  const columns = signal<{ challengeId: string; title: string; contentType: string | null }[]>([]);
  const students = [
    { userId: 'ana', fullName: 'Ana Pérez' },
    { userId: 'fede', fullName: 'Docente Ejemplo' },
    { userId: 'ramiro', fullName: 'Ramiro Reyna' },
  ];

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const choose = async (challengeId: string): Promise<void> => {
    fixture.componentRef.setInput('challengeId', challengeId);
    fixture.detectChanges();
    await settle();
  };

  beforeEach(async () => {
    held = () => of([]);
    columns.set([
      { challengeId: 'ch-1', title: 'Sums', contentType: 'PRACTICAL' },
      { challengeId: 'ch-2', title: 'Quiz', contentType: 'THEORETICAL' },
      { challengeId: 'ch-3', title: 'Lists', contentType: null },
    ]);
    await TestBed.configureTestingModule({
      imports: [CohortReviewQueuePageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'course-1' }) } },
        { provide: AiGradeReviewService, useValue: { doubts: () => held() } },
        {
          provide: CohortGradesService,
          useValue: {
            gradebook: (): object => ({
              value: (): object => ({
                columns: columns(),
                students,
              }),
              isLoading: (): boolean => false,
            }),
          },
        },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CohortReviewQueuePageComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  it('offers the practical challenges and reads nothing until one is chosen', async () => {
    await settle();
    expect(fixture.componentInstance.options().map(option => option.value)).toEqual([
      'ch-1',
      'ch-3',
    ]);
    http.expectNone(request => request.url === endpoint);
  });

  it('says what the list is for and that it is not a verdict or a grade', async () => {
    await settle();
    const note = (fixture.nativeElement as HTMLElement).querySelector('[role="note"]');
    expect(note?.textContent).toContain('no es un veredicto');
    expect(note?.textContent).toContain('no cambia la nota');
  });

  it('opens on the attempts that need a look, the most urgent first, with the name of the student', async () => {
    await choose('ch-1');
    const request = http.expectOne(candidate => candidate.url === endpoint);
    expect(request.request.params.get('challenge_id')).toBe('ch-1');
    expect(request.request.params.get('limit')).toBe('25');
    request.flush(
      board([
        row('a-1', 'zoe', 0, 0.2),
        row('a-2', 'ana', 3, null),
        row('a-3', 'bruno', 1, 0.3, { submitted: false }),
        row('a-4', 'carla', 1, 0.7),
      ]),
    );
    await settle();
    const page = fixture.componentInstance;
    expect(page.levelFilter()).toBe('review');
    expect(page.rows().map(item => item.attemptId)).toEqual(['a-2', 'a-4', 'a-3', 'a-1']);
    expect(page.tableRows().map(item => item['student'])).toEqual(['Ana Pérez', 'carla', 'bruno']);
    expect(page.tableRows().map(item => page.levelOf(item['level']))).toEqual([
      'critical',
      'critical',
      'grave',
    ]);
    expect(page.tableRows()[1]['similarity']).toBe(70);
    expect(page.tableRows()[2]['status']).toBe('En curso');
    expect(text()).toContain('3 para revisar de 4 intentos');
  });

  it('shows Crítico in the table for a high similarity', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'ana', 0, 1, { similarityLevel: 'HIGH' })]));
    await settle();
    const badge = (fixture.nativeElement as HTMLElement).querySelector('generic-badge');
    expect(badge?.textContent).toContain('Crítico');
  });

  it('opens on the grave and the critical attempts and lets the filter reach the normal ones', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(
        board([
          row('a-1', 'zoe', 0, null),
          row('a-2', 'ana', 1, null),
          row('a-3', 'bruno', 3, null),
        ]),
      );
    await settle();
    const page = fixture.componentInstance;

    expect(page.levelOptions().map(option => option.value)).toEqual([
      'review',
      'doubt',
      'critical',
      'grave',
      'normal',
      'all',
    ]);
    // Each filter says how many attempts it holds.
    expect(page.levelOptions().map(option => option.count)).toEqual([2, 0, 1, 1, 1, 3]);
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-3', 'a-2']);
    page.setLevelFilter('critical');
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-3']);
    page.setLevelFilter('grave');
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-2']);
    page.setLevelFilter('normal');
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-1']);
    page.setLevelFilter('all');
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-3', 'a-2', 'a-1']);
  });

  it('says nothing needs a look when every attempt is normal', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 0, null)]));
    await settle();
    expect(text()).toContain('Ningún intento necesita revisión');
    expect(fixture.componentInstance.shownRows()).toEqual([]);
  });

  it('keeps reading the next pages with the cursor and fills the list in as they arrive', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 1, null)], 'a-1'));
    await settle();
    const page = fixture.componentInstance;
    expect(page.loading()).toBe(true);
    expect(page.rows().length).toBe(1);

    const next = http.expectOne(candidate => candidate.url === endpoint);
    expect(next.request.params.get('cursor')).toBe('a-1');
    next.flush(board([row('a-2', 'ana', 2, null)]));
    await settle();
    expect(page.rows().map(item => item.attemptId)).toEqual(['a-2', 'a-1']);
    expect(page.loading()).toBe(false);
  });

  it('says when the list was cut before the last attempt, and not when it was read whole', async () => {
    await choose('ch-1');
    for (let index = 0; index < 80; index++) {
      http
        .expectOne(candidate => candidate.url === endpoint)
        .flush(board([row('a-' + index, 'zoe', 1, null)], 'next-' + index));
      await settle();
    }
    expect(fixture.componentInstance.truncated()).toBe(true);
    expect(text()).toContain('La lista se cortó en 80 intentos');

    fixture.componentInstance.load();
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 1, null)]));
    await settle();
    expect(fixture.componentInstance.truncated()).toBe(false);
  });

  it('keeps the chosen challenge in the address so a reload opens the same list', async () => {
    await settle();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentInstance.choose('ch-1');
    expect(fixture.componentInstance.selected()).toBe('ch-1');
    const extras = navigate.mock.calls[0][1];
    expect(extras?.queryParams).toEqual({ challengeId: 'ch-1' });
    expect(extras?.queryParamsHandling).toBe('merge');
    expect(extras?.replaceUrl).toBe(true);
    await settle();
    http.expectOne(candidate => candidate.url === endpoint).flush(board([]));
  });

  it('offers a retry when the list cannot be read', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush('boom', { status: 500, statusText: 'Error' });
    await settle();
    const page = fixture.componentInstance;
    expect(page.failed()).toBe(true);
    expect(text()).toContain('No se pudo cargar la lista');
    page.load();
    http.expectOne(candidate => candidate.url === endpoint).flush(board([]));
    await settle();
    expect(page.failed()).toBe(false);
    expect(text()).toContain('Este desafío no tiene intentos');
  });

  it('opens the delivery of the attempt keeping the course and the challenge for the way back', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-2', 'ana', 3, null)]));
    await settle();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentInstance.open({ id: 'a-2' });
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'a-2', 'review'], {
      queryParams: { challengeId: 'ch-1', cohortId: 'course-1' },
    });
  });

  it('says the course has no practical challenge instead of an empty select', async () => {
    columns.set([{ challengeId: 'ch-2', title: 'Quiz', contentType: 'THEORETICAL' }]);
    fixture.detectChanges();
    await settle();
    expect(fixture.componentInstance.options().length).toBe(0);
    expect(text()).toContain('Este curso no tiene desafíos prácticos');
  });

  it('theChallengeComboboxFiltersByName: the picker searches by name and offers the whole course', async () => {
    columns.set([
      { challengeId: 'ch-1', title: 'E2E2-23 weights', contentType: 'PRACTICAL' },
      { challengeId: 'ch-3', title: 'Lists', contentType: 'PRACTICAL' },
    ]);
    fixture.detectChanges();
    await settle();

    const combobox = (fixture.nativeElement as HTMLElement).querySelector('generic-combobox');
    expect(combobox).not.toBeNull();
    expect(combobox?.hasAttribute('searchable')).toBe(true);
    expect(fixture.componentInstance.challengeOptions().map(option => option.label)).toEqual([
      'Todos los desafíos',
      'E2E2-23 weights',
      'Lists',
    ]);
  });

  it('aRowNamesTheAttemptAndItsClosestMatch', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(
        board([
          row('a-1', 'fede', 1, 1, {
            attemptOrdinal: 2,
            submittedAt: '2026-11-12T12:00:00Z',
            correctionStatus: 'ERROR',
            quality: null,
            mostSimilarAttemptId: 'a-9',
            mostSimilarStudentId: 'ramiro',
            similarityLevel: 'HIGH',
          }),
        ]),
      );
    await settle();
    const [first] = fixture.componentInstance.tableRows();

    expect(first['student']).toBe('Docente Ejemplo · intento 2');
    expect(first['closest']).toBe('con Ramiro Reyna · 100 %');
    expect(first['correction']).toBe('Error de corrección');
    expect(text()).toContain('Error de corrección');
  });

  it('says a submission too small to compare was not compared', async () => {
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'ana', 1, null, { similarityStatus: 'SKIPPED' })]));
    await settle();

    expect(fixture.componentInstance.tableRows()[0]['closest']).toBe(
      'No comparado (entrega chica)',
    );
    expect(fixture.componentInstance.counts().unmatched).toBe(1);
  });

  it('queryParamPreselectsTheChallenge', async () => {
    fixture.componentRef.setInput('challenge', 'ch-3');
    fixture.detectChanges();
    await settle();

    expect(fixture.componentInstance.selected()).toBe('ch-3');
    const request = http.expectOne(candidate => candidate.url === endpoint);
    expect(request.request.params.get('challenge_id')).toBe('ch-3');
    request.flush(board([]));
  });

  it('reads every practical challenge one after the other when the whole course is chosen', async () => {
    await choose('all');
    const first = http.expectOne(candidate => candidate.url === endpoint);
    expect(first.request.params.get('challenge_id')).toBe('ch-1');
    first.flush(board([row('a-1', 'ana', 1, null)]));
    await settle();
    const second = http.expectOne(candidate => candidate.url === endpoint);
    expect(second.request.params.get('challenge_id')).toBe('ch-3');
    second.flush(board([row('a-2', 'zoe', 2, null)]));
    await settle();

    const page = fixture.componentInstance;
    expect(page.rows().map(item => item.attemptId)).toEqual(['a-2', 'a-1']);
    expect(page.tableRows().map(item => item['challenge'])).toEqual(['Lists', 'Sums']);
  });
  const heldGrade = (attemptId: string): AiEvaluationSummary => ({
    attempt_id: attemptId,
    learner_id: 'l',
    state: 'PUBLISHED',
    ai_doubt: {
      state: 'UNDER_REVIEW',
      repetitions: [],
      disagreeing_dimensions: ['clarity'],
      review_due_at: '2026-11-19T12:00:00Z',
    },
  });

  it('marks the attempts whose AI grade is held, raises them to grave and counts them', async () => {
    held = (): Observable<AiEvaluationSummary[]> =>
      of([heldGrade('a-1'), { ...heldGrade('a-9'), ai_doubt: undefined }]);
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 0, null), row('a-2', 'ana', 0, null)]));
    await settle();

    const page = fixture.componentInstance;
    expect([...page.aiDoubts().keys()]).toEqual(['a-1']);
    const counts = page.counts();
    expect([counts.aiDoubt, counts.grave, counts.normal, counts.critical]).toEqual([1, 1, 1, 0]);
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-1']);
    expect(page.tableRows()[0]['aiDoubt']).toBe(true);
    expect(page.levelOf(page.tableRows()[0]['level'])).toBe('grave');
    expect(text()).toContain('La IA dudó con esta nota');
  });

  it('marks the grades given without a course calibration with a readable badge', async () => {
    held = (): Observable<AiEvaluationSummary[]> =>
      of([{ ...heldGrade('a-1'), uncalibrated: true }, heldGrade('a-2')]);
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 0, null), row('a-2', 'ana', 0, null)]));
    await settle();

    const page = fixture.componentInstance;
    expect([...page.uncalibrated()]).toEqual(['a-1']);
    const marked = new Map<unknown, unknown>(
      page.tableRows().map(item => [item['id'], item['uncalibrated']]),
    );
    expect([...marked.values()].sort()).toEqual([false, true]);
    expect(marked.get('a-1')).toBe(true);
    expect(text()).toContain('Sin calibrar');
    expect(text()).not.toContain('uncalibrated');
  });

  it('lists the held grades first among the grave ones and filters by them', async () => {
    held = () => of([heldGrade('a-2')]);
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 1, null), row('a-2', 'ana', 0, null)]));
    await settle();

    const page = fixture.componentInstance;
    expect(page.rows().map(item => item.attemptId)).toEqual(['a-2', 'a-1']);
    page.setLevelFilter('doubt');
    expect(page.shownRows().map(item => item.attemptId)).toEqual(['a-2']);
    expect(page.levelOptions().find(option => option.value === 'doubt')?.count).toBe(1);
  });

  it('keeps the list when the held grades cannot be read, and says so', async () => {
    held = () => throwError(() => new Error('down'));
    await choose('ch-1');
    http
      .expectOne(candidate => candidate.url === endpoint)
      .flush(board([row('a-1', 'zoe', 1, null)]));
    await settle();

    const page = fixture.componentInstance;
    expect(page.doubtsFailed()).toBe(true);
    expect(page.rows().length).toBe(1);
    expect(text()).toContain('No se pudo leer qué notas dudó la IA');
  });
});
