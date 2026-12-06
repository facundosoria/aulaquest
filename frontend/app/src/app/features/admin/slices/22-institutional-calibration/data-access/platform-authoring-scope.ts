import { computed, inject, Injector, Provider, signal } from '@angular/core';
import {
  catchError,
  concat,
  defer,
  EMPTY,
  forkJoin,
  map,
  Observable,
  of,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import { safeResource } from '../../../../../core/http/safe-resource';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import {
  AUTHORING_SCOPE,
  AuthoringScope,
  CALIBRATION_SCOPE,
  CalibrationScope,
  PLATFORM_SCOPE,
  PlatformFlow,
  ScopeGroup,
} from '../../../../course-calibration/data-access/authoring-scope';
import {
  CalibrationModelChoice,
  onlyCandidates,
  startingModelId,
} from '../../../../course-calibration/data-access/calibration-models';
import {
  GoldenSetVersion,
  HistoryRun,
  StabilityState,
} from '../../../../course-calibration/data-access/calibration.models';
import { publishCorrectedVersion } from '../../../../course-calibration/data-access/golden-set-correction';
import { isMissingProfile } from '../../../data-access/calibration-facade';
import { InstitutionalGoldenSetsService } from '../../12-golden-set-cases/data-access/institutional-golden-sets.service';
import { CalibrationProfileService } from '../../12-golden-set-profile/data-access/calibration-profile.service';
import {
  readEvaluatorPromotion,
  toEvaluatorCandidate,
  toEvaluatorCandidates,
} from '../../13-golden-set-runs/data-access/calibration-run.models';
import { CalibrationRunsService } from '../../13-golden-set-runs/data-access/calibration-runs.service';
import { PlatformCalibrationBundleService } from './platform-calibration-bundle.service';
import { RubricTemplatesService } from '../../21-rubric-templates/data-access/rubric-templates.service';
import {
  candidateLabel,
  errorsByDimension,
  historyRunsOf,
  INSTITUTIONAL_CALIBRATION_PATH,
  profilePairOf,
  versionLabel,
} from './institutional-calibration-view';

/** Models that cannot calibrate: llm-service lists them, but refuses them as `deployment_id`. */
const UNUSABLE_STATES = ['DISABLED'];

/**
 * The models the admin can calibrate (the evaluator candidates). The chosen one travels as
 * `deployment_id`, like the course's; the platform's global calibration target is only the model
 * the picker starts on (then the evaluator in use, then the first), and it is never changed here.
 *
 * @returns the platform's picker of models
 */
export function platformCalibrationModels(): CalibrationModelChoice {
  const runs = inject(CalibrationRunsService);
  // `safeResource`: `value()` of an httpResource throws after a failed read.
  const candidates = safeResource(runs.candidatesResource());
  const target = safeResource(runs.calibrationTargetResource());
  const list = computed(() =>
    onlyCandidates(toEvaluatorCandidates(candidates.value() ?? null)).filter(
      item => !UNUSABLE_STATES.includes(item.state ?? ''),
    ),
  );
  const targetId = computed(() => toEvaluatorCandidate(target.value() ?? null)?.id ?? '');
  const options = computed(() =>
    list().map(item => ({ id: item.id, label: candidateLabel(item) })),
  );
  return {
    options,
    defaultId: computed(() =>
      startingModelId(options(), targetId(), list().find(item => item.state === 'ACTIVE')?.id),
    ),
    loading: computed(() => candidates.isLoading() || target.isLoading()),
    // The target only says where the picker starts: without it the picker starts on the evaluator
    // in use or the first candidate, so only the candidates can make the choice fail.
    failed: computed(() => !!candidates.error()),
    // The picker starts on a model that is always listed, so a default is never missing here.
    defaultMissing: signal(false).asReadonly(),
    manageLink: signal<string[] | null>(['/admin', 'llm', 'models']).asReadonly(),
    reload: (): void => {
      candidates.reload();
      target.reload();
    },
  };
}

/** @returns the platform's authoring: the institutional template and golden set (P8) */
function platformScope(): AuthoringScope {
  return {
    id: signal(PLATFORM_SCOPE).asReadonly(),
    platform: true,
    rubrics: inject(RubricTemplatesService).templatesResource(),
    templates: null,
    hubLink: signal([INSTITUTIONAL_CALIBRATION_PATH]).asReadonly(),
    models: platformCalibrationModels(),
  };
}

/**
 * The admin builds with the teacher's screens: the rubric is the institutional template and its
 * cases the institutional golden set (`/admin/rubric-authoring/*`, llm-service P8).
 *
 * @returns the platform scope, for the admin's creation routes
 */
export function platformAuthoringScope(): Provider {
  return { provide: AUTHORING_SCOPE, useFactory: platformScope };
}

/** A run of the platform is a start of its own: the history reads it as a group of one. */
function groupStateOf(run: HistoryRun): StabilityState {
  if (run.state === 'QUEUED' || run.state === 'RUNNING') return 'RUNNING';
  return run.state === 'PASSED' ? 'STABLE_PASSED' : 'FAILED';
}

/**
 * @param sets the institutional golden sets
 * @param rubricId a template
 * @returns the published sets prepared for that template, then the ones prepared for none (every
 *   template scores the same five dimensions), the newest first
 */
export function institutionalCasesFor(
  sets: readonly GoldenSetVersion[],
  rubricId: string,
): GoldenSetVersion[] {
  const rank = (item: GoldenSetVersion): number =>
    item.prepared_for_rubric_version_id === rubricId ? 0 : 1;
  return sets
    .filter(
      item =>
        item.state === 'PUBLISHED' &&
        (!item.prepared_for_rubric_version_id || item.prepared_for_rubric_version_id === rubricId),
    )
    .sort((a, b) => rank(a) - rank(b) || b.version - a.version);
}

/** @returns what the shared pages need to serve the platform: bundle, review and follow-up */
function platformFlow(runsApi: CalibrationRunsService): PlatformFlow {
  // Read when the bundle is used: the hub and the launch never touch it.
  const injector = inject(Injector);
  const bundle = (): PlatformCalibrationBundleService =>
    injector.get(PlatformCalibrationBundleService);
  const templates = inject(RubricTemplatesService);
  const goldenSets = inject(InstitutionalGoldenSetsService);
  const hub = INSTITUTIONAL_CALIBRATION_PATH;
  return {
    downloadPackage: () => bundle().downloadPackage(),
    validateBundle: payload => bundle().validate(payload),
    createBundle: (payload, key) => bundle().create(payload, key),
    rubric: id => templates.templateResource(id),
    goldenSet: id => goldenSets.detailResource(id),
    run: runId => {
      const resource = safeResource(runsApi.runResource(() => runId() ?? null));
      return {
        value: computed(() => historyRunsOf([resource.value()])[0]),
        error: resource.error,
        isLoading: resource.isLoading,
        reload: () => resource.reload(),
      };
    },
    reviewLink: (rubricId, goldenSetId) => ({
      commands: [hub, 'review', rubricId],
      queryParams: { goldenSet: goldenSetId },
    }),
    // The launch starts on this template and its best published cases.
    calibrateLink: rubricId => ({ commands: [hub, 'launch'], queryParams: { rubric: rubricId } }),
    // The bundle leaves both as drafts and only published versions can be calibrated.
    publishDrafts: (rubric, goldenSet) =>
      concat(
        rubric.state === 'DRAFT' ? templates.publish(rubric.id) : EMPTY,
        goldenSet.state === 'DRAFT' ? goldenSets.publish(goldenSet.id) : EMPTY,
      ).pipe(
        toArray(),
        map(() => undefined),
      ),
    runLink: runId => [hub, 'runs', runId],
    historyLink: signal([hub, 'history']).asReadonly(),
  };
}

/** @returns the platform's hub and launch: the institutional profile, its runs and templates */
function platformCalibration(): CalibrationScope {
  const base = inject(AUTHORING_SCOPE);
  const permissions = inject(PermissionsService);
  const runsApi = inject(CalibrationRunsService);
  const profileApi = inject(CalibrationProfileService);
  const templatesApi = inject(RubricTemplatesService);
  // An httpResource throws on `value()` after a failure: every read goes through a safe resource.
  const profile = safeResource(profileApi.profileResource());
  const page = signal<{ page: number; size: number } | undefined>(undefined);
  const history = safeResource(runsApi.runsResource(page));
  const pageRuns = computed(() => {
    const answer = history.value();
    return answer === undefined ? undefined : historyRunsOf(answer);
  });
  const evaluator = safeResource(runsApi.activeEvaluatorResource());
  const goldenSetsApi = inject(InstitutionalGoldenSetsService);
  const cases = goldenSetsApi.goldenSetsResource();

  const pair = computed(() => profilePairOf(profile.value() ?? null));
  const activeEvaluator = computed(() => toEvaluatorCandidate(evaluator.value() ?? null));
  const canAuthor = computed(() => permissions.can('authorInstitutionalRubric'));
  const canLaunch = computed(() => permissions.can('startInstitutionalCalibration'));

  const savedWithoutRun = signal(false);

  /** The run uses the saved profile: a changed pair is saved first (it is global). */
  const saveProfile = (rubricVersionId: string, goldenSetVersionId: string): Observable<unknown> =>
    pair()?.rubricId === rubricVersionId && pair()?.goldenSetId === goldenSetVersionId
      ? of(null)
      : defer(() => profileApi.configure({ rubricVersionId, goldenSetVersionId }));

  return {
    ...base,
    flow: platformFlow(runsApi),
    cases,
    casesFor: rubricId => institutionalCasesFor(cases.value()?.items ?? [], rubricId),
    runs: {
      groups: computed<ScopeGroup[] | undefined>(() =>
        pageRuns()?.map(run => ({
          id: run.id,
          state: groupStateOf(run),
          created_at: run.created_at,
          runs: [run],
        })),
      ),
      total: computed(() => history.value()?.total),
      shouldPoll: computed(() => pageRuns()?.some(run => groupStateOf(run) === 'RUNNING') ?? false),
      setPage: (number, size) => page.set({ page: number, size }),
      groupFor: runId => {
        const selected = safeResource(runsApi.runResource(runId));
        return {
          ...selected,
          value: computed(() => {
            const answer = selected.value();
            if (answer === undefined) return undefined;
            if (answer === null) return null;
            const [run] = historyRunsOf([answer]);
            return run
              ? { id: run.id, state: groupStateOf(run), created_at: run.created_at, runs: [run] }
              : null;
          }),
        };
      },
      isLoading: history.isLoading,
      error: history.error,
      reload: () => void history.reload(),
      numbers: runId =>
        forkJoin({
          detail: runsApi.run(runId),
          // Without the case by case numbers (a back that lacks the endpoint, or any failure
          // reading them) the run shows only its error per criterion and its scores cannot be
          // edited: the rest of the detail still loads.
          metrics: runsApi.metrics(runId).pipe(catchError(() => of([]))),
        }).pipe(
          map(({ detail, metrics }) => {
            return {
              metrics,
              byCriterion: errorsByDimension(detail),
              promotion: readEvaluatorPromotion(detail)?.state ?? null,
            };
          }),
        ),
    },
    start: (rubricId, casesId, deploymentId, key) => {
      savedWithoutRun.set(false);
      const changes = pair()?.rubricId !== rubricId || pair()?.goldenSetId !== casesId;
      let saved = false;
      return saveProfile(rubricId, casesId).pipe(
        tap(() => (saved = changes)),
        switchMap(() => runsApi.startRun(deploymentId, key)),
        map(run => (run?.id ? { id: run.id } : null)),
        // The profile may already be saved when the run fails: read it again so the pair is real,
        // and let the screen say that it changed.
        catchError((failure: unknown) => {
          profile.reload();
          savedWithoutRun.set(saved);
          return throwError(() => failure);
        }),
      );
    },
    profileSavedWithoutRun: savedWithoutRun.asReadonly(),
    publishCorrections: (baseVersionId, corrections) =>
      publishCorrectedVersion(
        {
          detail: versionId => goldenSetsApi.detail(versionId),
          nextVersion: versionId => goldenSetsApi.nextVersion(versionId),
          updateCase: (versionId, caseId, input) =>
            goldenSetsApi.updateCase(versionId, caseId, input),
          publish: versionId => goldenSetsApi.publish(versionId),
          remove: versionId => goldenSetsApi.deleteDraft(versionId),
        },
        baseVersionId,
        corrections,
      ),
    retireRubric: versionId => templatesApi.retire(versionId),
    // Active once the profile is set and a calibrated evaluator grades the platform.
    state: computed(() => {
      const error = profile.error();
      if (error) return isMissingProfile(error) ? 'inactive' : 'unknown';
      if (profile.value() === undefined && profile.isLoading()) return 'loading';
      if (!pair()) return 'inactive';
      return activeEvaluator() ? 'active' : 'inactive';
    }),
    // "Plantilla institucional · v2 · Casos base · v1", once the versions are known.
    currentName: computed(() => {
      const current = pair();
      if (!current) return '';
      const rubric = versionLabel(
        base.rubrics.value()?.items.find(item => item.id === current.rubricId),
      );
      const set = versionLabel(cases.value()?.items.find(item => item.id === current.goldenSetId));
      return [rubric, set].filter(part => !!part).join(' · ');
    }),
    activeRubricId: computed(() => pair()?.rubricId ?? null),
    currentCasesId: computed(() => pair()?.goldenSetId ?? null),
    activeRunId: signal(null).asReadonly(),
    evaluatorName: computed(() => {
      const candidate = activeEvaluator();
      return candidate ? candidateLabel(candidate) : '';
    }),
    canAuthor,
    canLaunch,
    // The cases of a template are written with the institutional authoring capability too.
    canWriteCases: computed(() => canLaunch() && canAuthor()),
    readOnly: signal(false).asReadonly(),
    capabilities: {
      canActivate: false,
      canChangeRubric: true,
      showCourseHeader: false,
      confirmRelaunch: true,
    },
    launchLink: signal([INSTITUTIONAL_CALIBRATION_PATH, 'launch']).asReadonly(),
    createLink: signal([INSTITUTIONAL_CALIBRATION_PATH, 'create']).asReadonly(),
    reloadState: (): void => {
      profile.reload();
      evaluator.reload();
    },
  };
}

/** @returns the platform's authoring and calibration scopes, for the admin's hub and launch */
export function platformCalibrationScope(): Provider[] {
  return [
    platformAuthoringScope(),
    { provide: CALIBRATION_SCOPE, useFactory: platformCalibration },
  ];
}
