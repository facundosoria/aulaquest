import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../roadmap/roadmap.store';
import { BASE_DIFFICULTY_OPTIONS } from './course-parameters.models';
import { CourseParametersStore } from './course-parameters.store';

const parametersUrl = (courseId: string): string =>
  `/api/roadmap/courses/${courseId}/effective-parameters`;

const envelope = (data: object): object => ({
  data,
  success: true,
  timestamp: '2026-11-04T00:00:00Z',
});

describe('CourseParametersStore', () => {
  let http: HttpTestingController;
  const courseCohortId = signal('c-1');
  const canEditRoadmap = signal(true);

  const settle = async (): Promise<void> => {
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
  };

  const store = (): CourseParametersStore => TestBed.inject(CourseParametersStore);

  beforeEach(() => {
    courseCohortId.set('c-1');
    canEditRoadmap.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        CourseParametersStore,
        { provide: RoadmapStore, useValue: { courseCohortId } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability === 'editRoadmap' && canEditRoadmap(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('asks nothing when the person may not edit the roadmap (a student)', async () => {
    canEditRoadmap.set(false);

    const parameters = store().parameters();
    await settle();

    // The endpoint is staff-only: a student visiting course > general must not trigger a 403.
    http.expectNone(() => true);
    expect(parameters.difficultyOptions).toEqual(BASE_DIFFICULTY_OPTIONS);
    expect(parameters.maxRetries).toBeNull();
    expect(parameters.resolutionTimeHours).toBeNull();
  });

  it('does not ask for the parameters until the course is open', async () => {
    courseCohortId.set('');

    store();
    await settle();

    http.expectNone(() => true);
  });

  it('reads the effective parameters when the person may edit the roadmap', async () => {
    const parameters = store().parameters;
    await settle();

    http.expectOne(parametersUrl('c-1')).flush(
      envelope({
        difficultyOptions: { BASIC: 90, MEDIUM: 200, ADVANCED: 400 },
        maxRetries: 4,
        resolutionTimeHours: 2,
      }),
    );
    await settle();

    expect(parameters().difficultyOptions).toEqual([
      { key: 'BASIC', xp: 90 },
      { key: 'MEDIUM', xp: 200 },
      { key: 'ADVANCED', xp: 400 },
    ]);
    expect(parameters().maxRetries).toBe(4);
    expect(parameters().resolutionTimeHours).toBe(2);
  });

  it('reads the parameters as soon as the permission arrives', async () => {
    canEditRoadmap.set(false);
    store();
    await settle();
    http.expectNone(() => true);

    canEditRoadmap.set(true);
    await settle();

    http.expectOne(parametersUrl('c-1')).flush(envelope({ difficultyOptions: { BASIC: 150 } }));
    await settle();

    expect(store().xpByDifficulty()).toEqual({ BASIC: 150 });
  });
});
