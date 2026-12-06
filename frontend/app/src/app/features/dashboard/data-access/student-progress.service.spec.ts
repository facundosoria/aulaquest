import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  StudentCourseRef,
  StudentProgressService,
  ownLevelEndpoint,
  studentLevelEndpoint,
} from './student-progress.service';

const flushEnvelope = (http: HttpTestingController, url: string, data: unknown): void => {
  http.expectOne(url).flush({ data, success: true, timestamp: '2026-10-23T00:00:00Z' });
};

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
};

describe('student progress endpoints', () => {
  it('ownLevelEndpoint_course_usesMe', () => {
    // GIVEN / WHEN / THEN
    expect(ownLevelEndpoint('c-1')).toBe('/roadmap/courses/c-1/students/me/level');
  });

  it('studentLevelEndpoint_staffRead_usesTheStudentId', () => {
    // GIVEN / WHEN / THEN
    expect(studentLevelEndpoint('c-1', 's-1')).toBe('/roadmap/courses/c-1/students/s-1/level');
  });

  it('studentLevelEndpoint_idsWithSpecialCharacters_areEncoded', () => {
    // GIVEN / WHEN / THEN
    expect(studentLevelEndpoint('c/1', 's 1')).toBe('/roadmap/courses/c%2F1/students/s%201/level');
  });
});

describe('StudentProgressService', () => {
  let service: StudentProgressService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(StudentProgressService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('progressResource_noStudentYet_sendsNoRequest', () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>(undefined);

    // WHEN
    TestBed.runInInjectionContext(() => service.progressResource(ref));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  it('progressResource_studentKnown_mapsXpLivesStreakAndNodes', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/s-1/progress', {
      studentId: 's-1',
      courseId: 'c-1',
      xpTotal: 1240,
      currentLives: 2,
      currentStreak: 4,
      maxStreak: 9,
      nodes: [
        { nodeId: 'n-1', status: 'completed' },
        { nodeId: 'n-2', status: 'locked', blockReason: 'no_lives' },
      ],
    });
    await settle();

    // THEN
    expect(progress.value()?.xpTotal).toBe(1240);
    expect(progress.value()?.currentLives).toBe(2);
    expect(progress.value()?.currentStreak).toBe(4);
    expect(progress.value()?.maxStreak).toBe(9);
    expect(progress.value()?.nodes.map(node => node.status)).toEqual(['completed', 'locked']);
    expect(progress.value()?.nodes[1]?.blockReason).toBe('no_lives');
  });

  it('progressResource_olderBackendWithoutStreak_defaultsToZero', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/s-1/progress', {
      studentId: 's-1',
      courseId: 'c-1',
      xpTotal: 10,
      currentLives: 3,
      nodes: [],
    });
    await settle();

    // THEN
    expect(progress.value()?.currentStreak).toBe(0);
    expect(progress.value()?.maxStreak).toBe(0);
  });

  it('ownLevelResource_courseKnown_readsMeAndMapsTheLevel', async () => {
    // GIVEN
    const courseId = signal<string | undefined>('c-1');
    const level = TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));

    // WHEN
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/me/level', {
      level: 7,
      totalXp: 1240,
      currentLevelXp: 1000,
      nextLevelXp: 1400,
      xpToNextLevel: 160,
      maxLevel: false,
    });
    await settle();

    // THEN
    expect(level.value()).toEqual({
      level: 7,
      totalXp: 1240,
      currentLevelXp: 1000,
      nextLevelXp: 1400,
      xpToNextLevel: 160,
      maxLevel: false,
    });
  });

  it('studentLevelResource_maxLevel_keepsTheNextLevelFieldsNull', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const level = TestBed.runInInjectionContext(() => service.studentLevelResource(ref));

    // WHEN
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/s-1/level', {
      level: 20,
      totalXp: 90000,
      currentLevelXp: 85000,
      maxLevel: true,
    });
    await settle();

    // THEN
    expect(level.value()?.maxLevel).toBe(true);
    expect(level.value()?.nextLevelXp).toBeNull();
    expect(level.value()?.xpToNextLevel).toBeNull();
  });

  const EMPTY_PROGRESS = {
    data: { studentId: 's-1', courseId: 'c-1', xpTotal: 0, currentLives: 3, nodes: [] },
  };

  it('progressResource_studentWithSeveralGroups_sendsTheGroupAndStaysQuiet', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({
      courseId: 'c-1',
      studentId: 's-1',
      groupId: 'g-2',
    });
    TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN
    TestBed.tick();
    const request = http.expectOne(
      req =>
        req.url === '/api/roadmap/courses/c-1/students/s-1/progress' &&
        req.params.get('group_id') === 'g-2',
    );

    // THEN
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(EMPTY_PROGRESS);
    await settle();
  });

  it('progressResource_noGroup_sendsNoGroupParameter', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN
    TestBed.tick();
    const request = http.expectOne('/api/roadmap/courses/c-1/students/s-1/progress');

    // THEN
    expect(request.request.params.has('group_id')).toBe(false);
    request.flush(EMPTY_PROGRESS);
    await settle();
  });

  const FAILURES: readonly (readonly [string, number, string])[] = [
    ['the student must pick a group', 400, 'group.selection-required'],
    ['the student is not enrolled', 403, 'student.not-enrolled'],
    ['the service is unavailable', 503, 'service.unavailable'],
  ];

  for (const [name, status, code] of FAILURES) {
    it(`progressResource_${name.replaceAll(' ', '_')}_keepsTheErrorAndAsksToSkipTheToast`, async () => {
      // GIVEN
      const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
      const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));

      // WHEN
      TestBed.tick();
      const request = http.expectOne('/api/roadmap/courses/c-1/students/s-1/progress');
      request.flush({ code }, { status, statusText: code });
      await settle();

      // THEN
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(progress.error()).toBeTruthy();
      expect(progress.hasValue()).toBe(false);
    });
  }

  it('ownLevelResource_notEnrolled_keepsTheErrorAndAsksToSkipTheToast', async () => {
    // GIVEN
    const courseId = signal<string | undefined>('c-1');
    const level = TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));

    // WHEN
    TestBed.tick();
    const request = http.expectOne('/api/roadmap/courses/c-1/students/me/level');
    request.flush({ code: 'student.not-enrolled' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(level.error()).toBeTruthy();
    expect(level.hasValue()).toBe(false);
  });

  it('studentLevelResource_studentKnown_readsTheStudentPathAndSendsNoGroup', async () => {
    // GIVEN a staff read whose reference carries a group, which the level read does not take
    const ref = signal<StudentCourseRef | undefined>({
      courseId: 'c-1',
      studentId: 's-1',
      groupId: 'g-2',
    });
    TestBed.runInInjectionContext(() => service.studentLevelResource(ref));

    // WHEN
    TestBed.tick();
    const request = http.expectOne('/api/roadmap/courses/c-1/students/s-1/level');

    // THEN
    expect(request.request.params.has('group_id')).toBe(false);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ data: { level: 1, totalXp: 0, currentLevelXp: 0, maxLevel: false } });
    await settle();
  });

  it('ownLevelResource_anyCourse_neverBuildsAStudentIdPath', () => {
    // GIVEN the own-level read, the only one a student may use
    const courseId = signal<string | undefined>('c-1');
    TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));

    // WHEN
    TestBed.tick();

    // THEN it asks for `me`, because Roadmap answers 403 to a student on `/students/{id}/level`
    http.expectOne('/api/roadmap/courses/c-1/students/me/level').flush({
      data: { level: 1, totalXp: 0, currentLevelXp: 0, maxLevel: false },
    });
  });

  it('ownLevelResource_noCourseYet_sendsNoRequest', () => {
    // GIVEN
    const courseId = signal<string | undefined>(undefined);

    // WHEN
    TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  it('studentLevelResource_noStudentYet_sendsNoRequest', () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>(undefined);

    // WHEN
    TestBed.runInInjectionContext(() => service.studentLevelResource(ref));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  const EMPTY_IDS: readonly (readonly [string, StudentCourseRef])[] = [
    ['an empty course', { courseId: '', studentId: 's-1' }],
    ['an empty student', { courseId: 'c-1', studentId: '' }],
  ];

  for (const [name, value] of EMPTY_IDS) {
    it(`progressResource_${name.replaceAll(' ', '_')}_sendsNoRequest`, () => {
      // GIVEN
      const ref = signal<StudentCourseRef | undefined>(value);

      // WHEN
      TestBed.runInInjectionContext(() => service.progressResource(ref));
      TestBed.tick();

      // THEN
      http.expectNone(() => true);
    });

    it(`studentLevelResource_${name.replaceAll(' ', '_')}_sendsNoRequest`, () => {
      // GIVEN
      const ref = signal<StudentCourseRef | undefined>(value);

      // WHEN
      TestBed.runInInjectionContext(() => service.studentLevelResource(ref));
      TestBed.tick();

      // THEN
      http.expectNone(() => true);
    });
  }

  it('ownLevelResource_emptyCourse_sendsNoRequest', () => {
    // GIVEN
    const courseId = signal<string | undefined>('');

    // WHEN
    TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  it('progressResource_studentChanges_asksAgainForTheNewStudent', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/s-1/progress', {
      studentId: 's-1',
      courseId: 'c-1',
      xpTotal: 10,
      currentLives: 3,
      nodes: [],
    });
    await settle();

    // WHEN
    ref.set({ courseId: 'c-1', studentId: 's-2' });
    TestBed.tick();
    flushEnvelope(http, '/api/roadmap/courses/c-1/students/s-2/progress', {
      studentId: 's-2',
      courseId: 'c-1',
      xpTotal: 99,
      currentLives: 1,
      nodes: [],
    });
    await settle();

    // THEN
    expect(progress.value()?.xpTotal).toBe(99);
  });

  it('progressResource_bodyWithoutData_endsInErrorAndNoValue', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN the answer is not the envelope Roadmap promises
    TestBed.tick();
    http.expectOne('/api/roadmap/courses/c-1/students/s-1/progress').flush({});
    await settle();

    // THEN
    expect(progress.error()).toBeTruthy();
    expect(progress.hasValue()).toBe(false);
  });
});

describe('StudentProgressService over the real case converter', () => {
  let service: StudentProgressService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(StudentProgressService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('progressResource_snakeCaseWire_readsTheCamelCaseModel', async () => {
    // GIVEN
    const ref = signal<StudentCourseRef | undefined>({ courseId: 'c-1', studentId: 's-1' });
    const progress = TestBed.runInInjectionContext(() => service.progressResource(ref));

    // WHEN Roadmap answers in snake_case, as it does on the wire
    TestBed.tick();
    http.expectOne('/api/roadmap/courses/c-1/students/s-1/progress').flush({
      data: {
        student_id: 's-1',
        course_id: 'c-1',
        xp_total: 1240,
        current_lives: 2,
        current_streak: 4,
        max_streak: 9,
        nodes: [{ node_id: 'n-2', status: 'locked', block_reason: 'no_lives' }],
      },
    });
    await settle();

    // THEN
    expect(progress.value()?.xpTotal).toBe(1240);
    expect(progress.value()?.currentLives).toBe(2);
    expect(progress.value()?.maxStreak).toBe(9);
    expect(progress.value()?.nodes[0]?.blockReason).toBe('no_lives');
  });

  it('ownLevelResource_snakeCaseWire_readsTheCamelCaseModel', async () => {
    // GIVEN
    const courseId = signal<string | undefined>('c-1');
    const level = TestBed.runInInjectionContext(() => service.ownLevelResource(courseId));

    // WHEN
    TestBed.tick();
    http.expectOne('/api/roadmap/courses/c-1/students/me/level').flush({
      data: {
        level: 7,
        total_xp: 1240,
        current_level_xp: 1000,
        next_level_xp: 1400,
        xp_to_next_level: 160,
        max_level: false,
      },
    });
    await settle();

    // THEN
    expect(level.value()?.totalXp).toBe(1240);
    expect(level.value()?.xpToNextLevel).toBe(160);
    expect(level.value()?.maxLevel).toBe(false);
  });
});
