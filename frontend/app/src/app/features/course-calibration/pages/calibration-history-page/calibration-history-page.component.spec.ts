import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { expect, Mock, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import {
  FakeResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { llmProblem } from '../../data-access/calibration-error.testing';
import {
  ActiveCalibration,
  GoldenSetVersion,
  HistoryPage,
  HistoryRun,
  Page,
  RubricVersion,
} from '../../data-access/calibration.models';
import { CourseCalibrationVerificationService } from '../../data-access/calibration-verification-api';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  QUIET_WIRE,
} from '../../data-access/course-calibration-api';
import { CalibrationHistoryPageComponent } from './calibration-history-page.component';

function run(id: string, state: HistoryRun['state'], extra: Partial<HistoryRun> = {}): HistoryRun {
  return {
    id,
    state,
    rubric_version_id: 'rubric-1234567890',
    golden_set_version_id: 'golden-1234567890',
    created_at: '2026-10-18T10:00:00Z',
    ...extra,
  };
}

/** The course lists the rubric of the runs, but not their Golden Set version. */
const RUBRICS = {
  items: [
    {
      id: 'rubric-1234567890',
      family_id: 'rf',
      version: 2,
      name: 'Rúbrica del tutor',
      state: 'PUBLISHED',
      revision: 1,
    },
  ],
} as Page<RubricVersion>;
const GOLDEN_SETS = { items: [] as GoldenSetVersion[] } as Page<GoldenSetVersion>;

describe('CalibrationHistoryPageComponent', () => {
  let fixture: ComponentFixture<CalibrationHistoryPageComponent>;
  let page: CalibrationHistoryPageComponent;
  let resource: FakeResource<HistoryPage | undefined>;
  let rubricList: FakeResource<Page<RubricVersion> | undefined>;
  let goldenList: FakeResource<Page<GoldenSetVersion> | undefined>;
  let asked: () => unknown;
  let askedOptions: unknown;
  let active: FakeResource<ActiveCalibration | undefined>;
  let verification: { reactivate: Mock };
  let toast: { success: Mock; error: Mock };

  function render(history: HistoryPage | undefined, canWrite = true): HTMLElement {
    resource = fakeResource<HistoryPage | undefined>(history);
    asked = (): unknown => undefined;
    rubricList = fakeResource<Page<RubricVersion> | undefined>(RUBRICS);
    goldenList = fakeResource<Page<GoldenSetVersion> | undefined>(GOLDEN_SETS);
    active = fakeResource<ActiveCalibration | undefined>({
      course_id: 'c1',
      calibration_run_id: 'run-active',
      activated_at: '2026-10-18T10:00:00Z',
    });
    verification = { reactivate: vi.fn(() => of(active.value())) };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [CalibrationHistoryPageComponent],
      providers: [
        provideFakeI18n(
          Object.fromEntries(
            ['QUEUED', 'RUNNING', 'PASSED', 'FAILED', 'CANCELLED', 'EXPIRED'].map(state => [
              `courses.calibration.run.state.${state}`,
              `courses.calibration.run.state.${state}`,
            ]),
          ),
        ),
        provideRouter([]),
        {
          provide: CourseCalibrationRunsService,
          useValue: {
            historyResource: (
              query: () => unknown,
              options?: unknown,
            ): FakeResource<HistoryPage | undefined> => {
              asked = query;
              askedOptions = options;
              return resource;
            },
            activeResource: (): FakeResource<ActiveCalibration | undefined> => active,
          },
        },
        {
          provide: CourseRubricsService,
          useValue: {
            rubricsResource: vi.fn((): typeof rubricList => rubricList),
          },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: {
            goldenSetsResource: vi.fn((): typeof goldenList => goldenList),
          },
        },
        { provide: CourseCalibrationVerificationService, useValue: verification },
        { provide: ToastService, useValue: toast },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(canWrite) },
        },
      ],
    });
    fixture = TestBed.createComponent(CalibrationHistoryPageComponent);
    page = fixture.componentInstance;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const PAGE: HistoryPage = {
    items: [
      run('run-aaaa1111', 'PASSED', { mae_final: 3, max_individual_error: 8 }),
      run('run-bbbb2222', 'FAILED', { mae_final: 7, max_individual_error: 12 }),
      run('run-cccc3333', 'RUNNING', { progress: 40 }),
    ],
    page: 0,
    size: 20,
    total_elements: 23,
  };

  it('announces the first load in one status region and the refresh button says it is working', () => {
    const element = render(undefined);
    const statusRegions = (): NodeListOf<Element> =>
      element.querySelectorAll('.tpi-sr-only[role="status"]');
    expect(statusRegions()).toHaveLength(1);
    expect(statusRegions()[0]?.textContent?.trim()).toBe('');

    resource.isLoading.set(true);
    fixture.detectChanges();

    expect(statusRegions()).toHaveLength(1);
    expect(statusRegions()[0]?.textContent).toContain('courses.calibration.loading');
    // The skeleton is hidden from assistive technology: aria on it would say nothing.
    expect(
      element.querySelector('generic-skeleton[aria-busy], generic-skeleton[aria-label]'),
    ).toBeNull();
    const refresh = element.querySelector<HTMLButtonElement>('.title-row button');
    expect(refresh?.disabled).toBe(true);
    expect(refresh?.textContent).toContain('courses.calibration.history.refreshing');

    resource.isLoading.set(false);
    fixture.detectChanges();

    expect(statusRegions()[0]?.textContent?.trim()).toBe('');
    expect(refresh?.textContent).toContain('courses.calibration.history.refresh');
    expect(refresh?.textContent).not.toContain('refreshing');
  });

  it('asks for the first page of the course and lists its runs with a link to each detail', () => {
    const element = render(PAGE);

    expect(asked()).toEqual({ courseId: 'c1', page: 0, size: 20 });
    // The page shows a failed read itself: no global toast on top.
    expect(askedOptions).toBe(QUIET_WIRE);
    expect(page.rows()).toHaveLength(3);
    expect(page.rows()[0]['rubric']).toBe('courses.calibration.start.versionOption');
    expect(page.runLink(page.rows()[0])).toBe(
      '/courses/c1/ai-consumption/calibration/runs/run-aaaa1111',
    );
    expect(element.textContent).toContain('courses.calibration.history.open');
  });

  it('names the rubric and the Golden Set of each run, never by a piece of their id', () => {
    const element = render(PAGE);

    expect(page.rows()[0]['rubric']).toBe('courses.calibration.start.versionOption');
    expect(page.rows()[0]['golden_set']).toBe('courses.calibration.history.versionUnavailable');
    expect(element.textContent).not.toContain('rubric-1');
    expect(element.textContent).not.toContain('golden-1');
  });

  it('reads the version lists quietly because the page warns about their failure itself', () => {
    render(PAGE);

    const rubrics = TestBed.inject(CourseRubricsService) as unknown as { rubricsResource: Mock };
    const golden = TestBed.inject(CourseGoldenSetsService) as unknown as {
      goldenSetsResource: Mock;
    };
    expect(rubrics.rubricsResource).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);
    expect(golden.goldenSetsResource).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);
  });

  it('warns that the versions could not be read, with a retry, when a list fails', () => {
    const element = render(PAGE);
    expect(element.textContent).not.toContain('courses.calibration.history.versionsLoadError');

    rubricList.error.set(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    expect(element.textContent).toContain('courses.calibration.history.versionsLoadError.title');
    // A failed read is an error, not stale data: danger, not warning.
    expect(element.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
    // In the action slot of the callout, like the other callouts of the page.
    expect(element.querySelector('generic-callout generic-button[action]')).not.toBeNull();
    const retry = Array.from(
      element.querySelectorAll<HTMLButtonElement>('generic-callout button'),
    ).find(button => button.textContent?.includes('courses.calibration.retry'));
    retry!.click();

    expect(rubricList.reload).toHaveBeenCalled();
    expect(goldenList.reload).not.toHaveBeenCalled();
  });

  it('shows a dash for a run without a version', () => {
    render({
      ...PAGE,
      items: [run('run-dddd4444', 'QUEUED', { golden_set_version_id: undefined })],
    });

    expect(page.rows()[0]['golden_set']).toBe('—');
  });

  it('tells whether a finished run meets PAR-14 next to its state', () => {
    render(PAGE);

    expect(page.stateText(page.rows()[0])).toContain('courses.calibration.run.pass');
    expect(page.stateText(page.rows()[1])).toContain('courses.calibration.run.fail');
    expect(page.stateText(page.rows()[2])).toBe('courses.calibration.run.state.RUNNING');
    expect(page.stateTone(page.rows()[1])).toBe('danger');
  });

  it('reads a state it does not know as unspecified, never as the raw value', () => {
    render(PAGE);

    expect(page.stateText({ state: 'SOMETHING_NEW' })).toBe('common.unknownValue');
  });

  it('filters the history by state while it fits on one page, and ignores unknown filters', () => {
    render({ ...PAGE, total_elements: PAGE.items.length });

    page.setFilter('FAILED');
    expect(page.rows().map(row => row['id'])).toEqual(['run-bbbb2222']);
    page.setFilter('NOPE');
    expect(page.filter()).toBe('FAILED');
    expect(page.filterOptions().find(option => option.value === 'PASSED')?.count).toBe(1);
  });

  it('filters without asking the backend again', () => {
    render({ ...PAGE, total_elements: PAGE.items.length });

    page.setFilter('FAILED');

    expect(page.page()).toBe(0);
    expect(asked()).toEqual({ courseId: 'c1', page: 0, size: 20 });
  });

  it('offers no state filter when the history spans more pages than the one on screen', () => {
    const element = render(PAGE);
    page.setFilter('FAILED');
    fixture.detectChanges();

    expect(page.filterable()).toBe(false);
    expect(element.querySelector('generic-segmented')).toBeNull();
    expect(page.rows()).toHaveLength(3);
  });

  it('moves to another page of the history', () => {
    render(PAGE);

    page.setPage(1);

    expect(asked()).toEqual({ courseId: 'c1', page: 1, size: 20 });
  });

  it('shows an empty state when the course has no runs', () => {
    const element = render({ items: [], page: 0, size: 20, total_elements: 0 });

    expect(element.textContent).toContain('courses.calibration.history.emptyTitle');
  });

  it('offers to retry when the history could not be loaded', () => {
    const element = render(undefined);
    resource.error.set(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    expect(element.textContent).toContain('courses.calibration.history.loadError');
    element.querySelector<HTMLButtonElement>('generic-empty-state generic-button button')?.click();
    expect(resource.reload).toHaveBeenCalled();
  });

  it('offers to reactivate only an approved run that is not the active one', () => {
    render({
      ...PAGE,
      items: [
        ...PAGE.items,
        run('run-active', 'PASSED', { mae_final: 2, max_individual_error: 5 }),
      ],
    });

    const reactivatable = page.rows().filter(row => page.canReactivate(row));
    expect(reactivatable.map(row => row['id'])).toEqual(['run-aaaa1111']);
  });

  it('a read-only teacher cannot reactivate', () => {
    render(PAGE, false);

    expect(page.rows().some(row => page.canReactivate(row))).toBe(false);
  });

  it('reactivates with the reason, then reloads the active calibration and the history', () => {
    render(PAGE);
    page.openReactivate(page.rows()[0]);

    page.reactivate('Volvemos a la calibración anterior');

    expect(verification.reactivate).toHaveBeenCalledWith(
      'c1',
      'run-aaaa1111',
      'Volvemos a la calibración anterior',
      expect.any(String),
    );
    expect(toast.success).toHaveBeenCalledWith('courses.calibration.reactivation.done');
    expect(active.reload).toHaveBeenCalled();
    expect(resource.reload).toHaveBeenCalled();
    expect(page.reactivating()).toBeNull();
  });

  it('explains why a run cannot be reactivated and keeps the panel open', () => {
    render(PAGE);
    verification.reactivate.mockReturnValue(
      throwError(() => llmProblem(409, { code: 'REACTIVATION_PRECONDITION_FAILED' })),
    );
    page.openReactivate(page.rows()[0]);

    page.reactivate('Motivo');

    expect(page.reactivateError()).toBe(
      'courses.calibration.verification.errors.REACTIVATION_PRECONDITION_FAILED',
    );
    expect(page.reactivating()).toBe('run-aaaa1111');
  });

  it('a failure without a known code says it generically', () => {
    render(PAGE);
    verification.reactivate.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    page.openReactivate(page.rows()[0]);

    page.reactivate('Motivo');

    expect(page.reactivateError()).toBe('courses.calibration.verification.errors.generic');
  });
});
