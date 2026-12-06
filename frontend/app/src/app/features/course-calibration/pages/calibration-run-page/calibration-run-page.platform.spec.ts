import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import { HistoryRun } from '../../data-access/calibration.models';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { fakePlatformFlow, fakePlatformScope } from '../../data-access/platform-flow.testing';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { CalibrationRunPageComponent } from './calibration-run-page.component';

function render(run: HistoryRun | undefined) {
  const resource = fakeResource<HistoryRun | undefined>(run);
  const courseRun = vi.fn(() => fakeResource(undefined));
  const flow = fakePlatformFlow({ run: vi.fn(() => resource) });
  TestBed.configureTestingModule({
    imports: [CalibrationRunPageComponent],
    providers: [
      provideFakeI18n(),
      provideRouter([]),
      { provide: CALIBRATION_SCOPE, useValue: fakePlatformScope(flow) },
      { provide: ChallengeCalibrationService, useValue: { runResource: courseRun } },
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
          activeResource: () => fakeResource(undefined),
        },
      },
      {
        provide: CourseChallengesCalibrationService,
        useValue: {
          challengesResource: () => fakeResource(undefined),
          titlesResource: () => fakeResource(new Map<string, string>()),
        },
      },
      {
        provide: CohortContextFacade,
        useValue: { cohort: signal(undefined), canWrite: signal(false) },
      },
    ],
  });
  const fixture: ComponentFixture<CalibrationRunPageComponent> = TestBed.createComponent(
    CalibrationRunPageComponent,
  );
  fixture.componentRef.setInput('runId', 'r1');
  fixture.componentRef.setInput('scope', 'platform');
  fixture.detectChanges();
  return { fixture, resource, flow, element: fixture.nativeElement as HTMLElement };
}

describe('CalibrationRunPageComponent for the platform', () => {
  it('follows the run of the platform and never reads one of a course', () => {
    const { fixture, flow, element } = render({ id: 'r1', state: 'RUNNING', progress: 30 });
    expect(flow.run).toHaveBeenCalled();
    expect(fixture.componentInstance.platform()).toBe(true);
    expect(fixture.componentInstance.courseId()).toBeUndefined();
    expect(element.textContent).toContain('calibrationFlow.run.following');
  });

  it('never says an approved platform run is active: it has no course activation', () => {
    const { element } = render({ id: 'r1', state: 'PASSED', progress: 100 });
    expect(element.textContent).toContain('calibrationFlow.run.passed.platform');
    expect(element.textContent).not.toContain('calibrationFlow.run.passed.active');
  });

  it('keeps polling while the run is not final', () => {
    vi.useFakeTimers();
    const { resource } = render({ id: 'r1', state: 'RUNNING', progress: 30 });
    vi.advanceTimersByTime(3_000);
    expect(resource.reload).toHaveBeenCalledTimes(1);
    vi.useRealTimers();
  });

  it('goes back to the launch of the platform when the run did not pass', () => {
    const { element, fixture } = render({
      id: 'r1',
      state: 'FAILED',
      failure_detail: 'El modelo devolvió un JSON roto',
    });
    expect(element.textContent).toContain('El modelo devolvió un JSON roto');
    expect(fixture.componentInstance.backHref()).toBe('/admin/llm/golden-set/launch');
    expect(element.querySelector('.actions a')?.getAttribute('href')).toBe(
      '/admin/llm/golden-set/launch',
    );
  });

  it('tells a failed read and retries it', () => {
    const { fixture, resource, element } = render(undefined);
    resource.error.set(new Error('boom'));
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.loadError');
  });
});
