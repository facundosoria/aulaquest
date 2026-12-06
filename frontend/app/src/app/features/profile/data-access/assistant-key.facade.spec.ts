import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { resetSessionState } from '../../../core/auth/session-reset';
import { CoursesService } from '../../courses/data-access/courses.service';
import { AssistantKeyFacade } from './assistant-key.facade';
import {
  AssistantKeyCourseView,
  AssistantKeyItem,
  AssistantKeyOverview,
} from './assistant-key.models';
import { AssistantKeyService } from './assistant-key.service';

const storedKey = (overrides: Partial<AssistantKeyItem> = {}): AssistantKeyItem => ({
  provider: 'openai',
  maskedKey: 'sk-…1234',
  status: 'ACTIVE',
  priority: 1,
  lastFailureReason: null,
  lastFailureAt: null,
  consentVersion: 'v1',
  createdAt: null,
  rotatedAt: null,
  lastUsedAt: null,
  ...overrides,
});

const overviewOf = (keys: readonly AssistantKeyItem[] = [storedKey()]): AssistantKeyOverview => ({
  admittedProviders: [{ provider: 'openai', label: 'OpenAI' }],
  consentVersion: 'v1',
  keys,
});

const courseViewOf = (
  practiceMode: AssistantKeyCourseView['courses'][number]['practiceMode'],
): AssistantKeyCourseView => ({
  offeredProviders: ['openai'],
  courses: [{ courseId: 'c-1', practiceMode, admittedProviders: ['openai'], levels: [] }],
});

const cohort = {
  id: 'c-1',
  courseBaseName: 'Programación IV',
  status: 'ACTIVE' as const,
  startDate: '2026-03-01',
  endDate: '2026-07-01',
};

describe('AssistantKeyFacade', () => {
  const service = {
    load: vi.fn(),
    save: vi.fn(),
    remove: vi.fn(),
    test: vi.fn(),
    reorder: vi.fn(),
    courses: vi.fn(),
  };
  const coursesService = { getMyCohorts: vi.fn(() => of([cohort])) };

  function create(): AssistantKeyFacade {
    TestBed.configureTestingModule({
      providers: [
        { provide: AssistantKeyService, useValue: service },
        { provide: CoursesService, useValue: coursesService },
      ],
    });
    return TestBed.inject(AssistantKeyFacade);
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    vi.clearAllMocks();
  });

  it('reads every active course (the service chunks them) and sends the first 30 when no chunk is tied', () => {
    const cohorts = Array.from({ length: 35 }, (_, index) => ({ ...cohort, id: `c-${index}` }));
    const all = cohorts.map(item => item.id);
    coursesService.getMyCohorts.mockReturnValueOnce(of(cohorts));
    service.load.mockReturnValue(of(overviewOf([])));
    service.courses.mockReturnValue(of(courseViewOf('STUDENT_ONLY')));
    service.save.mockReturnValue(of(storedKey()));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 5 }));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.save('groq', 'sk-fake', true);
    facade.test('groq', 'sk-fake');

    expect(service.load).toHaveBeenLastCalledWith(all);
    expect(service.save).toHaveBeenCalledWith('groq', 'sk-fake', 'v1', all.slice(0, 30));
    expect(service.test).toHaveBeenCalledWith('groq', 'sk-fake', all.slice(0, 30));
  });

  it('sends the chunk that admits the provider when it is past the first 30 courses', () => {
    const cohorts = Array.from({ length: 31 }, (_, index) => ({ ...cohort, id: `c-${index}` }));
    coursesService.getMyCohorts.mockReturnValueOnce(of(cohorts));
    service.load.mockReturnValue(of({ ...overviewOf([]), courseScopes: { groq: ['c-30'] } }));
    service.courses.mockReturnValue(of(courseViewOf('STUDENT_ONLY')));
    service.save.mockReturnValue(of(storedKey()));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 5 }));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.save('groq', 'sk-fake', true);
    facade.test('groq', 'sk-fake');

    expect(service.save).toHaveBeenCalledWith('groq', 'sk-fake', 'v1', ['c-30']);
    expect(service.test).toHaveBeenCalledWith('groq', 'sk-fake', ['c-30']);
  });

  it('reads the overview again with the courses once they are known, and not before', () => {
    service.load.mockReturnValue(of(overviewOf([])));
    service.courses.mockReturnValue(of(courseViewOf('STUDENT_ONLY')));
    const facade = create();
    facade.ensureLoaded();
    expect(service.load).toHaveBeenLastCalledWith([]);

    facade.loadCourses();
    expect(service.load).toHaveBeenCalledTimes(2);
    expect(service.load).toHaveBeenLastCalledWith(['c-1']);

    facade.loadCourses();
    expect(service.load).toHaveBeenCalledTimes(2);
  });

  it('drops a response that arrives after the session ended, even once another one started', () => {
    const previousLoad = new Subject<AssistantKeyOverview>();
    const previousCourses = new Subject<AssistantKeyCourseView>();
    service.load.mockReturnValueOnce(previousLoad.asObservable());
    service.courses.mockReturnValueOnce(previousCourses.asObservable());
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    resetSessionState();

    const nextLoad = new Subject<AssistantKeyOverview>();
    service.load.mockReturnValueOnce(nextLoad.asObservable());
    facade.ensureLoaded();
    previousLoad.next(overviewOf([storedKey({ maskedKey: 'sk-previous' })]));
    previousLoad.complete();
    previousCourses.next(courseViewOf('STUDENT_ONLY'));
    previousCourses.complete();

    expect(facade.overview()).toBeNull();
    expect(facade.courses()).toEqual([]);
    expect(facade.status()).toBe('loading');
    expect(facade.coursesStatus()).toBe('loading');

    const current = storedKey({ maskedKey: 'sk-current' });
    nextLoad.next(overviewOf([current]));
    nextLoad.complete();

    expect(facade.overview()?.keys).toEqual([current]);
    expect(facade.status()).toBe('ready');
  });

  it('ignores a save of the previous session when its answer arrives', () => {
    const pendingSave = new Subject<AssistantKeyItem>();
    service.load.mockReturnValue(of(overviewOf([])));
    service.save.mockReturnValue(pendingSave.asObservable());
    const facade = create();
    facade.ensureLoaded();
    facade.save('openai', 'sk-typed', true);

    resetSessionState();
    pendingSave.next(storedKey());
    pendingSave.complete();

    expect(facade.keys()).toEqual([]);
    expect(facade.busy()).toBeNull();
    expect(facade.feedback()).toBeNull();
  });

  it('ignores a test of the previous session instead of refreshing the new one', () => {
    const pendingTest = new Subject<{ ok: boolean; latencyMs: number | null }>();
    service.load.mockReturnValue(of(overviewOf()));
    service.courses.mockReturnValue(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(pendingTest.asObservable());
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();
    const reads = service.load.mock.calls.length;
    facade.test('openai', '');

    resetSessionState();
    pendingTest.next({ ok: true, latencyMs: 12 });
    pendingTest.complete();

    expect(facade.feedback()).toBeNull();
    expect(service.load).toHaveBeenCalledTimes(reads);
    expect(facade.overview()).toBeNull();
  });

  it('refreshes the summary and the course view after the stored key is accepted', () => {
    const updated = storedKey({ lastUsedAt: '2026-11-13T10:00:00Z' });
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 42 }));
    service.load.mockReturnValueOnce(of(overviewOf([updated])));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_THEN_SYSTEM')));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', '');

    expect(service.test).toHaveBeenCalledWith('openai', undefined, ['c-1']);
    expect(facade.feedback()?.key).toBe('profile.assistantKey.feedback.tested');
    expect(facade.feedback()?.params).toEqual({ latency: 42 });
    expect(facade.keys()).toEqual([updated]);
    expect(facade.courses()[0]?.practiceMode).toBe('STUDENT_THEN_SYSTEM');
  });

  it('refreshes after a typed key is rejected without dropping the failure feedback', () => {
    const rejected = storedKey({ status: 'FAILING', lastFailureReason: 'STUDENT_KEY_INVALID' });
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 424 })));
    service.load.mockReturnValueOnce(of(overviewOf([rejected])));
    service.courses.mockReturnValueOnce(of(courseViewOf('SYSTEM_ONLY')));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', 'sk-typed');

    expect(service.test).toHaveBeenCalledWith('openai', 'sk-typed', ['c-1']);
    expect(facade.feedback()?.tone).toBe('danger');
    expect(facade.keys()).toEqual([rejected]);
    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
  });

  it('keeps the test feedback when the refresh itself fails', () => {
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 8 }));
    service.load.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    service.courses.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', '');

    expect(facade.feedback()).toEqual({
      tone: 'success',
      key: 'profile.assistantKey.feedback.tested',
      params: { latency: 8 },
    });
    expect(facade.status()).toBe('ready');
    expect(facade.refreshFailed()).toBe(true);
    expect(facade.coursesStatus()).toBe('error');
  });

  it('clears the refresh failure when the retry succeeds, keeping the test feedback', () => {
    const updated = storedKey({ lastUsedAt: '2026-11-13T11:00:00Z' });
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 8 }));
    service.load.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.load.mockReturnValueOnce(of(overviewOf([updated])));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', '');
    expect(facade.refreshFailed()).toBe(true);

    facade.retryRefresh();

    expect(facade.refreshFailed()).toBe(false);
    expect(facade.status()).toBe('ready');
    expect(facade.keys()).toEqual([updated]);
    expect(facade.feedback()?.key).toBe('profile.assistantKey.feedback.tested');
  });

  it('refreshes after a stored key is rejected, without dropping the failure feedback', () => {
    const rejected = storedKey({ status: 'FAILING', lastFailureReason: 'STUDENT_KEY_INVALID' });
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 424,
            error: { code: 'LLM_STUDENT_KEY', reason: 'STUDENT_KEY_INVALID' },
          }),
      ),
    );
    service.load.mockReturnValueOnce(of(overviewOf([rejected])));
    service.courses.mockReturnValueOnce(of(courseViewOf('SYSTEM_ONLY')));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', '');

    expect(service.test).toHaveBeenCalledWith('openai', undefined, ['c-1']);
    expect(facade.feedback()?.tone).toBe('danger');
    expect(facade.keys()).toEqual([rejected]);
    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
  });

  it('ignores a late retry response after a successful mutation', () => {
    const primary = storedKey({ provider: 'openai', maskedKey: 'sk-primary', priority: 1 });
    const backup = storedKey({ provider: 'anthropic', maskedKey: 'sk-backup', priority: 2 });
    const retry = new Subject<AssistantKeyOverview>();
    service.load.mockReturnValueOnce(of(overviewOf([primary, backup])));
    service.load.mockReturnValueOnce(retry.asObservable());
    // The remove restarts the course load, which reads the overview again with the course ids.
    service.load.mockReturnValueOnce(of(overviewOf([backup])));
    service.remove.mockReturnValue(of(undefined));
    const facade = create();
    facade.ensureLoaded();

    facade.retryRefresh();
    facade.remove('openai');

    expect(facade.keys().map(key => key.provider)).toEqual(['anthropic']);
    expect(facade.busy()).toBeNull();

    retry.next(overviewOf([primary, backup]));
    retry.complete();

    expect(facade.keys().map(key => key.provider)).toEqual(['anthropic']);
    expect(facade.keys()[0]?.maskedKey).toBe('sk-backup');
  });

  it('ignores a load response that started before a successful mutation', () => {
    const lateLoad = new Subject<AssistantKeyOverview>();
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(lateLoad.asObservable());
    // The save restarts the course load, which reads the overview again with the course ids.
    service.load.mockReturnValueOnce(of(overviewOf([storedKey({ maskedKey: 'sk-new' })])));
    service.save.mockReturnValue(of(storedKey({ maskedKey: 'sk-new' })));
    const facade = create();
    facade.ensureLoaded();

    facade.load();
    facade.save('openai', 'sk-new', true);

    expect(facade.keys()[0]?.maskedKey).toBe('sk-new');
    expect(facade.status()).toBe('ready');

    lateLoad.next(overviewOf([storedKey({ maskedKey: 'sk-stale' })]));
    lateLoad.complete();

    expect(facade.keys()[0]?.maskedKey).toBe('sk-new');
    expect(facade.status()).toBe('ready');
  });

  it('restarts the course load when a mutation finishes before the first one', () => {
    const firstCohorts = new Subject<(typeof cohort)[]>();
    const secondCohorts = new Subject<(typeof cohort)[]>();
    coursesService.getMyCohorts
      .mockReturnValueOnce(firstCohorts.asObservable())
      .mockReturnValueOnce(secondCohorts.asObservable());
    service.load.mockReturnValueOnce(
      of(
        overviewOf([
          storedKey({ provider: 'openai', maskedKey: 'sk-primary', priority: 1 }),
          storedKey({ provider: 'anthropic', maskedKey: 'sk-backup', priority: 2 }),
        ]),
      ),
    );
    service.courses.mockReturnValueOnce(of(courseViewOf('SYSTEM_ONLY')));
    service.remove.mockReturnValue(of(undefined));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.remove('openai');

    expect(facade.coursesStatus()).toBe('loading');
    expect(facade.courses()).toEqual([]);

    firstCohorts.next([cohort]);
    firstCohorts.complete();
    expect(facade.coursesStatus()).toBe('loading');

    secondCohorts.next([cohort]);
    secondCohorts.complete();

    expect(coursesService.getMyCohorts).toHaveBeenCalledTimes(2);
    expect(facade.coursesStatus()).toBe('ready');
    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
  });

  it('reloads the summary when a test finishes before the first load', () => {
    const firstLoad = new Subject<AssistantKeyOverview>();
    const firstCohorts = new Subject<(typeof cohort)[]>();
    service.load.mockReturnValueOnce(firstLoad.asObservable());
    coursesService.getMyCohorts.mockReturnValueOnce(firstCohorts.asObservable());
    service.test.mockReturnValue(of({ ok: true, latencyMs: 5 }));
    service.load.mockReturnValue(of(overviewOf([storedKey({ maskedKey: 'sk-current' })])));
    coursesService.getMyCohorts.mockReturnValueOnce(of([cohort]));
    service.courses.mockReturnValueOnce(of(courseViewOf('SYSTEM_ONLY')));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', 'sk-typed');

    firstLoad.next(overviewOf([storedKey({ maskedKey: 'sk-stale' })]));
    firstLoad.complete();
    firstCohorts.next([cohort]);
    firstCohorts.complete();

    expect(service.test).toHaveBeenCalledWith('openai', 'sk-typed', []);
    expect(facade.status()).toBe('ready');
    expect(facade.keys()[0]?.maskedKey).toBe('sk-current');
    expect(facade.coursesStatus()).toBe('ready');
    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
    expect(facade.busy()).toBeNull();
  });

  it('ignores a course load that a successful mutation replaced', () => {
    const lateCohorts = new Subject<(typeof cohort)[]>();
    service.load.mockReturnValueOnce(
      of(
        overviewOf([
          storedKey({ provider: 'openai', maskedKey: 'sk-primary', priority: 1 }),
          storedKey({ provider: 'anthropic', maskedKey: 'sk-backup', priority: 2 }),
        ]),
      ),
    );
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.courses.mockReturnValueOnce(of(courseViewOf('SYSTEM_ONLY')));
    service.remove.mockReturnValue(of(undefined));
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    coursesService.getMyCohorts.mockReturnValueOnce(lateCohorts.asObservable());
    facade.loadCourses();
    facade.remove('openai');

    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
    expect(facade.coursesStatus()).toBe('ready');

    lateCohorts.next([cohort]);
    lateCohorts.complete();

    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');
    expect(facade.coursesStatus()).toBe('ready');
  });

  it('serializes operations until the refresh of the previous one settles', () => {
    const firstRefresh = new Subject<AssistantKeyOverview>();
    const firstCourses = new Subject<AssistantKeyCourseView>();
    const secondRefresh = new Subject<AssistantKeyOverview>();
    const secondCourses = new Subject<AssistantKeyCourseView>();
    // loadCourses re-reads the overview once the courses are known, so the first read is served twice.
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.load.mockReturnValueOnce(of(overviewOf()));
    service.courses.mockReturnValueOnce(of(courseViewOf('STUDENT_ONLY')));
    service.test.mockReturnValue(of({ ok: true, latencyMs: 5 }));
    service.load.mockReturnValueOnce(firstRefresh.asObservable());
    service.courses.mockReturnValueOnce(firstCourses.asObservable());
    service.load.mockReturnValueOnce(secondRefresh.asObservable());
    service.courses.mockReturnValueOnce(secondCourses.asObservable());
    const facade = create();
    facade.ensureLoaded();
    facade.loadCourses();

    facade.test('openai', '');
    facade.test('openai', '');

    expect(service.test).toHaveBeenCalledTimes(1);
    expect(facade.busy()).toBe('test');

    const first = storedKey({ maskedKey: 'sk-first' });
    firstRefresh.next(overviewOf([first]));
    firstRefresh.complete();
    firstCourses.next(courseViewOf('SYSTEM_ONLY'));
    firstCourses.complete();

    expect(facade.busy()).toBeNull();
    expect(facade.keys()).toEqual([first]);
    expect(facade.courses()[0]?.practiceMode).toBe('SYSTEM_ONLY');

    facade.test('openai', '');
    expect(service.test).toHaveBeenCalledTimes(2);

    const fresh = storedKey({ maskedKey: 'sk-fresh' });
    secondRefresh.next(overviewOf([fresh]));
    secondRefresh.complete();
    secondCourses.next(courseViewOf('STUDENT_THEN_SYSTEM'));
    secondCourses.complete();

    expect(facade.keys()).toEqual([fresh]);
    expect(facade.courses()[0]?.practiceMode).toBe('STUDENT_THEN_SYSTEM');
  });
});
