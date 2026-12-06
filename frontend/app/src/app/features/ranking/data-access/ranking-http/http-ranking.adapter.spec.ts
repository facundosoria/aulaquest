import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { WritableSignal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { environment } from '../../../../../environments/environment';
import { AuthService } from '../../../../core/auth/auth.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';
import { RankingLoadError } from '../ranking-data.port';
import { StaffRankingView, StudentRankingView } from '../ranking.models';
import { HttpRankingAdapter, rankingFailureOf } from './http-ranking.adapter';

const COURSE = 'cccccccc-0000-0000-0000-000000000001';
const ME = '11111111-2222-3333-4444-555555555555';
const URL = `${environment.apiUrl}/roadmap/courses/${COURSE}/ranking`;
const STUDENTS_URL = `${environment.apiUrl}/course/course-cohorts/${COURSE}/participants?role=STUDENT&page=0&size=100`;

/** A row exactly as tpi-roadmap serialises it: snake_case, nulls of the row omitted. */
function wireRow(
  position: number,
  identity: Record<string, string>,
  tiebreak = position === 1 ? 'lost_lives' : null,
): Record<string, unknown> {
  return {
    ...identity,
    xp_total: 900 - position,
    position,
    percentile: 100,
    zone: 'none',
    stats: {
      level: 2,
      badges: 1,
      lost_lives: null,
      completed_exercises: 4,
      mandatory_passed_pct: 50,
      tiebreak,
    },
  };
}

function envelope(data: unknown): Record<string, unknown> {
  return { data, success: true, timestamp: '2026-10-08T00:00:00Z' };
}

describe('HttpRankingAdapter', () => {
  let adapter: HttpRankingAdapter;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpRankingAdapter,
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({
              id: ME,
              email: 'usuario118@example.com',
              firstName: 'Camila',
              lastName: 'Sosa',
              role: 'student',
              legajo: '90001',
            }),
          },
        },
      ],
    });
    adapter = TestBed.inject(HttpRankingAdapter);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks tpi-roadmap for the ranking of the course', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('GET');
    request.flush(envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 }));
    http.expectOne(STUDENTS_URL).flush({ content: [] });

    expect(await pending).toMatchObject({
      role: 'TEACHER',
      rows: [],
      cutoffs: null,
      totalEnrolled: 0,
      availableGroups: [],
    });
  });

  it('sends staff paging, sorting, search, zone and group filters to Roadmap', async () => {
    const pending = firstValueFrom(
      adapter.getRanking(COURSE, 'group-7', {
        page: 2,
        size: 20,
        sort: 'xp,desc',
        q: 'Sosa',
        zone: 'p90',
      }),
    );

    const request = http.expectOne(
      `${URL}?group_id=group-7&page=2&size=20&sort=xp%2Cdesc&q=Sosa&zone=p90`,
    );
    request.flush(
      envelope({
        role: 'STAFF',
        rows: [],
        cutoffs: { p90: 2, p10: 18 },
        total_enrolled: 30,
        page: 2,
        size: 20,
        total_elements: 7,
        total_pages: 1,
      }),
    );
    http.expectOne(STUDENTS_URL).flush({ content: [] });

    expect(await pending).toMatchObject({
      role: 'TEACHER',
      page: { page: 2, size: 20, totalElements: 7, totalPages: 1 },
    });
  });

  it('fetches every staff page sequentially when an action needs the full ranking', async () => {
    const pending = firstValueFrom(
      adapter.getRanking(COURSE, null, { page: 0, size: 1, sort: 'pos,asc', allPages: true }),
    );
    http.expectOne(`${URL}?page=0&size=1&sort=pos%2Casc`).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'u1' })],
        cutoffs: null,
        total_enrolled: 2,
        page: 0,
        size: 1,
        total_elements: 2,
        total_pages: 2,
      }),
    );
    const secondPage = http.expectOne(`${URL}?page=1&size=1&sort=pos%2Casc`);
    secondPage.flush(
      envelope({
        role: 'STAFF',
        rows: [{ ...wireRow(2, { student_id: 'u2' }), cut: 'p90', gap_before: true }],
        cutoffs: null,
        total_enrolled: 2,
        page: 1,
        size: 1,
        total_elements: 2,
        total_pages: 2,
      }),
    );
    http.expectOne(STUDENTS_URL).flush({ content: [] });
    http.expectOne(req => req.url.endsWith('/users/profile/u1')).flush(null);
    http.expectOne(req => req.url.endsWith('/users/profile/u2')).flush(null);

    const view = (await pending) as StaffRankingView;
    expect(view.rows.map(row => row.studentId)).toEqual(['u1', 'u2']);
    expect(view.rows[1]).toMatchObject({ cut: 'p90', gapBefore: true });
  });

  it('keeps the official row numbers across a page break in a legacy staff tie', async () => {
    const pending = firstValueFrom(
      adapter.getRanking(COURSE, null, { page: 1, size: 20, sort: 'pos,asc' }),
    );
    http.expectOne(`${URL}?page=1&size=20&sort=pos%2Casc`).flush(
      envelope({
        role: 'STAFF',
        rows: [
          { ...wireRow(16, { student_id: 'u1' }, 'shared'), percentile: 35 },
          { ...wireRow(16, { student_id: 'u2' }, 'shared'), percentile: 35 },
          { ...wireRow(16, { student_id: 'u3' }, 'shared'), display_position: 23, percentile: 35 },
        ],
        cutoffs: null,
        total_enrolled: 23,
        page: 1,
        size: 20,
        total_elements: 23,
        total_pages: 2,
      }),
    );
    http.expectOne(STUDENTS_URL).flush({ content: [] });
    for (const id of ['u1', 'u2', 'u3']) {
      http.expectOne(req => req.url.endsWith(`/users/profile/${id}`)).flush(null);
    }

    const view = (await pending) as StaffRankingView;
    expect(
      view.rows.map(row => [row.position, row.displayPosition, row.percentile, row.zone]),
    ).toEqual([
      [16, 21, 35, 'none'],
      [16, 22, 35, 'none'],
      [16, 23, 35, 'none'],
    ]);
  });

  it('uses the official roadmap and commission order to number ties in a sorted legacy response', async () => {
    const roadmapUrl = `${environment.apiUrl}/roadmap/roadmaps/roadmap-123/ranking`;
    const first = wireRow(2, { student_id: 'u2' }, 'shared');
    const second = wireRow(2, { student_id: 'u3' }, 'shared');
    const ranking = { role: 'STAFF', cutoffs: null, total_enrolled: 3 };
    const pending = firstValueFrom(
      adapter.getRoadmapRanking('roadmap-123', 'group-7', {
        query: { page: 0, size: 20, sort: 'name,asc', q: 'Ana' },
      }),
    );
    http.expectOne(`${roadmapUrl}?group_id=group-7&page=0&size=20&sort=name%2Casc&q=Ana`).flush(
      envelope({
        ...ranking,
        rows: [second, first],
        page: 0,
        size: 20,
        total_elements: 2,
        total_pages: 1,
      }),
    );
    http
      .expectOne(`${roadmapUrl}?group_id=group-7`)
      .flush(envelope({ ...ranking, rows: [wireRow(1, { student_id: 'u1' }), first, second] }));

    const view = (await pending) as StaffRankingView;
    expect(view.rows.map(row => [row.studentId, row.position, row.displayPosition])).toEqual([
      ['u3', 2, 3],
      ['u2', 2, 2],
    ]);
  });

  it('reads the new XP and SCORE cutoff payloads through the HTTP case converter', async () => {
    const ownRow = wireRow(1, { student_id: ME });
    const base = {
      role: 'STUDENT',
      visibility: 'COMPACT',
      me: ownRow,
      top3: [ownRow],
      bottom3: [],
      list: [ownRow],
      total_enrolled: 10,
    };

    const xpPending = firstValueFrom(adapter.getRanking(COURSE));
    http.expectOne(URL).flush(
      envelope({
        ...base,
        ranking_order: 'XP',
        cutoffs: {
          p90: { position: 1, zone: 'p90', xp_total: 899, stats: {} },
          p10: { position: 10, zone: 'p10', xp_total: 890, stats: {} },
        },
      }),
    );
    const xpView = (await xpPending) as StudentRankingView;
    expect(xpView.cutoffs).toEqual({
      p90: { position: 1, zone: 'p90', xpTotal: 899, avgScore: null },
      p10: { position: 10, zone: 'p10', xpTotal: 890, avgScore: null },
    });

    const scorePending = firstValueFrom(adapter.getRanking(COURSE));
    http.expectOne(URL).flush(
      envelope({
        ...base,
        ranking_order: 'SCORE',
        cutoffs: {
          p90: { position: 1, zone: 'p90', stats: { avg_score: 0 } },
          p10: { position: 10, zone: 'p10', stats: {} },
        },
      }),
    );
    const scoreView = (await scorePending) as StudentRankingView;
    expect(scoreView.cutoffs).toEqual({
      p90: { position: 1, zone: 'p90', xpTotal: null, avgScore: 0 },
      p10: { position: 10, zone: 'p10', xpTotal: null, avgScore: null },
    });
  });

  it('asks for a roadmap ranking with an optional group filter', async () => {
    const roadmapId = 'roadmap-123';
    const pending = firstValueFrom(adapter.getRoadmapRanking(roadmapId, 'group-7'));
    const request = http.expectOne(
      `${environment.apiUrl}/roadmap/roadmaps/${roadmapId}/ranking?group_id=group-7`,
    );
    expect(request.request.method).toBe('GET');
    request.flush(
      envelope({
        role: 'STUDENT',
        me: wireRow(1, { student_id: ME }),
        top3: [],
        bottom3: [],
        cutoffs: null,
        list: [],
        total_enrolled: 1,
      }),
    );
    expect((await pending).role).toBe('STUDENT');

    const withoutGroup = firstValueFrom(adapter.getRoadmapRanking(roadmapId));
    http.expectOne(`${environment.apiUrl}/roadmap/roadmaps/${roadmapId}/ranking`).flush(
      envelope({
        role: 'STUDENT',
        me: wireRow(1, { student_id: ME }),
        top3: [],
        bottom3: [],
        cutoffs: null,
        list: [],
        total_enrolled: 1,
      }),
    );
    expect((await withoutGroup).role).toBe('STUDENT');
  });

  it('reads the roster of the course once while the table changes, and again after a failure', async () => {
    const staff = envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 });
    const roster = (): void => {
      http.expectOne(STUDENTS_URL).flush({ content: [], total_pages: 1 });
    };

    const first = firstValueFrom(adapter.getRanking(COURSE));
    http.expectOne(URL).flush(staff);
    roster();
    await first;

    const second = firstValueFrom(adapter.getRanking(COURSE, null, { page: 1, size: 20 }));
    http.expectOne(req => req.url.startsWith(URL)).flush(staff);
    await second;
    http.expectNone(STUDENTS_URL);
  });

  it('does not keep a roster that could not be read', async () => {
    const staff = envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 });

    const first = firstValueFrom(adapter.getRanking(COURSE));
    http.expectOne(URL).flush(staff);
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    await first;

    const second = firstValueFrom(adapter.getRanking(COURSE));
    http.expectOne(URL).flush(staff);
    http.expectOne(STUDENTS_URL).flush({ content: [], total_pages: 1 });
    await second;
  });

  it('builds who is in each group from the participants it already reads', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http
      .expectOne(URL)
      .flush(envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 }));
    http.expectOne(STUDENTS_URL).flush({
      content: [
        {
          user_id: 'u1',
          groups: [
            { id: 'g1', name: 'Equipo 1' },
            { id: 'c1', name: 'Com. 1' },
          ],
        },
        { user_id: 'u2', groups: [{ id: 'g1', name: 'Equipo 1' }] },
        { user_id: 'u3', groups: [] },
      ],
    });
    const view = (await pending) as StaffRankingView;

    expect(view.groupMembers).toEqual([
      { id: 'g1', name: 'Equipo 1', memberIds: ['u1', 'u2'] },
      { id: 'c1', name: 'Com. 1', memberIds: ['u1'] },
    ]);
    expect(view.identityIncomplete).toBe(false);
  });

  it('combines all pages of a roadmap ranking with the roster of its course', async () => {
    const pending = firstValueFrom(
      adapter.getRoadmapRanking('roadmap-123', ' group-7 ', {
        courseCohortId: COURSE,
        query: { page: 0, size: 1, sort: 'xp,desc', q: ' Ana ', zone: 'p10', allPages: true },
      }),
    );
    const url = new URLSearchParams({
      group_id: 'group-7',
      page: '0',
      size: '1',
      sort: 'xp,desc',
      q: 'Ana',
      zone: 'p10',
    });
    const respondWithPage = (page: number, student: string): void => {
      url.set('page', String(page));
      http
        .expectOne(`${environment.apiUrl}/roadmap/roadmaps/roadmap-123/ranking?${url.toString()}`)
        .flush(
          envelope({
            role: 'STAFF',
            rows: [wireRow(page + 1, { student_id: student })],
            cutoffs: null,
            total_enrolled: 2,
            page,
            size: 1,
            total_elements: 2,
            total_pages: 2,
          }),
        );
    };
    respondWithPage(0, 'u1');
    http.expectNone(STUDENTS_URL);
    respondWithPage(1, 'u2');
    http.expectOne(STUDENTS_URL).flush({
      content: [{ user_id: 'u2', first_name: 'Ana', groups: [{ id: 'group-7', name: '7' }] }],
    });
    http.expectOne(req => req.url.endsWith('/users/profile/u1')).flush(null);
    http.expectOne(req => req.url.endsWith('/users/profile/u2')).flush(null);
    expect(await pending).toMatchObject({
      role: 'TEACHER',
      rows: [{ studentId: 'u1' }, { studentId: 'u2', name: 'Ana' }],
      groupMembers: [{ id: 'group-7', name: '7', memberIds: ['u2'] }],
    });
  });

  it('flags the staff view as incomplete when the participants cannot be read and a row lacks its name', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'u1' })],
        cutoffs: null,
        total_enrolled: 1,
      }),
    );
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    http
      .expectOne(req => req.url.endsWith('/users/profile/u1'))
      .flush(null, { status: 404, statusText: 'Not Found' });
    const view = (await pending) as StaffRankingView;

    expect(view.identityIncomplete).toBe(true);
  });

  it('does not flag the staff view when the profiles already gave every name and file number', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'u1' })],
        cutoffs: null,
        total_enrolled: 1,
      }),
    );
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    http
      .expectOne(req => req.url.endsWith('/users/profile/u1'))
      .flush({
        id: 'u1',
        first_names: 'Lucía',
        last_names: 'Pérez',
        legajo: '51234',
        avatar_url: null,
      });
    const view = (await pending) as StaffRankingView;

    expect(view.rows[0]).toMatchObject({ name: 'Lucía', fileNumber: '51234' });
    expect(view.identityIncomplete).toBe(false);
  });

  it('reads the student profile through the cohort endpoint when the caller is a professor', async () => {
    (
      TestBed.inject(AuthService).currentUser as unknown as WritableSignal<Record<string, unknown>>
    ).update(user => ({ ...user, role: 'teacher' }));
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'u1' })],
        cutoffs: null,
        total_enrolled: 1,
      }),
    );
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    http
      .expectOne(req => req.url.endsWith(`/users/profile/u1/cohorts/${COURSE}`))
      .flush({ id: 'u1', first_names: 'Lucía', last_names: 'Pérez', avatar_url: null });
    const view = (await pending) as StaffRankingView;

    expect(view.rows[0]).toMatchObject({ name: 'Lucía' });
  });

  it('does not flag an empty staff view even if Courses cannot be read', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http
      .expectOne(URL)
      .flush(envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 }));
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    const view = (await pending) as StaffRankingView;

    expect(view.identityIncomplete).toBe(false);
  });

  it('reads the current lives of a student from their progress', async () => {
    const pending = firstValueFrom(adapter.getCurrentLives(COURSE, ME));

    const request = http.expectOne(
      `${environment.apiUrl}/roadmap/courses/${COURSE}/students/${ME}/progress`,
    );
    expect(request.request.method).toBe('GET');
    request.flush(envelope({ student_id: ME, current_lives: 2, xp_total: 120, nodes: [] }));

    expect(await pending).toBe(2);
  });

  it('reads the course lives maximum and the coins from the own Accounting account, quietly', async () => {
    const pending = firstValueFrom(adapter.getAccount(COURSE, ME, true));

    const request = http.expectOne(
      `${environment.apiUrl}/accounting/courses/${COURSE}/accounts/me`,
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ maxLives: 5, currentLives: 3, availableBalance: 120 });

    expect(await pending).toEqual({ maxLives: 5, coins: 120 });
  });

  it("reads another student's account for staff, with no coins when it has none", async () => {
    const pending = firstValueFrom(adapter.getAccount(COURSE, 'other-student', false));

    http
      .expectOne(`${environment.apiUrl}/accounting/courses/${COURSE}/accounts/other-student`)
      .flush({ maxLives: 4 });

    expect(await pending).toEqual({ maxLives: 4, coins: null });
  });

  it('gives no account when Accounting fails, so the detail shows the lives alone', async () => {
    const pending = firstValueFrom(adapter.getAccount(COURSE, ME, true));

    http
      .expectOne(`${environment.apiUrl}/accounting/courses/${COURSE}/accounts/me`)
      .flush(null, { status: 503, statusText: 'Unavailable' });

    expect(await pending).toBeNull();
  });

  it('maps the snake_case student view of the wire, with the own row identified', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));
    const other = wireRow(1, { pseudonym: 'Estudiante #01' });
    const mine = wireRow(2, { student_id: ME });

    http.expectOne(URL).flush(
      envelope({
        role: 'STUDENT',
        me: mine,
        top3: [other],
        bottom3: [other],
        cutoffs: null,
        list: [other, mine],
        total_enrolled: 2,
      }),
    );
    const view = (await pending) as StudentRankingView;

    expect(view.totalEnrolled).toBe(2);
    expect(view.me).toMatchObject({
      studentId: ME,
      name: 'Camila',
      lastName: 'Sosa',
      fileNumber: '90001',
      xpTotal: 898,
    });
    expect(view.list[0]).toMatchObject({
      pseudonym: 'Estudiante #01',
      xpTotal: 899,
      nodeLevel: 2,
      lostLives: null,
      completedExercises: 4,
      mandatoryPassedPct: 50,
      tiebreak: 'lostLives',
    });
  });

  it('names the staff rows and the file number from Courses and the photo from Users', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee' })],
        cutoffs: null,
        total_enrolled: 1,
      }),
    );
    const students = http.expectOne(STUDENTS_URL);
    expect(students.request.method).toBe('GET');
    // The participant already carries the file number of the enrolment, so no second read.
    students.flush({
      content: [
        {
          user_id: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',
          first_name: 'Lucía',
          last_name: 'Pérez',
          student_number: '51234',
        },
      ],
    });
    // The Users profile brings the photo.
    const profile = http.expectOne(req =>
      req.url.endsWith('/users/profile/aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee'),
    );
    profile.flush({
      id: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',
      first_names: 'Lucía',
      last_names: 'Pérez',
      legajo: null,
      avatar_url: 'https://cdn.example/lucia.png',
    });
    const view = (await pending) as StaffRankingView;

    expect(view.rows[0]).toMatchObject({
      name: 'Lucía',
      lastName: 'Pérez',
      fileNumber: '51234',
      photoUrl: 'https://cdn.example/lucia.png',
    });
  });

  it('maps the staff view with its cutoff positions', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee' })],
        cutoffs: { p90: 1, p10: 10 },
        total_enrolled: 10,
      }),
    );
    // Courses down: the table still shows, with the short id in place of the name.
    http.expectOne(STUDENTS_URL).flush(null, { status: 503, statusText: 'Unavailable' });
    http
      .expectOne(req => req.url.includes('/users/profile/'))
      .flush(null, { status: 404, statusText: 'Not Found' });
    const view = (await pending) as StaffRankingView;

    expect(view.role).toBe('TEACHER');
    expect(view.cutoffs).toEqual({ p90: 1, p10: 10 });
    expect(view.rows[0]).toMatchObject({ name: 'Estudiante', lastName: '', position: 1 });
  });

  it.each([
    [403, 'forbidden'],
    [404, 'notFound'],
    [502, 'unavailable'],
    [503, 'unavailable'],
    [504, 'unavailable'],
    [500, 'unknown'],
    [429, 'unknown'],
  ] as const)('turns an HTTP %i into a %s ranking failure (T-45.7)', async (status, kind) => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush({ title: 'Error' }, { status, statusText: 'Error' });

    await expect(pending).rejects.toBeInstanceOf(RankingLoadError);
    await expect(pending).rejects.toMatchObject({ kind });
  });

  it('turns a request that got no answer into a network failure', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).error(new ProgressEvent('error'));

    await expect(pending).rejects.toMatchObject({ kind: 'network' });
  });

  it('turns an answer it cannot map into an unknown failure', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(envelope(null));

    await expect(pending).rejects.toMatchObject({ kind: 'unknown' });
  });

  it('reads the status of a problem+json the auth interceptor turned into an ApiError', () => {
    const problem = {
      type: 'about:blank',
      title: 'Forbidden',
      status: 403,
      detail: 'Not the owner',
      instance: '/api/roadmap/courses/c-1/ranking',
      requestId: 'r-1',
    };

    expect(rankingFailureOf(new ApiError(problem, null))).toBe('forbidden');
  });

  it('skips the global error toast on every call whose error it explains or absorbs (T-45.7)', () => {
    adapter.getRanking(COURSE).subscribe({ error: () => undefined });
    adapter.getCurrentLives(COURSE, ME).subscribe({ error: () => undefined });

    const ranking = http.expectOne(URL);
    ranking.flush(
      envelope({
        role: 'STAFF',
        rows: [wireRow(1, { student_id: ME })],
        cutoffs: null,
        total_enrolled: 1,
      }),
    );
    const requests = [
      ranking,
      http.expectOne(STUDENTS_URL),
      http.expectOne(req => req.url.includes('/users/profile/')),
      http.expectOne(req => req.url.endsWith('/progress')),
    ];

    for (const request of requests) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    }
    for (const request of requests.slice(1)) {
      request.flush(null, { status: 503, statusText: 'Unavailable' });
    }
  });

  it('maps data_status and generated_at of the wire', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STUDENT',
        me: null,
        top3: [],
        bottom3: [],
        cutoffs: null,
        list: [],
        total_enrolled: 0,
        data_status: 'DEGRADED',
        generated_at: '2026-10-16T12:00:00Z',
      }),
    );

    expect(await pending).toMatchObject({
      dataStatus: 'DEGRADED',
      generatedAt: '2026-10-16T12:00:00Z',
    });
  });

  it('asks tpi-roadmap for the ranking with group_id when specified', async () => {
    const groupId = 'ffffffff-0000-0000-0000-000000000002';
    const pending = firstValueFrom(adapter.getRanking(COURSE, groupId));

    const request = http.expectOne(`${URL}?group_id=${groupId}`);
    expect(request.request.method).toBe('GET');
    request.flush(envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 }));
    http.expectOne(STUDENTS_URL).flush({ content: [] });

    expect(await pending).toMatchObject({ role: 'TEACHER' });
  });

  it('leaves the ranking URL unchanged when no group is specified', async () => {
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('GET');
    request.flush(envelope({ role: 'STAFF', rows: [], cutoffs: null, total_enrolled: 0 }));
    http.expectOne(STUDENTS_URL).flush({ content: [] });

    expect(await pending).toMatchObject({ role: 'TEACHER' });
  });

  it('propagates available_groups from the wire into the view model', async () => {
    const groups = [{ id: 'g-1', name: 'Comisión 1K01' }];
    const pending = firstValueFrom(adapter.getRanking(COURSE));

    http.expectOne(URL).flush(
      envelope({
        role: 'STAFF',
        rows: [],
        cutoffs: null,
        total_enrolled: 0,
        available_groups: groups,
      }),
    );
    http.expectOne(STUDENTS_URL).flush({ content: [] });

    const view = await pending;
    expect(view.availableGroups).toEqual(groups);
  });
});
