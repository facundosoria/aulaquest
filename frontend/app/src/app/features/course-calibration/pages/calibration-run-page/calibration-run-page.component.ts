import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationExtras, Router, RouterLink } from '@angular/router';
import { finalize, Observable } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericProgress,
  GenericSkeleton,
  Tone,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe, translateOr } from '../../../../core/i18n';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import {
  caseDimensionKeys,
  GoldenSetCase,
  isFinalRun,
  isNotFound,
  nextPollDelay,
  parseReferenceScore,
  runTone,
} from '../../data-access/calibration.models';
import {
  CalibrationCorrectionsService,
  CaseScoreCorrection,
  confirmationDifferences,
  CorrectionProblem,
  correctionProblem,
  derivedRunInfo,
  derivedRunQuery,
  modelScoresOf,
  ScoreCorrectionRun,
  ScoreDifference,
  unstableCaseIds,
} from '../../data-access/calibration-corrections-api';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  ChallengeCalibrationService,
  IdempotencyKeys,
  mayRetry,
  QUIET_WIRE,
} from '../../data-access/course-calibration-api';
import {
  ScoreChangeToConfirm,
  ScoreConfirmDialogComponent,
} from '../../ui/score-confirm-dialog/score-confirm-dialog.component';
import { ReviewDimension } from '../../ui/review-case-card/review-case-card.component';
import { RunCaseCardComponent } from '../../ui/run-case-card/run-case-card.component';

/** What the page keeps of one case the teacher is editing: whether its editor is open, and the text typed. */
interface CaseDraft {
  open: boolean;
  typed: Readonly<Record<string, string>>;
}

/** The notes of a run the teacher has not applied yet, per case. */
type RunDrafts = Readonly<Record<string, CaseDraft>>;

const NO_TYPED: Readonly<Record<string, string>> = {};

/** What is known of an approved run: whether it rules the course, a challenge, or nothing yet. */
type PassedStatus = 'platform' | 'active' | 'challenge' | 'pending' | 'unknown' | 'checking';

/**
 * Follow-up of one calibration run (`/courses/:cohortId/ai-consumption/calibration/runs/:runId`):
 * how far it got and how it ended, in plain words. A passed run is already the course's
 * calibration; one that did not pass says why (what the backend sent) and goes back to the review
 * of the draft it came from.
 *
 * Once a course run is finished it lists its cases, the unstable ones first, and fixes a score:
 * the teacher edits reference scores as many as needed, and "Aplicar cambios" sends them all in one
 * request (one derived run, all or nothing). Until then the edits live in this page, so a refresh
 * never replaces them. Accepting the model's scores (one case or all) and evaluating a case again
 * are one action each. Every action sends an Idempotency-Key for its intention: a double click
 * sends one request. A change of more than 20 points waits for the teacher's explicit confirmation
 * in a dialog before the batch is sent again.
 *
 * It follows the run until it finishes (every 3 s for a minute, then every 10 s).
 */
@Component({
  selector: 'app-calibration-run-page',
  imports: [
    BackLinkComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericProgress,
    GenericSkeleton,
    RouterLink,
    RunCaseCardComponent,
    ScoreConfirmDialogComponent,
    TPipe,
  ],
  templateUrl: './calibration-run-page.component.html',
  styleUrl: './calibration-run-page.component.css',
  host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationRunPageComponent implements LeaveConfirmable {
  private readonly facade = inject(CohortContextFacade);
  private readonly challengeApi = inject(ChallengeCalibrationService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly corrections = inject(CalibrationCorrectionsService);
  private readonly runsApi = inject(CourseCalibrationRunsService);
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  private readonly rubricsApi = inject(CourseRubricsService);
  private readonly challengesApi = inject(CourseChallengesCalibrationService);
  /** One key per correction: a retry after a lost answer replays it instead of repeating it. */
  private readonly keys = new IdempotencyKeys();
  private readonly calibration = inject(CALIBRATION_SCOPE, { optional: true });
  private readonly flow = this.calibration?.flow ?? null;

  /** Whose run it is; the admin's routes say `platform`. */
  readonly scope = input<'course' | 'platform'>('course');
  /** Route param. */
  readonly runId = input.required<string>();
  /** The draft this run came from (query param), to go back to its review. */
  readonly draft = input<string | undefined>(undefined);
  /** Query params of a derived run (see `derivedRunQuery`): the run it comes from... */
  readonly parent = input<string | undefined>(undefined);
  /** ...how many cases it evaluates with the model... */
  readonly reevaluating = input<string | undefined>(undefined);
  /** ...and whether a reference score is the model's own. */
  readonly noHumanRef = input<string | undefined>(undefined);

  readonly platform = computed(() => this.scope() === 'platform' && this.flow !== null);
  readonly courseId = computed(() => (this.platform() ? undefined : this.facade.cohort()?.id));
  readonly canWrite = computed(() => this.facade.canWrite());
  private readonly courseRun = this.challengeApi.runResource(() => {
    const courseId = this.courseId();
    return courseId ? { courseId, runId: this.runId() } : undefined;
  }, QUIET_WIRE);
  private readonly platformRun = this.flow?.run(() => (this.platform() ? this.runId() : undefined));
  /** The page shows a failed read of the run itself (the course's, or the platform's). */
  readonly run = {
    value: computed(() => (this.platform() ? this.platformRun?.value() : this.courseRun.value())),
    error: computed(() => (this.platform() ? this.platformRun?.error() : this.courseRun.error())),
    isLoading: computed(() =>
      this.platform() ? !!this.platformRun?.isLoading?.() : this.courseRun.isLoading(),
    ),
    reload: (): void =>
      void (this.platform() ? this.platformRun?.reload() : this.courseRun.reload()),
  };

  /** What the page knows of the run it comes from, when a correction created it. */
  readonly derived = computed(() =>
    derivedRunInfo({
      parent: this.parent(),
      reevaluating: this.reevaluating(),
      noHumanRef: this.noHumanRef(),
    }),
  );
  readonly parentLink = computed(() => {
    const parent = this.derived()?.parent;
    const courseId = this.courseId();
    return parent && courseId
      ? this.router.parseUrl(
          `/courses/${courseId}/ai-consumption/calibration/runs/${encodeURIComponent(parent)}${
            this.draft() ? `?draft=${encodeURIComponent(this.draft() ?? '')}` : ''
          }`,
        )
      : null;
  });

  readonly current = computed(() => this.run.value());
  readonly finished = computed(() => {
    const run = this.current();
    return !!run && isFinalRun(run.state);
  });
  readonly passed = computed(() => this.current()?.state === 'PASSED');
  /**
   * Where an approved course run stands. The run itself does not say whether it was activated, so
   * the page reads what the course (`/active-calibration`) and its challenges say about it.
   */
  private readonly activeCalibration = this.runsApi.activeResource(
    () => (this.passed() && !this.platform() ? this.courseId() : undefined),
    QUIET_WIRE,
  );
  private readonly challengeCalibrations = this.challengesApi.challengesResource(() =>
    this.passed() && !this.platform() ? this.courseId() : undefined,
  );
  private readonly challengeTitles = this.challengesApi.titlesResource(() =>
    this.passed() && !this.platform() ? this.courseId() : undefined,
  );

  /** The challenge this approved run governs on its own (not the course's calibration), if any. */
  readonly governedChallenge = computed(() =>
    this.challengeCalibrations
      .value()
      ?.challenges.find(
        item => item.calibration_run_id === this.runId() && item.governing !== 'INHERITS',
      ),
  );

  /** What the "approved" callout says: from the real state, never assumed. */
  readonly passedStatus = computed<PassedStatus>(() => {
    if (this.platform()) return 'platform';
    if (this.activeCalibration.value()?.calibration_run_id === this.runId()) return 'active';
    if (this.governedChallenge()) return 'challenge';
    if (this.activeCalibration.isLoading() || this.challengeCalibrations.isLoading()) {
      return 'checking';
    }
    // A course without an active calibration answers 404: that is "not active", not a failure.
    const activeError = this.activeCalibration.error();
    const unreadable =
      (!!activeError && !isNotFound(activeError)) || !!this.challengeCalibrations.error();
    return unreadable ? 'unknown' : 'pending';
  });
  /** The name of the challenge it governs, when Roadmap gives it. */
  readonly governedChallengeName = computed(() => {
    const id = this.governedChallenge()?.challenge_id;
    return (id ? this.challengeTitles.value()?.get(id) : undefined) ?? '';
  });

  /** A run that ended without becoming the calibration: it did not pass, failed, expired or stopped. */
  readonly notPassed = computed(() => this.finished() && !this.passed());

  /** Why it did not pass, as the backend says it: the technical detail or the verdict text. */
  readonly reason = computed(() => {
    const run = this.current();
    return (run?.failure_detail ?? run?.reason ?? '').trim();
  });

  readonly backHref = computed(() => {
    if (this.platform()) return this.calibration?.launchLink().join('/') ?? '/admin/llm/golden-set';
    const base = `/courses/${this.courseId() ?? ''}/ai-consumption/calibration`;
    return this.draft() ? `${base}/review/${this.draft()}` : base;
  });
  readonly backTree = computed(() => this.router.parseUrl(this.backHref()));

  /** How far the run got, from 0 to 100. */
  readonly progressValue = computed(() => {
    const run = this.current();
    if (!run) return 0;
    return run.progress ?? (run.state === 'PASSED' ? 100 : 0);
  });

  /** Corrections exist for the course's runs that ended with a verdict (the server says 409 otherwise). */
  readonly canCorrect = computed(() => {
    const state = this.current()?.state;
    return !this.platform() && (state === 'PASSED' || state === 'FAILED');
  });

  private readonly goldenSet = this.goldenSetsApi.detailResource(() => {
    const courseId = this.courseId();
    const versionId = this.current()?.golden_set_version_id;
    return courseId && versionId && this.canCorrect() ? { courseId, versionId } : undefined;
  }, QUIET_WIRE);
  private readonly rubric = this.rubricsApi.rubricResource(() => {
    const courseId = this.courseId();
    const versionId = this.current()?.rubric_version_id;
    return courseId && versionId && this.canCorrect() ? { courseId, versionId } : undefined;
  }, QUIET_WIRE);
  private readonly metrics = this.runsApi.metricsResource(() => {
    const courseId = this.courseId();
    return courseId && this.canCorrect() ? { courseId, runId: this.runId() } : undefined;
  }, QUIET_WIRE);

  /** The cases of the run could not be read: the page says so and offers to read them again. */
  readonly casesFailed = computed(
    () =>
      (!!this.goldenSet.error() && !this.goldenSet.value()) ||
      (!!this.metrics.error() && !this.metrics.value()),
  );
  readonly casesLoading = computed(
    () =>
      this.canCorrect() && !this.casesFailed() && !(this.goldenSet.value() && this.metrics.value()),
  );

  readonly dimensions = computed<ReviewDimension[]>(() => {
    const fromRubric = this.rubric.value()?.dimensions ?? [];
    if (fromRubric.length) {
      return fromRubric.map(item => ({
        key: item.key,
        name: item.label ?? item.criterion ?? item.key,
      }));
    }
    return caseDimensionKeys(this.goldenSet.value()).map(key => ({ key, name: key }));
  });

  /** Every case with the model's scores, the unstable ones first (they are what to look at). */
  readonly cases = computed(() => {
    const unstable = unstableCaseIds(this.metrics.value()?.metrics);
    const rows = [...(this.goldenSet.value()?.cases ?? [])]
      .sort((a, b) => a.order - b.order)
      .map((item: GoldenSetCase, index) => ({
        item,
        number: index + 1,
        unstable: unstable.has(item.id),
        model: modelScoresOf(this.metrics.value()?.metrics, item.id),
      }));
    return rows.sort((a, b) => Number(b.unstable) - Number(a.unstable) || a.number - b.number);
  });
  readonly unstableCount = computed(() => this.cases().filter(row => row.unstable).length);
  readonly anyEvaluated = computed(() =>
    this.cases().some(row => Object.keys(row.model).length > 0),
  );

  readonly busy = signal(false);
  readonly problem = signal<CorrectionProblem | null>(null);
  /** A change above 20 points waits here for the teacher's explicit yes (the dialog asks). */
  readonly pending = signal<{ differences: ScoreDifference[]; resend: () => void } | null>(null);
  readonly confirmLeave = signal(false);
  private leaveDecision?: Promise<boolean>;
  private leaveResolver?: (leave: boolean) => void;
  private leaveApproved = false;

  /**
   * The notes the teacher has not applied yet, per run and per case. The page keeps them, not the
   * cards: a refresh or a derived run never replaces what was typed.
   */
  private readonly drafts = signal<Readonly<Record<string, RunDrafts>>>({});
  /** The drafts of the run on screen. */
  readonly draftsOfRun = computed<RunDrafts>(() => this.drafts()[this.runId()] ?? {});

  /**
   * What would be applied: every case with a changed reference score (all its criteria, as the
   * server reads them), the number of changed scores, and how many typed scores are not valid.
   */
  readonly edits = computed(() => {
    const drafts = this.draftsOfRun();
    const changes: CaseScoreCorrection[] = [];
    let changed = 0;
    let invalid = 0;
    // The golden set's order, not the order on screen: the same edits always make the same body.
    const rows = [...this.cases()].sort((a, b) => a.item.order - b.item.order);
    for (const row of rows) {
      const draft = drafts[row.item.id];
      if (!draft) continue;
      const referenceScores: Record<string, number> = {};
      let caseChanged = 0;
      let caseInvalid = 0;
      for (const { key } of this.dimensions()) {
        const reference = row.item.reference_scores[key];
        const text = draft.typed[key];
        const value = text === undefined ? (reference ?? null) : parseReferenceScore(text);
        if (value === null) {
          caseInvalid++;
          continue;
        }
        referenceScores[key] = value;
        if (value !== reference) caseChanged++;
      }
      invalid += caseInvalid;
      if (caseInvalid === 0 && caseChanged > 0) {
        changes.push({ caseId: row.item.id, referenceScores });
        changed += caseChanged;
      }
    }
    return { changes, changed, invalid };
  });

  /** Route guard: unsent score corrections stay on this page until the teacher confirms leaving. */
  canLeave(
    _targetUrl?: string,
    _byHistory?: boolean,
    _extras?: NavigationExtras,
  ): boolean | Promise<boolean> {
    if ((this.edits().changed === 0 && this.edits().invalid === 0) || this.leaveApproved)
      return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.edits().changed > 0 || this.edits().invalid > 0) {
      event.preventDefault();
      event.returnValue = '';
    }
  }

  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    this.leaveApproved = leave;
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }
  /** "Aplicar cambios" is enabled only for a valid, non-empty set of changes that can be sent now. */
  readonly canApplyEdits = computed(
    () =>
      this.edits().changes.length > 0 &&
      this.edits().invalid === 0 &&
      !this.busy() &&
      this.canWrite() &&
      this.canCorrect(),
  );

  /**
   * The differences to confirm, numbered as the teacher sees the cases on the cards (from 1). The
   * server sends the case's position in the golden set, which starts at 0.
   */
  readonly pendingDifferences = computed<ScoreChangeToConfirm[]>(() => {
    const numbers = new Map(this.cases().map(row => [row.item.order, row.number]));
    return (this.pending()?.differences ?? []).map(difference => ({
      ...difference,
      number:
        difference.caseOrder === null
          ? null
          : (numbers.get(difference.caseOrder) ?? difference.caseOrder + 1),
    }));
  });

  reloadCases(): void {
    this.goldenSet.reload();
    this.metrics.reload();
    this.rubric.reload();
  }

  /** Whether the teacher has typed anything for the case (its editor, or notes not applied yet). */
  isEditing(caseId: string): boolean {
    return this.draftsOfRun()[caseId]?.open === true;
  }

  /** @returns the text typed for a case, as the fields show it (stable while nothing is typed) */
  typedOf(caseId: string): Readonly<Record<string, string>> {
    return this.draftsOfRun()[caseId]?.typed ?? NO_TYPED;
  }

  openEditor(caseId: string): void {
    this.updateDrafts(caseId, draft => ({ open: true, typed: draft?.typed ?? NO_TYPED }));
  }

  /** Closes the editor of a case and forgets what was typed in it. */
  cancelEditor(caseId: string): void {
    this.updateDrafts(caseId, () => null);
  }

  typeScore(caseId: string, key: string, value: string): void {
    this.updateDrafts(caseId, draft => ({
      open: true,
      typed: { ...(draft?.typed ?? NO_TYPED), [key]: value },
    }));
  }

  /** Forgets every note of the run on screen that was not applied. */
  discardEdits(): void {
    const runId = this.runId();
    this.drafts.update(all => {
      const { [runId]: _gone, ...rest } = all;
      return rest;
    });
  }

  /** Sends every changed note in one request: all or nothing, one derived run. */
  applyEdits(): void {
    const { changes } = this.edits();
    if (!this.canApplyEdits() || changes.length === 0) return;
    const runId = this.runId();
    this.apply(
      `batch|${JSON.stringify(changes)}`,
      (courseId, confirm, key) =>
        this.corrections.correctReferenceScoresBatch(courseId, runId, changes, confirm, key),
      { onApplied: () => this.dropDrafts(runId) },
    );
  }

  acceptCase(caseId: string): void {
    this.apply(`accept|${caseId}`, (courseId, confirm, key) =>
      this.corrections.acceptCaseModelScores(courseId, this.runId(), caseId, confirm, key),
    );
  }

  acceptAll(): void {
    this.apply('accept-all', (courseId, confirm, key) =>
      this.corrections.acceptAllModelScores(courseId, this.runId(), confirm, key),
    );
  }

  retryCase(caseId: string): void {
    this.apply(`retry|${caseId}`, (courseId, _confirm, key) =>
      this.corrections.retryCase(courseId, this.runId(), caseId, key),
    );
  }

  reVerdict(): void {
    this.apply('re-verdict', (courseId, _confirm, key) =>
      this.corrections.reVerdict(courseId, this.runId(), key),
    );
  }

  /** The teacher saw the differences and confirmed them: the same batch goes out with confirm. */
  confirmPending(): void {
    const pending = this.pending();
    this.pending.set(null);
    pending?.resend();
  }

  /** Closing the dialog keeps every edit: only the confirmation is dropped. */
  cancelPending(): void {
    this.pending.set(null);
  }

  /**
   * Sends one correction and follows the derived run it creates. A 409 that asks to confirm keeps
   * the same request for the yes (the edits stay in the page); any other failure is said in words
   * and nothing is repeated on its own. The key is the one of the intention (see `IdempotencyKeys`).
   */
  private apply(
    intent: string,
    send: (courseId: string, confirm: boolean, key: string) => Observable<ScoreCorrectionRun>,
    options: { confirm?: boolean; onApplied?: () => void } = {},
  ): void {
    const courseId = this.courseId();
    if (!courseId || this.busy() || !this.canWrite() || !this.canCorrect()) return;
    const confirm = options.confirm ?? false;
    const runId = this.runId();
    this.busy.set(true);
    this.problem.set(null);
    this.pending.set(null);
    this.keys
      .send(`${runId}|${intent}|${confirm}`, key => send(courseId, confirm, key))
      .pipe(
        finalize(() => this.busy.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: derived => {
          options.onApplied?.();
          this.followDerived(courseId, derived);
        },
        error: (failure: unknown) => {
          const differences = confirmationDifferences(failure);
          if (differences) {
            this.pending.set({
              differences,
              resend: () => this.apply(intent, send, { ...options, confirm: true }),
            });
            return;
          }
          this.problem.set(correctionProblem(failure));
        },
      });
  }

  private followDerived(courseId: string, derived: ScoreCorrectionRun): void {
    void this.router.navigate(
      ['/courses', courseId, 'ai-consumption', 'calibration', 'runs', derived.run_id],
      { queryParams: derivedRunQuery(derived, this.draft()) },
    );
  }

  private updateDrafts(
    caseId: string,
    change: (draft: CaseDraft | undefined) => CaseDraft | null,
  ): void {
    const runId = this.runId();
    this.drafts.update(all => {
      const run = { ...(all[runId] ?? {}) };
      const next = change(run[caseId]);
      if (next) run[caseId] = next;
      else delete run[caseId];
      return { ...all, [runId]: run };
    });
  }

  private dropDrafts(runId: string): void {
    this.drafts.update(all => {
      const { [runId]: _applied, ...rest } = all;
      return rest;
    });
  }

  /** When the page started following the run, to slow the polling down. */
  private pollingSince = 0;

  constructor() {
    // An approved run (also one derived from a correction) may have just become the course's
    // calibration: the shared scope reads it again so the hub never keeps showing "inactive".
    effect(() => {
      if (this.passed() && !this.platform()) untracked(() => this.calibration?.reloadState());
    });
    // The follow-up of another run (a derived one) starts from a clean page.
    effect(() => {
      this.runId();
      untracked(() => {
        this.busy.set(false);
        this.problem.set(null);
        this.pending.set(null);
      });
    });
    effect(onCleanup => {
      const run = this.current();
      if (!run || isFinalRun(run.state)) {
        this.pollingSince = 0;
        return;
      }
      // A failure that asking again will not fix (a 403 or a 404) stops polling.
      const failure = this.run.error();
      if (this.run.isLoading() || (failure && !mayRetry(failure))) return;
      if (this.pollingSince === 0) this.pollingSince = Date.now();
      const timer = setTimeout(
        () => this.run.reload(),
        nextPollDelay(Date.now() - this.pollingSince),
      );
      onCleanup(() => clearTimeout(timer));
    });
  }

  /** @returns the run's state with text, never color alone */
  stateText(): string {
    const run = this.current();
    if (!run) return '';
    return run.state === 'RUNNING'
      ? this.i18n.t('calibrationFlow.run.running', { progress: run.progress ?? 0 })
      : translateOr(this.i18n, `calibrationFlow.run.state.${run.state}`, 'common.unknownValue');
  }

  stateTone(): Tone {
    const run = this.current();
    return run ? runTone(run.state) : 'neutral';
  }

  /** @param value an ISO instant @returns it with the configured regional format, or a dash */
  date(value: string | undefined): string {
    return value ? this.regionalFormat.dateTime(value) : '—';
  }
}
