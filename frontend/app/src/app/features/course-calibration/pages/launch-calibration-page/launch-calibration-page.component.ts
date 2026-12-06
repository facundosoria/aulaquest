import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, interval, Observable, switchMap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CourseAiSectionNavComponent } from '../../../courses/ui/course-ai-section-nav/course-ai-section-nav.component';
import { effectViewOf } from '../../data-access/calibration-effect-view';
import { teamAttemptOf } from '../../data-access/calibration-team-view';
import { CALIBRATION_SCOPE, RunNumbers, ScopeGroup } from '../../data-access/authoring-scope';
import {
  differenceByCriterion,
  RUN_STATUS_TONE,
  startingCasesId,
  RunStatus,
  runStatus,
  StatusTone,
} from '../../data-access/calibration-history-view';
import {
  isModelChosen,
  modelFailureKey,
  relaunchModelOf,
  RelaunchRefusal,
} from '../../data-access/calibration-models';
import {
  calibrationErrorCode,
  GoldenSetVersion,
  HistoryRun,
  isFinalRun,
  ScoreCorrection,
  failureAnswer,
  PersonalKeyFunding,
} from '../../data-access/calibration.models';
import { IdempotencyKeys } from '../../data-access/course-calibration-api';
import {
  CorrectionDraftLeftError,
  PublishUnconfirmedError,
} from '../../data-access/golden-set-correction';
import { RubricRetirement } from '../../data-access/rubric-retirement';
import { acceptedChanges, ScoreEditRow } from '../../data-access/score-edits';
import { CALIBRATION_HELP } from '../../help-topics';
import {
  PERSONAL_KEY_TERMS_REQUIRED,
  PersonalKeyTerms,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { CalibrateWithKeyComponent } from '../../ui/calibrate-with-key/calibrate-with-key.component';
import { CalibrationModelSelectComponent } from '../../ui/calibration-model-select/calibration-model-select.component';
import {
  RunDetail,
  RunDetailDrawerComponent,
  ScoreEditsFailure,
} from '../../ui/run-detail-drawer/run-detail-drawer.component';

/** What a criterion reads when the rubric has no name for it: its key is an identifier. */
const UNNAMED_CRITERION = 'calibrationFlow.criteria.unnamed';

/** @returns the run that stands for a start: a passed one, else the first */
function leadRun(group: ScopeGroup): HistoryRun | null {
  return group.runs.find(run => run.state === 'PASSED') ?? group.runs[0] ?? null;
}

/** @returns the average difference of a start, or null until every one of its runs has one */
function averageDifference(group: ScopeGroup): number | null {
  const values = group.runs.map(run => run.mae_final);
  if (!values.length || !values.every(value => typeof value === 'number')) return null;
  const sum = values.reduce((total, value) => total + value, 0);
  return Math.round((sum / values.length) * 10) / 10;
}

/** @returns how far the runs of a start went, on average */
function averageProgress(group: ScopeGroup): number | null {
  if (!group.runs.length) return null;
  const done = group.runs.map(run => (isFinalRun(run.state) ? 100 : (run.progress ?? 0)));
  return Math.round(done.reduce((sum, value) => sum + value, 0) / done.length);
}

/** While a run is going, the history asks again this often. */
const REFRESH_MS = 10_000;
/** How many refreshes a just launched run may take to show up in the history. */
const MAX_PENDING_POLLS = 6;

/**
 * "Lanzar calibración", for a course and for the platform: pick a published rubric, the test
 * cases prepared for it and the model, and measure the evaluator again. Below, the history, 5 per
 * page, with each start's detail in a drawer. The scope (`CALIBRATION_SCOPE`) decides the data:
 * a course runs every start 3 times and activates a passed one in two steps; the platform runs
 * once and promotes the model on its own.
 */
@Component({
  selector: 'app-launch-calibration-page',
  imports: [
    CalibrateWithKeyComponent,
    CalibrationModelSelectComponent,
    CourseAiSectionNavComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    HelpHintComponent,
    PageComponent,
    RouterLink,
    RunDetailDrawerComponent,
    TPipe,
  ],
  templateUrl: './launch-calibration-page.component.html',
  styleUrl: './launch-calibration-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
})
export class LaunchCalibrationPageComponent {
  readonly scope = inject(CALIBRATION_SCOPE);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly route = inject(ActivatedRoute);
  private readonly functionModels = inject(FunctionModelsService);
  private readonly keys = new IdempotencyKeys();
  private readonly query = toSignal(this.route.queryParamMap, { requireSync: true });

  protected readonly help = CALIBRATION_HELP;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  readonly scopeId = this.scope.id;
  readonly canLaunch = this.scope.canLaunch;
  readonly canAuthor = this.scope.canAuthor;
  readonly retirement = new RubricRetirement();

  /** One row per calibration run. */
  readonly groups = this.scope.runs;

  // ---- Choosing ---------------------------------------------------------------------------

  readonly published = computed(() =>
    (this.scope.rubrics.value()?.items ?? []).filter(item => item.state === 'PUBLISHED'),
  );

  /** `?rubric=`, else the rubric in use, else the first. */
  readonly rubricId = linkedSignal(() => {
    const list = this.published();
    const wanted = [this.query().get('rubric'), this.scope.activeRubricId()];
    return (
      wanted.map(id => list.find(item => item.id === id)?.id).find(id => !!id) ?? list[0]?.id ?? ''
    );
  });

  readonly cases = computed(() => this.scope.casesFor(this.rubricId()));
  /** The test cases are read: until then "no cases" would be a wrong thing to say. */
  readonly casesRead = computed(() => !!this.scope.cases.value());
  /** The cases of the calibration in use for its rubric, else the best ones of the rubric. */
  readonly casesId = linkedSignal(() =>
    // The saved cases belong to the saved rubric: another rubric starts on its own best cases.
    startingCasesId(
      this.cases(),
      this.rubricId() === this.scope.activeRubricId() ? this.scope.currentCasesId() : null,
    ),
  );
  /** The platform only: launching with this pair replaces the global institutional profile. */
  readonly profileChange = computed(() => {
    const savedCases = this.scope.currentCasesId();
    return (
      this.canLaunch() &&
      !!savedCases &&
      !!this.casesId() &&
      (savedCases !== this.casesId() || this.scope.activeRubricId() !== this.rubricId())
    );
  });

  readonly rubricOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const activeRubric = this.scope.activeRubricId();
    return this.published().map(item => ({
      value: item.id,
      label: this.i18n.t('calibrationFlow.start.rubricOption', {
        name: item.name,
        version: item.version,
        state: this.i18n.t(
          item.id === activeRubric
            ? 'calibrationFlow.state.active'
            : 'calibrationFlow.state.inactive',
        ),
      }),
    }));
  });

  readonly caseOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.cases().map(item => ({
      value: item.id,
      label: this.i18n.t('calibrationFlow.launch.caseOption', {
        name: item.name,
        version: item.version,
        n: item.cases?.length ?? 0,
      }),
    }));
  });

  /** The model of the calibration: the scope's default until the person picks another. */
  readonly models = this.scope.models;
  readonly modelId = linkedSignal(() => this.models.defaultId());
  /** Models of the teacher's own keys that can pay a run; none hides "Calibrar con mi key". */
  readonly personalOptions = computed(() => this.models.personalOptions?.() ?? []);
  /** The data terms the key is used under; only read when there is a personal model to pay with. */
  private readonly termsResource = this.functionModels.personalKeyTermsResource(
    () => this.personalOptions().length > 0,
  );
  readonly terms = computed<PersonalKeyTerms | null>(() =>
    this.termsResource.error() ? null : (this.termsResource.value() ?? null),
  );
  readonly termsFailed = computed(() => !!this.termsResource.error());
  /** The server refused the terms of the last start with the key: they are accepted again. */
  readonly termsRefused = signal(false);
  readonly launchingWithKey = signal(false);
  /** Without a model listed and chosen nothing starts, also when the list could not be read. */
  readonly modelReady = computed(() =>
    isModelChosen(this.models.options(), this.modelId(), this.models.failed()),
  );

  /**
   * The platform's profile could not be read (not a missing one): launching would save a pair over
   * a profile nobody saw, so it waits for a successful read.
   */
  readonly profileUnknown = computed(() => this.scope.platform && this.scope.state() === 'unknown');
  readonly launching = signal(false);
  /** The run this page started last: the platform links to its follow-up (the course opens a drawer). */
  readonly launchedRunId = signal<string | null>(null);
  /** Follow-up of the run just launched, only where the scope has its own page (the platform). */
  readonly launchedRunLink = computed(() => {
    const runId = this.launchedRunId();
    return runId ? (this.scope.flow?.runLink(runId) ?? null) : null;
  });
  /** The platform's history of runs, for the link that is always there (the course has the table). */
  readonly historyLink = computed(() => this.scope.flow?.historyLink() ?? null);
  readonly launchError = signal('');
  readonly rubricName = computed(() => {
    const pack = this.published().find(item => item.id === this.rubricId());
    return pack ? `${pack.name} · v${pack.version}` : '';
  });

  launch(rubricId = this.rubricId(), casesId = this.casesId(), modelId = this.modelId()): void {
    const listed = isModelChosen(this.models.options(), modelId, this.models.failed());
    if (!this.canLaunch() || this.profileUnknown() || !rubricId || !casesId || !listed) return;
    this.begin(this.startRun(rubricId, casesId, modelId));
  }

  /**
   * "Calibrar con mi key": the same run, paid by a model of the teacher's own key. The terms they
   * accepted go with it; the platform model picked above plays no part.
   */
  launchWithKey(personalKey: PersonalKeyFunding): void {
    const rubricId = this.rubricId();
    const casesId = this.casesId();
    const listed = this.personalOptions().some(
      item => item.id === personalKey.personalDeploymentId,
    );
    if (!this.canLaunch() || !rubricId || !casesId || !listed || this.launching()) return;
    this.launchingWithKey.set(true);
    this.termsRefused.set(false);
    this.begin(
      this.startRun(rubricId, casesId, personalKey.personalDeploymentId, personalKey),
      () => this.launchingWithKey.set(false),
    );
  }

  private begin(start: Observable<{ id: string } | null>, done?: () => void): void {
    if (this.launching()) return;
    this.launching.set(true);
    this.launchError.set('');
    start
      .pipe(
        finalize(() => {
          this.launching.set(false);
          done?.();
        }),
      )
      .subscribe({
        next: run => {
          this.toast.success(this.i18n.t('calibrationFlow.confirm.started'));
          this.afterLaunch(run);
        },
        error: (failure: unknown) => this.launchError.set(this.launchFailureMessage(failure)),
      });
  }

  /** The model is part of the intent: another model takes another key (409 otherwise). */
  private startRun(
    rubricId: string,
    casesId: string,
    modelId: string,
    personalKey?: PersonalKeyFunding,
  ): Observable<{ id: string } | null> {
    const intent = `${rubricId}|${casesId}|${modelId}`;
    return this.keys.send(
      personalKey ? `${intent}|${personalKey.acceptTermsVersion}|key` : intent,
      key => this.scope.start(rubricId, casesId, modelId, key, personalKey),
    );
  }

  /** The history and the state of the scope follow a start; its drawer opens when it is listed. */
  private afterLaunch(run: { id: string } | null): void {
    this.page.set(0);
    this.launchedRunId.set(run?.id ?? null);
    this.groups.reload();
    this.scope.reloadState();
    if (run?.id) this.waitForRun(run.id);
  }

  /** @returns why a start failed, in words; a model that cannot run reads the list again */
  private launchFailureMessage(failure: unknown): string {
    if (failureAnswer(failure)?.body?.['code'] === PERSONAL_KEY_TERMS_REQUIRED) {
      // A new version of the terms came out: read them again and ask to accept.
      this.termsRefused.set(true);
      this.termsResource.reload();
      return this.i18n.t('courses.aiSettings.personal.terms.required');
    }
    const modelKey = modelFailureKey(failure);
    if (modelKey) this.models.reload();
    const code = calibrationErrorCode(failure);
    const message = this.i18n.t(
      modelKey ??
        (code ? `calibrationFlow.launch.errors.${code}` : 'calibrationFlow.launch.errors.generic'),
    );
    // The platform saves its profile first: a failed run leaves it changed, and it is said.
    return this.scope.profileSavedWithoutRun?.()
      ? `${message} ${this.i18n.t('calibrationFlow.launch.profileSaved')}`
      : message;
  }

  /** Retry after the data terms failed to load. */
  retryTerms(): void {
    this.termsResource.reload();
  }

  /** Reads the platform's profile again after a failed read. */
  retryProfile(): void {
    this.scope.reloadState();
  }

  /** Asks to retire the rubric on display. */
  askRetire(): void {
    const rubric = this.published().find(item => item.id === this.rubricId());
    if (rubric) this.retirement.ask({ id: rubric.id, label: this.rubricName() });
  }

  // ---- History ---------------------------------------------------------------------------

  readonly page = linkedSignal({
    source: () => ({ scopeId: this.scopeId(), size: this.pageSize() }),
    computation: () => 0,
  });
  /** Keep the last page visible during navigation and refreshes within the same scope. */
  private readonly knownGroups = linkedSignal<
    { scopeId: string | undefined; items: ScopeGroup[] | undefined },
    ScopeGroup[] | undefined
  >({
    source: () => ({ scopeId: this.scopeId(), items: this.groups.groups() }),
    computation: ({ scopeId, items }, previous) => {
      if (!scopeId) return undefined;
      if (previous?.source.scopeId === scopeId) return items ?? previous?.value;
      return previous?.source.items === items ? undefined : items;
    },
  });
  private readonly historyMetadata = linkedSignal<
    { scopeId: string | undefined; total: number | undefined; shouldPoll: boolean },
    { total: number; shouldPoll: boolean }
  >({
    source: () => ({
      scopeId: this.scopeId(),
      total: this.groups.total(),
      shouldPoll: this.groups.shouldPoll(),
    }),
    computation: ({ scopeId, total, shouldPoll }, previous) =>
      total === undefined
        ? ((previous?.source.scopeId === scopeId ? previous?.value : undefined) ?? {
            total: 0,
            shouldPoll: false,
          })
        : { total, shouldPoll },
  });
  readonly total = computed(() => this.historyMetadata().total);
  readonly firstLoad = computed(() => this.knownGroups() === undefined && this.groups.isLoading());

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'date', header: this.i18n.t('calibrationFlow.history.date') },
      { key: 'rubric', header: this.i18n.t('calibrationFlow.history.rubric') },
      { key: 'status', header: this.i18n.t('calibrationFlow.history.state') },
      {
        key: 'difference',
        header: this.i18n.t('calibrationFlow.history.difference'),
        priority: 'secondary',
      },
      { key: 'detail', header: this.i18n.t('calibrationFlow.history.detail'), align: 'right' },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.knownGroups() ?? []).map(group => {
      const lead = leadRun(group);
      const difference = averageDifference(group);
      return {
        // The row opens the start through one of its runs, like `?run=` does.
        id: lead?.id ?? group.id,
        date: this.date(group.created_at ?? lead?.created_at),
        rubric: lead ? this.rubricLabel(lead) : '—',
        status: this.groupStatus(group),
        difference: difference === null ? '—' : this.points(difference),
        detail: '',
      };
    });
  });

  /** @returns the badge tone of a status of the table */
  protected statusTone(status: unknown): StatusTone {
    return RUN_STATUS_TONE[status as RunStatus] ?? 'neutral';
  }

  /** A start reads as one: running until its runs end, passed only if they all agree. */
  private groupStatus(group: ScopeGroup): RunStatus {
    const activeId = this.scope.activeRunId();
    if (activeId && group.runs.some(run => run.id === activeId)) return 'active';
    if (group.state === 'STABLE_PASSED') return 'passed';
    if (group.state === 'RUNNING') return 'running';
    const statuses = group.runs.map(run => runStatus(run, null));
    if (statuses.includes('serverFailed')) return 'serverFailed';
    if (statuses.length > 0 && statuses.every(status => status === 'cancelled')) return 'cancelled';
    if (statuses.length > 0 && statuses.every(status => status === 'expired')) return 'expired';
    return 'notPassed';
  }

  // ---- Detail ----------------------------------------------------------------------------

  readonly detailOpen = signal(false);
  private readonly openWhenRead = signal(false);
  readonly selectedId = signal<string | null>(null);
  private readonly groupOnPage = computed(() => {
    const current = this.groups.groups();
    if (current !== this.knownGroups()) return undefined;
    return current?.find(group => group.runs.some(run => run.id === this.selectedId()));
  });
  readonly selectedGroupRead = this.groups.groupFor(() =>
    this.groupOnPage() ? null : this.selectedId(),
  );
  /** The start the selected run belongs to, even if it is on another page. */
  private readonly selectedGroup = computed(
    () => this.groupOnPage() ?? this.selectedGroupRead.value() ?? null,
  );
  /** A run just launched: the history may not list it yet, so it is not "missing". */
  private readonly pendingRunId = signal<string | null>(null);
  /** Refreshes of the history spent waiting for `pendingRunId`. */
  private pendingPolls = 0;
  /** The run of `?run=` does not exist (any more) in this scope. */
  readonly runNotFound = computed(
    () =>
      !!this.selectedId() &&
      this.selectedId() !== this.pendingRunId() &&
      !this.selectedGroup() &&
      (this.selectedGroupRead.value() === null ||
        httpStatusOf(this.selectedGroupRead.error()) === 404),
  );
  private openedFromQuery: string | null = null;

  /** The numbers of each finished run of the open start, by run id. */
  private readonly runNumbers = signal<ReadonlyMap<string, RunNumbers>>(new Map());
  /** Runs whose numbers are on their way, so a refresh of the history does not ask twice. */
  private readonly numbersInFlight = new Set<string>();
  /** Runs whose numbers could not be read: they are asked again only when the person says so. */
  private readonly numbersFailed = signal<ReadonlySet<string>>(new Set());
  /** Whether the numbers of the open start are missing because a request failed. */
  readonly metricsError = computed(() => {
    const failed = this.numbersFailed();
    return !!this.selectedGroup()?.runs.some(run => failed.has(run.id));
  });
  private readonly destroyRef = inject(DestroyRef);

  readonly detail = computed<RunDetail | null>(() => {
    this.i18n.lang();
    const group = this.selectedGroup();
    const lead = group ? leadRun(group) : null;
    if (!group || !lead) return null;
    const rubric = this.scope.rubrics.value()?.items.find(i => i.id === lead.rubric_version_id);
    const labels = this.criterionLabels(lead);
    const set = this.scope.cases.value()?.items.find(i => i.id === lead.golden_set_version_id);
    const caseOrder = this.caseOrder(lead);
    return {
      id: lead.id,
      status: this.groupStatus(group),
      rubric: this.rubricLabel(lead),
      date: this.date(group.created_at ?? lead.created_at),
      difference: averageDifference(group),
      progress: averageProgress(group),
      caseCount: set?.cases?.length ?? null,
      criteria: (rubric?.dimensions ?? []).map(item => item.label ?? item.key),
      runs: group.runs.map(run => {
        const numbers = this.runNumbers().get(run.id);
        const metrics = numbers?.metrics ?? [];
        const byCriterion = metrics.length
          ? differenceByCriterion(metrics)
          : (numbers?.byCriterion ?? []);
        return {
          id: run.id,
          status: runStatus(run, null),
          difference: run.mae_final ?? null,
          maxError: run.max_individual_error ?? null,
          byCriterion: byCriterion.map(item => ({
            ...item,
            name: labels.get(item.key) ?? this.i18n.t(UNNAMED_CRITERION),
          })),
          effect: effectViewOf(numbers?.effect),
          team: teamAttemptOf(
            metrics,
            numbers?.team,
            caseId =>
              this.i18n.t('calibrationFlow.cases.caseNumber', {
                n: caseOrder.indexOf(caseId) + 1 || '?',
              }),
            key => labels.get(key) ?? this.i18n.t(UNNAMED_CRITERION),
          ),
          rows: metrics.map(metric => {
            const key = metric.dimension ?? metric.subcriterion_id ?? '';
            return {
              key: `${metric.case_id}|${key}`,
              caseLabel: this.i18n.t('calibrationFlow.cases.caseNumber', {
                n: caseOrder.indexOf(metric.case_id) + 1 || '?',
              }),
              criterion: labels.get(key) ?? this.i18n.t(UNNAMED_CRITERION),
              teacher: metric.human_score,
              evaluator: metric.model_score,
              error: metric.absolute_error,
              over: metric.absolute_error > metric.threshold,
            };
          }),
        };
      }),
    };
  });

  /** @returns the name of each criterion of the rubric a run used, by key */
  private criterionLabels(run: HistoryRun): Map<string, string> {
    const rubric = this.scope.rubrics.value()?.items.find(i => i.id === run.rubric_version_id);
    return new Map((rubric?.dimensions ?? []).map(item => [item.key, item.label ?? item.key]));
  }

  /** @returns the ids of the cases a run used, in the order the teacher wrote them ("Caso 2") */
  private caseOrder(run: HistoryRun): string[] {
    const set = this.scope.cases.value()?.items.find(i => i.id === run.golden_set_version_id);
    return [...(set?.cases ?? [])].sort((a, b) => a.order - b.order).map(item => item.id);
  }

  private readonly selectedGroupId = computed(() => this.selectedGroup()?.id);

  constructor() {
    effect(() => {
      const page = this.page();
      const size = this.pageSize();
      untracked(() => this.groups.setPage(page, size));
    });
    effect(() => {
      const total = this.groups.total();
      if (total === undefined) return;
      const last = Math.max(0, Math.ceil(total / this.pageSize()) - 1);
      if (this.page() > last) this.page.set(last);
    });
    // The scope outlives the screens: the state it holds may predate an approval.
    if (this.scope.state() !== 'loading') this.scope.reloadState();
    // Scores modified for one start mean nothing for another.
    effect(() => {
      const group = this.selectedGroupId();
      untracked(() => {
        // No group while the history reloads is not another start: a failed launch keeps its retry.
        if (!group || !this.editsGroup || this.editsGroup === group) return;
        this.editsGroup = null;
        this.acceptedEdits.set({});
        this.editsFailure.set(null);
        this.savedCases = null;
      });
    });
    // `?run=` opens the start of that run once, wherever it is in the history.
    effect(() => {
      const wanted = this.query().get('run');
      if (wanted && wanted !== this.openedFromQuery) {
        this.openedFromQuery = wanted;
        untracked(() => this.openRun(wanted));
      }
    });
    effect(() => {
      if (this.runNotFound())
        untracked(() => {
          this.openWhenRead.set(false);
          this.detailOpen.set(false);
        });
    });
    effect(() => {
      if (this.openWhenRead() && this.selectedGroup())
        untracked(() => {
          this.openWhenRead.set(false);
          this.detailOpen.set(true);
        });
    });
    // The history lists the launched run: its drawer opens and it is an ordinary run from here on.
    effect(() => {
      if (this.pendingRunId() && this.selectedGroup()) {
        untracked(() => {
          this.pendingRunId.set(null);
          this.detailOpen.set(true);
        });
      }
    });
    // The numbers of each run of the open start, once it ends.
    effect(() => {
      const group = this.selectedGroup();
      if (!this.scopeId() || !group) return;
      const known = untracked(this.runNumbers);
      const failed = this.numbersFailed();
      for (const run of group.runs) {
        if (
          !isFinalRun(run.state) ||
          known.has(run.id) ||
          failed.has(run.id) ||
          this.numbersInFlight.has(run.id)
        ) {
          continue;
        }
        this.numbersInFlight.add(run.id);
        this.groups
          .numbers(run.id)
          .pipe(
            takeUntilDestroyed(this.destroyRef),
            finalize(() => this.numbersInFlight.delete(run.id)),
          )
          .subscribe({
            next: answer => this.runNumbers.update(map => new Map(map).set(run.id, answer)),
            error: () => this.numbersFailed.update(set => new Set(set).add(run.id)),
          });
      }
    });
    // A start takes minutes: the history follows it while one is going.
    const refresh = interval(REFRESH_MS).subscribe(() => {
      const selectedRunning = this.selectedGroup()?.state === 'RUNNING';
      const shouldPoll =
        !!this.pendingRunId() || this.historyMetadata().shouldPoll || selectedRunning;
      if (this.pendingRunId() && ++this.pendingPolls > MAX_PENDING_POLLS) {
        // It never showed up: the history keeps its own refresh and the row appears when it does.
        this.pendingRunId.set(null);
      }
      if (shouldPoll && !this.groups.isLoading()) this.groups.reload();
      if (
        (this.pendingRunId() || selectedRunning) &&
        !this.groupOnPage() &&
        !this.selectedGroupRead.isLoading()
      )
        this.selectedGroupRead.reload();
    });
    this.destroyRef.onDestroy(() => refresh.unsubscribe());
  }

  /** Selects a run that was just launched and opens its drawer once the history lists it. */
  private waitForRun(id: string): void {
    this.pendingPolls = 0;
    this.page.set(0);
    this.pendingRunId.set(id);
    this.selectedId.set(id);
  }

  /** Asks again for the numbers of the open start that could not be read. */
  retryMetrics(): void {
    const runs = new Set(this.selectedGroup()?.runs.map(run => run.id));
    this.numbersFailed.update(set => new Set([...set].filter(id => !runs.has(id))));
  }

  openRun(id: string): void {
    const sameStart = this.selectedGroup()?.runs.some(run => run.id === id);
    // Another start leaves the scores being modified behind: it asks first.
    if (this.pendingEdits() && !sameStart) {
      void this.askDiscard().then(discard => discard && this.showRun(id));
      return;
    }
    this.showRun(id);
  }

  private showRun(id: string): void {
    this.pendingRunId.set(null);
    this.selectedId.set(id);
    this.detailOpen.set(!!this.groupOnPage());
    this.openWhenRead.set(!this.groupOnPage());
  }

  /** What a passed platform run did to the model: the platform promotes it on its own. */
  readonly activateNote = computed(() => {
    this.i18n.lang();
    const lead = this.selected();
    const promotion = lead ? this.runNumbers().get(lead.id)?.promotion : null;
    if (promotion === 'PROMOTED' || promotion === 'ACTIVATED')
      return this.i18n.t('admin.institutionalCalibration.promoted');
    return promotion === 'FAILED'
      ? this.i18n.t('admin.institutionalCalibration.promoteFailed')
      : '';
  });

  /** The run that stands for the open start. */
  private selected(): HistoryRun | null {
    const group = this.selectedGroup();
    return group ? leadRun(group) : null;
  }

  // ---- Modify scores ---------------------------------------------------------------------

  /** The scores accepted in the drawer and not launched yet, by row key. */
  readonly acceptedEdits = signal<Readonly<Record<string, number>>>({});
  /** The editor of the drawer holds a draft that differs from what it opened with. */
  readonly editorDirty = signal(false);
  /** Saving the changed scores as new test cases and launching them is going on. */
  readonly launchingEdits = signal(false);
  readonly editsFailure = signal<ScoreEditsFailure | null>(null);
  /** Test cases saved by a launch that then failed: a retry only launches, it never saves twice. */
  private savedCases: { version: GoldenSetVersion; rubricId: string; modelId: string } | null =
    null;
  /** The start the accepted scores belong to. */
  private editsGroup: string | null = null;

  /** The last run of the open start that ended: its scores are the ones the editor shows. */
  private readonly editRun = computed<{ run: HistoryRun; n: number; total: number } | null>(() => {
    const runs = this.selectedGroup()?.runs ?? [];
    const ended = [...runs]
      .filter(run => isFinalRun(run.state))
      .sort((a, b) => (b.created_at ?? '').localeCompare(a.created_at ?? ''))[0];
    const position = [...runs]
      .sort((a, b) => (a.created_at ?? '').localeCompare(b.created_at ?? ''))
      .indexOf(ended);
    return ended ? { run: ended, n: position + 1, total: runs.length } : null;
  });

  /** One row per case and criterion of the last ended run: the teacher's score and the AI's. */
  readonly editRows = computed<ScoreEditRow[]>(() => {
    this.i18n.lang();
    const last = this.editRun();
    const metrics = last ? (this.runNumbers().get(last.run.id)?.metrics ?? []) : [];
    if (!last || !metrics.length) return [];
    const labels = this.criterionLabels(last.run);
    const caseOrder = this.caseOrder(last.run);
    return metrics
      .filter(metric => !!(metric.dimension ?? metric.subcriterion_id))
      .map(metric => {
        const key = metric.dimension ?? metric.subcriterion_id ?? '';
        return {
          key: `${metric.case_id}|${key}`,
          caseId: metric.case_id,
          caseLabel: this.i18n.t('calibrationFlow.cases.caseNumber', {
            n: caseOrder.indexOf(metric.case_id) + 1 || '?',
          }),
          dimension: key,
          criterion: labels.get(key) ?? this.i18n.t(UNNAMED_CRITERION),
          evaluator: metric.model_score,
          original: metric.human_score,
        };
      })
      .sort(
        (a, b) =>
          caseOrder.indexOf(a.caseId) - caseOrder.indexOf(b.caseId) ||
          a.criterion.localeCompare(b.criterion),
      );
  });

  readonly editPosition = computed(() => ({
    n: this.editRun()?.n ?? 1,
    total: this.editRun()?.total ?? 1,
  }));

  /** Whoever may write the test cases of the scope may modify the scores they hold. */
  readonly canEditScores = computed(() => this.scope.canWriteCases());

  /** Why "Modificar puntaje" is off while the person could use it, in words; empty if it is on. */
  readonly editNote = computed(() => {
    this.i18n.lang();
    const last = this.editRun();
    if (!last) return '';
    const numbers = this.runNumbers().get(last.run.id);
    if (numbers && !numbers.metrics.length) {
      return this.i18n.t('calibrationFlow.scoreEditor.needsCaseMetrics');
    }
    return this.hasNewerCases(last.run)
      ? this.i18n.t('calibrationFlow.scoreEditor.newerCases')
      : '';
  });

  /** Scores that were changed and not launched, or a draft in the editor. */
  readonly pendingEdits = computed(() => {
    if (this.editorDirty()) return true;
    const rows = this.editRows();
    // Without the rows (the numbers are reloading) whatever was accepted still counts.
    return rows.length
      ? acceptedChanges(rows, this.acceptedEdits()) > 0
      : Object.keys(this.acceptedEdits()).length > 0;
  });

  /** @returns whether the cases the run used were published again since (a launch would be a 409) */
  private hasNewerCases(run: HistoryRun): boolean {
    const items = this.scope.cases.value()?.items ?? [];
    const used = items.find(item => item.id === run.golden_set_version_id);
    return (
      !!used &&
      items.some(
        item =>
          item.family_id === used.family_id &&
          item.state === 'PUBLISHED' &&
          item.version > used.version,
      )
    );
  }

  /** A new accepted set of scores: whatever a failed launch left is about the old one. */
  acceptEdits(scores: Readonly<Record<string, number>>): void {
    this.acceptedEdits.set(scores);
    this.editsGroup = this.selectedGroupId() ?? null;
    this.savedCases = null;
    this.editsFailure.set(null);
  }

  /** Saves the changed scores as the next version of the test cases and launches them. */
  launchEdits(corrections: ScoreCorrection[]): void {
    const run = this.editRun()?.run;
    if (!this.canEditScores() || this.launchingEdits() || !run?.rubric_version_id) return;
    if (!run.golden_set_version_id || !corrections.length) return;
    const rubricId = run.rubric_version_id;
    const modelId = this.relaunchModel(run);
    if (!modelId) return;
    this.savedCases = null;
    this.runEdits(
      this.scope.publishCorrections(run.golden_set_version_id, corrections).pipe(
        switchMap(version => {
          this.savedCases = { version, rubricId, modelId };
          return this.startRun(rubricId, version.id, modelId);
        }),
      ),
    );
  }

  /** The test cases are saved already: only the launch is tried again. */
  retryEditsLaunch(): void {
    const saved = this.savedCases;
    if (!saved || this.launchingEdits() || !this.canEditScores()) return;
    this.runEdits(this.startRun(saved.rubricId, saved.version.id, saved.modelId));
  }

  private runEdits(request: Observable<{ id: string } | null>): void {
    this.launchingEdits.set(true);
    this.launching.set(true);
    this.editsFailure.set(null);
    request
      .pipe(
        finalize(() => {
          this.launchingEdits.set(false);
          this.launching.set(false);
        }),
      )
      .subscribe({
        next: run => {
          this.toast.success(this.i18n.t('calibrationFlow.scoreEditor.launched'));
          this.acceptedEdits.set({});
          this.savedCases = null;
          // The new version of the cases is offered first from now on.
          void this.scope.cases.reload();
          this.afterLaunch(run);
        },
        error: (failure: unknown) => this.editsFailure.set(this.editsFailureOf(failure)),
      });
  }

  /** @returns what to tell: nothing was saved, or the cases were saved and the launch failed */
  private editsFailureOf(failure: unknown): ScoreEditsFailure {
    const saved = this.savedCases;
    if (saved) {
      return {
        kind: 'launch',
        detail: this.launchFailureMessage(failure),
        version: saved.version.version,
      };
    }
    if (failure instanceof CorrectionDraftLeftError) {
      return { kind: 'publish', detail: this.i18n.t('calibrationFlow.scoreEditor.draftLeft') };
    }
    if (failure instanceof PublishUnconfirmedError) {
      return { kind: 'publish', detail: this.i18n.t('calibrationFlow.scoreEditor.unconfirmed') };
    }
    return {
      kind: 'publish',
      detail: userErrorMessage(
        failure,
        this.i18n,
        this.i18n.t('calibrationFlow.scoreEditor.publishGeneric'),
      ),
    };
  }

  // ---- Leaving with scores not launched ---------------------------------------------------

  readonly discardOpen = signal(false);
  private discardAnswer?: (discard: boolean) => void;

  /** @returns whether the person agrees to lose the scores they modified and did not launch */
  private askDiscard(): Promise<boolean> {
    return new Promise<boolean>(resolve => {
      this.discardAnswer?.(false);
      this.discardAnswer = resolve;
      this.discardOpen.set(true);
    });
  }

  answerDiscard(discard: boolean): void {
    this.discardOpen.set(false);
    this.discardAnswer?.(discard);
    this.discardAnswer = undefined;
  }

  /** Asked by the route guard before any navigation leaves the page. */
  canLeave(): boolean | Promise<boolean> {
    return this.pendingEdits() ? this.askDiscard() : true;
  }

  /** Closing or reloading the tab with scores not launched asks the browser first. */
  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.pendingEdits()) event.preventDefault();
  }

  // ---- Relaunch --------------------------------------------------------------------------

  /** Relaunching an old platform run changes the platform's profile: it asks first. */
  readonly relaunchOpen = signal(false);

  relaunchSelected(): void {
    const run = this.selected();
    if (!this.canLaunch() || !run?.rubric_version_id) return;
    if (!this.relaunchModel(run)) return;
    if (this.scope.capabilities.confirmRelaunch) this.relaunchOpen.set(true);
    else this.confirmRelaunch();
  }

  /**
   * @returns the model a relaunch uses: the one of the run, while it is still offered. Never
   *   another one in its place: when it cannot be known or is gone, it says why and returns null.
   */
  private relaunchModel(run: HistoryRun): string | null {
    const answer = relaunchModelOf(
      run.model_deployment_id,
      this.models.options(),
      this.models.failed(),
    );
    return 'id' in answer ? answer.id : this.refuseRelaunch(answer.refusal);
  }

  /** Tells why it was not relaunched; the person launches it from the form with the model chosen. */
  private refuseRelaunch(reason: RelaunchRefusal): null {
    const message = this.i18n.t(`calibrationFlow.history.relaunch${reason}`);
    this.launchError.set(message);
    this.toast.warning(message);
    return null;
  }

  /** The same rubric, cases and model of the run, never another model in its place. */
  confirmRelaunch(): void {
    const run = this.selected();
    if (!run?.rubric_version_id || !run.golden_set_version_id) return;
    const model = this.relaunchModel(run);
    if (model) this.launch(run.rubric_version_id, run.golden_set_version_id, model);
  }

  private rubricLabel(run: Pick<HistoryRun, 'rubric_version_id'>): string {
    const pack = this.scope.rubrics.value()?.items.find(item => item.id === run?.rubric_version_id);
    return pack
      ? `${pack.name} · v${pack.version}`
      : this.i18n.t('calibrationFlow.history.unknownRubric');
  }

  private date(value: string | undefined): string {
    if (!value || Number.isNaN(Date.parse(value))) return '—';
    return this.regionalFormat.dateTime(value);
  }

  /** @returns "1 punto" or "2,4 puntos", the singular picked from the rounded value */
  private points(value: number): string {
    const count = this.number(value);
    return this.i18n.t(`calibrationFlow.history.points.${count === '1' ? 'one' : 'many'}`, {
      count,
    });
  }

  private number(value: number): string {
    return new Intl.NumberFormat(this.i18n.locale(), { maximumFractionDigits: 1 }).format(value);
  }
}
