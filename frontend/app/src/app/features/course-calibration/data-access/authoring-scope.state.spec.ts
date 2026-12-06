import { HttpErrorResponse } from '@angular/common/http';
import { Injector, signal, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../core/services/permissions.service';
import { CohortContextFacade } from '../../courses/data-access/cohort-context.facade';
import { AUTHORING_SCOPE, CALIBRATION_SCOPE, courseCalibrationScope } from './authoring-scope';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
} from './course-calibration-api';
import { GoldenSetCorrectionService } from './golden-set-correction';
import { CourseRubricPacksService } from './catalogs-api';

/** A resource whose answer the test decides; `reload` takes what the "server" says now. */
function liveResource<T>(server: () => { value?: T; error?: unknown }) {
  const value = signal<T | undefined>(undefined);
  const error = signal<unknown>(undefined);
  const apply = (): void => {
    const answer = server();
    value.set(answer.value);
    error.set(answer.error);
  };
  apply();
  return {
    value,
    error,
    isLoading: signal(false),
    reload: vi.fn(() => {
      apply();
      return true;
    }),
  };
}

describe('the course calibration scope', () => {
  it('shows active after an approval without leaving the app: reloadState asks again', () => {
    let approved = false;
    const active = liveResource(() =>
      approved
        ? { value: { calibration_run_id: 'run-1' } }
        : { error: new HttpErrorResponse({ status: 404 }) },
    );
    const history = liveResource(() => ({ value: { items: [] } }));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(true) },
        },
        { provide: PermissionsService, useValue: { can: () => true } },
        {
          provide: CourseCalibrationRunsService,
          useValue: { historyResource: () => history, activeResource: () => active },
        },
        {
          provide: ChallengeCalibrationService,
          useValue: { runResource: () => liveResource(() => ({})) },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { goldenSetsResource: () => liveResource(() => ({})) },
        },
        {
          provide: CourseRubricPacksService,
          useValue: { packsResource: () => liveResource(() => ({})) },
        },
        { provide: GoldenSetCorrectionService, useValue: {} },
        {
          provide: AUTHORING_SCOPE,
          useValue: { id: signal('c1'), rubrics: liveResource(() => ({})), hubLink: signal([]) },
        },
        ...courseCalibrationScope().slice(1),
      ],
    });
    const scope = runInInjectionContext(TestBed.inject(Injector), () =>
      TestBed.inject(CALIBRATION_SCOPE),
    );

    expect(scope.state()).toBe('inactive');

    approved = true;
    expect(scope.state()).toBe('inactive'); // stale until someone asks again
    scope.reloadState();

    expect(scope.state()).toBe('active');
    expect(history.reload).toHaveBeenCalledTimes(1);
    expect(scope.activeRunId()).toBe('run-1');
  });
});
