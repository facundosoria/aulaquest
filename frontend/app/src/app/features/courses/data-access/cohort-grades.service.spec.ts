import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ApplicationRef, signal } from '@angular/core';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  AttemptHistoryQuery,
  CourseGradeBreakdown,
  GradebookColumn,
  GradebookPage,
  GradebookSnapshot,
} from './cohort-grades.models';
import { CohortGradesService } from './cohort-grades.service';

const roadmapUrl = '/api/roadmap/courses/cohort-1';
const participantsUrl = '/api/course/course-cohorts/cohort-1/participants';
const matrixUrl = '/api/engine-challenge/courses/cohort-1/grades/matrix';

const roadmap = {
  success: true,
  timestamp: '2026-10-17T10:00:00Z',
  data: {
    id: 'roadmap-1',
    course_id: 'cohort-1',
    sections: [
      {
        id: 's1',
        name: 'Unit 1',
        sort_order: 1,
        nodes: [
          { id: 'n1', name: 'Loops', sort_order: 1, mandatory: true, challenge_id: 'c1' },
          { id: 'n2', name: 'Extra', sort_order: 2, mandatory: false, challenge_id: 'c2' },
        ],
      },
    ],
  },
};

const participant = (userId: string, name: string): object => ({
  id: 'enrollment-' + userId,
  user_id: userId,
  full_name: name,
  email: userId + '@utn.edu.ar',
  role: 'STUDENT',
  status: 'VALIDATED',
});

describe('CohortGradesService', () => {
  let service: CohortGradesService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(),
      ],
    });
    service = TestBed.inject(CohortGradesService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('loads only the authenticated student history of the current course and reacts to scope changes', async () => {
    const course = signal<string | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.ownBreakdown(course));
    TestBed.tick();
    http.expectNone(request => request.url.includes('/grade/breakdown'));
    course.set('cohort-1');
    TestBed.tick();
    const request = http.expectOne(
      '/api/engine-challenge/courses/cohort-1/students/me/grade/breakdown',
    );
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.method).toBe('GET');
    request.flush({ student_id: 'own-student', challenges: [] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.studentId).toBe('own-student');
    course.set('cohort-2');
    TestBed.tick();
    expect(resource.hasValue()).toBe(false);
    http
      .expectOne('/api/engine-challenge/courses/cohort-2/students/me/grade/breakdown')
      .flush({ student_id: 'own-student', challenges: [] });
    resource.destroy();
  });

  const historyUrl = '/api/engine-challenge/courses/cohort-1/students/me/grade/attempt-history';
  const historyPage = {
    data: [],
    pagination: { page: 0, page_size: 8, total_items: 0, total_pages: 0 },
    summary: {
      student_id: 'own-student',
      final_score: 75,
      status: 'APPROVED',
      rule: 'BEST',
      approval_threshold: 60,
      calculated_at: null,
      challenges_total: 12,
      challenges_passed: 7,
      mandatory_total: 8,
      mandatory_passed: 5,
      pending_correction: 1,
      xp: 1200,
      coins: 340,
    },
    success: true,
    timestamp: '2026-11-06T10:00:00Z',
  };

  describe('ownAttemptHistory', () => {
    it('waits for a course, then asks the first page quietly with only page and page size', async () => {
      const query = signal<AttemptHistoryQuery | undefined>({
        courseId: undefined,
        page: 0,
        pageSize: 8,
      });
      const resource = TestBed.runInInjectionContext(() => service.ownAttemptHistory(query));
      TestBed.tick();
      http.expectNone(request => request.url.includes('/attempt-history'));
      query.set({ courseId: 'cohort-1', page: 0, pageSize: 8, search: '   ' });
      TestBed.tick();
      const request = http.expectOne(request => request.url === historyUrl);
      expect(request.request.params.keys().sort()).toEqual(['page', 'page_size']);
      expect(request.request.params.get('page')).toBe('0');
      expect(request.request.params.get('page_size')).toBe('8');
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(historyPage);
      await TestBed.inject(ApplicationRef).whenStable();
      expect(resource.value()?.summary.finalScore).toBe(75);
      expect(resource.value()?.summary).toMatchObject({
        challengesTotal: 12,
        challengesPassed: 7,
        mandatoryTotal: 8,
        mandatoryPassed: 5,
        pendingCorrection: 1,
      });
      expect(resource.value()?.pagination.totalPages).toBe(0);
      resource.destroy();
    });

    it('sends the filters exactly as the contract expects and refetches when they change', () => {
      const query = signal<AttemptHistoryQuery>({ courseId: 'cohort-1', page: 0, pageSize: 8 });
      const resource = TestBed.runInInjectionContext(() => service.ownAttemptHistory(query));
      TestBed.tick();
      http.expectOne(request => request.url === historyUrl).flush(historyPage);
      query.set({
        courseId: 'cohort-1',
        page: 2,
        pageSize: 6,
        search: ' bucles ',
        state: 'pendingCorrection',
        type: 'THEORETICAL',
      });
      TestBed.tick();
      const request = http.expectOne(request => request.url === historyUrl);
      const params = request.request.params;
      expect(params.get('page')).toBe('2');
      expect(params.get('page_size')).toBe('6');
      expect(params.get('search')).toBe('bucles');
      expect(params.get('state')).toBe('pendingCorrection');
      expect(params.get('type')).toBe('THEORETICAL');
      expect(params.has('challenge_id')).toBe(false);
      request.flush(historyPage);
      resource.destroy();
    });

    it('sends the deep-link challenge and exposes the focus answer', async () => {
      const query = signal<AttemptHistoryQuery>({
        courseId: 'cohort-1',
        page: 0,
        pageSize: 8,
        challengeId: 'c-42',
      });
      const resource = TestBed.runInInjectionContext(() => service.ownAttemptHistory(query));
      TestBed.tick();
      const request = http.expectOne(request => request.url === historyUrl);
      expect(request.request.params.get('challenge_id')).toBe('c-42');
      expect(request.request.params.has('state')).toBe(false);
      expect(request.request.params.has('type')).toBe(false);
      request.flush({ ...historyPage, focus: { found: true, page: 1, index: 3 } });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(resource.value()?.focus).toEqual({ found: true, page: 1, index: 3 });
      resource.destroy();
    });
  });

  const participantsPage = (page: number): TestRequest =>
    http.expectOne(
      request =>
        request.url === participantsUrl &&
        request.params.get('role') === 'STUDENT' &&
        request.params.get('page') === String(page) &&
        request.params.get('size') === '100',
    );

  it('loads roadmap and every roster page, then the whole cohort matrix scoped to its challenges', () => {
    let result: GradebookSnapshot | undefined;
    service.loadGradebook({ cohortId: 'cohort-1' }).subscribe(value => (result = value));

    const roadmapRequest = http.expectOne(roadmapUrl);
    expect(roadmapRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    roadmapRequest.flush(roadmap);
    participantsPage(0).flush({
      content: [participant('u2', 'Zoe')],
      page: 0,
      size: 100,
      total_elements: 2,
      total_pages: 2,
    });
    participantsPage(1).flush({
      content: [participant('u1', 'Ana')],
      page: 1,
      size: 100,
      total_elements: 2,
      total_pages: 2,
    });

    const matrixRequest = http.expectOne(request => request.url === matrixUrl);
    expect(matrixRequest.request.method).toBe('POST');
    expect(matrixRequest.request.urlWithParams).toBe(matrixUrl);
    expect(matrixRequest.request.body).toEqual({
      challenge_ids: ['c1', 'c2'],
      mandatory_challenge_ids: ['c1'],
    });
    matrixRequest.flush({
      course_id: 'cohort-1',
      calculated_at: '2026-10-17T10:00:00',
      rule: 'AVERAGE_MANDATORY',
      approval_threshold: 60,
      challenges: [
        {
          challenge_id: 'c1',
          title: 'Loops TP',
          content_type: 'PRACTICAL',
          mandatory: true,
          weight: 1,
          approval_threshold: 60,
        },
      ],
      rows: [
        {
          student_id: 'u1',
          final_score: 80,
          status: 'APPROVED',
          cells: [
            {
              challenge_id: 'c1',
              counted_score: 80,
              counted_attempt_id: 'a1',
              verdict: 'PASSED',
              status: 'COMPLETED',
              attempts_used: 1,
              pending_correction: false,
            },
          ],
        },
      ],
    });

    expect(result?.students.map(student => student.fullName)).toEqual(['Ana', 'Zoe']);
    // c2 is on the roadmap but Motor did not grade it (e.g. a draft), so it is not a column.
    expect(result?.columns.map(column => [column.challengeId, column.title])).toEqual([
      ['c1', 'Loops TP'],
    ]);
    expect(result?.matrix?.rows[0]).toMatchObject({ studentId: 'u1', finalScore: 80 });
  });

  it('walks every roster page of the matrix when Motor pages a course larger than 200 students', () => {
    let result: GradebookSnapshot | undefined;
    service.loadGradebook({ cohortId: 'cohort-1' }).subscribe(value => (result = value));

    http.expectOne(roadmapUrl).flush(roadmap);
    participantsPage(0).flush({
      content: [participant('u1', 'Ana')],
      page: 0,
      size: 100,
      total_elements: 1,
      total_pages: 1,
    });
    const matrixPage = (rows: string[]): object => ({
      course_id: 'cohort-1',
      calculated_at: null,
      rule: 'AVERAGE_MANDATORY',
      approval_threshold: 60,
      challenges: [],
      rows: rows.map(id => ({
        student_id: id,
        final_score: null,
        status: 'IN_PROGRESS',
        cells: [],
      })),
      total_elements: 205,
    });
    const first = http.expectOne(request => request.url === matrixUrl);
    // The first page keeps Motor's defaults: the same request as before paging.
    expect(first.request.urlWithParams).toBe(matrixUrl);
    first.flush(matrixPage(Array.from({ length: 200 }, (_, index) => 's' + index)));
    const second = http.expectOne(request => request.url === matrixUrl);
    expect(second.request.params.get('page')).toBe('1');
    expect(second.request.body).toEqual({
      challenge_ids: ['c1', 'c2'],
      mandatory_challenge_ids: ['c1'],
    });
    second.flush(matrixPage(['s200', 's201', 's202', 's203', 's204']));

    expect(result?.matrix?.rows).toHaveLength(205);
    expect(result?.matrix?.rows.at(-1)?.studentId).toBe('s204');
  });

  it('keeps the request line short however many challenges the course has', () => {
    const nodes = Array.from({ length: 120 }, (_, index) => ({
      id: 'n' + index,
      name: 'Challenge ' + index,
      sort_order: index + 1,
      mandatory: true,
      challenge_id: '00000000-0000-4000-8000-' + String(index).padStart(12, '0'),
    }));
    const largeRoadmap = {
      ...roadmap,
      data: { ...roadmap.data, sections: [{ id: 's1', name: 'Unit 1', sort_order: 1, nodes }] },
    };
    service.loadGradebook({ cohortId: 'cohort-1' }).subscribe();

    http.expectOne(roadmapUrl).flush(largeRoadmap);
    participantsPage(0).flush({
      content: [],
      page: 0,
      size: 100,
      total_elements: 0,
      total_pages: 1,
    });

    const matrixRequest = http.expectOne(request => request.url === matrixUrl);
    expect(matrixRequest.request.method).toBe('POST');
    // Gateway rejects a request line over 4096 bytes with 414: nothing of the scope goes in the URL.
    expect(matrixRequest.request.urlWithParams).toBe(matrixUrl);
    const body = matrixRequest.request.body as {
      challenge_ids: string[];
      mandatory_challenge_ids: string[];
    };
    expect(body.challenge_ids).toHaveLength(120);
    expect(body.mandatory_challenge_ids).toHaveLength(120);
    matrixRequest.flush({
      course_id: 'cohort-1',
      calculated_at: null,
      rule: 'AVERAGE_MANDATORY',
      approval_threshold: 60,
      challenges: [],
      rows: [],
    });
  });

  it('treats a cohort without a roadmap as having nothing to grade and does not ask Motor', () => {
    let result: GradebookSnapshot | undefined;
    service.loadGradebook({ cohortId: 'cohort-1' }).subscribe(value => (result = value));

    http
      .expectOne(roadmapUrl)
      .flush({ message: 'not found' }, { status: 404, statusText: 'Not Found' });
    participantsPage(0).flush({
      content: [],
      page: 0,
      size: 100,
      total_elements: 0,
      total_pages: 0,
    });

    expect(result).toEqual({ columns: [], students: [], matrix: null });
  });

  it('fails when the roadmap fails for any other reason', () => {
    let failed: unknown;
    service
      .loadGradebook({ cohortId: 'cohort-1' })
      .subscribe({ error: (error: unknown) => (failed = error) });

    const roster = participantsPage(0);
    http.expectOne(roadmapUrl).flush({}, { status: 500, statusText: 'Server Error' });

    expect(failed).toBeTruthy();
    // The roster read is dropped too: a failed gradebook loads nothing else.
    expect(roster.cancelled).toBe(true);
  });

  it('rejects an inconsistent roster page instead of showing a partial gradebook', () => {
    let failed: unknown;
    service
      .loadGradebook({ cohortId: 'cohort-1' })
      .subscribe({ error: (error: unknown) => (failed = error) });

    http.expectOne(roadmapUrl).flush(roadmap);
    participantsPage(0).flush({
      content: [],
      page: 0,
      size: 100,
      total_elements: 5,
      total_pages: 2,
    });

    expect(failed).toBeInstanceOf(Error);
  });

  it('reads one student breakdown scoped to the gradebook columns', () => {
    let result: CourseGradeBreakdown | undefined;
    service
      .loadBreakdown({
        cohortId: 'cohort-1',
        studentId: 'u1',
        columns: [
          {
            challengeId: 'c1',
            title: 'Loops',
            sectionId: 's1',
            sectionName: 'Unit 1',
            mandatory: false,
            approvalThreshold: null,
          },
        ],
      })
      .subscribe(value => (result = value));

    const request = http.expectOne(
      req => req.url === '/api/engine-challenge/courses/cohort-1/students/u1/grade/breakdown',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.params.keys()).toEqual([]);
    expect(request.request.body).toEqual({ challenge_ids: ['c1'] });
    request.flush({
      student_id: 'u1',
      final_score: 80,
      status: 'APPROVED',
      rule: 'AVERAGE_ALL',
      approval_threshold: 60,
      calculated_at: null,
      challenges: [],
    });

    expect(result).toMatchObject({ studentId: 'u1', finalScore: 80, approvalThreshold: 60 });
  });

  it('reads the roadmap and then the breakdown of one student for the staff view', async () => {
    const target = signal<{ cohortId: string; studentId: string } | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.studentBreakdown(target));
    TestBed.tick();
    http.expectNone(roadmapUrl);

    target.set({ cohortId: 'cohort-1', studentId: 'u1' });
    TestBed.tick();
    http.expectOne(roadmapUrl).flush(roadmap);
    const request = http.expectOne(
      req => req.url === '/api/engine-challenge/courses/cohort-1/students/u1/grade/breakdown',
    );
    // The staff view goes through the same POST read, so its scope is in the body too.
    expect(request.request.method).toBe('POST');
    expect(request.request.params.keys()).toEqual([]);
    expect(request.request.body).toEqual({
      challenge_ids: ['c1', 'c2'],
      mandatory_challenge_ids: ['c1'],
    });
    request.flush({
      student_id: 'u1',
      final_score: 80,
      status: 'APPROVED',
      rule: 'AVERAGE_ALL',
      approval_threshold: 60,
      calculated_at: null,
      challenges: [],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()).toMatchObject({ studentId: 'u1', finalScore: 80 });
  });

  it('does not ask Motor for the breakdown of a cohort that has no roadmap', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.studentBreakdown(() => ({ cohortId: 'cohort-1', studentId: 'u1' })),
    );
    TestBed.tick();
    http.expectOne(roadmapUrl).flush({}, { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();

    http.expectNone(req => req.url.includes('/grade/breakdown'));
    expect(resource.value()).toBeUndefined();
    expect(resource.error()).toBeUndefined();
  });

  describe('scope in the request body (414 URI Too Long)', () => {
    const columnsFor = (count: number, mandatoryEvery = 0): GradebookColumn[] =>
      Array.from({ length: count }, (_, index) => ({
        challengeId: 'challenge-' + index,
        title: 'Challenge ' + index,
        sectionId: 's1',
        sectionName: 'Unit 1',
        mandatory: mandatoryEvery > 0 && index % mandatoryEvery === 0,
        approvalThreshold: null,
      }));

    it('sends the 37 challenges of a large commission in the body, keeping the URL short', () => {
      service
        .loadBreakdown({ cohortId: 'cohort-1', studentId: 'u1', columns: columnsFor(37, 2) })
        .subscribe();

      const request = http.expectOne(
        req => req.url === '/api/engine-challenge/courses/cohort-1/students/u1/grade/breakdown',
      );
      expect(request.request.method).toBe('POST');
      expect(request.request.urlWithParams).toBe(
        '/api/engine-challenge/courses/cohort-1/students/u1/grade/breakdown',
      );
      const body = request.request.body as {
        challenge_ids: string[];
        mandatory_challenge_ids: string[];
      };
      expect(body.challenge_ids).toHaveLength(37);
      expect(body.mandatory_challenge_ids).toHaveLength(19);
      request.flush({ student_id: 'u1', challenges: [] });
    });

    it('omits the mandatory list when no challenge is mandatory', () => {
      service
        .loadBreakdown({ cohortId: 'cohort-1', studentId: 'u1', columns: columnsFor(3) })
        .subscribe();

      const request = http.expectOne(req => req.url.endsWith('/students/u1/grade/breakdown'));
      expect(request.request.body).toEqual({
        challenge_ids: ['challenge-0', 'challenge-1', 'challenge-2'],
      });
      expect(Object.keys(request.request.body as object)).not.toContain('mandatory_challenge_ids');
      request.flush({ student_id: 'u1', challenges: [] });
    });

    it('never sends camelCase keys to Motor', () => {
      service
        .loadBreakdown({ cohortId: 'cohort-1', studentId: 'u1', columns: columnsFor(2, 1) })
        .subscribe();

      const request = http.expectOne(req => req.url.endsWith('/students/u1/grade/breakdown'));
      const keys = Object.keys(request.request.body as object);
      expect(keys).toEqual(['challenge_ids', 'mandatory_challenge_ids']);
      expect(keys).not.toContain('challengeIds');
      request.flush({ student_id: 'u1', challenges: [] });
    });

    it('keeps the error toast silenced on the POST read', () => {
      service
        .loadBreakdown({ cohortId: 'cohort-1', studentId: 'u1', columns: columnsFor(1) })
        .subscribe();

      const request = http.expectOne(req => req.url.endsWith('/students/u1/grade/breakdown'));
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ student_id: 'u1', challenges: [] });
    });
  });

  describe('rosterPage', () => {
    it('sends exact query parameter names in snake_case and omits empty filters', () => {
      service
        .rosterPage({
          cohortId: 'cohort-1',
          page: 0,
          size: 10,
          search: '   ',
          groupId: null,
        })
        .subscribe();

      const request = http.expectOne(req => req.url === participantsUrl);
      const params = request.request.params;
      expect(params.keys().sort()).toEqual(['page', 'role', 'size', 'status']);
      expect(params.get('page')).toBe('0');
      expect(params.get('size')).toBe('10');
      expect(params.get('role')).toBe('STUDENT');
      expect(params.get('status')).toBe('VALIDATED');
      expect(params.has('search')).toBe(false);
      expect(params.has('group_id')).toBe(false);
      expect(params.has('groupId')).toBe(false);
      expect(params.has('pageSize')).toBe(false);
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ content: [], page: 0, size: 10, total_elements: 0, total_pages: 0 });
    });

    it('sends search, group_id and focus_user_id when non-blank', () => {
      service
        .rosterPage({
          cohortId: 'cohort-1',
          page: 1,
          size: 10,
          search: 'perez',
          groupId: 'g-1',
          focusUserId: 'u-42',
        })
        .subscribe();

      const request = http.expectOne(req => req.url === participantsUrl);
      const params = request.request.params;
      expect(params.get('search')).toBe('perez');
      expect(params.get('group_id')).toBe('g-1');
      expect(params.get('focus_user_id')).toBe('u-42');
      expect(params.has('groupId')).toBe(false);
      expect(params.has('focusUserId')).toBe(false);
      request.flush({
        content: [],
        page: 2,
        size: 10,
        total_elements: 1,
        total_pages: 3,
        focus: { found: true, page: 2, index: 0 },
      });
    });

    it('rejects malformed pagination responses', () => {
      let error: Error | undefined;
      service.rosterPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe({
        error: (e: unknown) => {
          error = e as Error;
        },
      });

      http
        .expectOne(req => req.url === participantsUrl)
        .flush({ content: [], page: 1, size: 10, total_elements: 10, total_pages: 2 });

      expect(error).toBeDefined();
      expect(error?.message).toContain('Invalid pagination');
    });

    it('accepts an empty content when on or past the last page', () => {
      let result: unknown;
      service
        .rosterPage({ cohortId: 'cohort-1', page: 3, size: 10 })
        .subscribe(val => (result = val));

      http
        .expectOne(req => req.url === participantsUrl)
        .flush({ content: [], page: 3, size: 10, total_elements: 25, total_pages: 3 });

      expect(result).toBeDefined();
    });
  });

  describe('gradebookPage and loadGradebookPage', () => {
    it('runs roadmap and roster in parallel, then queries Motor with studentIds and full challenge scope', () => {
      let result: GradebookPage | undefined;
      service
        .loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 })
        .subscribe(val => (result = val));

      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [participant('u2', 'Zoe'), participant('u1', 'Ana')],
          page: 0,
          size: 10,
          total_elements: 2,
          total_pages: 1,
        });

      const matrixRequest = http.expectOne(matrixUrl);
      expect(matrixRequest.request.body).toEqual({
        student_ids: ['u2', 'u1'],
        challenge_ids: ['c1', 'c2'],
        mandatory_challenge_ids: ['c1'],
      });
      matrixRequest.flush({
        course_id: 'cohort-1',
        calculated_at: null,
        rule: 'AVERAGE_MANDATORY',
        approval_threshold: 60,
        challenges: [
          {
            challenge_id: 'c1',
            title: 'Loops',
            content_type: 'PRACTICAL',
            mandatory: true,
            weight: 1,
            approval_threshold: 60,
          },
          {
            challenge_id: 'c2',
            title: 'Extra',
            content_type: 'PRACTICAL',
            mandatory: false,
            weight: 1,
            approval_threshold: 60,
          },
        ],
        rows: [
          { student_id: 'u2', final_score: 90, status: 'APPROVED', cells: [] },
          { student_id: 'u1', final_score: 50, status: 'FAILED', cells: [] },
        ],
      });

      expect(result).toBeDefined();
      expect(result?.students.map(s => s.userId)).toEqual(['u2', 'u1']);
      expect(result?.columns.map(c => c.challengeId)).toEqual(['c1', 'c2']);
      expect(result?.pagination).toEqual({
        page: 0,
        size: 10,
        totalElements: 2,
        totalPages: 1,
      });
    });

    it('does NOT call Motor on an empty roster page', () => {
      let result: GradebookPage | undefined;
      service
        .loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 })
        .subscribe(val => (result = val));

      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      http.expectNone(matrixUrl);
      expect(result).toBeDefined();
      expect(result?.matrix).toBeNull();
      expect(result?.students).toEqual([]);
      expect(result?.columns).toHaveLength(2);
    });

    it('treats 404 roadmap as no columns and does not call Motor', () => {
      let result: GradebookPage | undefined;
      service
        .loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 })
        .subscribe(val => (result = val));

      http
        .expectOne(roadmapUrl)
        .flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [participant('u1', 'Ana')],
          page: 0,
          size: 10,
          total_elements: 1,
          total_pages: 1,
        });

      http.expectNone(matrixUrl);
      expect(result?.columns).toEqual([]);
      expect(result?.matrix).toBeNull();
    });

    it('caches roadmap per cohort and caches gradebook pages', () => {
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      // Second load for page 1: roadmap should not be re-requested
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 1, size: 10 }).subscribe();
      http.expectNone(roadmapUrl);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 1,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      // Third load for page 0: served from page cache! No HTTP request at all
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http.expectNone(req => req.url === participantsUrl);

      // Clearing the pages forces a new page read but keeps the roadmap (search and group changes)
      service.clearGradebookCache();
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http.expectNone(roadmapUrl);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      // Resetting both caches (entering or leaving the screen) reads the roadmap again
      service.resetGradebookCaches();
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });
    });

    it('legacy loadGradebook reads the roadmap on every load without cache', () => {
      service.loadGradebook({ cohortId: 'cohort-1' }).subscribe();
      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 100,
          total_elements: 0,
          total_pages: 0,
        });
      http.expectOne(matrixUrl).flush({
        course_id: 'cohort-1',
        calculated_at: null,
        rule: 'AVERAGE_MANDATORY',
        approval_threshold: 60,
        challenges: [],
        rows: [],
      });

      // Second legacy load: must request roadmap again!
      service.loadGradebook({ cohortId: 'cohort-1' }).subscribe();
      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 100,
          total_elements: 0,
          total_pages: 0,
        });
      http.expectOne(matrixUrl).flush({
        course_id: 'cohort-1',
        calculated_at: null,
        rule: 'AVERAGE_MANDATORY',
        approval_threshold: 60,
        challenges: [],
        rows: [],
      });
    });

    it('never caches 404 roadmap result in paged path', () => {
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http
        .expectOne(roadmapUrl)
        .flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      // Second paged load for page 1: roadmap 404 was NOT cached, so roadmap is requested again
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 1, size: 10 }).subscribe();
      http
        .expectOne(roadmapUrl)
        .flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 1,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });
    });

    it('caps the pageCache to max 6 entries, dropping the oldest', () => {
      // Prime roadmap cache
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });

      // Load pages 1 to 6 (so pages 0 to 6 = 7 distinct pages)
      for (let p = 1; p <= 6; p++) {
        service.loadGradebookPage({ cohortId: 'cohort-1', page: p, size: 10 }).subscribe();
        http
          .expectOne(req => req.url === participantsUrl)
          .flush({
            content: [],
            page: p,
            size: 10,
            total_elements: 0,
            total_pages: 0,
          });
      }

      // Page 6 is still cached: served without HTTP
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 6, size: 10 }).subscribe();
      http.expectNone(req => req.url === participantsUrl);

      // Page 0 was the oldest and must have been dropped (cap = 6): requests HTTP
      service.loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10 }).subscribe();
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [],
          page: 0,
          size: 10,
          total_elements: 0,
          total_pages: 0,
        });
    });

    it('drops the least recently used page, not the oldest one read', () => {
      const emptyPage = (page: number): object => ({
        content: [],
        page,
        size: 10,
        total_elements: 0,
        total_pages: 0,
      });
      const load = (page: number): void => {
        service.loadGradebookPage({ cohortId: 'cohort-1', page, size: 10 }).subscribe();
      };

      load(0);
      http.expectOne(roadmapUrl).flush(roadmap);
      http.expectOne(req => req.url === participantsUrl).flush(emptyPage(0));
      for (let p = 1; p <= 5; p++) {
        load(p);
        http.expectOne(req => req.url === participantsUrl).flush(emptyPage(p));
      }

      // Reading page 0 again makes it the most recently used one, so page 1 is now the oldest
      load(0);
      http.expectNone(req => req.url === participantsUrl);

      load(6);
      http.expectOne(req => req.url === participantsUrl).flush(emptyPage(6));

      load(0);
      http.expectNone(req => req.url === participantsUrl);

      load(1);
      http.expectOne(req => req.url === participantsUrl).flush(emptyPage(1));
    });

    it('stores deep link focus result under plain page key avoiding duplicate requests', () => {
      service
        .loadGradebookPage({ cohortId: 'cohort-1', page: 0, size: 10, focusUserId: 'u2' })
        .subscribe();

      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({
          content: [participant('u2', 'Bravo')],
          page: 2,
          size: 10,
          total_elements: 25,
          total_pages: 3,
          focus: { found: true, page: 2, index: 0 },
        });

      const matrixReq = http.expectOne(matrixUrl);
      expect(matrixReq.request.body).toEqual({
        student_ids: ['u2'],
        challenge_ids: ['c1', 'c2'],
        mandatory_challenge_ids: ['c1'],
      });
      matrixReq.flush({
        course_id: 'cohort-1',
        calculated_at: null,
        rule: 'AVERAGE_MANDATORY',
        approval_threshold: 60,
        challenges: [],
        rows: [{ student_id: 'u2', final_score: 90, status: 'APPROVED', cells: [] }],
      });

      // Subsequent request for plain page 2 (after component clears focusUserId): hits cache!
      let cachedPage: GradebookPage | undefined;
      service
        .loadGradebookPage({ cohortId: 'cohort-1', page: 2, size: 10 })
        .subscribe(val => (cachedPage = val));

      http.expectNone(req => req.url === participantsUrl);
      http.expectNone(matrixUrl);
      expect(cachedPage).toBeDefined();
      expect(cachedPage?.students[0].userId).toBe('u2');
    });

    it('prefetches next page quietly and ignores failure without error', () => {
      let prefetched: GradebookPage | null | undefined;
      service
        .prefetchGradebookPage({ cohortId: 'cohort-1', page: 1, size: 10 })
        .subscribe(val => (prefetched = val));

      http.expectOne(roadmapUrl).flush(roadmap);
      http
        .expectOne(req => req.url === participantsUrl)
        .flush({ message: 'Server error' }, { status: 500, statusText: 'Server Error' });

      expect(prefetched).toBeNull();
    });
  });

  describe('loadGradebookBatch', () => {
    it('fetches one roster page with size=100 and reads matrix with studentIds', () => {
      let batchResult: { rows: unknown[]; page: number; totalPages: number } | undefined;
      const columns = [
        {
          challengeId: 'c1',
          title: 'Loops',
          sectionId: 's1',
          sectionName: 'Unit 1',
          mandatory: true,
          approvalThreshold: 60,
        },
      ];

      service
        .loadGradebookBatch({ cohortId: 'cohort-1', page: 0, size: 100, search: 'ana' }, columns)
        .subscribe(val => (batchResult = val));

      const rosterReq = http.expectOne(req => req.url === participantsUrl);
      expect(rosterReq.request.params.get('size')).toBe('100');
      expect(rosterReq.request.params.get('search')).toBe('ana');
      rosterReq.flush({
        content: [participant('u1', 'Ana')],
        page: 0,
        size: 100,
        total_elements: 1,
        total_pages: 1,
      });

      const matrixReq = http.expectOne(matrixUrl);
      expect(matrixReq.request.body).toEqual({
        student_ids: ['u1'],
        challenge_ids: ['c1'],
        mandatory_challenge_ids: ['c1'],
      });
      matrixReq.flush({
        course_id: 'cohort-1',
        calculated_at: null,
        rule: 'AVERAGE_MANDATORY',
        approval_threshold: 60,
        challenges: [],
        rows: [{ student_id: 'u1', final_score: 80, status: 'APPROVED', cells: [] }],
      });

      expect(batchResult).toBeDefined();
      expect(batchResult?.rows).toHaveLength(1);
    });
  });
});
