import { HttpErrorResponse } from '@angular/common/http';
import { WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { describe, expect, it, Mock, vi } from 'vitest';

import { PermissionsService } from '../../../../../core/services/permissions.service';
import {
  CALIBRATION_SCOPE,
  CalibrationScope,
} from '../../../../course-calibration/data-access/authoring-scope';
import { CalibrationModelChoice } from '../../../../course-calibration/data-access/calibration-models';
import {
  GoldenSetDetail,
  GoldenSetVersion,
} from '../../../../course-calibration/data-access/calibration.models';
import {
  fakeHttpResource,
  fakeResource,
} from '../../09-llm-providers/data-access/fake-resource.testing';
import { InstitutionalGoldenSetsService } from '../../12-golden-set-cases/data-access/institutional-golden-sets.service';
import { CalibrationProfileService } from '../../12-golden-set-profile/data-access/calibration-profile.service';
import { CalibrationRunsService } from '../../13-golden-set-runs/data-access/calibration-runs.service';
import { RubricTemplatesService } from '../../21-rubric-templates/data-access/rubric-templates.service';
import {
  institutionalCasesFor,
  platformCalibrationModels,
  platformCalibrationScope,
} from './platform-authoring-scope';

const CANDIDATES = {
  items: [
    { id: 'd1', provider_key: 'anthropic', model_id: 'claude-a', state: 'CANDIDATE' },
    { id: 'd2', provider_key: 'openai', model_id: 'gpt-b', state: 'ACTIVE' },
    { id: 'd3', provider_key: 'groq', model_id: 'llama', state: 'DISABLED' },
  ],
};

const TEMPLATES = [
  { id: 't1', name: 'Institucional', version: 2, state: 'PUBLISHED', dimensions: [] },
  { id: 't3', name: 'Otra', version: 1, state: 'PUBLISHED', dimensions: [] },
];
const SETS = [
  { id: 'g1', name: 'Casos base', version: 1, state: 'PUBLISHED', cases: [{}, {}] },
  { id: 'g2', name: 'Casos nuevos', version: 2, state: 'PUBLISHED', cases: [{}] },
];

/** The case by case numbers of the institutional run r1. */
const METRICS = [
  {
    run_id: 'r1',
    case_id: 'c1',
    dimension: 'CLARITY',
    human_score: 80,
    model_score: 62,
    absolute_error: 18,
    threshold: 10,
  },
];

/** A version of the institutional golden set with two cases, as the admin API returns it. */
const detailOf = (id: string, state: 'PUBLISHED' | 'DRAFT', ids: string[]): GoldenSetDetail => ({
  id,
  family_id: 'f1',
  name: 'Casos base',
  version: state === 'PUBLISHED' ? 1 : 2,
  state,
  cases: ids.map((caseId, index) => ({
    id: caseId,
    order: index + 1,
    transcript: [{ role: 'STUDENT', content: 'Hola', position: 0 }],
    reference_scores: { CLARITY: 80 },
    score_justifications: {},
  })),
});

interface Mounted {
  goldenSets: Record<string, Mock>;
  runs: Record<string, unknown>;
  profileApi: { configure: Mock };
  profile: { reload: Mock; error: WritableSignal<unknown> };
  templatesApi: { retire: Mock };
  calls: string[];
}

function services(
  target: unknown = { id: 'd1' },
  history: unknown[] = [],
  profileError?: unknown,
  targetError?: unknown,
): Mounted {
  const calls: string[] = [];
  const runs = {
    candidatesResource: () => fakeHttpResource<unknown>(CANDIDATES),
    calibrationTargetResource: () => {
      const resource = fakeHttpResource<unknown>(target);
      if (targetError) resource.error.set(targetError);
      return resource;
    },
    activeEvaluatorResource: () => fakeHttpResource<unknown>({ id: 'd2', model_id: 'gpt-b' }),
    runsResource: () => fakeHttpResource<unknown>({ items: history }),
    run: vi.fn(() =>
      of({
        id: 'r1',
        state: 'PASSED',
        errors_by_dimension: { CLARITY: 1.24 },
        evaluator_promotion: { state: 'PROMOTED' },
      }),
    ),
    metrics: vi.fn(() => of(METRICS)),
    startRun: vi.fn(() => {
      calls.push('start');
      return of({ id: 'r9', state: 'QUEUED' });
    }),
    selectForCalibration: vi.fn(() => {
      calls.push('select');
      return of({});
    }),
  };
  const profile = fakeHttpResource<unknown>({
    rubric_version_id: 't1',
    golden_set_version_id: 'g1',
  });
  const profileApi = {
    profileResource: () => {
      if (profileError) profile.error.set(profileError);
      return profile;
    },
    configure: vi.fn(() => {
      calls.push('profile');
      return of(undefined);
    }),
  };
  const templatesApi = {
    templatesResource: () => fakeResource({ items: TEMPLATES }),
    retire: vi.fn(() => of(undefined)),
  };
  const goldenSets = {
    detail: vi.fn((id: string) =>
      of(
        id === 'g1'
          ? detailOf('g1', 'PUBLISHED', ['a1', 'a2'])
          : detailOf(id, 'DRAFT', ['b1', 'b2']),
      ),
    ),
    nextVersion: vi.fn(() => of({ id: 'g9', version: 2 })),
    updateCase: vi.fn(() => of({})),
    publish: vi.fn(() => of(undefined)),
    deleteDraft: vi.fn(() => of(undefined)),
  };
  TestBed.configureTestingModule({
    providers: [
      platformCalibrationScope(),
      { provide: CalibrationRunsService, useValue: runs },
      { provide: CalibrationProfileService, useValue: profileApi },
      { provide: RubricTemplatesService, useValue: templatesApi },
      {
        provide: InstitutionalGoldenSetsService,
        useValue: { goldenSetsResource: () => fakeResource({ items: SETS }), ...goldenSets },
      },
      { provide: PermissionsService, useValue: { can: () => true } },
    ],
  });
  return { goldenSets, runs, profileApi, profile, templatesApi, calls };
}

function models(target: unknown, targetError?: unknown): CalibrationModelChoice {
  services(target, [], undefined, targetError);
  return TestBed.runInInjectionContext(() => platformCalibrationModels());
}

describe('platformCalibrationModels', () => {
  it('starts on the evaluator in use when the target cannot be read, and does not fail', () => {
    const choice = models(null, new HttpErrorResponse({ status: 503 }));
    expect(choice.failed()).toBe(false);
    expect(choice.defaultId()).toBe('d2');
  });

  it('lists the usable candidates as "provider · model" and starts on the target', () => {
    const choice = models({ id: 'd1' });
    expect(choice.options().map(item => item.label)).toEqual([
      'anthropic · claude-a',
      'openai · gpt-b',
    ]);
    expect(choice.defaultId()).toBe('d1');
  });

  it('starts on the evaluator in use when there is no target, never on an empty choice', () => {
    expect(models(null).defaultId()).toBe('d2');
  });

  it('only lists models: the choice travels as deployment_id, never through the target', () => {
    const { runs } = services();
    TestBed.runInInjectionContext(() => platformCalibrationModels());
    expect(runs['selectForCalibration']).not.toHaveBeenCalled();
  });
});

describe('platformCalibrationScope', () => {
  const scope = (): CalibrationScope => TestBed.inject(CALIBRATION_SCOPE);

  it('reads the profile pair and the evaluator in use as the active calibration', () => {
    services();
    expect(scope().state()).toBe('active');
    expect(scope().currentName()).toBe('Institucional · v2 · Casos base · v1');
    expect(scope().evaluatorName?.()).toBe('gpt-b');
    expect(scope().activeRubricId()).toBe('t1');
    expect(scope().currentCasesId()).toBe('g1');
    expect(scope().capabilities).toMatchObject({ canActivate: false, showCourseHeader: false });
    expect(scope().launchLink()).toEqual(['/admin/llm/golden-set', 'launch']);
  });

  it('reads a missing profile as no calibration, not as a failure', () => {
    services({ id: 'd1' }, [], new HttpErrorResponse({ status: 409 }));
    expect(scope().state()).toBe('inactive');
  });

  it('launches with the model as deployment_id and never changes the global target', () => {
    const { runs, calls } = services();
    let answer: unknown;
    scope()
      .start('t1', 'g1', 'd2', 'key-1')
      .subscribe(run => (answer = run));
    expect(calls).toEqual(['start']);
    expect(runs['startRun']).toHaveBeenCalledWith('d2', 'key-1');
    expect(answer).toEqual({ id: 'r9' });
  });

  it('saves a changed profile first: the run uses the saved one', () => {
    const { profileApi, calls } = services();
    scope().start('t3', 'g2', 'd1', 'key-1').subscribe();
    expect(profileApi.configure).toHaveBeenCalledWith({
      rubricVersionId: 't3',
      goldenSetVersionId: 'g2',
    });
    expect(calls).toEqual(['profile', 'start']);
  });

  it('reads the profile again, and fails the same way, when the run fails after saving it', () => {
    const { runs, profile } = services();
    (runs['startRun'] as Mock).mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 422 })),
    );
    let failure: unknown;
    scope()
      .start('t3', 'g2', 'd1', 'key-1')
      .subscribe({ error: (cause: unknown) => (failure = cause) });
    expect((failure as HttpErrorResponse).status).toBe(422);
    expect(profile.reload).toHaveBeenCalledOnce();
  });

  it('says the profile was saved when the run then fails, and only then', () => {
    const { runs, profileApi } = services();
    const fail = (): void => {
      (runs['startRun'] as Mock).mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 409 })),
      );
    };
    const failing = (rubric: string, cases: string): void => {
      scope()
        .start(rubric, cases, 'd1', 'key-1')
        .subscribe({ error: () => undefined });
    };
    expect(scope().profileSavedWithoutRun?.()).toBe(false);
    fail();
    failing('t3', 'g2');
    expect(scope().profileSavedWithoutRun?.()).toBe(true);
    // The same pair as the profile: nothing was saved, so there is nothing to say.
    fail();
    failing('t1', 'g1');
    expect(scope().profileSavedWithoutRun?.()).toBe(false);
    // The profile could not be saved: it did not change either.
    profileApi.configure.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    failing('t3', 'g2');
    expect(scope().profileSavedWithoutRun?.()).toBe(false);
    // A start that works clears it.
    fail();
    failing('t3', 'g2');
    expect(scope().profileSavedWithoutRun?.()).toBe(true);
    scope().start('t3', 'g2', 'd1', 'key-2').subscribe();
    expect(scope().profileSavedWithoutRun?.()).toBe(false);
  });

  it('does not read the profile again when the run starts', () => {
    const { profile } = services();
    scope().start('t3', 'g2', 'd1', 'key-1').subscribe();
    expect(profile.reload).not.toHaveBeenCalled();
  });

  it('reads each run as a start of its own, and its numbers per criterion', () => {
    const { runs } = services({ id: 'd1' }, [
      { id: 'r1', state: 'PASSED', created_at: '2026-10-30T12:00:00Z' },
      { id: 'r2', state: 'RUNNING' },
    ]);
    expect(
      scope()
        .runs.groups()
        ?.map(group => [group.id, group.state]),
    ).toEqual([
      ['r1', 'STABLE_PASSED'],
      ['r2', 'RUNNING'],
    ]);
    let numbers: unknown;
    scope()
      .runs.numbers('r1')
      .subscribe(value => (numbers = value));
    expect(runs['run']).toHaveBeenCalledWith('r1');
    expect(runs['metrics']).toHaveBeenCalledWith('r1');
    expect(numbers).toEqual({
      metrics: METRICS,
      byCriterion: [{ key: 'CLARITY', points: 1.2 }],
      promotion: 'PROMOTED',
    });
  });

  it('keeps the numbers per criterion when the back has no case by case endpoint yet (404)', () => {
    const { runs } = services();
    (runs['metrics'] as Mock).mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 404 })),
    );
    let numbers: unknown;
    scope()
      .runs.numbers('r1')
      .subscribe(value => (numbers = value));
    expect(numbers).toEqual({
      metrics: [],
      byCriterion: [{ key: 'CLARITY', points: 1.2 }],
      promotion: 'PROMOTED',
    });
  });

  it('keeps the numbers per criterion when the case by case endpoint fails another way', () => {
    const { runs } = services();
    (runs['metrics'] as Mock).mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    let numbers: unknown;
    scope()
      .runs.numbers('r1')
      .subscribe(value => (numbers = value));
    expect(numbers).toEqual({
      metrics: [],
      byCriterion: [{ key: 'CLARITY', points: 1.2 }],
      promotion: 'PROMOTED',
    });
  });

  it('saves the corrected scores as the next version of the institutional cases', () => {
    const { goldenSets } = services();
    let version: unknown;
    scope()
      .publishCorrections('g1', [
        { case_id: 'a2', dimension: 'CLARITY', from: 80, to: 65, reason: 'Ajustado' },
      ])
      .subscribe(next => (version = next));

    expect(goldenSets['nextVersion']).toHaveBeenCalledWith('g1');
    expect(goldenSets['updateCase']).toHaveBeenCalledTimes(1);
    const [versionId, caseId, input] = goldenSets['updateCase'].mock.calls[0] as [
      string,
      string,
      { reference_scores: Record<string, number>; score_justifications: Record<string, string> },
    ];
    expect([versionId, caseId]).toEqual(['g9', 'b2']);
    expect(input.reference_scores['CLARITY']).toBe(65);
    expect(input.score_justifications['CLARITY']).toBe('Ajustado');
    expect(goldenSets['publish']).toHaveBeenCalledWith('g9');
    expect(version).toEqual({ id: 'g9', version: 2 });
  });

  it('removes the draft when saving the corrected scores fails half way', () => {
    const { goldenSets } = services();
    goldenSets['updateCase'].mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 422 })),
    );
    let failure: unknown;
    scope()
      .publishCorrections('g1', [
        { case_id: 'a1', dimension: 'CLARITY', from: 80, to: 65, reason: 'x' },
      ])
      .subscribe({ error: (cause: unknown) => (failure = cause) });
    expect((failure as HttpErrorResponse).status).toBe(422);
    expect(goldenSets['deleteDraft']).toHaveBeenCalledWith('g9');
    expect(goldenSets['publish']).not.toHaveBeenCalled();
  });

  it('survives every read failing: each list reports its own error and none throws', () => {
    const failure = new HttpErrorResponse({ status: 500 });
    const { runs, profile } = services();
    profile.error.set(failure);
    const history = fakeHttpResource<unknown>({ items: [] });
    history.error.set(failure);
    runs['runsResource'] = () => history;
    const evaluator = fakeHttpResource<unknown>(null);
    evaluator.error.set(failure);
    runs['activeEvaluatorResource'] = () => evaluator;
    const candidates = fakeHttpResource<unknown>(CANDIDATES);
    candidates.error.set(failure);
    runs['candidatesResource'] = () => candidates;

    expect(scope().state()).toBe('unknown');
    expect(scope().currentName()).toBe('');
    expect(scope().evaluatorName?.()).toBe('');
    expect(scope().runs.groups()).toBeUndefined();
    expect(scope().runs.error()).toBe(failure);
    expect(scope().models.failed()).toBe(true);
    expect(scope().models.options()).toEqual([]);
    expect(scope().models.defaultId()).toBe('');
  });

  it('links to the platform models and never misses its default', () => {
    services();
    expect(scope().models.manageLink()).toEqual(['/admin', 'llm', 'models']);
    expect(scope().models.defaultMissing()).toBe(false);
  });

  it('retires a template through the templates endpoint', () => {
    const { templatesApi } = services();
    scope().retireRubric('t3').subscribe();
    expect(templatesApi.retire).toHaveBeenCalledWith('t3');
  });
});

describe('institutionalCasesFor', () => {
  it('offers the cases prepared for the template first, then the ones prepared for none', () => {
    const sets = [
      { id: 'a', version: 1, state: 'PUBLISHED' },
      { id: 'b', version: 3, state: 'PUBLISHED', prepared_for_rubric_version_id: 'other' },
      { id: 'c', version: 2, state: 'PUBLISHED', prepared_for_rubric_version_id: 't1' },
      { id: 'd', version: 4, state: 'DRAFT' },
      { id: 'e', version: 5, state: 'PUBLISHED' },
    ] as GoldenSetVersion[];
    expect(institutionalCasesFor(sets, 't1').map(item => item.id)).toEqual(['c', 'e', 'a']);
  });
});
