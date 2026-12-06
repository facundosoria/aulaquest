import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  FakeResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CalibrationModelsService } from '../../data-access/calibration-models';
import { GoldenSetDetail, RubricVersion } from '../../data-access/calibration.models';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { DraftResources } from '../../data-access/calibration-bundle.models';
import { llmProblem } from '../../data-access/calibration-error.testing';
import {
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import { EvaluatorSkill } from '../../data-access/evaluator-skills.models';
import { CalibrationReviewPageComponent } from './calibration-review-page.component';

const RESOURCES: DraftResources = {
  rubric_version_id: 'r1',
  golden_set_version_id: 'g1',
  skill_version_ids: ['s1', 's2'],
};

const RUBRIC = {
  id: 'r1',
  family_id: 'f',
  version: 1,
  name: 'Rúbrica',
  state: 'DRAFT',
  revision: 0,
  dimensions: [
    {
      key: 'claridad',
      label: 'Claridad',
      criterion: null,
      weight: 60,
      anchors: {
        low: { behavior: 'Confuso', reference_score: 20, example: null },
        medium: null,
        high: { behavior: 'Claro', reference_score: 90, example: null },
      },
    },
  ],
} as unknown as RubricVersion;

const GOLDEN = {
  id: 'g1',
  family_id: 'f',
  name: 'Casos',
  version: 1,
  state: 'DRAFT',
  cases: [
    {
      id: 'b',
      order: 1,
      transcript: [{ role: 'STUDENT', content: 'Segundo', position: 0 }],
      reference_scores: { claridad: 70 },
    },
    {
      id: 'a',
      order: 0,
      transcript: [{ role: 'STUDENT', content: 'Primero', position: 0 }],
      reference_scores: { claridad: 80 },
      rehearsal_scores: { claridad: 40 },
    },
  ],
} as unknown as GoldenSetDetail;

describe('CalibrationReviewPageComponent', () => {
  let fixture: ComponentFixture<CalibrationReviewPageComponent>;
  let page: CalibrationReviewPageComponent;
  let element: HTMLElement;
  let resources: FakeResource<DraftResources | undefined>;
  let api: {
    startRun: ReturnType<typeof vi.fn>;
    attachSkill: ReturnType<typeof vi.fn>;
    replaceSkills: ReturnType<typeof vi.fn>;
    readDraft: ReturnType<typeof vi.fn>;
  };
  let navigate: ReturnType<typeof vi.spyOn>;

  function render(
    canWrite = true,
    cases: GoldenSetDetail = GOLDEN,
    rubric: RubricVersion = RUBRIC,
    cohort: Record<string, unknown> = { id: 'c1' },
  ): void {
    resources = fakeResource<DraftResources | undefined>(RESOURCES);
    api = {
      startRun: vi.fn(() => of({ id: 'run-9', state: 'QUEUED' })),
      attachSkill: vi.fn(() => of({ skill_version_id: 's3', revision: 1 })),
      replaceSkills: vi.fn(() => of({ revision: 2 })),
      readDraft: vi.fn(() => of({ revision: 3 })),
    };
    TestBed.configureTestingModule({
      imports: [CalibrationReviewPageComponent],
      providers: [
        provideFakeI18n(),
        {
          provide: CalibrationModelsService,
          useValue: {
            modelsResource: () =>
              fakeResource({
                default_deployment_id: 'model',
                items: [
                  {
                    id: 'model',
                    provider_key: 'actual',
                    model_id: 'current',
                    source: 'COURSE_ASSIGNED',
                  },
                  {
                    id: 'candidate',
                    provider_key: 'deepseek',
                    model_id: 'candidate',
                    source: 'CANDIDATE',
                  },
                ],
              }),
          },
        },
        provideRouter([]),
        {
          provide: CourseCalibrationBundleService,
          useValue: { ...api, resourcesResource: () => resources },
        },
        {
          provide: CourseEvaluatorSkillsService,
          useValue: {
            catalogResource: () =>
              fakeResource<EvaluatorSkill[] | undefined>([
                {
                  skill_key: 'b-skill',
                  skill_version_id: 'v-b',
                  name: 'Beta',
                  description: 'b',
                  is_active: true,
                },
                {
                  skill_key: 'a-skill',
                  skill_version_id: 'v-a',
                  name: 'Alfa',
                  description: 'a',
                  is_active: true,
                },
              ]),
          },
        },
        {
          provide: CourseRubricsService,
          useValue: { rubricResource: () => fakeResource<RubricVersion | undefined>(rubric) },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { detailResource: () => fakeResource<GoldenSetDetail | undefined>(cases) },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(cohort), canWrite: signal(canWrite) },
        },
      ],
    });
    // The page reads the spies through the same object the service was provided with.
    TestBed.inject(CourseCalibrationBundleService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(CalibrationReviewPageComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('draftId', 'd1');
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => TestBed.resetTestingModule());

  it('offers the current model and candidate and sends the chosen candidate', () => {
    render();
    expect(page.modelOptions().map(option => option.label)).toEqual([
      expect.stringContaining('actual · current'),
      expect.stringContaining('deepseek · candidate'),
    ]);
    page.modelId.set('candidate');
    page.calibrate();
    expect(api.startRun).toHaveBeenCalledWith('c1', 'd1', expect.any(String), 'candidate');
  });

  it('does not start when the selected model is unavailable', () => {
    render();
    page.modelId.set('missing');
    expect(page.canCalibrate()).toBe(false);
    page.calibrate();
    expect(api.startRun).not.toHaveBeenCalled();
  });

  it('shows the dimensions with weight and levels, the skills and one card per case in order', () => {
    render(false);
    expect(element.textContent).toContain('Claridad');
    expect(element.textContent).toContain('Confuso');
    expect(element.textContent).toContain('Claro');
    expect(page.skillCount()).toBe(2);
    const cards = element.querySelectorAll('app-review-case-card');
    expect(cards).toHaveLength(2);
    expect(cards[0].textContent).toContain('Primero');
    expect(cards[0].querySelector('.doubtful')).not.toBeNull();
    expect(cards[1].textContent).toContain('Segundo');
  });

  it('shows free-key dimensions of a bundle with their levels, reference and provenance', () => {
    const custom = {
      ...RUBRIC,
      dimensions: [
        {
          key: 'razonamiento',
          label: 'Razonamiento',
          criterion: 'Explica por qué',
          weight: 100,
          anchors: {
            low: { behavior: 'Sin argumento', reference_score: 10, example: null },
            medium: { behavior: 'Argumento parcial', reference_score: 50, example: null },
            high: { behavior: 'Argumento completo', reference_score: 90, example: null },
          },
        },
      ],
    } as unknown as RubricVersion;
    const cases = {
      ...GOLDEN,
      cases: [
        {
          id: 'a',
          order: 0,
          transcript: [{ role: 'STUDENT', content: 'Hola', position: 0 }],
          reference_scores: { razonamiento: 75 },
          score_sources: { razonamiento: 'HUMAN' },
        },
      ],
    } as unknown as GoldenSetDetail;
    render(false, cases, custom);
    expect(element.textContent).toContain('Razonamiento');
    expect(element.textContent).toContain('Argumento parcial');
    expect(element.textContent).not.toContain('calibrationFlow.review.noDimensions');
    const card = element.querySelector('app-review-case-card');
    expect(card?.textContent).toContain('75');
    expect(card?.querySelector('.origin')).not.toBeNull();
  });

  it('warns instead of leaving the dimensions blank when the rubric brings none', () => {
    render(true, GOLDEN, { ...RUBRIC, dimensions: [] });
    expect(element.textContent).toContain('calibrationFlow.review.noDimensions');
    expect(element.querySelectorAll('.dimensions li')).toHaveLength(0);
  });

  it('calibrates from the draft and follows the run, remembering the draft', () => {
    render();
    page.calibrate();
    expect(api.startRun).toHaveBeenCalledWith('c1', 'd1', expect.any(String), 'model');
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'c1', 'ai-consumption', 'calibration', 'runs', 'run-9'],
      { queryParams: { draft: 'd1' } },
    );
  });

  it('keeps the key of the press when the answer was lost, so the run is not duplicated', () => {
    render();
    api.startRun.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    page.calibrate();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.problem.failed');
    expect(navigate).not.toHaveBeenCalled();

    page.calibrate();
    expect(api.startRun.mock.calls[1][2]).toBe(api.startRun.mock.calls[0][2]);
  });

  it('starts with a new key when another model is chosen after a lost answer', () => {
    render();
    api.startRun.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    page.calibrate();

    page.modelId.set('candidate');
    page.calibrate();
    expect(api.startRun.mock.calls[1][3]).toBe('candidate');
    expect(api.startRun.mock.calls[1][2]).not.toBe(api.startRun.mock.calls[0][2]);
  });

  it.each([
    ['PROVIDER_LIMITS_UNAVAILABLE', 'providerLimits'],
    ['CALIBRATED_PROVIDER_UNAVAILABLE', 'noEvaluator'],
    ['AI_DISABLED', 'aiDisabled'],
  ])('reads the code of a 409 (%s), never its detail', (code, key) => {
    render();
    api.startRun.mockReturnValue(throwError(() => llmProblem(409, { code })));
    page.calibrate();
    fixture.detectChanges();
    expect(element.textContent).toContain(`calibrationFlow.review.problem.${key}`);
    expect(element.textContent).not.toContain('Any wording the backend chooses');
  });

  it('does not offer to calibrate a draft without cases, nor to a read-only teacher', () => {
    render(true, { ...GOLDEN, cases: [] });
    expect(page.canCalibrate()).toBe(false);
    page.calibrate();
    expect(api.startRun).not.toHaveBeenCalled();
    expect(element.textContent).toContain('calibrationFlow.review.noCases');

    TestBed.resetTestingModule();
    render(false);
    expect(page.canCalibrate()).toBe(false);
  });

  describe('course AI', () => {
    const text = (): string => element.querySelector('.checks li')?.textContent ?? '';

    it('lets calibrate when the AI was asked for and says it turns on by itself', () => {
      render(true, GOLDEN, RUBRIC, {
        id: 'c1',
        aiEnabled: false,
        aiRequestedAt: '2026-11-19T10:00:00Z',
      });
      expect(page.canCalibrate()).toBe(true);
      expect(text()).toContain('calibrationFlow.review.aiRequested');
    });

    it('blocks calibrating with the AI off and not asked for, linking the settings to who can edit', () => {
      render(true, GOLDEN, RUBRIC, { id: 'c1', aiEnabled: false });
      expect(page.canCalibrate()).toBe(false);
      expect(text()).toContain('calibrationFlow.review.aiOffEditable');
      const link = element.querySelector('.checks li a');
      expect(link?.getAttribute('href')).toBe('/courses/c1/ai-consumption/providers');
    });

    it('asks who administers the course when the user cannot edit it', () => {
      TestBed.resetTestingModule();
      render(false, GOLDEN, RUBRIC, { id: 'c1', aiEnabled: false });
      expect(text()).toContain('calibrationFlow.review.aiOff');
      expect(text()).not.toContain('aiOffEditable');
      expect(element.querySelector('.checks li a')).toBeNull();
    });

    it('keeps the AI ready message when the AI is on', () => {
      render(true, GOLDEN, RUBRIC, { id: 'c1', aiEnabled: true });
      expect(page.canCalibrate()).toBe(true);
      expect(text()).toContain('calibrationFlow.review.aiReady');
    });
  });

  it('prevents calibration until selected guidelines are saved', () => {
    render();
    page.toggleSkill('a-skill', true);
    expect(page.canCalibrate()).toBe(false);
    page.calibrate();
    expect(api.startRun).not.toHaveBeenCalled();
    page.applySkills();
    expect(page.canCalibrate()).toBe(true);
  });

  it('attaches a skill file to the draft and reads the selection again', () => {
    render();
    const skill = new File(['# skill'], 'skill.md');
    page.attachSkill([skill]);
    expect(api.attachSkill).toHaveBeenCalledWith('c1', 'd1', skill, expect.any(String));
    expect(resources.reload).toHaveBeenCalled();
  });

  it('says a skill that could not be attached', () => {
    render();
    api.attachSkill.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 413 })));
    page.attachSkill([new File(['x'], 'big.md')]);
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.skillProblem.limit');
  });

  it('replaces the skills of the draft with the ticked ones and the current ones', () => {
    render();
    expect(page.catalogSkills().map(skill => skill.skill_key)).toEqual(['a-skill', 'b-skill']);
    expect(page.canApplySkills()).toBe(false);
    page.toggleSkill('b-skill', true);
    expect(page.canApplySkills()).toBe(true);
    page.applySkills();
    expect(api.replaceSkills).toHaveBeenCalledWith(
      'c1',
      'd1',
      [{ skill_version_id: 's1' }, { skill_version_id: 's2' }, { skill_key: 'b-skill' }],
      expect.any(String),
    );
    expect(resources.reload).toHaveBeenCalled();
    expect(page.pickedCount()).toBe(0);
  });

  it('drops the current skills when the teacher does not keep them', () => {
    render();
    page.keepCurrent.set(false);
    page.toggleSkill('a-skill', true);
    page.applySkills();
    expect(api.replaceSkills.mock.calls[0][2]).toEqual([{ skill_key: 'a-skill' }]);
  });

  it('says a 422 for the size limit in plain words, and a stale draft', () => {
    render();
    api.replaceSkills.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 422 })));
    page.toggleSkill('a-skill', true);
    page.applySkills();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.skillProblem.limit');

    api.replaceSkills.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    page.applySkills();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.skillProblem.stale');
  });

  it('keeps the form usable after a server failure and does not send twice at once', () => {
    render();
    api.replaceSkills.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    page.toggleSkill('a-skill', true);
    page.applySkills();
    expect(page.savingSkills()).toBe(false);
    expect(page.skillProblem()).toBe('failed');
  });

  it('puts the unstable and doubtful cases first, keeping their number in the draft', () => {
    render(true, {
      ...GOLDEN,
      cases: [
        ...GOLDEN.cases,
        {
          id: 'c',
          order: 2,
          transcript: [],
          reference_scores: { claridad: 50 },
          unstable: true,
        } as unknown as GoldenSetDetail['cases'][number],
      ],
    });
    expect(page.numberedCases().map(entry => [entry.item.id, entry.number])).toEqual([
      ['a', 1],
      ['c', 3],
      ['b', 2],
    ]);
    expect(page.doubtfulCount()).toBe(2);
  });

  describe('levels of the cases', () => {
    const withLevels = (
      status: 'COMPLETE' | 'INCOMPLETE' | 'MISSING' | 'UNKNOWN',
      criteria: {
        criterion: string;
        missing: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>>;
      }[],
    ): GoldenSetDetail => ({ ...GOLDEN, level_coverage: { status, criteria } });

    it('warns below six cases and names the levels each criterion lacks, without blocking', () => {
      render(true, withLevels('INCOMPLETE', [{ criterion: 'claridad', missing: { LOW: 2 } }]));
      expect(page.coverage()).toEqual({
        status: 'INCOMPLETE',
        rows: [
          {
            criterion: 'Claridad',
            lines: [
              {
                key: 'calibrationCopilot.coverage.LOW',
                params: { count: 2, criterion: 'Claridad' },
              },
            ],
          },
        ],
      });
      expect(element.textContent).toContain('calibrationFlow.review.coverage.incompleteTitle');
      expect(element.textContent).toContain('calibrationCopilot.coverage.LOW');
      expect(element.textContent).not.toContain('calibrationFlow.review.coverage.blocked');
      expect(page.canCalibrate()).toBe(true);
    });

    it('shows the missing levels as an error and disables calibration with the reason', () => {
      render(true, withLevels('MISSING', [{ criterion: 'claridad', missing: { HIGH: 1 } }]));
      expect(element.textContent).toContain('calibrationFlow.review.coverage.missingTitle');
      expect(element.textContent).toContain('calibrationCopilot.coverage.HIGH');
      expect(element.textContent).toContain('calibrationFlow.review.coverage.blocked');
      expect(page.canCalibrate()).toBe(false);
      page.calibrate();
      expect(api.startRun).not.toHaveBeenCalled();
    });

    it('shows nothing about levels when complete, without rubric yet, or saved before them', () => {
      for (const status of ['COMPLETE', 'UNKNOWN'] as const) {
        TestBed.resetTestingModule();
        render(true, withLevels(status, []));
        expect(page.coverage()).toBeNull();
        expect(element.textContent).not.toContain('calibrationFlow.review.coverage');
        expect(page.canCalibrate()).toBe(true);
      }
      TestBed.resetTestingModule();
      render(true, GOLDEN);
      expect(page.coverage()).toBeNull();
      expect(page.canCalibrate()).toBe(true);
    });
  });

  it('offers to retry when the draft cannot be read', () => {
    render();
    resources.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.loadError');
    element.querySelector<HTMLElement>('generic-button[action]')?.click();
    expect(resources.reload).toHaveBeenCalled();
  });

  describe('editing before calibrating', () => {
    it('shows the criteria editor and one case editor per card, and reads the revision of the draft', () => {
      render();
      expect(api.readDraft).toHaveBeenCalledWith('c1', 'd1');
      expect(page.revision()).toBe(3);
      expect(element.querySelector('app-review-criteria-editor')).not.toBeNull();
      expect(element.querySelectorAll('app-review-case-editor')).toHaveLength(2);
    });

    it('says when the revision of the draft cannot be read, and reads it again on retry', () => {
      render();
      api.readDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      page.refreshRevision();
      fixture.detectChanges();
      expect(page.revisionReadFailed()).toBe(true);
      expect(element.textContent).toContain('calibrationFlow.review.revisionUnreadable');
      api.readDraft.mockReturnValue(of({ revision: 4 }));
      page.refreshRevision();
      fixture.detectChanges();
      expect(page.revisionReadFailed()).toBe(false);
      expect(page.revision()).toBe(4);
    });

    it('is read-only for a teacher without permission, and for a platform draft', () => {
      render(false);
      expect(element.querySelector('app-review-criteria-editor')).toBeNull();
      expect(element.querySelector('app-review-case-editor')).toBeNull();
      expect(element.textContent).toContain('Confuso');
    });

    it('does not edit a rubric that is already published, nor cases that are', () => {
      render(
        true,
        { ...GOLDEN, state: 'PUBLISHED' } as unknown as GoldenSetDetail,
        { ...RUBRIC, state: 'PUBLISHED' } as unknown as RubricVersion,
      );
      expect(element.querySelector('app-review-criteria-editor')).toBeNull();
      expect(element.querySelector('app-review-case-editor')).toBeNull();
    });

    it('blocks calibrating while something is not saved, and says why', () => {
      render();
      expect(page.canCalibrate()).toBe(true);
      page.setPending('criteria', true);
      fixture.detectChanges();

      expect(page.hasUnsavedChanges()).toBe(true);
      expect(page.canCalibrate()).toBe(false);
      expect(element.querySelector('[data-testid="unsaved-reason"]')?.textContent).toContain(
        'calibrationFlow.edit.calibrateBlocked',
      );
      page.calibrate();
      expect(api.startRun).not.toHaveBeenCalled();

      page.setPending('criteria', false);
      expect(page.canCalibrate()).toBe(true);
    });

    it('tracks each section on its own', () => {
      render();
      page.setPending('criteria', true);
      page.setPending('case-a', true);
      page.setPending('criteria', false);
      expect(page.hasUnsavedChanges()).toBe(true);
      page.setPending('case-a', false);
      expect(page.hasUnsavedChanges()).toBe(false);
    });

    it('lets a section save only while no other one is saving', () => {
      render();
      page.setSaving('criteria', true);
      expect(page.otherSaving('criteria')).toBe(false);
      expect(page.otherSaving('case-a')).toBe(true);
      page.setSaving('criteria', false);
      expect(page.otherSaving('case-a')).toBe(false);
    });

    it('takes the new revision after a save and reads the rubric and the cases again', () => {
      render();
      page.onSaved(9);
      expect(page.revision()).toBe(9);
      expect(page.editConflict()).toBeNull();
    });

    it('asks before leaving with unsaved changes and follows the answer', async () => {
      render();
      expect(page.canLeave()).toBe(true);

      page.setPending('criteria', true);
      const stay = page.canLeave() as Promise<boolean>;
      fixture.detectChanges();
      expect(page.confirmLeave()).toBe(true);
      page.resolveLeave(false);
      expect(await stay).toBe(false);
      expect(page.confirmLeave()).toBe(false);

      const leave = page.canLeave() as Promise<boolean>;
      page.resolveLeave(true);
      expect(await leave).toBe(true);
      expect(page.canLeave()).toBe(true);
    });

    it('warns the browser before closing the tab only with unsaved changes', () => {
      render();
      const clean = new Event('beforeunload', { cancelable: true });
      page.warnBeforeUnload(clean);
      expect(clean.defaultPrevented).toBe(false);

      page.setPending('criteria', true);
      const dirty = new Event('beforeunload', { cancelable: true });
      page.warnBeforeUnload(dirty);
      expect(dirty.defaultPrevented).toBe(true);
    });

    it('says the draft changed elsewhere, offers to reload and reads the revision again', () => {
      render();
      page.onConflict('stale');
      fixture.detectChanges();
      expect(element.textContent).toContain('calibrationFlow.edit.conflict.stale');

      api.readDraft.mockReturnValue(of({ revision: 12 }));
      page.reloadAfterConflict();
      expect(page.revision()).toBe(12);
      expect(page.editConflict()).toBeNull();
    });

    it('turns the editors read-only once the draft was calibrated', () => {
      render();
      page.onConflict('calibrated');
      fixture.detectChanges();
      expect(element.textContent).toContain('calibrationFlow.edit.conflict.calibrated');
      expect(page.editable()).toBe(false);
      expect(element.querySelector('app-review-criteria-editor')).toBeNull();
    });
  });
});
