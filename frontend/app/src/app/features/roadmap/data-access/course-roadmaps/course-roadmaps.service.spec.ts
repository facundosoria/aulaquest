import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Observable } from 'rxjs';

import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';
import { RoadmapApiError } from '../roadmap-http/http-roadmap.adapter';
import type { ClonedRoadmap, CourseRoadmap } from './course-roadmaps.models';
import { cloneErrorKey, isNameError, roadmapErrorKey } from './course-roadmaps.models';
import { CourseRoadmapsService } from './course-roadmaps.service';

const PRIMARY: CourseRoadmap = {
  roadmapId: 'r-1',
  courseId: 'c-1',
  name: 'Roadmap principal',
  isPrimary: true,
  progressScope: 'COURSE',
  archived: false,
  createdAt: '2026-10-01T00:00:00Z',
  visibleToAll: true,
  groupIds: [],
};

function envelope<T>(data: T): { data: T; success: boolean; timestamp: string } {
  return { data, success: true, timestamp: '2026-10-16T00:00:00Z' };
}

function problem(code: string): { type: string; title: string; detail: string } {
  return { type: `https://tpi.utn.frc/errors/${code}`, title: 'Conflict', detail: code };
}

describe('CourseRoadmapsService', () => {
  let service: CourseRoadmapsService;
  let http: HttpTestingController;

  it.each(['settings', 'create', 'update', 'clone'] as const)(
    'does not expose transport or backend text when %s fails',
    operation => {
      const request: () => Observable<unknown> = {
        settings: () => service.updateSettings('c-1', true),
        create: () => service.create('c-1', 'Roadmap'),
        update: () => service.update('r-1', { name: 'Roadmap' }),
        clone: () => service.clone('r-1', 'c-2', 'Copy'),
      }[operation];
      let failure: RoadmapApiError | undefined;
      request().subscribe({ error: (error: RoadmapApiError) => (failure = error) });
      http
        .expectOne(() => true)
        .flush(
          { status: 503, code: 'ROADMAP_UNAVAILABLE', detail: 'SQL exception at /api/private' },
          { status: 503, statusText: 'Unavailable' },
        );
      expect(failure?.status).toBe(503);
      expect(failure?.code).toBe('ROADMAP_UNAVAILABLE');
      expect(failure?.message).not.toContain('SQL');
      expect(failure?.detail).toBeUndefined();
    },
  );

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CourseRoadmapsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function flushEffects(): void {
    TestBed.inject(ApplicationRef).tick();
  }

  it('lists the roadmaps of the course with one request and unwraps the envelope', async () => {
    const courseId = signal('c-1');
    const list = runInInjectionContext(TestBed.inject(Injector), () =>
      service.listResource(courseId),
    );
    flushEffects();

    const request = http.expectOne('/api/roadmap/courses/c-1/roadmaps');
    expect(request.request.method).toBe('GET');
    // By default the global toast stays: the caller silences it only when it renders its own state.
    expect(request.request.context?.get(SKIP_ERROR_TOAST)).toBe(false);
    request.flush(envelope([PRIMARY]));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(list.hasValue()).toBe(true);
    expect(list.value()).toEqual([PRIMARY]);
  });

  it('reads quietly only when the caller renders its own failure', async () => {
    runInInjectionContext(TestBed.inject(Injector), () =>
      service.listResource(() => 'c-1', { quiet: true }),
    );
    flushEffects();

    const request = http.expectOne('/api/roadmap/courses/c-1/roadmaps');
    expect(request.request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(envelope([PRIMARY]));
    await TestBed.inject(ApplicationRef).whenStable();
  });

  it('does not call the backend while the course id is empty', () => {
    runInInjectionContext(TestBed.inject(Injector), () => service.listResource(() => ''));
    flushEffects();

    http.expectNone(() => true);
  });

  it('reads the course settings', async () => {
    const settings = runInInjectionContext(TestBed.inject(Injector), () =>
      service.settingsResource(() => 'c-1'),
    );
    flushEffects();

    http
      .expectOne('/api/roadmap/courses/c-1/settings')
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: true }));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(settings.hasValue() && settings.value().multipleRoadmapsAllowed).toBe(true);
  });

  it('turns the setting on with PUT /courses/{id}/settings', () => {
    let allowed: boolean | undefined;
    service.updateSettings('c-1', true).subscribe(s => (allowed = s.multipleRoadmapsAllowed));

    const request = http.expectOne('/api/roadmap/courses/c-1/settings');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ multipleRoadmapsAllowed: true });
    request.flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: true }));

    expect(allowed).toBe(true);
  });

  it('creates a roadmap with POST /courses/{id}/roadmaps', () => {
    let created: CourseRoadmap | undefined;
    service.create('c-1', 'Práctico').subscribe(roadmap => (created = roadmap));

    const request = http.expectOne('/api/roadmap/courses/c-1/roadmaps');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ name: 'Práctico' });
    request.flush(envelope({ ...PRIMARY, roadmapId: 'r-2', name: 'Práctico', isPrimary: false }));

    expect(created?.roadmapId).toBe('r-2');
  });

  it('sends sectionSource when creating an OWN roadmap', () => {
    service.create('c-1', 'Mi roadmap', 'OWN').subscribe();
    const request = http.expectOne('/api/roadmap/courses/c-1/roadmaps');
    expect(request.request.body).toEqual({ name: 'Mi roadmap', sectionSource: 'OWN' });
    request.flush(
      envelope({ ...PRIMARY, roadmapId: 'r-3', name: 'Mi roadmap', sectionSource: 'OWN' }),
    );
  });

  it('edits a roadmap with PATCH /roadmaps/{id}, sending only what changes', () => {
    service.update('r-2', { isPrimary: true }).subscribe();

    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ isPrimary: true });
    request.flush(envelope({ ...PRIMARY, roadmapId: 'r-2' }));
  });

  it('assigns a roadmap to groups with PUT /roadmaps/{id}/groups (T-61.3)', () => {
    let saved: CourseRoadmap | undefined;
    service.assignGroups('r-2', false, ['g-1', 'g-2']).subscribe(roadmap => (saved = roadmap));

    const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ all: false, groupIds: ['g-1', 'g-2'] });
    request.flush(
      envelope({ ...PRIMARY, roadmapId: 'r-2', visibleToAll: false, groupIds: ['g-1'] }),
    );

    expect(saved?.groupIds).toEqual(['g-1']);
  });

  it('marks a roadmap for everyone without sending groups', () => {
    service.assignGroups('r-2', true, ['g-1']).subscribe();

    const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
    expect(request.request.body).toEqual({ all: true, groupIds: [] });
    request.flush(envelope({ ...PRIMARY, roadmapId: 'r-2' }));
  });

  it('fails the group assignment with the backend code', () => {
    let failure: unknown;
    service.assignGroups('r-2', false, ['g-9']).subscribe({
      error: (error: unknown) => (failure = error),
    });

    http
      .expectOne('/api/roadmap/roadmaps/r-2/groups')
      .flush(problem('roadmap.group-unknown'), { status: 400, statusText: 'Bad Request' });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect((failure as RoadmapApiError).code).toBe('roadmap.group-unknown');
  });

  it('hides a roadmap from students with PATCH is_hidden', () => {
    service.update('r-2', { isHidden: true }).subscribe();
    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ isHidden: true });
    request.flush(envelope({ ...PRIMARY, isPrimary: false, isHidden: true }));
  });

  it('archives a roadmap with POST /roadmaps/{id}/archive', () => {
    let done = false;
    service.archive('r 1').subscribe(() => (done = true));
    const request = http.expectOne('/api/roadmap/roadmaps/r%201/archive');
    expect(request.request.method).toBe('POST');
    request.flush(null, { status: 204, statusText: 'No Content' });
    expect(done).toBe(true);
  });

  it('clones a roadmap with POST /roadmaps/{id}/clone and returns what lost its anchor', () => {
    let cloned: ClonedRoadmap | undefined;
    service.clone('r-1', 'c-2', 'Práctico B').subscribe(roadmap => (cloned = roadmap));

    const request = http.expectOne('/api/roadmap/roadmaps/r-1/clone');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ targetCourseId: 'c-2', name: 'Práctico B' });
    request.flush(
      envelope({
        ...PRIMARY,
        roadmapId: 'r-9',
        courseId: 'c-2',
        name: 'Práctico B',
        isPrimary: false,
        unlinked: [{ type: 'SECTION', id: 's-9', name: 'Unidad 1' }],
      }),
    );

    expect(cloned?.roadmapId).toBe('r-9');
    expect(cloned?.courseId).toBe('c-2');
    expect(cloned?.unlinked).toEqual([{ type: 'SECTION', id: 's-9', name: 'Unidad 1' }]);
  });

  it('sends sectionSource only when cloning with an explicit source', () => {
    service.clone('r-1', 'c-1', 'Independiente', 'OWN').subscribe();
    const request = http.expectOne('/api/roadmap/roadmaps/r-1/clone');
    expect(request.request.body).toEqual({
      targetCourseId: 'c-1',
      name: 'Independiente',
      sectionSource: 'OWN',
    });
    request.flush(envelope({ ...PRIMARY, roadmapId: 'r-10', isPrimary: false, unlinked: [] }));
  });

  it.each([
    ['roadmap.name-taken', 409],
    ['roadmap.multiple-not-allowed', 409],
    ['course.archived', 409],
    ['course.not-owner', 403],
    ['roadmap.not-found-by-id', 404],
  ])('maps the clone error %s to a RoadmapApiError code', (code, status) => {
    let failure: RoadmapApiError | undefined;
    service
      .clone('r-1', 'c-2', 'Práctico B')
      .subscribe({ error: (e: RoadmapApiError) => (failure = e) });

    http
      .expectOne('/api/roadmap/roadmaps/r-1/clone')
      .flush(problem(code), { status, statusText: 'Error' });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.code).toBe(code);
    expect(failure?.status).toBe(status);
  });

  it.each([
    ['roadmap.multiple-not-allowed', 409],
    ['roadmap.name-taken', 409],
    ['course.archived', 409],
    ['roadmap.conflict', 409],
    ['course.not-owner', 403],
    ['roadmap.not-found-by-id', 404],
  ])('maps the problem+json %s to a RoadmapApiError code', (code, status) => {
    let failure: RoadmapApiError | undefined;
    service.create('c-1', 'Práctico').subscribe({ error: (e: RoadmapApiError) => (failure = e) });

    http
      .expectOne('/api/roadmap/courses/c-1/roadmaps')
      .flush(problem(code), { status, statusText: 'Error' });

    expect(failure).toBeInstanceOf(RoadmapApiError);
    expect(failure?.code).toBe(code);
    expect(failure?.status).toBe(status);
  });

  it('sends every change without the global toast: each screen explains its failure', () => {
    service.updateSettings('c-1', true).subscribe();
    service.create('c-1', 'Roadmap').subscribe();
    service.update('r-1', { name: 'Roadmap' }).subscribe();
    service.assignGroups('r-1', true, []).subscribe();
    service.clone('r-1', 'c-2', 'Copia').subscribe();

    const requests = http.match(() => true);
    expect(requests).toHaveLength(5);
    for (const request of requests) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(envelope(PRIMARY));
    }
  });

  it('reads the settings quietly only for a screen that shows the failure', () => {
    runInInjectionContext(TestBed.inject(Injector), () => {
      service.settingsResource(() => 'c-1', { quiet: true });
      service.settingsResource(() => 'c-2');
    });
    flushEffects();

    const quiet = http.expectOne('/api/roadmap/courses/c-1/settings');
    const loud = http.expectOne('/api/roadmap/courses/c-2/settings');
    expect(quiet.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(loud.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    quiet.flush(envelope({ multipleRoadmapsAllowed: false }));
    loud.flush(envelope({ multipleRoadmapsAllowed: false }));
  });
});

describe('roadmap management error messages', () => {
  it.each([
    ['ROADMAP_NAME_TAKEN', 'courseRoadmaps.errors.nameTaken'],
    ['ROADMAP_COURSE_ARCHIVED', 'courseRoadmaps.errors.courseArchived'],
    ['roadmap.multiple-not-allowed', 'courseRoadmaps.errors.multipleNotAllowed'],
    ['roadmap.name-taken', 'courseRoadmaps.errors.nameTaken'],
    ['roadmap.name-required', 'courseRoadmaps.errors.nameRequired'],
    ['roadmap.primary-unset', 'courseRoadmaps.errors.primaryUnset'],
    ['roadmap.primary-archive', 'courseRoadmaps.errors.primaryArchive'],
    ['roadmap.primary-hidden', 'courseRoadmaps.errors.primaryHidden'],
    ['course.archived', 'courseRoadmaps.errors.courseArchived'],
    ['course.not-owner', 'courseRoadmaps.errors.notOwner'],
    ['roadmap.not-found-by-id', 'courseRoadmaps.errors.notFound'],
    ['roadmap.conflict', 'courseRoadmaps.errors.conflict'],
    ['roadmap.groups-required', 'courseRoadmaps.errors.groupsRequired'],
    ['roadmap.group-unknown', 'courseRoadmaps.errors.groupUnknown'],
    ['something-else', 'courseRoadmaps.errors.unknown'],
  ])('explains %s with %s', (code, key) => {
    expect(roadmapErrorKey(code)).toBe(key);
  });

  it.each([
    ['ROADMAP_MULTIPLE_NOT_ALLOWED', 'courseRoadmaps.clone.errors.multipleNotAllowed'],
    ['ROADMAP_COURSE_ARCHIVED', 'courseRoadmaps.clone.errors.courseArchived'],
    ['roadmap.multiple-not-allowed', 'courseRoadmaps.clone.errors.multipleNotAllowed'],
    ['course.archived', 'courseRoadmaps.clone.errors.courseArchived'],
    ['course.not-owner', 'courseRoadmaps.clone.errors.notOwner'],
    ['roadmap.name-taken', 'courseRoadmaps.errors.nameTaken'],
    ['something-else', 'courseRoadmaps.errors.unknown'],
  ])('explains the clone error %s with %s', (code, key) => {
    expect(cloneErrorKey(code)).toBe(key);
  });

  it('shows only the name errors at the name field', () => {
    expect(isNameError('roadmap.name-taken')).toBe(true);
    expect(isNameError('roadmap.name-required')).toBe(true);
    expect(isNameError('ROADMAP_NAME_TAKEN')).toBe(true);
    expect(isNameError('ROADMAP_NAME_REQUIRED')).toBe(true);
    expect(isNameError('roadmap.conflict')).toBe(false);
  });
});
