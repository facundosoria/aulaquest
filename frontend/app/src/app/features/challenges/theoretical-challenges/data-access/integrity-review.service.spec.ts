import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, ErrorHandler, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { CohortGradesService } from '../../../courses/data-access/cohort-grades.service';
import {
  IntegrityReviewService,
  INTEGRITY_REVIEW_PATH,
  OWN_THEORETICAL_CHALLENGES_PATH,
} from './integrity-review.service';

const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

describe('IntegrityReviewService', () => {
  const handleError = vi.fn();
  let service: IntegrityReviewService;
  let http: HttpTestingController;
  // The challenges the gradebook of the course lists; the service reads them to filter by course.
  const courseColumns = signal<
    { challengeId: string; title: string; contentType?: 'THEORETICAL' | 'PRACTICAL' | null }[]
  >([]);

  beforeEach(() => {
    courseColumns.set([]);
    handleError.mockReset();
    TestBed.configureTestingModule({
      providers: [
        { provide: ErrorHandler, useValue: { handleError } },
        {
          provide: CohortGradesService,
          useValue: {
            gradebook: () => ({
              hasValue: () => true,
              value: () => ({ columns: courseColumns() }),
            }),
          },
        },
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(IntegrityReviewService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const flushChallenges = (content: unknown[] = []): void =>
    http
      .expectOne(`/api${OWN_THEORETICAL_CHALLENGES_PATH}`)
      .flush({ content, page: 0, size: 100, total_elements: content.length, total_pages: 1 });

  it('requests the OPEN queue with server pagination and applies the challenge filter', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges();
    await settled();

    service.challengeId.set('challenge-1');
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN&challenge_id=challenge-1`)
      .flush({
        items: [
          {
            evaluation_id: 'eval-1',
            content_id: 'content-1',
            challenge_id: 'challenge-1',
            content_title: 'Parcial 1',
            attempt_label: 'Intento 1',
            student_name: 'Ana Pérez',
            submitted_at: '2026-10-20T12:00:00Z',
            open_flags: 2,
            flagged_questions: 1,
          },
        ],
        page: 0,
        size: 10,
        total: 1,
      });
    await settled();

    expect(service.list.value()?.items[0]?.studentName).toBe('Ana Pérez');
    expect(service.list.value()?.items[0]?.challengeId).toBe('challenge-1');
  });

  it('goes back to the last page that exists when a resolution empties the current one', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges();
    await settled();

    service.size.set(6);
    service.page.set(1);
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=1&size=6&status=OPEN`)
      .flush({ items: [], page: 1, size: 6, total: 6 });
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();

    expect(service.page()).toBe(0);
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=6&status=OPEN`)
      .flush({ items: [], page: 0, size: 6, total: 0 });
    await settled();
  });

  it('keeps the failed read for the queue instead of throwing from the paging effect', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });
    flushChallenges();

    await expect(settled()).resolves.toBeUndefined();
    expect(handleError).not.toHaveBeenCalled();
    expect(service.list.error()).toBeTruthy();
    expect(service.page()).toBe(0);
  });

  it('asks for the quizzes of the course in the URL, so a professor sees the alerts of a course quiz', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges();
    await settled();

    service.cohortId.set('cohort-9');
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN&cohortId=cohort-9`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    await settled();
  });

  it('offers only the challenges of the course in the filter, and all of them without a course', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges([
      { id: 'challenge-1', title: 'Parcial de Java' },
      { id: 'challenge-2', title: 'Otro curso' },
    ]);
    await settled();
    expect([...service.filterTitles().keys()]).toEqual(['challenge-1', 'challenge-2']);

    courseColumns.set([
      { challengeId: 'challenge-1', title: 'Parcial de Java', contentType: 'THEORETICAL' },
      { challengeId: 'challenge-3', title: 'Cuestionario de un co-docente' },
      { challengeId: 'challenge-4', title: 'TP práctico', contentType: 'PRACTICAL' },
    ]);
    service.cohortId.set('cohort-9');
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN&cohortId=cohort-9`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    await settled();

    expect([...service.filterTitles().keys()]).toEqual(['challenge-1', 'challenge-3']);
    expect(service.challengeTitles().size).toBe(2);
  });

  it('names each challenge with the title of the professor own theoretical challenges', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges([{ id: 'challenge-1', title: 'Parcial de Java' }]);
    await settled();

    expect(service.challengeTitles().get('challenge-1')).toBe('Parcial de Java');
  });

  it('requests the selected evaluation detail and converts its snake_case fields', async () => {
    TestBed.tick();
    http
      .expectOne(`/api${INTEGRITY_REVIEW_PATH}?page=0&size=10&status=OPEN`)
      .flush({ items: [], page: 0, size: 10, total: 0 });
    flushChallenges();
    await settled();

    const evaluationId = signal('eval-2');
    const detail = TestBed.runInInjectionContext(() => service.detail(evaluationId));
    TestBed.tick();
    http.expectOne(`/api${INTEGRITY_REVIEW_PATH}/eval-2`).flush({
      evaluation_id: 'eval-2',
      content_title: 'Parcial 2',
      attempt_label: 'Intento 3',
      student_name: null,
      submitted_at: '2026-10-21T12:00:00Z',
      questions: [],
    });
    await settled();

    expect(detail.value()?.studentName).toBeNull();
  });
});
