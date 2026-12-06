import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../core/http';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import { CohortGradesService } from './cohort-grades.service';
import {
  PendingCorrection,
  PendingCorrectionsService,
  PendingQueuePage,
  PendingQueueQuery,
  PendingScope,
  pendingReviewCommands,
} from './pending-corrections.service';

describe('PendingCorrectionsService', () => {
  const getResponse = vi.fn();
  const names = vi.fn();
  const rosterPage = vi.fn();
  const scope: PendingScope = {
    cohortId: 'course-1',
    challenges: [
      { challengeId: 'c-practical', title: 'Sorting', contentType: 'PRACTICAL' },
      { challengeId: 'c-theory', title: 'Quiz', contentType: 'THEORETICAL' },
    ],
    students: new Map([
      ['s1', 'Ana'],
      ['s2', 'Beto'],
    ]),
  };
  const query: PendingQueueQuery = {
    cohortId: 'course-1',
    page: 2,
    size: 20,
    sort: 'submitted_at_desc',
    challengeIds: [],
    studentIds: [],
    matchAny: false,
  };

  const response = (body: object[], total?: number): HttpResponse<object[]> =>
    new HttpResponse({
      body,
      headers:
        total === undefined
          ? new HttpHeaders()
          : new HttpHeaders({ 'X-Total-Count': String(total) }),
    });

  const service = (): PendingCorrectionsService => TestBed.inject(PendingCorrectionsService);
  const read = (
    over: Partial<PendingQueueQuery> = {},
    from = scope,
  ): PendingQueuePage | undefined => {
    let result: PendingQueuePage | undefined;
    service()
      .page({ ...query, ...over }, from)
      .subscribe(value => (result = value));
    return result;
  };

  beforeEach(() => {
    getResponse.mockReset();
    names.mockReset();
    rosterPage.mockReset();
    names.mockReturnValue(of(new Map<string, string>()));
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { getResponse } },
        { provide: MiniProfileService, useValue: { names } },
        { provide: CohortGradesService, useValue: { rosterPage } },
      ],
    });
  });

  it('pageSendsFiltersSortAndReadsTotal', () => {
    getResponse.mockReturnValue(
      of(
        response(
          [
            {
              attemptId: 'a1',
              challengeId: 'c-theory',
              studentId: 's1',
              status: 'SUBMITTED',
              attemptNumber: 2,
              submittedAt: '2026-11-01T08:00:00Z',
            },
          ],
          45,
        ),
      ),
    );

    const result = read({
      challengeIds: ['c-theory', 'c-practical'],
      studentIds: ['s1'],
      matchAny: true,
    });

    expect(getResponse).toHaveBeenCalledTimes(1);
    const [url, options] = getResponse.mock.calls[0] as [string, { params: object }];
    expect(url).toBe('/engine-challenge/courses/course-1/attempts');
    expect(options.params).toEqual({
      status: 'SUBMITTED,EVALUATING,PENDING_MANUAL',
      page: 2,
      size: 20,
      sort: 'submitted_at_desc',
      challenge_ids: 'c-theory,c-practical',
      student_ids: 's1',
      match: 'any',
    });
    expect(result?.total).toBe(45);
    expect(result?.items[0]).toEqual({
      attemptId: 'a1',
      challengeId: 'c-theory',
      challengeTitle: 'Quiz',
      contentType: 'THEORETICAL',
      studentId: 's1',
      studentName: 'Ana',
      attemptNumber: 2,
      submittedAt: '2026-11-01T08:00:00Z',
    });
  });

  it('sends neither filters nor match when the queue is not narrowed', () => {
    getResponse.mockReturnValue(of(response([], 0)));

    read();

    const [, options] = getResponse.mock.calls[0] as [string, { params: Record<string, unknown> }];
    expect(options.params).not.toHaveProperty('challenge_ids');
    expect(options.params).not.toHaveProperty('student_ids');
    expect(options.params).not.toHaveProperty('match');
  });

  it('keeps the order the server answered', () => {
    getResponse.mockReturnValue(
      of(
        response(
          ['a2', 'a1', 'a3'].map(attemptId => ({
            attemptId,
            challengeId: 'c-practical',
            studentId: 's1',
            status: 'SUBMITTED',
          })),
          3,
        ),
      ),
    );

    expect(read()?.items.map(item => item.attemptId)).toEqual(['a2', 'a1', 'a3']);
  });

  it('names a student the scope does not know through the accounts directory', () => {
    getResponse.mockReturnValue(
      of(
        response(
          [
            { attemptId: 'a1', challengeId: 'c-theory', studentId: 's1', status: 'SUBMITTED' },
            { attemptId: 'a2', challengeId: 'c-theory', studentId: 's9', status: 'SUBMITTED' },
          ],
          2,
        ),
      ),
    );
    names.mockReturnValue(of(new Map([['s9', 'Carla']])));

    const result = read();

    expect(names).toHaveBeenCalledWith(['s9']);
    expect(result?.items.map(item => item.studentName)).toEqual(['Ana', 'Carla']);
  });

  it('does not ask the directory when every student is known', () => {
    getResponse.mockReturnValue(
      of(
        response(
          [{ attemptId: 'a1', challengeId: 'c-theory', studentId: 's1', status: 'SUBMITTED' }],
          1,
        ),
      ),
    );

    read();

    expect(names).not.toHaveBeenCalled();
  });

  it('uses the length of the page as the total when the header is missing', () => {
    getResponse.mockReturnValue(
      of(
        response([
          { attemptId: 'a1', challengeId: 'c-theory', studentId: 's1', status: 'SUBMITTED' },
        ]),
      ),
    );

    expect(read()?.total).toBe(1);
  });

  it('fails the whole read, so a caller never takes a partial queue for the real one', () => {
    getResponse.mockReturnValue(throwError(() => new Error('boom')));
    const error = vi.fn();

    service().page(query, scope).subscribe({ error });

    expect(error).toHaveBeenCalled();
  });

  it('asks nothing when the scope has no challenges', () => {
    const result = read({}, { ...scope, challenges: [] });

    expect(getResponse).not.toHaveBeenCalled();
    expect(result).toEqual({ items: [], total: 0 });
  });

  it('countReadsTheTotalWithOneRow', () => {
    getResponse.mockReturnValue(
      of(response([{ attemptId: 'a1', studentId: 's1', status: 'SUBMITTED' }], 37)),
    );
    let count: number | undefined;

    service()
      .count('course-1')
      .subscribe(value => (count = value));

    const [url, options] = getResponse.mock.calls[0] as [
      string,
      { params: Record<string, unknown> },
    ];
    expect(url).toBe('/engine-challenge/courses/course-1/attempts');
    expect(options.params).toMatchObject({
      status: 'SUBMITTED,EVALUATING,PENDING_MANUAL',
      page: 0,
      size: 1,
    });
    expect(count).toBe(37);
  });

  it('looks the students of a search up in the participants and flags a search that is too broad', () => {
    rosterPage.mockReturnValue(
      of({
        content: [
          {
            userId: 's1',
            fullName: 'Ana Pérez',
            role: 'STUDENT',
            status: 'VALIDATED',
            email: 'a@x',
          },
        ],
        page: 0,
        size: 100,
        totalElements: 1,
        totalPages: 1,
      }),
    );
    let found: { students: ReadonlyMap<string, string>; tooBroad: boolean } | undefined;

    service()
      .searchStudents('course-1', 'ana')
      .subscribe(value => (found = value));

    expect(rosterPage).toHaveBeenCalledWith({
      cohortId: 'course-1',
      page: 0,
      size: 100,
      search: 'ana',
    });
    expect(found?.tooBroad).toBe(false);
    expect([...(found?.students ?? [])]).toEqual([['s1', 'Ana Pérez']]);

    rosterPage.mockReturnValue(
      of({ content: [], page: 0, size: 100, totalElements: 101, totalPages: 2 }),
    );
    service()
      .searchStudents('course-1', 'mar')
      .subscribe(value => (found = value));

    expect(found?.tooBroad).toBe(true);
  });

  it('sends theory to the teacher attempt page and practice to the review', () => {
    const base = { attemptId: 'a1' } as PendingCorrection;
    expect(pendingReviewCommands({ ...base, contentType: 'THEORETICAL' })).toEqual([
      '/challenges/theoretical/teacher/attempts',
      'a1',
    ]);
    expect(pendingReviewCommands({ ...base, contentType: 'PRACTICAL' })).toEqual([
      '/challenges/practical/attempts',
      'a1',
      'review',
    ]);
  });
});
