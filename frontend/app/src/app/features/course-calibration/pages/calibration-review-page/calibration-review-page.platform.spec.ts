import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CalibrationModelsService } from '../../data-access/calibration-models';
import { CALIBRATION_SCOPE, PlatformFlow } from '../../data-access/authoring-scope';
import { GoldenSetDetail, RubricVersion } from '../../data-access/calibration.models';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { llmProblem } from '../../data-access/calibration-error.testing';
import {
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { fakePlatformFlow, fakePlatformScope } from '../../data-access/platform-flow.testing';
import { CalibrationReviewPageComponent } from './calibration-review-page.component';

const RUBRIC = {
  id: 't1',
  name: 'Plantilla',
  version: 1,
  state: 'DRAFT',
  dimensions: [
    {
      key: 'claridad',
      label: 'Claridad',
      criterion: null,
      weight: 100,
      anchors: { low: { behavior: 'Confuso', reference_score: 20, example: null } },
    },
  ],
} as unknown as RubricVersion;

const GOLDEN = {
  id: 'g1',
  name: 'Casos',
  version: 1,
  state: 'DRAFT',
  cases: [
    {
      id: 'a',
      order: 0,
      transcript: [{ role: 'STUDENT', content: 'Primero', position: 0 }],
      reference_scores: { claridad: 80 },
    },
    {
      id: 'b',
      order: 1,
      transcript: [{ role: 'STUDENT', content: 'Segundo', position: 0 }],
      reference_scores: { claridad: 60 },
    },
  ],
} as unknown as GoldenSetDetail;

describe('CalibrationReviewPageComponent for the platform', () => {
  let fixture: ComponentFixture<CalibrationReviewPageComponent>;
  let page: CalibrationReviewPageComponent;
  let element: HTMLElement;
  let flow: PlatformFlow;
  let navigate: ReturnType<typeof vi.spyOn>;
  let courseDetail: ReturnType<typeof vi.fn>;
  let rubric: ReturnType<typeof fakeResource<RubricVersion | undefined>>;

  function render(canWrite = true, publish?: PlatformFlow['publishDrafts']): void {
    rubric = fakeResource<RubricVersion | undefined>(RUBRIC);
    const goldenSet = fakeResource<GoldenSetDetail | undefined>(GOLDEN);
    flow = fakePlatformFlow({
      rubric: vi.fn(() => rubric),
      goldenSet: vi.fn(() => goldenSet),
      ...(publish ? { publishDrafts: publish } : {}),
    });
    courseDetail = vi.fn(() => fakeResource(undefined));
    TestBed.configureTestingModule({
      imports: [CalibrationReviewPageComponent],
      providers: [
        provideFakeI18n(),
        {
          provide: CalibrationModelsService,
          useValue: { modelsResource: () => fakeResource(undefined) },
        },
        provideRouter([]),
        {
          provide: CALIBRATION_SCOPE,
          useValue: fakePlatformScope(flow, { canWriteCases: signal(canWrite) }),
        },
        {
          provide: CourseCalibrationBundleService,
          useValue: { resourcesResource: () => fakeResource(undefined) },
        },
        { provide: CourseRubricsService, useValue: { rubricResource: courseDetail } },
        { provide: CourseGoldenSetsService, useValue: { detailResource: courseDetail } },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(undefined), canWrite: signal(false) },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(CalibrationReviewPageComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('scope', 'platform');
    fixture.componentRef.setInput('rubricId', 't1');
    fixture.componentRef.setInput('goldenSet', 'g1');
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => vi.restoreAllMocks());

  it('reviews the institutional template and golden set with the same cards', () => {
    render();
    expect(flow.rubric).toHaveBeenCalled();
    expect(flow.goldenSet).toHaveBeenCalled();
    expect(page.dimensions().map(item => item.name)).toEqual(['Claridad']);
    expect(page.cases().map(item => item.id)).toEqual(['a', 'b']);
    expect(element.querySelectorAll('app-review-case-card')).toHaveLength(2);
  });

  it('has no draft of calibration and no skills to attach', () => {
    render();
    expect(page.platform()).toBe(true);
    expect(page.courseId()).toBeUndefined();
    expect(element.textContent).not.toContain('calibrationFlow.review.skillsTitle');
  });

  it('publishes the drafts and opens the launch on the template when calibrating', () => {
    render();
    page.calibrate();
    expect(flow.publishDrafts).toHaveBeenCalledWith(RUBRIC, GOLDEN);
    expect(navigate).toHaveBeenCalledWith(['/admin/llm/golden-set', 'launch'], {
      queryParams: { rubric: 't1' },
    });
    expect(page.calibrating()).toBe(false);
  });

  it('says it when publishing is refused and does not leave the review', () => {
    render(
      true,
      vi.fn(() => throwError(() => llmProblem(403))),
    );
    page.calibrate();
    fixture.detectChanges();
    expect(page.runProblem()).toBe('forbidden');
    expect(navigate).not.toHaveBeenCalled();
    expect(element.textContent).toContain('calibrationFlow.review.problem.forbidden');
  });

  it('tells a generic failure by the button', () => {
    render(
      true,
      vi.fn(() => throwError(() => new HttpErrorResponse({ status: 500 }))),
    );
    page.calibrate();
    expect(page.runProblem()).toBe('failed');
  });

  it('cannot calibrate without permission to write the institutional cases', () => {
    render(false);
    expect(page.canCalibrate()).toBe(false);
    page.calibrate();
    expect(flow.publishDrafts).not.toHaveBeenCalled();
  });

  it('retries a failed read of the template and the golden set', () => {
    render();
    rubric.error.set(new Error('boom'));
    fixture.detectChanges();
    expect(page.failed()).toBe(true);
    page.reload();
    expect(rubric.reload).toHaveBeenCalled();
  });

  it('reads nothing of a course', () => {
    render();
    expect(courseDetail).toHaveBeenCalled();
    expect(page.resources.value()).toBeUndefined();
  });
});
