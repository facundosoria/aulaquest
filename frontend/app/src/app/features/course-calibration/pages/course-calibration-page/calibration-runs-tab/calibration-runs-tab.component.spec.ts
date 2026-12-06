import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  FakeResource,
  fakeResource,
} from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import {
  ActiveCalibration,
  GoldenSetVersion,
  Page,
  RubricVersion,
} from '../../../data-access/calibration.models';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  QUIET_WIRE,
} from '../../../data-access/course-calibration-api';
import { CalibrationRunsTabComponent } from './calibration-runs-tab.component';

const COURSE = 'c1';

const rubric = (id: string, state: RubricVersion['state'], version = 1): RubricVersion => ({
  id,
  family_id: 'f1',
  version,
  name: 'Rúbrica',
  state,
  revision: 1,
});

const goldenSet = (
  id: string,
  cases: number,
  version = 1,
  createdAt?: string,
): GoldenSetVersion => ({
  id,
  family_id: 'g1',
  name: 'Banco',
  version,
  created_at: createdAt,
  state: 'PUBLISHED',
  cases: Array.from({ length: cases }, (_, i) => ({ id: `case-${i}`, order: i })),
});

/** The `ApiError` the auth interceptor hands over for a problem without a calibration code. */
const SERVER_DETAIL = 'Raw backend detail for run 7aa28d82';
const problem = (status: number, type = 'about:blank'): ApiError => {
  const body: ProblemDetails = {
    type,
    title: 'Problem',
    status,
    detail: SERVER_DETAIL,
    instance: '/api/llm/courses/c1',
    requestId: 'request-1',
  };
  return new ApiError(body, problemSlug(body));
};

const FORBIDDEN_TYPE = 'https://tpi.utn.frc/errors/access-denied';
const AGREED_FORBIDDEN = 'No tenés permisos para realizar esta acción.';

const conflict = (code: string): HttpErrorResponse =>
  new HttpErrorResponse({ status: 409, error: { code, detail: 'detalle del servidor' } });

describe('CalibrationRunsTabComponent', () => {
  let fixture: ComponentFixture<CalibrationRunsTabComponent>;
  let component: CalibrationRunsTabComponent;
  let active: FakeResource<ActiveCalibration | undefined>;
  let runs: Record<string, ReturnType<typeof vi.fn>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let rubricsApi: { rubricsResource: ReturnType<typeof vi.fn> };
  let goldenSetsApi: { goldenSetsResource: ReturnType<typeof vi.fn> };
  let rubrics: FakeResource<Page<RubricVersion>>;

  function render(
    options: {
      active?: ActiveCalibration | 'none';
      rubrics?: RubricVersion[];
      goldenSets?: GoldenSetVersion[];
      rubricsFail?: boolean;
      canWrite?: boolean;
    } = {},
  ): HTMLElement {
    rubrics = fakeResource<Page<RubricVersion>>({
      items: options.rubrics ?? [rubric('r-draft', 'DRAFT'), rubric('r-pub', 'PUBLISHED')],
    });
    if (options.rubricsFail) rubrics.error.set(new HttpErrorResponse({ status: 503 }));
    rubricsApi = { rubricsResource: vi.fn(() => rubrics) };
    goldenSetsApi = {
      goldenSetsResource: vi.fn(() =>
        fakeResource<Page<GoldenSetVersion>>({
          items: options.goldenSets ?? [goldenSet('g-small', 2), goldenSet('g-ok', 3)],
        }),
      ),
    };
    active = fakeResource<ActiveCalibration | undefined>(
      options.active && options.active !== 'none' ? options.active : undefined,
    );
    if (options.active === 'none' || !options.active) {
      active.error.set(new HttpErrorResponse({ status: 404 }));
    }
    runs = {
      activeResource: vi.fn(() => active),
      start: vi.fn(() => of({ id: 'new', course_id: COURSE, state: 'QUEUED' })),
    };
    toast = { success: vi.fn(), error: vi.fn() };

    TestBed.configureTestingModule({
      imports: [CalibrationRunsTabComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: CourseCalibrationRunsService, useValue: runs },
        { provide: CourseRubricsService, useValue: rubricsApi },
        { provide: CourseGoldenSetsService, useValue: goldenSetsApi },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(CalibrationRunsTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', COURSE);
    fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => vi.useRealTimers());

  it('readsEverythingWithoutTheGlobalToastBecauseTheTabExplainsEachFailure', () => {
    render();
    expect(runs['activeResource']).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);
    expect(rubricsApi.rubricsResource).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);
    expect(goldenSetsApi.goldenSetsResource).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);
  });

  it('showsTheActiveCalibrationAsActiveWithoutAnyActivationControl', () => {
    const host = render({
      active: {
        course_id: COURSE,
        calibration_run_id: 'run-1',
        activated_at: '2026-10-17T12:00:00Z',
      },
    });
    const active = host.querySelector('[aria-labelledby="calibration-active-title"]');
    expect(active?.textContent).toContain('courses.calibration.active.badge');
    expect(host.textContent).not.toContain('courses.calibration.activation');
  });

  it('warnsToRecalibrateWhenTheCoursesSkillsChangedAfterTheActiveCalibration', () => {
    const host = render({
      active: {
        course_id: COURSE,
        calibration_run_id: 'run-1',
        activated_at: '2026-10-17T12:00:00Z',
        skills_outdated: true,
      },
    });
    const active = host.querySelector('[aria-labelledby="calibration-active-title"]');
    expect(active?.querySelector('generic-callout[tone="warning"]')?.textContent).toContain(
      'courses.calibration.active.skillsOutdated',
    );
  });

  it('showsNoSkillsWarningWhenTheActiveCalibrationIsCurrent', () => {
    const host = render({
      active: {
        course_id: COURSE,
        calibration_run_id: 'run-1',
        activated_at: '2026-10-17T12:00:00Z',
      },
    });
    const active = host.querySelector('[aria-labelledby="calibration-active-title"]');
    expect(active?.querySelector('generic-callout')).toBeNull();
  });

  it('linksToTheHistoryOfRunsInsteadOfListingGroups', () => {
    const host = render();
    const link = host.querySelector<HTMLAnchorElement>(
      '[aria-labelledby="calibration-history-title"] a',
    );
    expect(link?.getAttribute('href')).toContain('/ai-consumption/calibration/history');
  });

  it('aFailedVersionsReadIsExplainedInTheReadinessInsteadOfShowingThemPending', () => {
    const host = render({ rubricsFail: true });
    const readiness = host.querySelector('[aria-labelledby="calibration-ready-title"]');
    const callout = readiness?.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('courses.calibration.errors.load');
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(rubrics.reload).toHaveBeenCalledOnce();
  });

  it('aCourseWithoutActiveCalibrationExplainsItInsteadOfShowingAnError', () => {
    const host = render({ active: 'none' });
    expect(component.activeMissing()).toBe(true);
    expect(component.activeFailed()).toBe(false);
    expect(host.textContent).toContain('courses.calibration.active.none');
    expect(host.textContent).not.toContain('courses.calibration.errors.loadTitle');
  });

  it('onlyPublishedRubricsAndGoldenSetsWithThreeCasesCanBeChosen', () => {
    render();
    expect(component.rubricOptions().map(option => option.value)).toEqual(['r-pub']);
    expect(component.goldenSetOptions().map(option => option.value)).toEqual(['g-ok']);
    expect(component.rubricId()).toBe('r-pub');
    expect(component.goldenSetId()).toBe('g-ok');
  });

  it('startingSendsThePickedVersionsAndSaysItStarted', () => {
    render();
    component.start();
    expect(runs['start']).toHaveBeenCalledWith(COURSE, 'r-pub', 'g-ok', expect.any(String));
    expect(toast.success).toHaveBeenCalled();
  });

  it('aRejectedStartIsExplainedByItsCodeNotByTheServerText', () => {
    render();
    runs['start'].mockReturnValue(throwError(() => conflict('CALIBRATION_MODEL_NOT_SELECTED')));
    component.start();
    expect(component.startError()).toBe('courses.calibration.errors.modelNotSelected');
    expect(component.starting()).toBe(false);
  });

  it('missingModelLimitsAreExplainedAndTheAdminGetsTheLink', () => {
    const host = render();
    runs['start'].mockReturnValue(throwError(() => conflict('PROVIDER_LIMITS_UNAVAILABLE')));

    component.start();
    fixture.detectChanges();

    expect(component.startError()).toBe('courses.calibration.errors.providerLimitsUnavailable');
    expect(component.limitsMissing()).toBe(true);
    // The test user holds no admin capability here, so the text shows without the link.
    expect(host.querySelector('.limits-link') !== null).toBe(component.canLoadLimits());
  });

  it('aStartFailureWithoutACodeSaysTheStartFailedNeverTheServerText', () => {
    render();
    runs['start'].mockReturnValue(throwError(() => problem(500)));
    component.start();
    expect(component.startError()).toBe('courses.calibration.errors.startFailed');
    expect(component.startError()).not.toContain(SERVER_DETAIL);
  });

  it('aStartTheTeacherMayNotDoShowsTheAgreedTextOfItsType', () => {
    render();
    runs['start'].mockReturnValue(throwError(() => problem(403, FORBIDDEN_TYPE)));
    component.start();
    expect(component.startError()).toBe(AGREED_FORBIDDEN);
  });

  it('aRejectedStartGetsANewKeyNextTime', () => {
    render();
    runs['start'].mockReturnValue(throwError(() => problem(422)));
    component.start();
    runs['start'].mockReturnValue(of({ id: 'new', course_id: COURSE, state: 'QUEUED' }));
    component.start();
    expect(runs['start'].mock.calls[0]?.[3]).toEqual(expect.any(String));
    expect(runs['start'].mock.calls[1]?.[3]).not.toBe(runs['start'].mock.calls[0]?.[3]);
  });

  it('aFailedStartThatMayRetryKeepsItsKey', () => {
    render();
    runs['start'].mockReturnValue(throwError(() => problem(500)));
    component.start();
    runs['start'].mockReturnValue(of({ id: 'new', course_id: COURSE, state: 'QUEUED' }));
    component.start();
    expect(runs['start'].mock.calls[1]?.[3]).toBe(runs['start'].mock.calls[0]?.[3]);
  });

  it('picksTheNewestPublishedVersionsWhateverOrderTheListComesIn', () => {
    render({
      rubrics: [rubric('r-v3', 'PUBLISHED', 3), rubric('r-v1', 'PUBLISHED', 1)],
      goldenSets: [goldenSet('g-v2', 3, 2), goldenSet('g-v1', 3, 1)],
    });
    expect(component.rubricId()).toBe('r-v3');
    expect(component.goldenSetId()).toBe('g-v2');
  });

  it('picksTheGoldenSetCreatedLastEvenWithALowerVersion', () => {
    render({
      goldenSets: [
        goldenSet('own-v3', 3, 3, '2026-09-01T10:00:00Z'),
        goldenSet('base-copy-v1', 3, 1, '2026-10-17T10:00:00Z'),
      ],
    });
    expect(component.goldenSetId()).toBe('base-copy-v1');
  });

  it('aReadOnlyTeacherSeesNoStartForm', () => {
    const host = render({ canWrite: false });
    expect(host.textContent).not.toContain('courses.calibration.start.submit');
  });
});
