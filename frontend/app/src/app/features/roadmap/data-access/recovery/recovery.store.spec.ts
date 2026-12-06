import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { type Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { RoadmapStore } from '../roadmap/roadmap.store';
import { RecoveryEventsService } from './recovery-events.service';
import type { RecoveryJob, RecoveryPool } from './recovery.models';
import { RecoveryService } from './recovery.service';
import { RecoveryStore } from './recovery.store';

const POOL: RecoveryPool = { jobs: [], rotation: [], candidates: [] } as unknown as RecoveryPool;

/** What the adapter throws: the technical text and the backend's `detail` must never reach a teacher. */
function backendFailure(): Error {
  return Object.assign(new Error('Roadmap listRecoveryJobs failed: 500 Internal Server Error'), {
    status: 500,
    detail: 'NullPointerException en RecoveryJobService',
  });
}

describe('RecoveryStore — failures reach the teacher', () => {
  const pool = vi.fn<(sectionId: string) => Observable<RecoveryPool>>();
  const cancel = vi.fn<(jobId: string) => Observable<RecoveryJob>>();
  const generationStarted = vi.fn<(jobId: string) => Observable<RecoveryJob>>();
  const listJobs = vi.fn<(courseCohortId: string) => Observable<RecoveryJob[]>>();
  const courseCohortId = signal('');
  const canEditRoadmap = signal(true);
  let store: RecoveryStore;
  let fallback: string;

  beforeEach(() => {
    pool.mockReset().mockReturnValue(of(POOL));
    cancel.mockReset().mockReturnValue(of({ id: 'job-1', sectionId: 'section-1' } as RecoveryJob));
    generationStarted
      .mockReset()
      .mockReturnValue(of({ id: 'job-1', sectionId: 'section-1' } as RecoveryJob));
    listJobs.mockReset().mockReturnValue(of([]));
    courseCohortId.set('');
    canEditRoadmap.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RecoveryStore,
        {
          provide: RoadmapStore,
          useValue: { courseCohortId, reload: vi.fn(), refreshProgress: vi.fn() },
        },
        { provide: RecoveryService, useValue: { pool, cancel, generationStarted, listJobs } },
        { provide: RecoveryEventsService, useValue: { subscribe: vi.fn(() => vi.fn()) } },
        { provide: ToastService, useValue: { error: vi.fn(), show: vi.fn() } },
        { provide: PermissionsService, useValue: { can: () => canEditRoadmap() } },
      ],
    });
    store = TestBed.inject(RecoveryStore);
    fallback = TestBed.inject(I18nPort).t('recovery.genericError');
  });

  it('reads the jobs of the cohort for a teacher', () => {
    courseCohortId.set('cohort-1');
    TestBed.tick();

    expect(listJobs).toHaveBeenCalledWith('cohort-1');
  });

  it('does not ask a student for the jobs, which only a teacher may read', () => {
    canEditRoadmap.set(false);
    courseCohortId.set('cohort-1');
    TestBed.tick();

    expect(listJobs).not.toHaveBeenCalled();
  });

  it('reads the jobs once the capabilities of a late session say it is a teacher', () => {
    canEditRoadmap.set(false);
    courseCohortId.set('cohort-1');
    TestBed.tick();
    expect(listJobs).not.toHaveBeenCalled();

    canEditRoadmap.set(true);
    TestBed.tick();

    expect(listJobs).toHaveBeenCalledWith('cohort-1');
  });

  it('turns a failed pool read into the translated message, not the backend text', () => {
    pool.mockReturnValue(throwError(backendFailure));

    store.loadPool('section-1');

    expect(store.error()).toContain(fallback);
    expect(store.error()).not.toContain('NullPointerException');
    expect(store.error()).not.toContain('Roadmap listRecoveryJobs');
    expect(store.poolFor('section-1')).toBeUndefined();
  });

  it('turns a failed action into the same translated message', () => {
    cancel.mockReturnValue(throwError(backendFailure));

    store.cancel('job-1');

    expect(store.error()).toContain(fallback);
    expect(store.error()).not.toContain('NullPointerException');
  });

  it('clears the error when the next read or action starts', () => {
    pool.mockReturnValueOnce(throwError(backendFailure));
    store.loadPool('section-1');
    expect(store.error()).not.toBeNull();

    store.loadPool('section-1');

    expect(store.error()).toBeNull();
    expect(store.poolFor('section-1')).toBe(POOL);

    cancel.mockReturnValueOnce(throwError(backendFailure));
    store.cancel('job-1');
    expect(store.error()).not.toBeNull();

    store.cancel('job-1');
    expect(store.error()).toBeNull();
  });
});

describe('RecoveryStore — opening a review never discards its proposal', () => {
  const generationStarted = vi.fn<(jobId: string) => Observable<RecoveryJob>>();
  const listJobs = vi.fn<(courseCohortId: string) => Observable<RecoveryJob[]>>();
  const courseCohortId = signal('');
  let store: RecoveryStore;

  function job(status: RecoveryJob['status']): RecoveryJob {
    return { id: 'job-1', sectionId: 'section-1', status } as RecoveryJob;
  }

  beforeEach(() => {
    generationStarted.mockReset().mockReturnValue(of(job('GENERATING')));
    listJobs.mockReset().mockReturnValue(of([]));
    courseCohortId.set('');
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RecoveryStore,
        {
          provide: RoadmapStore,
          useValue: { courseCohortId, reload: vi.fn(), refreshProgress: vi.fn() },
        },
        {
          provide: RecoveryService,
          useValue: { generationStarted, listJobs, pool: vi.fn(() => of(POOL)) },
        },
        { provide: RecoveryEventsService, useValue: { subscribe: vi.fn(() => vi.fn()) } },
        { provide: ToastService, useValue: { error: vi.fn(), show: vi.fn() } },
        { provide: PermissionsService, useValue: { can: () => true } },
      ],
    });
    store = TestBed.inject(RecoveryStore);
  });

  it('does not start a job it has not read yet', () => {
    store.beginGeneration('job-1');

    expect(generationStarted).not.toHaveBeenCalled();
  });

  it('does not start a job whose proposal waits for review, and starts a queued one', () => {
    store.jobs.set([job('READY_FOR_REVIEW')]);
    store.beginGeneration('job-1');
    expect(generationStarted).not.toHaveBeenCalled();

    store.jobs.set([job('QUEUED')]);
    store.beginGeneration('job-1');
    expect(generationStarted).toHaveBeenCalledWith('job-1');
  });

  it('settles the jobs of the cohort once they are read, and again after a failure', () => {
    expect(store.jobsSettled()).toBe(false);

    courseCohortId.set('cohort-1');
    TestBed.tick();
    expect(listJobs).toHaveBeenCalledWith('cohort-1');
    expect(store.jobsSettled()).toBe(true);

    listJobs.mockReturnValue(throwError(backendFailure));
    courseCohortId.set('cohort-2');
    TestBed.tick();
    expect(store.jobsSettled()).toBe(true);
    expect(store.error()).not.toBeNull();
  });
});

describe('RecoveryStore — live course stream', () => {
  const courseCohortId = signal('');
  const stream = signal<'events' | 'students/me/events'>('students/me/events');
  const unsubscribes: ReturnType<typeof vi.fn>[] = [];
  const subscribe = vi.fn((_courseId: string, _onEvent: unknown) => {
    // Like the real service, the stream choice is read inside the consumer's effect.
    stream();
    const unsubscribe = vi.fn();
    unsubscribes.push(unsubscribe);
    return unsubscribe;
  });
  let store: RecoveryStore;

  beforeEach(() => {
    courseCohortId.set('');
    stream.set('students/me/events');
    unsubscribes.length = 0;
    subscribe.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RecoveryStore,
        {
          provide: RoadmapStore,
          useValue: { courseCohortId, reload: vi.fn(), refreshProgress: vi.fn() },
        },
        { provide: RecoveryService, useValue: { listJobs: vi.fn(() => of([])) } },
        { provide: RecoveryEventsService, useValue: { subscribe } },
        { provide: ToastService, useValue: { error: vi.fn(), show: vi.fn() } },
        { provide: PermissionsService, useValue: { can: () => true } },
      ],
    });
    store = TestBed.inject(RecoveryStore);
  });

  it('opens nothing until the teacher view asks for it', () => {
    courseCohortId.set('cohort-1');
    TestBed.tick();
    expect(subscribe).not.toHaveBeenCalled();

    store.connectEvents();
    TestBed.tick();
    expect(subscribe).toHaveBeenCalledOnce();
    expect(subscribe.mock.calls[0][0]).toBe('cohort-1');
  });

  it('re-subscribes when the capabilities arrive late and pick the staff stream', () => {
    courseCohortId.set('cohort-1');
    store.connectEvents();
    TestBed.tick();

    stream.set('events');
    TestBed.tick();

    expect(subscribe).toHaveBeenCalledTimes(2);
    expect(unsubscribes[0]).toHaveBeenCalledOnce();
    expect(unsubscribes[1]).not.toHaveBeenCalled();
  });

  it('moves to the stream of another cohort and closes the previous one', () => {
    courseCohortId.set('cohort-1');
    store.connectEvents();
    TestBed.tick();

    courseCohortId.set('cohort-2');
    TestBed.tick();

    expect(subscribe.mock.calls.at(-1)![0]).toBe('cohort-2');
    expect(unsubscribes[0]).toHaveBeenCalledOnce();
  });
});
