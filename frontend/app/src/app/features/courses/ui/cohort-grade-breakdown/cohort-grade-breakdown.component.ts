import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericDisclosure,
  GenericEmptyState,
  GenericIcon,
  GenericIconName,
  GenericItemIcon,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService, formatPlatformNumber } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { foldText } from '../../../../core/utils/fold-text';
import {
  myAttemptAction,
  MyAttemptAction,
} from '../../../challenges/data-access/my-attempts.models';
import {
  canAnnulAttempt,
  isDelivered,
} from '../../../challenges/data-access/submission-tracking.models';
import {
  AttemptCategory,
  CourseGradeAttempt,
  CourseGradeBreakdown,
  GRADE_SCALE_MAX,
  GradeAttemptStatus,
  GradeCellState,
  GradeClosureReason,
  GradeContentType,
  GradeVerdict,
  GradebookColumn,
} from '../../data-access/cohort-grades.models';
import {
  formatGradeScore,
  gradeCellState,
  orderedBreakdown,
} from '../../data-access/cohort-grades.view';
import type { AttemptAnnulmentTarget } from '../attempt-annulment-modal/attempt-annulment-modal.component';
import { CohortGradeBreakdownFiltersComponent } from '../cohort-grade-breakdown-filters/cohort-grade-breakdown-filters.component';

/** Load state of the breakdown, decided by the page that owns the request. */
export type BreakdownLoadState = 'loading' | 'error' | 'ready';

/** How an attempt score compares with the challenge threshold; the verdict stays in words. */
type AttemptScoreState = 'passed' | 'failed' | 'neutral';

/**
 * One attempt, already in words. Every datum has its own field so the template can lay the
 * metadata out as label/value pairs instead of a run-on line of dots.
 */
interface AttemptView {
  id: string;
  title: string;
  attemptNumber: number | null;
  category: AttemptCategory | null;
  categoryLabel: string;
  status: GradeAttemptStatus;
  statusLabel: string;
  score: number | null;
  scoreLabel: string | null;
  scoreState: AttemptScoreState;
  verdict: GradeVerdict | null;
  verdictLabel: string | null;
  submittedDate: string | null;
  durationLabel: string | null;
  late: boolean;
  closureReason: GradeClosureReason | null;
  closureLabel: string | null;
  counted: boolean;
  pendingManual: boolean;
  /** Whether the student delivered it: the teacher view answers 404 for an attempt in progress. */
  delivered: boolean;
  /** Whether the attempt is still open and the Motor can cancel it (not COMPLETED/FAILED). */
  open: boolean;
  action: MyAttemptAction | null;
}

/**
 * One challenge of the breakdown: the challenge header and the attempt that carries the grade,
 * with the rest of its history folded into a single compact disclosure.
 */
interface ChallengeView {
  id: string;
  title: string;
  icon: GenericIconName | null;
  /** Modality and whether the challenge is mandatory, in one line. */
  meta: string;
  /** Only the note the header does not state: this challenge's approval threshold. */
  thresholdLabel: string | null;
  /** State of the challenge in words, next to its counted score. */
  stateLabel: string;
  /** Badge tone of that state in the compact card: green passed, red failed. */
  stateTone: 'success' | 'danger' | 'gold' | 'primary' | 'neutral';
  scoreLabel: string | null;
  scoreState: AttemptScoreState;
  /** The attempt Motor counts (the newest one while nothing counts yet); never behind a click. */
  primary: AttemptView | null;
  /**
   * Whether the primary attempt repeats its number. The header already states the counted score,
   * so with no history to contrast against the echo only adds noise.
   */
  showPrimaryScore: boolean;
  /** The rest of the history, listed inside a compact disclosure. */
  previousAttempts: AttemptView[];
  practical: boolean;
  theoretical: boolean;
  attemptsRatioLabel: string | null;
  /** Whether the student has at least one attempt in it; the others are hidden by default. */
  hasAttempts: boolean;
  /** Modality of the challenge, when Motor or the roadmap knows it. */
  contentType: GradeContentType | null;
  /** What the card header states: not started, in progress, pending correction, passed or failed. */
  cellState: GradeCellState;
  /** How far the student got: not started, in progress, or finished whatever the result. */
  progress: 'notStarted' | 'inProgress' | 'finished';
  /** When the newest submitted attempt was handed in (ms), or null when none was. */
  latestSubmittedAt: number | null;
  xpLabel: string | null;
  coinsLabel: string | null;
}

/** Joins the meaningful parts of a line, e.g. the challenge meta, separated by a middle dot. */
function summaryLine(parts: (string | null)[]): string {
  return parts.filter((part): part is string => part !== null && part.length > 0).join(' · ');
}

/** When an attempt was handed in (ms), or null when it was not or the date is unreadable. */
function submissionTime(attempt: CourseGradeAttempt): number | null {
  const time = attempt.submittedAt ? Date.parse(attempt.submittedAt) : Number.NaN;
  return Number.isFinite(time) ? time : null;
}

/** The newest submission among the attempts of a challenge, or null when none was handed in. */
function latestSubmissionTime(attempts: CourseGradeAttempt[]): number | null {
  const times = attempts.map(submissionTime).filter((time): time is number => time !== null);
  return times.length ? Math.max(...times) : null;
}

/** Newest submission first; what was never handed in goes last, by attempt number. */
function newestSubmittedFirst(a: CourseGradeAttempt, b: CourseGradeAttempt): number {
  const first = submissionTime(a);
  const second = submissionTime(b);
  if (first !== null && second !== null && first !== second) {
    return second - first;
  }
  if (first === null && second !== null) {
    return 1;
  }
  if (first !== null && second === null) {
    return -1;
  }
  return (b.attemptNumber ?? -1) - (a.attemptNumber ?? -1);
}

/** Challenges with the newest submission first; the ones never handed in keep the roadmap order. */
function byLatestSubmission(a: ChallengeView, b: ChallengeView): number {
  const first = a.latestSubmittedAt;
  const second = b.latestSubmittedAt;
  if (first === second) {
    return 0;
  }
  if (first === null) {
    return 1;
  }
  if (second === null) {
    return -1;
  }
  return second - first;
}

/** Badge tone of the state a card states: green when passed, red when failed, softer for the rest. */
function stateTone(state: GradeCellState): ChallengeView['stateTone'] {
  switch (state) {
    case 'passed':
      return 'success';
    case 'failed':
      return 'danger';
    case 'pendingCorrection':
      return 'gold';
    case 'inProgress':
      return 'primary';
    default:
      return 'neutral';
  }
}

/** Smooth scrolling is motion the person may have asked their system to remove. */
/** Formats a numeric score on the 0-100 scale as e.g. "70 / 100". */
function formatScoreOutOfMax(score: number | null, locale: string, i18n: I18nPort): string | null {
  const formatted = formatGradeScore(score, locale);
  return formatted === null
    ? null
    : i18n.t('courses.grades.breakdown.scoreOutOf', {
        score: formatted,
        max: GRADE_SCALE_MAX,
      });
}

/** Formats duration elapsed in minutes or seconds to readable text. */
function formatAttemptDuration(
  durationMinutes: number | null | undefined,
  resolutionSeconds: number | null | undefined,
  i18n: I18nPort,
): string | null {
  const totalSeconds =
    resolutionSeconds ??
    (durationMinutes !== null && durationMinutes !== undefined ? durationMinutes * 60 : null);
  if (totalSeconds === null || totalSeconds < 0) {
    return null;
  }
  if (totalSeconds < 60) {
    return i18n.t('courses.grades.breakdown.durationFormat.underMinute');
  }
  const totalMinutes = Math.floor(totalSeconds / 60);
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  if (hours > 0) {
    return i18n.t('courses.grades.breakdown.durationFormat.hoursAndMinutes', { hours, minutes });
  }
  return i18n.t('courses.grades.breakdown.durationFormat.minutes', { count: totalMinutes });
}

function scrollBehavior(): ScrollBehavior {
  const reduced =
    typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
  return reduced ? 'auto' : 'smooth';
}

/**
 * How a student's final grade is made: the course outcome, then one card per challenge with the
 * attempt that counts in plain sight and the rest of the history one disclosure away.
 */
@Component({
  selector: 'app-cohort-grade-breakdown',
  standalone: true,
  imports: [
    CohortGradeBreakdownFiltersComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericDisclosure,
    GenericEmptyState,
    GenericIcon,
    GenericItemIcon,
    GenericSkeleton,
    NgTemplateOutlet,
    TPipe,
    RouterLink,
  ],
  templateUrl: './cohort-grade-breakdown.component.html',
  styleUrl: './cohort-grade-breakdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.compact]': 'compact()' },
})
export class CohortGradeBreakdownComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly state = input.required<BreakdownLoadState>();
  readonly breakdown = input<CourseGradeBreakdown | null>(null);
  /** Gradebook columns, to keep the challenges in roadmap order. */
  readonly columns = input<GradebookColumn[]>([]);
  readonly cohortId = input<string>();
  readonly studentView = input(false);
  /** Whether the session may enter the manual correction queue this breakdown links to. */
  readonly canCorrectTheory = input(false);

  private readonly permissions = inject(PermissionsService);
  /** The review of a practical delivery is the evidence screen: only who may read evidence gets the link. */
  protected readonly canReviewPractical = computed(() =>
    this.permissions.can('viewAttemptEvidence'),
  );
  /** Whether the session may cancel an open attempt for the student. */
  readonly canAnnulAttempts = input(false);
  /** Cards view of the gradebook: the breakdown keeps the same vertical list there. */
  readonly cards = input(false);
  /** Challenge requested by the route (a deep link), highlighted instead of collapsed. */
  readonly expandedChallengeId = input<string | null>(null);
  /** Course score banner; hidden when the page already shows it, e.g. inside a challenge drawer. */
  readonly showSummary = input(true);
  /**
   * Adds the search and filter bar. By default only the challenges with attempts are listed, since
   * Motor answers every challenge of the course; the rest stay one filter away.
   */
  readonly filterable = input(false);
  /**
   * Shows the summary like "Mis intentos" does: the grade with its star, the state as a badge, and
   * the XP and coins the student earned in the course.
   */
  readonly showRewards = input(false);
  /**
   * Lists the challenges, and the attempts inside each one, with the newest submission first. The
   * challenges that were never handed in follow in roadmap order.
   */
  readonly latestFirst = input(false);
  /**
   * Denser cards for a drawer: the notes of a challenge share one line and each attempt is a short
   * row. The data is the same except the category of a normal attempt, which says nothing new.
   */
  readonly compact = input(false);

  readonly retry = output<void>();
  /** The professor asked to cancel an open attempt; the page owns the request and its dialog. */
  readonly annulAttempt = output<AttemptAnnulmentTarget>();

  /** Placeholder rows of the loading state; they mirror the challenge cards to avoid a jump. */
  protected readonly loadingRows = [0, 1, 2];

  protected readonly finalLabel = computed<string | null>(() => {
    const breakdown = this.breakdown();
    return breakdown ? formatGradeScore(breakdown.finalScore, this.i18n.locale()) : null;
  });

  protected readonly isClosed = computed<boolean>(() => {
    const status = this.breakdown()?.status;
    return status === 'APPROVED' || status === 'FAILED';
  });

  protected readonly scoreState = computed<AttemptScoreState>(() => {
    const breakdown = this.breakdown();
    const score = breakdown?.finalScore ?? null;
    if (score === null || !breakdown) {
      return 'neutral';
    }
    return breakdown.status === 'APPROVED' ||
      (breakdown.status !== 'FAILED' && score >= breakdown.approvalThreshold)
      ? 'passed'
      : 'failed';
  });

  protected readonly policy = computed<string | null>(() => {
    this.i18n.lang();
    const breakdown = this.breakdown();
    return breakdown
      ? this.i18n.t('courses.grades.policy', {
          rule: this.i18n.t('courses.grades.rule.' + breakdown.rule),
          threshold: breakdown.approvalThreshold,
        })
      : null;
  });

  /**
   * What the student earned in the course: the XP and coins each counted attempt awarded, the same
   * rule Motor uses for the totals of the student's own history. It adds up every challenge of the
   * breakdown, so the filters of the list never change it.
   */
  protected readonly rewardTotals = computed(() => {
    const challenges = this.breakdown()?.challenges ?? [];
    return {
      xp: challenges.reduce((sum, challenge) => sum + (challenge.xpReward ?? challenge.xp ?? 0), 0),
      coins: challenges.reduce(
        (sum, challenge) => sum + (challenge.coinsReward ?? challenge.coins ?? 0),
        0,
      ),
    };
  });

  protected readonly totalXpLabel = computed(() =>
    formatPlatformNumber(this.rewardTotals().xp, '1.0-0', this.i18n.locale()),
  );

  protected readonly totalCoinsLabel = computed(() =>
    formatPlatformNumber(this.rewardTotals().coins, '1.0-2', this.i18n.locale()),
  );

  protected readonly challenges = computed<ChallengeView[]>(() => {
    this.i18n.lang();
    const breakdown = this.breakdown();
    if (!breakdown) {
      return [];
    }
    const locale = this.i18n.locale();
    const columnById = new Map(this.columns().map(column => [column.challengeId, column]));
    const latestFirst = this.latestFirst();
    const views: ChallengeView[] = orderedBreakdown(breakdown, this.columns()).map(challenge => {
      const column = columnById.get(challenge.challengeId);
      const contentType = challenge.contentType ?? column?.contentType ?? null;
      const practical = contentType === 'PRACTICAL';
      const theoretical = contentType === 'THEORETICAL';
      const state = gradeCellState(challenge);
      const typeLabel = contentType
        ? this.i18n.t('courses.grades.breakdown.type.' + contentType)
        : null;
      const kindLabel =
        challenge.mandatory === null
          ? null
          : this.i18n.t(
              challenge.mandatory
                ? 'courses.grades.breakdown.mandatory'
                : 'courses.grades.breakdown.optional',
            );
      const threshold = challenge.approvalThreshold ?? breakdown.approvalThreshold;
      const hasAllStartDates = challenge.attempts.every(
        attempt => attempt.startedAt && Number.isFinite(Date.parse(attempt.startedAt)),
      );
      const orderedAttempts = latestFirst
        ? [...challenge.attempts].sort(newestSubmittedFirst)
        : this.studentView()
          ? [...challenge.attempts].sort((a, b) => {
              if (hasAllStartDates) {
                return Date.parse(b.startedAt ?? '') - Date.parse(a.startedAt ?? '');
              }
              return (b.attemptNumber ?? -1) - (a.attemptNumber ?? -1);
            })
          : challenge.attempts;
      const attempts = orderedAttempts.map(attempt => ({
        ...this.attemptView(
          attempt,
          attempt.attemptId === challenge.countedAttemptId,
          locale,
          threshold,
        ),
        action: myAttemptAction({
          challengeId: challenge.challengeId,
          type: contentType,
          detail: attempt,
        }),
      }));
      // Motor names the attempt that counts; while none counts yet (pending, in progress) the
      // newest attempt is still the one the professor needs to see first.
      const countedIndex = attempts.findIndex(attempt => attempt.counted);
      const firstPassedIndex = attempts.reduce(
        (index, attempt, current) => (attempt.verdict === 'PASSED' ? current : index),
        -1,
      );
      const primaryIndex = this.studentView()
        ? firstPassedIndex >= 0
          ? firstPassedIndex
          : 0
        : countedIndex >= 0
          ? countedIndex
          : latestFirst
            ? 0
            : attempts.length - 1;
      const scoreState: AttemptScoreState =
        state === 'passed' ? 'passed' : state === 'failed' ? 'failed' : 'neutral';
      const scoreLabel = formatScoreOutOfMax(challenge.countedScore, locale, this.i18n);
      const extraAttempts = challenge.attempts.filter(
        attempt => attempt.category === 'RECOVERY' || attempt.category === 'LLM',
      ).length;
      const attemptsUsed = challenge.attemptsUsed ?? challenge.attempts.length - extraAttempts;
      const attemptsLeft = challenge.attemptsLeft ?? 0;
      const totalAttempts = attemptsUsed + attemptsLeft;
      const extraLabel = extraAttempts
        ? this.i18n.t(
            extraAttempts === 1
              ? 'courses.attempts.table.extraOne'
              : 'courses.attempts.table.extraMany',
            { count: extraAttempts },
          )
        : null;
      const attemptsRatioLabel =
        extraLabel && attemptsUsed === 0
          ? extraLabel
          : totalAttempts > 0
            ? this.i18n.t('courses.grades.breakdown.attemptsProgress', {
                used: attemptsUsed,
                total: totalAttempts,
              }) + (extraLabel ? ` · ${extraLabel}` : '')
            : null;
      const xpAmount = challenge.xpReward ?? challenge.xp ?? null;
      const coinsAmount = challenge.coinsReward ?? challenge.coins ?? null;
      const xpLabel =
        xpAmount !== null && xpAmount > 0
          ? this.i18n.t('courses.grades.breakdown.rewards.xp', { amount: xpAmount })
          : null;
      const coinsLabel =
        coinsAmount !== null && coinsAmount > 0
          ? this.i18n.t('courses.grades.breakdown.rewards.coins', { amount: coinsAmount })
          : null;
      const primary = attempts[primaryIndex] ?? null;
      const previousAttempts = attempts.filter((_, index) => index !== primaryIndex);
      return {
        id: challenge.challengeId,
        title: challenge.title?.trim() ?? challenge.challengeId,
        icon: practical ? 'swords' : theoretical ? 'book' : null,
        meta: summaryLine([typeLabel, kindLabel]),
        thresholdLabel:
          challenge.approvalThreshold === null
            ? null
            : this.i18n.t('courses.grades.breakdown.threshold', {
                threshold: challenge.approvalThreshold,
              }),
        stateLabel: this.i18n.t('courses.grades.cell.' + state),
        stateTone: stateTone(state),
        scoreLabel,
        scoreState,
        primary,
        // With attempts to contrast, the number belongs in the attempt too; alone, the header
        // already said it, and repeating it reads as two different grades.
        showPrimaryScore: primary !== null && primary.scoreLabel !== null,
        previousAttempts,
        practical,
        theoretical,
        attemptsRatioLabel,
        hasAttempts: challenge.attempts.length > 0 || (challenge.attemptsUsed ?? 0) > 0,
        contentType,
        cellState: state,
        progress:
          challenge.status === 'NOT_STARTED'
            ? 'notStarted'
            : challenge.status === 'IN_PROGRESS'
              ? 'inProgress'
              : 'finished',
        latestSubmittedAt: latestSubmissionTime(challenge.attempts),
        xpLabel,
        coinsLabel,
      };
    });
    return latestFirst ? [...views].sort(byLatestSubmission) : views;
  });

  /** Search text; it stays while the professor steps through students, so they can compare. */
  protected readonly search = signal('');
  /** Whether challenges without attempts are listed too. */
  protected readonly showUnattempted = signal(false);
  /** `PRACTICAL`, `THEORETICAL` or `''` for both. */
  protected readonly typeFilter = signal('');
  /** The state of the card header the professor wants to see, or `''` for any. */
  protected readonly resultFilter = signal('');
  /** How far the student got, or `''` for any. */
  protected readonly progressFilter = signal('');
  /** Whether anything but the default "only challenges with attempts" narrows the list. */
  protected readonly hasNarrowingFilter = computed(
    () =>
      this.search().trim().length > 0 ||
      Boolean(this.typeFilter() || this.resultFilter() || this.progressFilter()),
  );

  /**
   * The challenges the filters leave, or all of them when the breakdown is not filterable. The
   * request is never narrowed: Motor grades the whole scope, so a smaller one would change the
   * final grade. The challenge a deep link points at stays even without attempts.
   */
  protected readonly visibleChallenges = computed<ChallengeView[]>(() => {
    const all = this.challenges();
    if (!this.filterable()) {
      return all;
    }
    const query = foldText(this.search().trim());
    const type = this.typeFilter();
    const result = this.resultFilter();
    const progress = this.progressFilter();
    // Asking for the challenges that were not started is asking for the ones without attempts.
    const showUnattempted = this.showUnattempted() || progress === 'notStarted';
    const focused = this.expandedChallengeId();
    return all.filter(
      challenge =>
        (showUnattempted || challenge.hasAttempts || challenge.id === focused) &&
        (!query || foldText(challenge.title).includes(query)) &&
        (!type || challenge.contentType === type) &&
        (!result || challenge.cellState === result) &&
        (!progress || challenge.progress === progress),
    );
  });

  protected showUnattemptedChallenges(): void {
    this.showUnattempted.set(true);
  }

  protected clearFilters(): void {
    this.search.set('');
    this.showUnattempted.set(false);
    this.typeFilter.set('');
    this.resultFilter.set('');
    this.progressFilter.set('');
  }

  /**
   * Brings the challenge a deep link points at into view once its card exists, so coming back from
   * telemetry does not mean hunting for it in a long breakdown.
   */
  private readonly revealFocusedChallenge = effect(() => {
    const challengeId = this.expandedChallengeId();
    // The cards render with the breakdown, which arrives after the drawer opened.
    const rendered = this.challenges();
    if (!challengeId || !rendered.length) {
      return;
    }
    afterNextRender(() => this.scrollToChallenge(challengeId), { injector: this.injector });
  });

  /** Scrolls the card of `challengeId` into view; a card that is not there is not worth a jump. */
  private scrollToChallenge(challengeId: string): void {
    const card = Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>('[data-challenge-id]'),
    ).find(element => element.dataset['challengeId'] === challengeId);
    card?.scrollIntoView({ behavior: scrollBehavior(), block: 'nearest' });
  }

  private attemptView(
    attempt: CourseGradeAttempt,
    counted: boolean,
    locale: string,
    threshold: number,
  ): AttemptView {
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t('courses.grades.breakdown.' + key, params);
    const scoreLabel = formatScoreOutOfMax(attempt.score, locale, this.i18n);
    return {
      id: attempt.attemptId,
      title:
        attempt.attemptNumber === null
          ? t('attemptOther')
          : t('attempt', { number: attempt.attemptNumber }),
      attemptNumber: attempt.attemptNumber,
      category: attempt.category,
      categoryLabel: t('category.' + (attempt.category ?? 'NORMAL')),
      status: attempt.status,
      statusLabel: t('attemptStatus.' + attempt.status),
      score: attempt.score,
      scoreLabel,
      scoreState:
        attempt.score === null ? 'neutral' : attempt.score >= threshold ? 'passed' : 'failed',
      verdict: attempt.verdict,
      verdictLabel: attempt.verdict ? t('verdict.' + attempt.verdict) : null,
      submittedDate: this.formatSubmittedAt(attempt.submittedAt),
      durationLabel: formatAttemptDuration(
        attempt.durationMinutes,
        attempt.resolutionDurationSeconds,
        this.i18n,
      ),
      late: attempt.late === true,
      closureReason: attempt.closureReason,
      closureLabel: attempt.closureReason ? t('closure.' + attempt.closureReason) : null,
      counted,
      pendingManual: attempt.status === 'PENDING_MANUAL',
      delivered: isDelivered(attempt),
      open: canAnnulAttempt(attempt),
      action: null,
    };
  }

  /** Submission date and time of the attempt, in the platform format (SYS-02/03/04); null when unknown. */
  private formatSubmittedAt(submittedAt: string | null): string | null {
    if (!submittedAt || Number.isNaN(new Date(submittedAt).getTime())) {
      return null;
    }
    return this.regionalFormat.dateTime(submittedAt);
  }
}
