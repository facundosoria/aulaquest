import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  CalibrationRun,
  GoldenSetDetail,
  RubricVersion,
  RunMetrics,
} from '../../data-access/calibration.models';
import {
  CalibrationCorrectionsService,
  ScoreCorrectionRun,
} from '../../data-access/calibration-corrections-api';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { CalibrationRunPageComponent } from './calibration-run-page.component';

const RUN: CalibrationRun = {
  id: 'run-1',
  course_id: 'c1',
  state: 'FAILED',
  rubric_version_id: 'r1',
  golden_set_version_id: 'g1',
};

const RUBRIC = {
  id: 'r1',
  dimensions: [{ key: 'claridad', label: 'Claridad', criterion: null }],
} as unknown as RubricVersion;

const GOLDEN = {
  id: 'g1',
  cases: [
    {
      id: 'k1',
      order: 0,
      transcript: [{ role: 'STUDENT', content: 'Hola', position: 0 }],
      reference_scores: { claridad: 80 },
    },
    {
      id: 'k2',
      order: 1,
      transcript: [],
      reference_scores: { claridad: 70 },
    },
  ],
} as unknown as GoldenSetDetail;

/** k2 is unstable; k1 has no model output (it failed). */
const METRICS: RunMetrics = {
  run_id: 'run-1',
  metrics: [
    {
      run_id: 'run-1',
      case_id: 'k2',
      dimension: 'claridad',
      human_score: 70,
      model_score: 40,
      absolute_error: 30,
      threshold: 10,
      unstable: true,
    },
  ],
};

const DERIVED: ScoreCorrectionRun = {
  run_id: 'run-2',
  parent_run_id: 'run-1',
  state: 'PASSED',
  golden_set_version_id: 'g2',
  cases_to_reevaluate: 0,
  sin_referencia_humana_independiente: false,
};

const confirmation = (): HttpErrorResponse =>
  new HttpErrorResponse({
    status: 409,
    error: {
      error: 'confirmation_required',
      differences: [
        { caseOrder: 1, dimension: 'claridad', original: 70, proposed: 20, difference: 50 },
      ],
    },
  });

describe('CalibrationRunPageComponent corrections', () => {
  let fixture: ComponentFixture<CalibrationRunPageComponent>;
  let page: CalibrationRunPageComponent;
  let element: HTMLElement;
  let navigate: Mock;
  let metricsResource = fakeResource<RunMetrics | undefined>(METRICS);
  const api = {
    correctReferenceScoresBatch: vi.fn(),
    acceptCaseModelScores: vi.fn(),
    acceptAllModelScores: vi.fn(),
    retryCase: vi.fn(),
    reVerdict: vi.fn(),
  };

  function render(
    options: { canWrite?: boolean; run?: CalibrationRun; query?: Record<string, string> } = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [CalibrationRunPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        {
          provide: ChallengeCalibrationService,
          useValue: {
            runResource: () => fakeResource<CalibrationRun | undefined>(options.run ?? RUN),
          },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { detailResource: () => fakeResource(GOLDEN) },
        },
        { provide: CourseRubricsService, useValue: { rubricResource: () => fakeResource(RUBRIC) } },
        {
          provide: CourseCalibrationRunsService,
          useValue: {
            metricsResource: () => metricsResource,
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
        { provide: CalibrationCorrectionsService, useValue: api },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1' }), canWrite: signal(options.canWrite ?? true) },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(CalibrationRunPageComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('runId', 'run-1');
    fixture.componentRef.setInput('draft', 'd1');
    for (const [name, value] of Object.entries(options.query ?? {})) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    Object.values(api).forEach(spy => spy.mockReset());
  });

  it('lists the cases with the unstable one first and highlighted', () => {
    render();
    const cards = element.querySelectorAll('app-run-case-card');
    expect(cards).toHaveLength(2);
    expect(cards[0].textContent).toContain('calibrationFlow.run.cases.unstableHint');
    expect(cards[1].textContent).not.toContain('calibrationFlow.run.cases.unstableHint');
    expect(page.unstableCount()).toBe(1);
    expect(element.textContent).toContain('calibrationFlow.run.cases.unstableSummary');
  });

  it('keeps the typed scores in the page, not in the cards, and counts them without sending anything', () => {
    render();
    page.openEditor('k2');
    page.typeScore('k2', 'claridad', '60');
    expect(page.isEditing('k2')).toBe(true);
    expect(page.edits().changes).toEqual([{ caseId: 'k2', referenceScores: { claridad: 60 } }]);
    expect(page.edits().changed).toBe(1);
    expect(api.correctReferenceScoresBatch).not.toHaveBeenCalled();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.cases.pendingCount');
  });

  it('applies every edited case in one request and follows the derived run', () => {
    api.correctReferenceScoresBatch.mockReturnValue(of(DERIVED));
    render();
    page.typeScore('k1', 'claridad', '90');
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledTimes(1);
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledWith(
      'c1',
      'run-1',
      [
        { caseId: 'k1', referenceScores: { claridad: 90 } },
        { caseId: 'k2', referenceScores: { claridad: 60 } },
      ],
      false,
      expect.any(String),
    );
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'c1', 'ai-consumption', 'calibration', 'runs', 'run-2'],
      { queryParams: { parent: 'run-1', reevaluating: '0', draft: 'd1' } },
    );
    expect(page.edits().changed).toBe(0);
  });

  it('sends the whole rubric of a case, not only the score that changed', () => {
    api.correctReferenceScoresBatch.mockReturnValue(of(DERIVED));
    render();
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    const [, , changes] = api.correctReferenceScoresBatch.mock.calls[0] as [
      string,
      string,
      { referenceScores: Record<string, number> }[],
    ];
    expect(Object.keys(changes[0].referenceScores)).toEqual(['claridad']);
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledWith(
      'c1',
      'run-1',
      expect.anything(),
      false,
      expect.any(String),
    );
  });

  it('does not send a second request while the batch is in flight (two quick clicks, one request)', () => {
    const pending = new Subject<ScoreCorrectionRun>();
    api.correctReferenceScoresBatch.mockReturnValue(pending);
    render();
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    page.applyEdits();
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledTimes(1);
    expect(page.canApplyEdits()).toBe(false);
  });

  it('does not apply while a score is not valid, and says why', () => {
    render();
    page.typeScore('k2', 'claridad', '101');
    expect(page.edits().invalid).toBe(1);
    expect(page.canApplyEdits()).toBe(false);
    page.applyEdits();
    expect(api.correctReferenceScoresBatch).not.toHaveBeenCalled();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.cases.pendingInvalid');
  });

  it('asks for confirmation on a 409 in a dialog, keeps every edit when it is cancelled, and sends the same batch with confirm after the yes', () => {
    api.correctReferenceScoresBatch
      .mockReturnValueOnce(throwError(confirmation))
      .mockReturnValueOnce(throwError(confirmation))
      .mockReturnValueOnce(of(DERIVED));
    render();
    page.typeScore('k1', 'claridad', '90');
    page.typeScore('k2', 'claridad', '20');
    page.applyEdits();
    fixture.detectChanges();
    expect(navigate).not.toHaveBeenCalled();
    expect(page.pending()?.differences).toEqual([
      { caseOrder: 1, dimension: 'claridad', original: 70, proposed: 20, difference: 50 },
    ]);
    expect(element.querySelector('app-score-confirm-dialog')).not.toBeNull();

    page.cancelPending();
    expect(page.pending()).toBeNull();
    expect(page.edits().changed).toBe(2);
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledTimes(1);

    page.applyEdits();
    expect(page.pending()).not.toBeNull();
    page.confirmPending();
    expect(api.correctReferenceScoresBatch).toHaveBeenCalledTimes(3);
    expect(api.correctReferenceScoresBatch).toHaveBeenLastCalledWith(
      'c1',
      'run-1',
      [
        { caseId: 'k1', referenceScores: { claridad: 90 } },
        { caseId: 'k2', referenceScores: { claridad: 20 } },
      ],
      true,
      expect.any(String),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('numbers the case in the confirmation as the card does (from 1, not from 0)', () => {
    api.correctReferenceScoresBatch.mockReturnValueOnce(throwError(confirmation));
    render();
    page.typeScore('k2', 'claridad', '20');
    page.applyEdits();
    fixture.detectChanges();
    // The server says position 1 (the second case); the teacher sees "Caso 2".
    expect(page.pendingDifferences()[0].number).toBe(2);
  });

  it('a retry of the same batch after a lost answer reuses its key; another batch gets a new one', () => {
    api.correctReferenceScoresBatch
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValueOnce(of(DERIVED))
      .mockReturnValueOnce(of(DERIVED));
    render();
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    expect(page.problem()).toBe('failed');
    expect(page.edits().changed).toBe(1);

    page.applyEdits();
    page.typeScore('k2', 'claridad', '61');
    page.applyEdits();
    const keys = (api.correctReferenceScoresBatch.mock.calls as unknown[][]).map(call => call[4]);
    expect(keys[0]).toBe(keys[1]);
    expect(keys[2]).not.toBe(keys[0]);
  });

  it('keeps the typed scores when the server refuses the batch, and says the problem in words', () => {
    api.correctReferenceScoresBatch.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 422 })),
    );
    render();
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.cases.problem.invalid');
    expect(page.edits().changed).toBe(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('keeps the typed scores when the page refreshes its cases, and when the run is polled', () => {
    api.correctReferenceScoresBatch.mockReturnValue(of(DERIVED));
    render();
    page.typeScore('k2', 'claridad', '60');
    page.reloadCases();
    page.run.reload();
    fixture.detectChanges();
    expect(page.edits().changed).toBe(1);
    expect(page.typedOf('k2')).toEqual({ claridad: '60' });
    expect(api.correctReferenceScoresBatch).not.toHaveBeenCalled();
  });

  it('shows a retry when metrics fail even if the golden set loaded', () => {
    metricsResource = fakeResource<RunMetrics | undefined>(undefined);
    metricsResource.error.set(new HttpErrorResponse({ status: 503 }));
    render();
    fixture.detectChanges();
    expect(page.casesFailed()).toBe(true);
    expect(page.casesLoading()).toBe(false);
    expect(element.textContent).toContain('calibrationFlow.run.cases.loadError');
    page.reloadCases();
    expect(metricsResource.reload).toHaveBeenCalled();
    metricsResource = fakeResource<RunMetrics | undefined>(METRICS);
  });

  it('discards the edits of the run on screen, and only them', () => {
    render();
    page.typeScore('k2', 'claridad', '60');
    page.discardEdits();
    expect(page.edits().changed).toBe(0);
    expect(page.isEditing('k2')).toBe(false);
  });

  it('warns before unloading only when score edits are pending or invalid', () => {
    render();
    const clean = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(clean);
    expect(clean.defaultPrevented).toBe(false);
    page.typeScore('k2', 'claridad', '60');
    const changed = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(changed);
    expect(changed.defaultPrevented).toBe(true);
    page.typeScore('k2', 'claridad', 'invalid');
    const invalid = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(invalid);
    expect(invalid.defaultPrevented).toBe(true);
  });

  it('cancelling the editor of one case forgets only what was typed in that case', () => {
    render();
    page.typeScore('k1', 'claridad', '90');
    page.typeScore('k2', 'claridad', '60');
    page.cancelEditor('k2');
    expect(page.edits().changes.map(change => change.caseId)).toEqual(['k1']);
  });

  it('accepts the model scores of one case and of all of them', () => {
    api.acceptCaseModelScores.mockReturnValue(
      of({ ...DERIVED, sin_referencia_humana_independiente: true }),
    );
    api.acceptAllModelScores.mockReturnValue(of(DERIVED));
    render();
    page.acceptCase('k2');
    expect(api.acceptCaseModelScores).toHaveBeenCalledWith(
      'c1',
      'run-1',
      'k2',
      false,
      expect.any(String),
    );
    expect((navigate.mock.calls[0] as unknown[])[1]).toEqual({
      queryParams: { parent: 'run-1', reevaluating: '0', noHumanRef: '1', draft: 'd1' },
    });
    page.acceptAll();
    expect(api.acceptAllModelScores).toHaveBeenCalledWith('c1', 'run-1', false, expect.any(String));
  });

  it('retries a case and the derived run is shown as evaluating', () => {
    api.retryCase.mockReturnValue(of({ ...DERIVED, state: 'QUEUED', cases_to_reevaluate: 1 }));
    render();
    page.retryCase('k1');
    expect(api.retryCase).toHaveBeenCalledWith('c1', 'run-1', 'k1', expect.any(String));
    expect((navigate.mock.calls[0] as unknown[])[1]).toEqual({
      queryParams: { parent: 'run-1', reevaluating: '1', draft: 'd1' },
    });
  });

  it('judges the run again with the saved outputs', () => {
    api.reVerdict.mockReturnValue(of(DERIVED));
    render();
    page.reVerdict();
    expect(api.reVerdict).toHaveBeenCalledWith('c1', 'run-1', expect.any(String));
  });

  it('says a server failure without freezing the page, and a retry reuses the same key', () => {
    api.retryCase.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    render();
    page.retryCase('k1');
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.cases.problem.failed');
    expect(page.busy()).toBe(false);

    page.retryCase('k1');
    const keys = (api.retryCase.mock.calls as string[][]).map(call => call[3]);
    expect(keys[0]).toBe(keys[1]);
  });

  it('says the 409 codes the server answers with', () => {
    api.retryCase.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({ status: 409, error: { code: 'CALIBRATION_CASE_NOT_RETRIABLE' } }),
      ),
    );
    render();
    page.retryCase('k2');
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.run.cases.problem.notRetriable');
  });

  it('does not send a second request while one is running (no duplicated runs)', () => {
    const pending = new Subject<ScoreCorrectionRun>();
    api.acceptAllModelScores.mockReturnValue(pending);
    render();
    page.acceptAll();
    page.acceptAll();
    page.retryCase('k1');
    expect(api.acceptAllModelScores).toHaveBeenCalledTimes(1);
    expect(api.retryCase).not.toHaveBeenCalled();
    expect(page.busy()).toBe(true);
  });

  it('shows where a derived run comes from, instant or evaluating, and the missing human reference', () => {
    render({ query: { parent: 'run-0', reevaluating: '0', noHumanRef: '1' } });
    expect(element.textContent).toContain('calibrationFlow.run.derived.instant');
    expect(element.textContent).toContain('calibrationFlow.run.derived.noHumanReference');
    expect(element.querySelector('a[href*="/runs/run-0"]')).not.toBeNull();

    TestBed.resetTestingModule();
    render({ query: { parent: 'run-0', reevaluating: '2' } });
    expect(element.textContent).toContain('calibrationFlow.run.derived.evaluating');
    expect(element.textContent).not.toContain('calibrationFlow.run.derived.noHumanReference');
  });

  it('shows the cases but sends nothing for a read-only teacher or an unfinished run', () => {
    render({ canWrite: false });
    page.acceptAll();
    page.typeScore('k2', 'claridad', '60');
    page.applyEdits();
    expect(api.acceptAllModelScores).not.toHaveBeenCalled();
    expect(api.correctReferenceScoresBatch).not.toHaveBeenCalled();
    expect(element.querySelector('.actions generic-button')).toBeNull();

    TestBed.resetTestingModule();
    render({ run: { ...RUN, state: 'RUNNING' } });
    expect(element.querySelectorAll('app-run-case-card')).toHaveLength(0);
  });
});
