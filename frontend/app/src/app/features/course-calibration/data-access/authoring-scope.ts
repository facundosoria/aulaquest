import { computed, inject, InjectionToken, Provider, signal, Signal } from '@angular/core';
import { Params } from '@angular/router';
import { map, Observable } from 'rxjs';

import { SafeResource } from '../../../core/http/safe-resource';
import { I18nPort } from '../../../core/i18n';
import { PermissionsService } from '../../../core/services/permissions.service';
import { CohortContextFacade } from '../../courses/data-access/cohort-context.facade';
import { BundleValidation } from './calibration-bundle.models';
import { casesForRubric } from './calibration-history-view';
import {
  CalibrationModelChoice,
  CalibrationModelOption,
  CalibrationModelsService,
  isDefaultMissing,
  isPlatformModel,
  modelOptionsOf,
  onlyCandidates,
  startingModelId,
} from './calibration-models';
import {
  GoldenSetDetail,
  GoldenSetVersion,
  HistoryRun,
  RubricVersion,
  isNotFound,
  RubricAnchors,
  RunEffect,
  RunMetric,
  RunTeam,
  ScoreCorrection,
  StabilityState,
  VersionState,
} from './calibration.models';
import { CourseRubricPacksService } from './catalogs-api';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  QUIET_WIRE,
} from './course-calibration-api';
import { PersonalKeyFunding } from './calibration.models';
import { GoldenSetCorrectionService } from './golden-set-correction';

/** Scope id of the admin's authoring: llm-service answers it under `/admin/rubric-authoring`. */
export const PLATFORM_SCOPE = 'platform';

/** A published rubric as the flow reads it: a course rubric pack or an institutional template. */
export interface ScopeRubric {
  id: string;
  name: string;
  version: number;
  state: VersionState;
  dimensions?:
    | readonly {
        key: string;
        label: string | null;
        criterion: string | null;
        weight: number | null;
        anchors?: RubricAnchors | null;
      }[]
    | null;
}

/** The part of a resource the flow reads. */
export type ScopeResource<T> = Pick<SafeResource<T>, 'value' | 'error' | 'reload'> &
  Partial<Pick<SafeResource<T>, 'isLoading'>>;

/**
 * Where a rubric is built: a course (the teacher) or the platform (the admin, whose rubric is the
 * institutional template every course is offered). The flow screens are the same; only the
 * endpoints, the rubrics they start from and the way back change.
 */
export interface AuthoringScope {
  /** The course id, or `PLATFORM_SCOPE`; undefined while the course loads. */
  readonly id: Signal<string | undefined>;
  readonly platform: boolean;
  /** The rubrics of the scope: every version, the flow keeps the published ones. */
  readonly rubrics: ScopeResource<{ items: ScopeRubric[] }>;
  /** Platform templates a new course rubric may start from; none for the platform itself. */
  readonly templates: ScopeResource<{ items: ScopeRubric[] }> | null;
  /** The calibration hub of the scope. */
  readonly hubLink: Signal<string[]>;
  /** The models the calibration can be launched with, and how the choice is applied. */
  readonly models: CalibrationModelChoice;
}

/** A start of the course is one run: running until it is final, then passed or failed. */
function stateOfRun(run: HistoryRun): StabilityState {
  if (run.state === 'QUEUED' || run.state === 'RUNNING') return 'RUNNING';
  return run.state === 'PASSED' ? 'STABLE_PASSED' : 'FAILED';
}

function scopeGroupOf(run: HistoryRun): ScopeGroup {
  return { id: run.id, state: stateOfRun(run), created_at: run.created_at, runs: [run] };
}

export const AUTHORING_SCOPE = new InjectionToken<AuthoringScope>('AUTHORING_SCOPE');

/** One start of calibration as displayed in the history. */
export interface ScopeGroup {
  id: string;
  state: StabilityState;
  created_at?: string;
  runs: HistoryRun[];
}

/** The numbers of a finished run: case by case (course), or per criterion only (platform). */
export interface RunNumbers {
  metrics: RunMetric[];
  byCriterion: { key: string; points: number }[];
  /** What a passed platform run did to the evaluator (`PROMOTED`, `FAILED`...); null otherwise. */
  promotion: string | null;
  /** The evaluation team of the run, when it used one. */
  team?: RunTeam | null;
  /** What the teacher's package did to the evaluator, when the run measured it. */
  effect?: RunEffect | null;
}

/** The history of the scope as starts, whatever the server calls them. */
export interface ScopeRuns {
  /** Undefined until the first answer. */
  readonly groups: Signal<ScopeGroup[] | undefined>;
  readonly total: Signal<number | undefined>;
  readonly shouldPoll: Signal<boolean>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
  setPage(page: number, size: number): void;
  groupFor(runId: () => string | null): SafeResource<ScopeGroup | null>;
  reload(): void;
  /** The numbers of one finished run, read once and quietly (the screen says a failure). */
  numbers(runId: string): Observable<RunNumbers>;
}

/** What the platform's bundle created: the institutional template and golden set, as drafts. */
export interface PlatformBundleCreated {
  rubric_template_id: string;
  golden_set_id: string;
  warnings: { path: string; message: string }[];
}

/** Where a page goes to open something of the platform: the route and its query params. */
export interface ScopeLink {
  commands: string[];
  queryParams?: Params;
}

/**
 * What the teacher's pages need beyond the hub and the launch when they serve the platform: the
 * bundle of the agent (there is no draft of calibration: it creates the template and the golden
 * set as drafts), the reading of that pair for the review, and the follow-up of a run.
 */
export interface PlatformFlow {
  /** The zip the agent reads (`GET /admin/calibration-package`). */
  downloadPackage(): Observable<Blob>;
  /** Checks the bundle and saves nothing. */
  validateBundle(bundle: unknown): Observable<BundleValidation>;
  /** Creates the template and the golden set as drafts; the key makes a retry replay them. */
  createBundle(bundle: unknown, idempotencyKey: string): Observable<PlatformBundleCreated>;
  /** @returns the institutional template, once an id is given */
  rubric(id: () => string | undefined): ScopeResource<RubricVersion>;
  /** @returns the institutional golden set with its cases, once an id is given */
  goldenSet(id: () => string | undefined): ScopeResource<GoldenSetDetail>;
  /** @returns one run of the platform, read again to follow it */
  run(runId: () => string | undefined): ScopeResource<HistoryRun>;
  /** @returns the review of a template and a golden set */
  reviewLink(rubricId: string, goldenSetId: string): ScopeLink;
  /** @returns the launch, starting on the template */
  calibrateLink(rubricId: string, goldenSetId: string): ScopeLink;
  /** Publishes the template and the golden set that are still drafts (template first). */
  publishDrafts(
    rubric: { id: string; state: VersionState },
    goldenSet: { id: string; state: VersionState },
  ): Observable<void>;
  /** @returns the follow-up of a run */
  runLink(runId: string): string[];
  readonly historyLink: Signal<string[]>;
}

/** What the scope may do, beyond the permissions of the person. */
export interface ScopeCapabilities {
  /** A passed start becomes the course's calibration in two steps (preview, activate). */
  readonly canActivate: boolean;
  /** "Cambiar rúbrica" and "Ajustar puntajes" open the creation flow from the run's rubric. */
  readonly canChangeRubric: boolean;
  /** The course header and section nav above the hub and the launch. */
  readonly showCourseHeader: boolean;
  /** Relaunching an old run changes something global (the platform profile): ask first. */
  readonly confirmRelaunch: boolean;
}

export type CalibrationState = 'loading' | 'active' | 'inactive' | 'unknown';

/**
 * The hub and the launch of a scope: its calibration state, its rubrics with their test cases,
 * its runs and the writes the two screens make. The teacher and the admin see the same screens.
 */
export interface CalibrationScope extends AuthoringScope {
  readonly cases: ScopeResource<{ items: GoldenSetVersion[] }>;
  /** @returns the published test cases a rubric can be calibrated with, the best first */
  casesFor(rubricId: string): GoldenSetVersion[];
  readonly runs: ScopeRuns;
  /**
   * Starts a calibration with a model. The key belongs to the intent (rubric, cases and model).
   *
   * @returns the run that stands for the start; null when the server sent none
   */
  start(
    rubricId: string,
    casesId: string,
    deploymentId: string,
    key: string,
    personalKey?: PersonalKeyFunding,
  ): Observable<{ id: string } | null>;
  /**
   * Publishes the next version of a set of test cases with the scores that were changed after a
   * run (the version the run used and its runs stay as they were).
   *
   * @returns the new published version
   */
  publishCorrections(
    baseVersionId: string,
    corrections: readonly ScoreCorrection[],
  ): Observable<GoldenSetVersion>;
  /** Retires a published rubric and its prepared cases; 409 `LLM_RESOURCE_IN_USE` when in use. */
  retireRubric(versionId: string): Observable<void>;
  /** The platform only: the last start saved the global profile and then failed to run. */
  readonly profileSavedWithoutRun?: Signal<boolean>;
  readonly state: Signal<CalibrationState>;
  /** "Entrega TP1 · v2", the calibration in use; empty while unknown. */
  readonly currentName: Signal<string>;
  readonly activeRubricId: Signal<string | null>;
  /** The test cases of the calibration in use, so a launch starts on them; null for a course. */
  readonly currentCasesId: Signal<string | null>;
  /** The run of the active calibration, to mark it in the history; null for the platform. */
  readonly activeRunId: Signal<string | null>;
  /** The evaluator in use, for the platform's status line; null for a course. */
  readonly evaluatorName: Signal<string> | null;
  readonly canAuthor: Signal<boolean>;
  readonly canLaunch: Signal<boolean>;
  readonly canWriteCases: Signal<boolean>;
  /** Read-only teachers and archived cohorts see everything and change nothing. */
  readonly readOnly: Signal<boolean>;
  readonly capabilities: ScopeCapabilities;
  readonly launchLink: Signal<string[]>;
  readonly createLink: Signal<string[]>;
  /** Reads the calibration in use (and the runs) again: on entering, after a launch or approval. */
  reloadState(): void;
  /** The platform only: the bundle, the review and the follow-up of the shared pages. */
  readonly flow?: PlatformFlow;
}

/** The hub and the launch read this token; the creation screens keep `AUTHORING_SCOPE`. */
export const CALIBRATION_SCOPE = new InjectionToken<CalibrationScope>('CALIBRATION_SCOPE');

/** @returns the course on display and its picker of models, for the teacher's routes */
function courseScope(): AuthoringScope {
  const facade = inject(CohortContextFacade);
  const id = computed(() => facade.cohort()?.id);
  const models = inject(CalibrationModelsService).modelsResource(id);
  const i18n = inject(I18nPort);
  const labelled = (
    items: NonNullable<ReturnType<typeof models.value>>['items'],
  ): CalibrationModelOption[] => {
    const sourceLabels = {
      COURSE_ASSIGNED: i18n.t('calibrationFlow.model.source.courseAssigned'),
      PLATFORM_ACTIVE: i18n.t('calibrationFlow.model.source.platformActive'),
      CANDIDATE: i18n.t('calibrationFlow.model.source.candidate'),
      PERSONAL_KEY: i18n.t('calibrationCopilot.proposal.personalKey'),
    } as const;
    return modelOptionsOf(
      items.map((item, index) => ({
        id: item.id,
        label: `${i18n.t('calibrationCopilot.proposal.evaluatorOption', { n: index + 1 })}${item.source ? ` — ${sourceLabels[item.source]}` : ''}`,
      })),
    );
  };
  // The teacher's own models only pay "Calibrar con mi key": the platform picker never lists them.
  const options = computed(() => {
    i18n.lang();
    return labelled(onlyCandidates(models.value()?.items ?? []).filter(isPlatformModel));
  });
  const personalOptions = computed(() => {
    i18n.lang();
    return labelled((models.value()?.items ?? []).filter(item => !isPlatformModel(item)));
  });
  // A default that the list does not hold is never replaced by another model: the person picks.
  const defaultMissing = computed(() =>
    isDefaultMissing(models.value()?.default_deployment_id, options()),
  );
  return {
    id,
    platform: false,
    rubrics: inject(CourseRubricPacksService).packsResource(id),
    // Quiet like the rubrics: the flow's catalog callout says a failed read (catalogError).
    templates: inject(CourseRubricsService).templatesResource(() => !!id(), QUIET_WIRE),
    hubLink: computed(() => ['/courses', id() ?? '', 'ai-consumption', 'calibration']),
    models: {
      options,
      personalOptions,
      // The course's default when it is listed; the first when the course names none; nothing
      // when it names one that is not listed.
      defaultId: computed(() =>
        defaultMissing() ? '' : startingModelId(options(), models.value()?.default_deployment_id),
      ),
      loading: models.isLoading,
      failed: computed(() => !!models.error()),
      defaultMissing,
      manageLink: computed(() =>
        id() ? ['/courses', id() ?? '', 'ai-consumption', 'models'] : null,
      ),
      reload: () => void models.reload(),
    },
  };
}

/** @returns the scope of the course on display, for the teacher's creation routes */
export function courseAuthoringScope(): Provider {
  return { provide: AUTHORING_SCOPE, useFactory: courseScope };
}

/** @returns the hub and launch of the course on display, built over its authoring scope */
function courseCalibration(): CalibrationScope {
  const base = inject(AUTHORING_SCOPE);
  const facade = inject(CohortContextFacade);
  const permissions = inject(PermissionsService);
  const runsApi = inject(CourseCalibrationRunsService);
  const packsApi = inject(CourseRubricPacksService);
  const corrections = inject(GoldenSetCorrectionService);
  const id = base.id;
  const cases = inject(CourseGoldenSetsService).goldenSetsResource(id);
  const historyPage = signal<{ page: number; size: number } | undefined>(undefined);
  const history = runsApi.historyResource(() => {
    const courseId = id();
    const page = historyPage();
    return courseId && page ? { courseId, ...page } : undefined;
  }, QUIET_WIRE);
  const active = runsApi.activeResource(id, QUIET_WIRE);
  const activeRunId = computed(() => active.value()?.calibration_run_id ?? null);
  const runDetails = inject(ChallengeCalibrationService);
  const activeRun = runDetails.runResource(() => {
    const courseId = id();
    const runId = activeRunId();
    return courseId && runId ? { courseId, runId } : undefined;
  }, QUIET_WIRE);
  const activeRubricId = computed(() => activeRun.value()?.rubric_version_id ?? null);
  const activeRunInProgress = computed(() => {
    const run = activeRun.value();
    return !!run && stateOfRun(run) === 'RUNNING';
  });
  const canAuthor = computed(() => facade.canWrite() && permissions.can('createCourseRubric'));
  const canLaunch = computed(() => facade.canWrite() && permissions.can('startCourseCalibration'));
  const courseId = (): string => id() ?? '';

  return {
    ...base,
    cases,
    casesFor: rubricId => casesForRubric(cases.value()?.items ?? [], rubricId),
    runs: {
      groups: computed(() => history.value()?.items.map(scopeGroupOf)),
      total: computed(() => history.value()?.total_elements),
      shouldPoll: computed(
        () =>
          activeRunInProgress() ||
          (history.value()?.items.some(run => stateOfRun(run) === 'RUNNING') ?? false),
      ),
      setPage: (page, size) => historyPage.set({ page, size }),
      groupFor: runId => {
        const selected = runDetails.runResource(() => {
          const courseId = id();
          const run = runId();
          return courseId && run ? { courseId, runId: run } : undefined;
        }, QUIET_WIRE);
        return {
          ...selected,
          value: computed(() => {
            const run = selected.value();
            return run ? scopeGroupOf(run) : undefined;
          }),
        };
      },
      isLoading: history.isLoading,
      error: history.error,
      reload: () => {
        void history.reload();
        if (activeRunInProgress() && !activeRun.isLoading()) void activeRun.reload();
      },
      numbers: runId =>
        runsApi.metrics(courseId(), runId).pipe(
          map(answer => ({
            metrics: answer.metrics ?? [],
            byCriterion: [],
            promotion: null,
            team: answer.team ?? null,
            effect: answer.effect ?? null,
          })),
        ),
    },
    // The platform start keeps its five arguments: only a run paid by the teacher's key adds one.
    start: (rubricId, casesId, deploymentId, key, personalKey) =>
      personalKey
        ? runsApi.start(courseId(), rubricId, casesId, key, deploymentId, personalKey)
        : runsApi.start(courseId(), rubricId, casesId, key, deploymentId),
    publishCorrections: (baseVersionId, changes) =>
      corrections.publishCorrections(courseId(), baseVersionId, changes),
    retireRubric: versionId => packsApi.retire(courseId(), versionId),
    // `loading` until the server answers; a 404 means the course has no active calibration.
    state: computed(() => {
      if (active.value()) return 'active';
      const error = active.error();
      if (error) return isNotFound(error) ? 'inactive' : 'unknown';
      return active.isLoading() || !id() ? 'loading' : 'inactive';
    }),
    currentName: computed(() => {
      const pack = base.rubrics.value()?.items.find(item => item.id === activeRubricId());
      return pack ? `${pack.name} · v${pack.version}` : '';
    }),
    activeRubricId,
    currentCasesId: signal(null).asReadonly(),
    activeRunId,
    evaluatorName: null,
    canAuthor,
    canLaunch,
    canWriteCases: canLaunch,
    readOnly: computed(() => !facade.canWrite()),
    capabilities: {
      canActivate: true,
      canChangeRubric: true,
      showCourseHeader: true,
      confirmRelaunch: false,
    },
    launchLink: computed(() => [...base.hubLink(), 'launch']),
    createLink: computed(() => [...base.hubLink(), 'create']),
    // The scope outlives the screens (a route keeps its providers), so what it read before an
    // approval is old: the state and the newest run are asked again together.
    reloadState: () => {
      void active.reload();
      void history.reload();
    },
  };
}

/** @returns the course's authoring and calibration scopes, for the hub and the launch */
export function courseCalibrationScope(): Provider[] {
  return [courseAuthoringScope(), { provide: CALIBRATION_SCOPE, useFactory: courseCalibration }];
}
