import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  FakeResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { ActiveCalibration, CalibrationRun } from '../../data-access/calibration.models';
import { CourseChallengeCalibrations } from '../../data-access/course-challenges.models';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  QUIET_WIRE,
} from '../../data-access/course-calibration-api';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import { CalibrationRunPageComponent } from './calibration-run-page.component';

const BASE: CalibrationRun = {
  id: 'run-1',
  course_id: 'c1',
  state: 'RUNNING',
  progress: 40,
  created_at: '2026-10-18T10:00:00Z',
};

describe('CalibrationRunPageComponent', () => {
  let fixture: ComponentFixture<CalibrationRunPageComponent>;
  let runResource: FakeResource<CalibrationRun | undefined>;
  let readOptions: unknown;
  let scopeReload: ReturnType<typeof vi.fn>;
  let active: FakeResource<ActiveCalibration | undefined>;
  let challenges: FakeResource<CourseChallengeCalibrations | undefined>;

  function render(run: CalibrationRun | undefined, draft?: string): HTMLElement {
    scopeReload = vi.fn();
    active = fakeResource<ActiveCalibration | undefined>(undefined);
    challenges = fakeResource<CourseChallengeCalibrations | undefined>({ challenges: [] });
    runResource = fakeResource<CalibrationRun | undefined>(run);
    TestBed.configureTestingModule({
      imports: [CalibrationRunPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: CALIBRATION_SCOPE, useValue: { reloadState: scopeReload } },
        {
          provide: ChallengeCalibrationService,
          useValue: {
            runResource: (_ids: unknown, options?: unknown) => {
              readOptions = options;
              return runResource;
            },
          },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { detailResource: () => fakeResource(undefined) },
        },
        {
          provide: CourseRubricsService,
          useValue: { rubricResource: () => fakeResource(undefined) },
        },
        {
          provide: CourseCalibrationRunsService,
          useValue: {
            metricsResource: () => fakeResource(undefined),
            activeResource: () => active,
          },
        },
        {
          provide: CourseChallengesCalibrationService,
          useValue: {
            challengesResource: () => challenges,
            titlesResource: () => fakeResource(new Map([['ch-1', 'Lista enlazada']])),
          },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(true) },
        },
      ],
    });
    fixture = TestBed.createComponent(CalibrationRunPageComponent);
    fixture.componentRef.setInput('runId', 'run-1');
    fixture.componentRef.setInput('draft', draft);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => vi.useRealTimers());

  it('reads the run without the global toast: the page explains a failure', () => {
    render(BASE);
    expect(readOptions).toBe(QUIET_WIRE);
  });

  it('follows a run in progress in plain words, without technical terms', () => {
    const element = render(BASE);
    expect(fixture.componentInstance.progressValue()).toBe(40);
    expect(element.textContent).toContain('calibrationFlow.run.following');
    expect(element.textContent).not.toMatch(/MAE|PAR-14|anclas/);
    expect(element.querySelector('.actions a')).toBeNull();
  });

  it('keeps polling the run while it is not final', () => {
    vi.useFakeTimers();
    render(BASE);
    vi.advanceTimersByTime(3_000);
    expect(runResource.reload).toHaveBeenCalledTimes(1);
  });

  const PASSED: CalibrationRun = { ...BASE, state: 'PASSED', progress: 100, mae_final: 3 };

  function renderPassed(): HTMLElement {
    return render(PASSED);
  }

  it('makes the shared scope read the calibration again once the run is approved', () => {
    render(BASE);
    expect(scopeReload).not.toHaveBeenCalled();
    runResource.value.set(PASSED);
    fixture.detectChanges();
    expect(scopeReload).toHaveBeenCalledTimes(1);
  });

  it('says a passed run is active only when it is the active calibration of the course', () => {
    const element = render(PASSED);
    active.value.set({ course_id: 'c1', calibration_run_id: 'run-1', activated_at: 'x' });
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.passed.active');
    expect(element.textContent).not.toContain('calibrationFlow.run.notPassedTitle');
    expect(element.querySelector('.actions a')).toBeNull();
    expect(runResource.reload).not.toHaveBeenCalled();
  });

  it('says an approved run that was not activated is not active yet', () => {
    const element = renderPassed();
    active.value.set({ course_id: 'c1', calibration_run_id: 'other', activated_at: 'x' });
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.passed.pending');
    expect(element.textContent).not.toContain('calibrationFlow.run.passed.active');
  });

  it('treats a course without an active calibration (404) as not active, not as a failure', () => {
    const element = renderPassed();
    active.error.set(new HttpErrorResponse({ status: 404 }));
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.passed.pending');
  });

  it('says which challenge an approved run rules', () => {
    const element = renderPassed();
    challenges.value.set({
      challenges: [
        {
          challenge_id: 'ch-1',
          governing: 'OWN',
          calibration_run_id: 'run-1',
          course_calibration_newer: false,
          copilot_session_active: false,
        },
      ],
    });
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.passed.challengeNamed');
    expect(element.textContent).not.toContain('calibrationFlow.run.passed.active');
  });

  it('does not claim anything while it checks, and admits when it cannot check', () => {
    const element = renderPassed();
    active.isLoading.set(true);
    fixture.detectChanges();
    expect(element.textContent).not.toContain('calibrationFlow.run.passed.');
    active.isLoading.set(false);
    active.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.passed.unknown');
  });

  it('gives the reason the backend sent and goes back to the review of the draft', () => {
    const element = render(
      { ...BASE, state: 'FAILED', failure_detail: 'El modelo devolvió un JSON roto' },
      'd1',
    );
    expect(element.textContent).toContain('El modelo devolvió un JSON roto');
    const back = element.querySelector('.actions a');
    expect(back?.getAttribute('href')).toBe('/courses/c1/ai-consumption/calibration/review/d1');
    expect(back?.textContent).toContain('calibrationFlow.run.backToReview');
  });

  it('falls back to the text of the verdict, and then to saying the reason is unknown', () => {
    expect(
      render({ ...BASE, state: 'FAILED', reason: 'Fuera de tolerancia en 2 casos' }).textContent,
    ).toContain('Fuera de tolerancia en 2 casos');
    TestBed.resetTestingModule();
    expect(render({ ...BASE, state: 'FAILED' }).textContent).toContain(
      'calibrationFlow.run.noReason',
    );
  });

  it('goes back to the hub when the run does not come from a draft', () => {
    const element = render({ ...BASE, state: 'FAILED' });
    const back = element.querySelector('.actions a');
    expect(back?.getAttribute('href')).toBe('/courses/c1/ai-consumption/calibration');
    expect(back?.textContent).toContain('calibrationFlow.run.backToHub');
  });

  it('tells a run that expired or was cancelled, and does not poll it', () => {
    expect(render({ ...BASE, state: 'EXPIRED' }).textContent).toContain(
      'calibrationFlow.run.expired',
    );
    TestBed.resetTestingModule();
    expect(render({ ...BASE, state: 'CANCELLED' }).textContent).toContain(
      'calibrationFlow.run.cancelled',
    );
    expect(runResource.reload).not.toHaveBeenCalled();
  });

  it('offers to retry a read that failed before the run arrived', () => {
    const element = render(undefined);
    runResource.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    const retry = element.querySelector<HTMLElement>('generic-button[action]');
    expect(element.textContent).toContain('calibrationFlow.run.loadError');
    retry?.click();
    expect(runResource.reload).toHaveBeenCalled();
  });
});
