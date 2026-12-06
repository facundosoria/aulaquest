import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, Injector, computed, inject, signal } from '@angular/core';
import { NavigationStart, Router } from '@angular/router';
import {
  EMPTY,
  Observable,
  Subscription,
  catchError,
  defer,
  finalize,
  forkJoin,
  map,
  of,
  retry,
  switchMap,
  tap,
  throwError,
  timeout,
  timer,
} from 'rxjs';

import { RegionalFormatService } from '../../../../core/format';
import { HttpGenericService } from '../../../../core/http';
import { ApiResponse } from '../../../../core/models/api-response.model';
import {
  MAX_RETRY_AFTER_SECONDS,
  SILENT_AUTH_CHECK,
  SKIP_ERROR_TOAST,
} from '../../../../core/interceptors/auth.interceptor';
import { AuthService } from '../../../../core/auth/auth.service';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';
import { I18nPort } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import {
  LateAttempt,
  PracticalLaunchHandoff,
} from '../../../challenges/practical-challenges/data-access/practical-launch-handoff';
import {
  StartAttemptRequest,
  StartAttemptResponse,
} from '../../../challenges/types/challenge-response';
import {
  AttemptKind,
  attemptKindOf,
  ChallengeEligibility,
  GateReason,
  OpenAttemptCommand,
} from './challenge-attempt.models';
import { readAttemptItems, saveAttemptItems } from '../../../accounting/data-access/attempt-items';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import type { CourseBalance } from '../../../accounting/data-access/accounting.models';
import {
  ChallengeEntryItemsService,
  EntryItem,
  EntryRow,
  entryRowOf,
} from './challenge-entry-items.service';

/** An attempt waiting for the student to confirm entering with the items it would reserve. */
export interface EntryConfirmation {
  command: OpenAttemptCommand;
  /** The items the challenge would reserve; null when the inventory could not be read. */
  items: EntryItem[] | null;
  /** Equipped items the challenge's rules leave out: they stay equipped and are not spent. */
  blocked: EntryItem[];
  /** Equipped items in a row the challenge does not use, which would go in from its row. */
  otherRow?: EntryItem[];
  /** Row of the backpack the challenge takes items from, where the inventory places new ones. */
  row?: EntryRow;
  /** Whether the challenge takes some item at all; absent or true when it cannot be told. */
  acceptsItems?: boolean;
  /** Whether the lists follow the Motor item policy exactly; absent or false when approximated. */
  exact?: boolean;
}

/** Business code of the Practical preflight when the student has no Git identity for the provider. */
const STUDENT_GIT_NOT_CONFIGURED = 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED';
/** The Motor refuses a theoretical challenge to a student outside its audience (403). */
const CHALLENGE_NOT_AVAILABLE_FOR_STUDENT = 'CHALLENGE_NOT_AVAILABLE_FOR_STUDENT';

/** Display names of the Git providers we know; an unknown value is never shown as sent. */
const GIT_PROVIDER_LABELS: Readonly<Record<string, string>> = {
  github: 'GitHub',
  gitlab: 'GitLab',
  gitbucket: 'GitBucket',
  gitea: 'Gitea',
};

function gitProviderLabel(provider: unknown): string {
  const key = typeof provider === 'string' ? provider.trim().toLowerCase() : '';
  return Object.hasOwn(GIT_PROVIDER_LABELS, key) ? GIT_PROVIDER_LABELS[key] : 'Git';
}

const GATE_REASONS: ReadonlySet<string> = new Set<GateReason>([
  'not_enrolled',
  'course_archived',
  'content_not_read',
  'prerequisite_pending',
  'unit_prerequisite_pending',
  'no_lives',
  'lives_available',
  'group_restricted',
  'date_restricted',
  'origin_unavailable',
  'challenge_unavailable',
  'challenge_not_published',
  'unknown',
]);

/**
 * Longest wait for the gate pre-check. For a regular attempt it is a courtesy (the Motor
 * re-evaluates the gate when the attempt is created), so a slow answer must not hold the
 * attempt back: past this the attempt is requested anyway, typed from the node's lives
 * policy. A recovery (`LIVES`) node is the exception: it cannot decide whether to open
 * without the gate, so a timeout stops the opening instead of guessing.
 */
export const GATE_PRECHECK_TIMEOUT_MS = 3000;

/**
 * Longest the opening of a practical attempt keeps asking again after a 503. The Practical service
 * answers 503 while it still prepares the attempt's repository, and the backend dedupes the
 * request by (student, node), so asking again returns the attempt it already started, which is
 * what the student would do by hand. The client sends no attempt id or Idempotency-Key.
 */
export const MAX_AUTO_RETRY_WINDOW_MS = 60_000;

/** Wait before asking again when the 503 names no usable `Retry-After`. */
export const AUTO_RETRY_INTERVAL_MS = 3000;

/** The wait a 503 asks for (`Retry-After` header, or the contract body), or the fixed interval. */
function autoRetryDelayMs(error: unknown): number {
  const raw =
    error instanceof ApiError
      ? error.problem.retryAfterSeconds
      : error instanceof HttpErrorResponse
        ? error.headers.get('Retry-After')
        : null;
  const seconds = raw === null || raw === undefined || raw === '' ? Number.NaN : Number(raw);
  return Number.isFinite(seconds) && seconds > 0 && seconds <= MAX_RETRY_AFTER_SECONDS
    ? seconds * 1000
    : AUTO_RETRY_INTERVAL_MS;
}

/** Gate decision as it arrives after the wire/snake_case conversion; `reason` may be unknown. */
interface GateDecision {
  eligible: boolean;
  reason: string | null;
  challengeId: string | null;
  attemptType: AttemptKind;
  aiAllowed: boolean | null;
  customParameters?: { allowedRetries?: number | null } | null;
}

/** Closes the backend's `GateReason` vocabulary, mapping anything unknown to `unknown`. */
function toGateReason(raw: string | null | undefined): GateReason | null {
  if (!raw) return null;
  return GATE_REASONS.has(raw) ? (raw as GateReason) : 'unknown';
}

/**
 * Whether Accounting refused to reserve the life the attempt stakes. A node opens without free
 * lives while its next attempt stakes none (Roadmap #438); when it does stake one, the Motor
 * answers `409 accounting-reservation-rejected` with Accounting's `INSUFFICIENT_LIVES`.
 */
function isInsufficientLives(error: ApiError): boolean {
  return (
    error.slug === 'accounting-reservation-rejected' &&
    error.problem.reason === 'INSUFFICIENT_LIVES'
  );
}

/**
 * Whether the Motor refused a new attempt because one of this challenge is still being corrected
 * (`409 active-attempt-exists`, code `ENGINE_ACTIVE_ATTEMPT_EXISTS`: a SUBMITTED, EVALUATING or
 * PENDING_MANUAL attempt of the same challenge and type). Waiting for the correction is the only
 * way out, so neither a retry nor another challenge of the node can help.
 */
function isActiveAttemptConflict(error: ApiError): boolean {
  return (
    error.slug === 'active-attempt-exists' || error.problem.code === 'ENGINE_ACTIVE_ATTEMPT_EXISTS'
  );
}

/**
 * Whether a refusal is about the student or the request rather than about the challenge the gate
 * named: the session, a permission, the request rate or its values, no free life, a running
 * cooldown, an attempt still being corrected, or the gate itself. Another challenge of the node
 * does not change any of them, so retrying with it only adds a second refusal or opens an attempt
 * the student did not choose.
 */
function refusesTheStudent(error: unknown): boolean {
  if (!(error instanceof ApiError)) return false;
  const status = error.problem.status;
  return (
    status === 400 ||
    status === 401 ||
    status === 403 ||
    status === 422 ||
    status === 429 ||
    isActiveAttemptConflict(error) ||
    isInsufficientLives(error) ||
    error.slug === 'attempt-cooldown-active' ||
    error.slug === 'student-not-eligible'
  );
}

/** Whether a second click names the very node whose attempt is still being created. */
function isSameAttempt(open: OpenAttemptCommand, again: OpenAttemptCommand): boolean {
  return (
    open.courseId === again.courseId &&
    open.nodeId === again.nodeId &&
    open.challengeId === again.challengeId &&
    open.nodeType === again.nodeType
  );
}

/** Refusals about the challenge itself: opening it again right away cannot succeed. */
const CHALLENGE_NOT_STARTABLE = new Set(['preparing', 'draft', 'archived', 'notOpenYet']);

/**
 * When the Motor says the next attempt opens after a cooldown (`params.availableAt`, ISO-8601), or
 * null when it does not say or the instant cannot be read.
 */
function cooldownEnd(error: ApiError): string | null {
  const availableAt = error.problem.params?.['availableAt'];
  return typeof availableAt === 'string' && !Number.isNaN(Date.parse(availableAt))
    ? availableAt
    : null;
}

/** Which of our messages describes a Motor refusal that is not a gate reason. */
function failureKey(
  error: ApiError,
):
  | 'exhausted'
  | 'activeAttempt'
  | 'insufficientLives'
  | 'cooldown'
  | 'unavailable'
  | 'generic'
  | 'session'
  | 'forbidden'
  | 'limited'
  | 'validation'
  | 'missing'
  | 'contentPending'
  | 'preparing'
  | 'draft'
  | 'archived'
  | 'notOpenYet'
  | 'courseGitNotConfigured' {
  if (error.slug === 'attempts-exhausted') return 'exhausted';
  if (isActiveAttemptConflict(error)) return 'activeAttempt';
  if (isInsufficientLives(error)) return 'insufficientLives';
  if (error.slug === 'attempt-cooldown-active') return 'cooldown';
  if (error.problem.code === 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED') return 'courseGitNotConfigured';
  // A challenge whose content the teacher has not confirmed yet: the Motor refuses the attempt
  // with 409 until it is. Retrying does not help, so the copy says who has to act.
  if (
    error.slug === 'refactoring-baseline-not-ready' ||
    error.slug === 'bug-fix-baseline-not-ready' ||
    error.slug === 'theoretical-content-not-ready' ||
    error.slug === 'practical-content-not-ready'
  ) {
    return 'contentPending';
  }
  if (error.problem.code === 'ENGINE_CHALLENGE_NOT_OPEN_YET') return 'notOpenYet';
  // A challenge that is not published: `params.challengeStatus` says whether it is still a draft or
  // was archived. Without it the copy must not promise that waiting helps (it never does for a draft).
  if (error.problem.code === 'ENGINE_CHALLENGE_UNAVAILABLE') {
    const status = error.problem.params?.['challengeStatus'];
    if (status === 'DRAFT') return 'draft';
    if (status === 'ARCHIVED') return 'archived';
    return 'preparing';
  }
  if (error.problem.status === 401) return 'session';
  if (error.problem.status === 403) return 'forbidden';
  if (error.problem.status === 429) return 'limited';
  if (error.problem.status === 400 || error.problem.status === 422) return 'validation';
  if (error.problem.status === 404) return 'missing';
  if (error.problem.status >= 500) return 'unavailable';
  if (error.slug === 'service-unavailable' || error.problem.status === 503) return 'unavailable';
  return 'generic';
}

/**
 * Single way in which the roadmap opens a Motor challenge. It unifies what used to be the
 * `HexWorldPageComponent.startChallengeAttempt` flow so every entry point (HU-48 T7) shares it:
 *
 * 1. asks the gate, with the student's session (HU-48), whether the student can start the node,
 *    showing its `reason` when blocked and never calling the Motor then;
 * 2. only when eligible, creates the attempt on the Motor with the snake_case body the backend
 *    expects (`{ course_id, node_id, attempt_type }`, `attempt_type` derived from the node's
 *    lives policy: by the gate when it answers, by the command's `livesPolicy` when it cannot be
 *    consulted) and moves to the attempt route in the same tab.
 *
 * The Motor takes several seconds to answer, so a practical node moves to the launch screen on the
 * click itself (`launch/:desafioId`, in its `preparing` state), in parallel with the gate
 * pre-check, and the attempt route replaces it when the attempt id arrives. A node the gate
 * refuses leaves that screen with the reason; a Motor refusal is shown there, with a retry.
 * Leaving the screen never drops the request: the attempt may already exist in the Motor (and
 * have consumed a life), so when it arrives late the student is told and can open it
 * ({@link PracticalLaunchHandoff.lateAttempt}). The same goes for an attempt whose navigation the
 * router refuses or fails: it is handed over (and the pairing-code request armed) only once the
 * navigation is confirmed, otherwise the late notice keeps it.
 *
 * The student comes from the existing session (`AuthService`), never from a parameter; the gate
 * reads it from the token.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeAttemptService {
  private readonly i18n = inject(I18nPort);
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);
  private readonly handoff = inject(PracticalLaunchHandoff);
  private readonly entryItems = inject(ChallengeEntryItemsService);

  private readonly _opening = signal(false);
  /** True while the gate + attempt round-trip is in flight, so a double click opens one attempt. */
  readonly opening = this._opening.asReadonly();
  /** True while the equipped items are read, before the attempt is asked for. */
  private readonly _checkingEntry = signal(false);
  /**
   * The read in flight. The screen that asked must not ask again while it runs: a second
   * command would never be the one the answer names ({@link entryConfirmation}), and the
   * question would belong to no screen.
   */
  readonly checkingEntry = this._checkingEntry.asReadonly();
  /**
   * The read of the items and of an open attempt, while it is in flight. The screen that asked can
   * be left before it answers: {@link cancelEntry} drops it then, so nothing opens behind the
   * student's back.
   */
  private entryCheck: Subscription | undefined;
  private readonly _entryConfirmation = signal<EntryConfirmation | null>(null);
  /** Entry being checked or asked about, so only the screen that asked can drop it. */
  private entryCommand: OpenAttemptCommand | undefined;
  /**
   * The attempt waiting for the student to confirm entering with its items; the screen that
   * opened it shows the question and answers with {@link confirmEntry} or {@link cancelEntry}.
   */
  readonly entryConfirmation = this._entryConfirmation.asReadonly();
  /** The items the open question names: none while nothing is asked, null if they could not be read. */
  readonly entryConfirmationItems = computed(() => {
    const pending = this._entryConfirmation();
    return pending ? pending.items : [];
  });
  /** The equipped items the open question marks as blocked by the challenge. */
  readonly entryConfirmationBlocked = computed(() => this._entryConfirmation()?.blocked ?? []);
  /**
   * True once the student left the preparing screen: the attempt is then announced, not opened.
   * A signal so the controls can tell a request they may re-enter from one they must not repeat.
   */
  private readonly _detached = signal(false);
  /**
   * The challenge the Motor refused to this student as outside its audience. The screen that opened
   * it says so; the service stays silent, so the refusal is told once.
   */
  private readonly _notAvailable = signal<{ challengeId: string } | null>(null);
  readonly notAvailableFor = this._notAvailable.asReadonly();

  /**
   * Forgets a refusal told earlier. The service lives for the whole session, so a screen that
   * shows the refusal clears it on entry: the audience may have changed since.
   */
  clearNotAvailable(): void {
    this._notAvailable.set(null);
  }
  /** Node and student of the round-trip in flight, mirrored from `pending` for the controls. */
  private readonly pendingTarget = signal<{ nodeId: string; studentId: string } | null>(null);
  /** What was sent to the Motor, so a retry repeats exactly that and skips the gate. */
  private request:
    | { challengeId: string; payload: StartAttemptRequest; entryItems: readonly EntryItem[] }
    | undefined;
  /**
   * The round-trip in flight and the screen it belongs to, so a student who comes back and clicks
   * again re-attaches to it instead of losing the click (and without a second Motor creation).
   */
  private pending:
    { command: OpenAttemptCommand; studentId: string; challengeId: string } | undefined;
  /**
   * The navigation back to the preparing screen, while it is unresolved. The student is only
   * considered back once it resolves true: until then the attempt stays a late notice, so a
   * refused navigation can never open the attempt behind their back.
   */
  private reattaching: Promise<boolean> | null = null;
  private departure: Subscription | undefined;

  /**
   * Whether the current student may click the node again to return to the attempt that is still
   * being created for it: they left the preparing screen, and the request in flight is theirs and
   * names this very node. The click then re-attaches ({@link open}) without a second Motor call.
   * @param nodeId node whose control asks
   */
  canReattach(nodeId: string): boolean {
    const target = this.pendingTarget();
    return (
      this._opening() &&
      this._detached() &&
      target !== null &&
      target.nodeId === nodeId &&
      target.studentId === this.auth.currentUser()?.id
    );
  }

  /**
   * Whether the control of a node must stay disabled: a round-trip is in flight and clicking
   * would neither be the one that started it nor re-enter it (a different node, another student,
   * or the preparing screen is still showing it). Controls bind this, not {@link opening}, so the
   * student can come back to the node whose attempt is being created.
   * @param nodeId node whose control asks
   */
  isLocked(nodeId: string): boolean {
    return (
      this._checkingEntry() ||
      this._entryConfirmation() !== null ||
      (this._opening() && !this.canReattach(nodeId))
    );
  }

  /**
   * Opens (or resumes) the Motor attempt of a node, pre-checked by the gate. The student is asked
   * first ({@link entryConfirmation}), naming the equipped items the challenge would reserve: the
   * Motor reserves them on creation and they are spent by the result, so nothing is created, and
   * no item put in play, until the student confirms. An attempt already open is resumed without
   * asking: the Motor keeps the items it reserved the first time.
   */
  open(command: OpenAttemptCommand): void {
    this._notAvailable.set(null);
    if (this._opening() || this.reattaching) {
      if (this._detached()) this.reattach(command);
      return;
    }
    if (this._checkingEntry() || this._entryConfirmation()) return;
    const studentId = this.auth.currentUser()?.id;
    if (!studentId) {
      this.toast.error(this.i18n.t('attemptGate.sessionRequired'));
      return;
    }
    this._checkingEntry.set(true);
    this.entryCommand = command;
    // The gate is asked next to the items: a student it refuses is told so, not asked first
    // whether to enter with their items only to be refused after confirming.
    this.entryCheck = forkJoin({
      gate: this.evaluateGate(command.courseId, command.nodeId),
      entry: this.entryItems.forChallenge(command.courseId, command.challengeId, command.nodeType, {
        nodeId: command.nodeId,
        exam: command.isExam === true,
        nodeEffects: command.allowedItemEffects,
        itemsAllowed: command.itemsAllowed,
      }),
      resuming: this.entryItems.hasOpenAttempt(command.courseId, command.challengeId),
    })
      .pipe(
        finalize(() => {
          this._checkingEntry.set(false);
          this.entryCheck = undefined;
        }),
      )
      .subscribe(({ gate, entry, resuming }) => {
        // A refusal already known is said first, even for an attempt to resume: opening the
        // preparing screen only to leave it at once would just flash it.
        if (this.refusedBeforeAsking(command, gate)) {
          this.entryCommand = undefined;
        } else if (resuming) {
          this.entryCommand = undefined;
          // Nothing was asked in between: the gate's answer is still the one to follow.
          this.begin(command, studentId, [], { eligibility: gate });
        } else
          this._entryConfirmation.set({
            command,
            items: entry?.items ?? null,
            blocked: entry?.blocked ?? [],
            otherRow: entry?.otherRow ?? [],
            row: entryRowOf(command.nodeType),
            acceptsItems: entry?.acceptsItems ?? true,
            exact: entry?.exact ?? false,
          });
      });
  }

  /** The student agreed to enter with the items: the attempt is asked for now. */
  confirmEntry(): void {
    this.answerEntry(false);
  }

  /**
   * The student declined the items but still enters: the attempt is asked for now without them,
   * so nothing is equipped or reserved. Same path as {@link confirmEntry}, with no items.
   * @param command when given, only that entry is answered: another screen's question stays
   */
  enterWithoutItems(command?: OpenAttemptCommand): void {
    this.answerEntry(true, command);
  }

  /**
   * Closes the entry question and asks for the attempt.
   * @param withoutItems whether the student declined the items: nothing is equipped or reserved
   * @param command when given, only that entry is answered
   */
  private answerEntry(withoutItems: boolean, command?: OpenAttemptCommand): void {
    const pending = this._entryConfirmation();
    if (!pending || (command && command !== pending.command)) return;
    this._entryConfirmation.set(null);
    this.entryCommand = undefined;
    const studentId = this.auth.currentUser()?.id;
    if (!studentId) {
      this.toast.error(this.i18n.t('attemptGate.sessionRequired'));
      return;
    }
    if (withoutItems) {
      this.begin(pending.command, studentId, [], undefined, true);
    } else {
      this.begin(pending.command, studentId, pending.items ?? []);
    }
  }

  /**
   * The student did not want to enter with the items, or left the screen that asked: nothing is
   * asked for and nothing reserved. A read still in flight is dropped too, so its answer neither
   * opens an attempt nor shows the question on a screen that is gone.
   * @param command when given, only that entry is dropped: a screen that goes away does not cancel
   *   the question another screen asked
   */
  cancelEntry(command?: OpenAttemptCommand): void {
    if (command && command !== this.entryCommand) return;
    this.entryCheck?.unsubscribe();
    this.entryCommand = undefined;
    this._entryConfirmation.set(null);
  }

  /**
   * Whether the gate, read before the entry question, already refuses the attempt: it is said the
   * way {@link begin} says it, and nothing is asked. A gate that could not be read refuses only a
   * recovery node, which is offered just without free lives.
   * @param command the attempt the student asked for
   * @param gate the gate's answer, null when it could not be read
   */
  private refusedBeforeAsking(
    command: OpenAttemptCommand,
    gate: ChallengeEligibility | null,
  ): boolean {
    if (gate && !gate.eligible) {
      this.showBlocked(gate.reason, command.courseId);
      return true;
    }
    if (!gate && asksGateFirst(command)) {
      this.toast.error(this.i18n.t('attemptGate.openFailed'));
      return true;
    }
    return false;
  }

  /**
   * Asks the gate and then the Motor for the attempt (the flow before the entry question).
   * @param entryItems the items the student agreed to enter with, kept for the attempt's screen
   * @param known the gate's answer when it was just read and nothing was asked since; otherwise
   *     it is read again, since the student may have spent a while on the question
   */
  private begin(
    command: OpenAttemptCommand,
    studentId: string,
    entryItems: readonly EntryItem[] = [],
    known?: { eligibility: ChallengeEligibility | null },
    declineItems = false,
  ): void {
    command.entering?.();
    this._opening.set(true);
    this._detached.set(false);
    this.request = undefined;
    this.setPending({ command, studentId, challengeId: command.challengeId });
    const practical = command.nodeType !== 'theoretical-challenge';
    // Recovery nodes must pass eligibility before entering the attempt screen.
    const gateFirst = asksGateFirst(command);
    if (practical && !gateFirst) {
      this.openPendingScreen(command, studentId);
    }
    this.run(
      (known ? of(known.eligibility) : this.evaluateGate(command.courseId, command.nodeId)).pipe(
        switchMap(eligibility => {
          if (eligibility && !eligibility.eligible) {
            this.showBlocked(eligibility.reason, command.courseId);
            if (practical && !gateFirst) {
              const reattaching = this.reattaching;
              if (reattaching) void reattaching.then(() => this.leavePreparing(command));
              else this.leavePreparing(command);
            }
            return EMPTY;
          }
          // Without the gate answer a recovery node cannot know whether it is offered: never open it.
          if (gateFirst && !eligibility) {
            this.toast.error(this.i18n.t('attemptGate.openFailed'));
            return EMPTY;
          }
          const challengeId = this.challengeToOpen(command, eligibility);
          if (this.pending) this.pending.challengeId = challengeId;
          // The preparing screen can say up front that this node opens without the assistant.
          if (eligibility && practical) this.handoff.describeAi(eligibility.aiAllowed);
          const payload: StartAttemptRequest = {
            courseId: command.courseId,
            nodeId: command.nodeId,
            attemptType:
              eligibility?.attemptType ?? attemptKindOf(command.livesPolicy, command.isExam),
            // Only an explicit «Entrar sin ítems» says it: otherwise the Motor reserves the
            // equipped items as before.
            ...(declineItems ? { useItems: false } : {}),
          };
          this.request = { challengeId, payload, entryItems };
          if (gateFirst) {
            // The gate already answered: the preparing screen can be shown now, without waiting
            // for it, and the attempt is asked for right after.
            this.openPendingScreen(command, studentId, challengeId);
            if (eligibility) this.handoff.describeAi(eligibility.aiAllowed);
          } else if (practical) {
            this.followChallenge(command, challengeId);
          }
          const retryFor = practical ? studentId : undefined;
          return this.createAttempt(this.request, command.courseId, retryFor).pipe(
            catchError((error: unknown) => {
              // Only a 4xx means the Motor refused the request: retrying after a 5xx or a timeout
              // could create a second attempt on top of one that did exist. A refusal about the
              // student, not the challenge, stands as it is (see `refusesTheStudent`).
              const status = httpStatusOf(error);
              const refused =
                status !== null && status >= 400 && status < 500 && !refusesTheStudent(error);
              const fallback = refused ? this.fallbackChallengeOf(command, challengeId) : null;
              if (!fallback) return throwError(() => error);
              // The Motor refused the challenge the gate named: the roadmap's own link is the way in.
              if (this.pending) this.pending.challengeId = fallback;
              if (practical) this.followChallenge(command, fallback);
              this.request = { challengeId: fallback, payload, entryItems };
              return this.createAttempt(this.request, command.courseId, retryFor);
            }),
          );
        }),
      ),
      command,
      studentId,
    );
  }

  /** Asks the Motor for the attempt and keeps the items it entered with for its screen. */
  private createAttempt(
    request: {
      challengeId: string;
      payload: StartAttemptRequest;
      entryItems: readonly EntryItem[];
    },
    courseId: string,
    retryFor?: string,
  ): Observable<StartAttemptResponse> {
    const attempt$ = this.startAttempt(request.challengeId, request.payload);
    return (retryFor ? this.retryWhileUnavailable(attempt$, retryFor) : attempt$).pipe(
      tap(attempt => this.keepEntryItems(attempt, courseId, request.entryItems)),
    );
  }

  /**
   * Keeps for the attempt's screen the items it entered with. The Motor answers the ones
   * Accounting reserved for this attempt, new or resumed (`reserved_items`); the confirmed items
   * only give them their name and sprite, and the screen reads the rest from the inventory. An
   * older Motor that does not answer them leaves the items the student confirmed.
   */
  private keepEntryItems(
    attempt: StartAttemptResponse,
    courseId: string,
    confirmed: readonly EntryItem[],
  ): void {
    const existing = readAttemptItems(attempt.attemptId);
    const reserved = attempt.reservedItems;
    if (reserved === undefined && existing && existing.items.length > 0) return;
    // Preparation reserves nothing: a pending answer says `reserved_items: []` even though the
    // student entered with the confirmed items. Keep them for the attempt screen, where the live
    // inventory still tells whether each one is reserved, equipped or not taken yet.
    const chosen =
      attempt.status === 'PROVISIONING' && (reserved === undefined || reserved.length === 0)
        ? confirmed
        : (reserved ?? confirmed);
    const items = chosen.map(item => {
      const known = confirmed.find(entry => entry.itemInstanceId === item.itemInstanceId);
      return { id: item.itemInstanceId, name: known?.itemName ?? '', art: known?.art };
    });
    // The Engine challenge id travels with the entry even when it has no items: the launch page
    // needs it after a reload to read the technical compensation from Motor without assuming the
    // Practical challenge id is the Engine one.
    saveAttemptItems(attempt.attemptId, { items, courseId, challengeId: attempt.challengeId });
  }

  /**
   * Asks again, with the very same request, while the Motor answers 503: the Practical service is
   * still preparing the attempt, and the student sees the preparing screen meanwhile instead of an
   * error. It gives up when the window is spent, the student left the screen or the session is
   * another student's (the attempt is then announced if the pending request succeeds, not
   * chased); any other error is passed on untouched.
   */
  private retryWhileUnavailable<T>(source: Observable<T>, studentId: string): Observable<T> {
    return defer(() => {
      const startedAt = Date.now();
      // The student left, or another one signed in: the request is no longer theirs to repeat.
      const abandoned = (): boolean =>
        this._detached() || this.auth.currentUser()?.id !== studentId;
      return source.pipe(
        retry({
          delay: (error: unknown) => {
            const wait = autoRetryDelayMs(error);
            const spent = Date.now() - startedAt;
            if (
              httpStatusOf(error) !== 503 ||
              abandoned() ||
              spent + wait > MAX_AUTO_RETRY_WINDOW_MS
            ) {
              return throwError(() => error);
            }
            // Checked again after the wait: the student can leave while the timer runs.
            return timer(wait).pipe(
              switchMap(() => (abandoned() ? throwError(() => error) : of(undefined))),
            );
          },
        }),
      );
    });
  }

  private setPending(
    pending: { command: OpenAttemptCommand; studentId: string; challengeId: string } | undefined,
  ): void {
    this.pending = pending;
    this.pendingTarget.set(
      pending ? { nodeId: pending.command.nodeId, studentId: pending.studentId } : null,
    );
  }

  /**
   * Subscribes to a round-trip. It runs to its end wherever the student is by then, except that
   * the automatic retries of a 503 ({@link retryWhileUnavailable}) stop once the student leaves
   * the screen or the session changes: a late attempt is announced only when the request still
   * pending at that moment succeeds.
   */
  private run(
    source: Observable<StartAttemptResponse>,
    command: OpenAttemptCommand,
    studentId: string,
  ): void {
    source
      .pipe(
        finalize(() => {
          this._opening.set(false);
          this.setPending(undefined);
        }),
      )
      .subscribe({
        next: attempt => {
          command.opened?.(attempt.attemptId);
          if (command.nodeType === 'theoretical-challenge') {
            void this.navigate(command, attempt, studentId);
            return;
          }
          const settle = (): void => this.settleAttempt(command, attempt, studentId);
          if (this.reattaching) {
            // The way back is still unresolved: its outcome decides whether to open the attempt.
            void this.reattaching.then(settle);
            return;
          }
          settle();
        },
        error: (error: unknown) => {
          if (command.nodeType !== 'theoretical-challenge' && this.reattaching) {
            void this.reattaching.then(() => this.onOpenFailure(command, error));
            return;
          }
          this.onOpenFailure(command, error);
        },
      });
  }

  /** Opens the created attempt when the student is on the preparing screen, otherwise announces it. */
  private settleAttempt(
    command: OpenAttemptCommand,
    attempt: StartAttemptResponse,
    studentId: string,
  ): void {
    const late = {
      attemptId: attempt.attemptId,
      queryParams: {
        desafioId: attempt.challengeId,
        alumnoId: studentId,
        ...this.backParams(command),
      },
    };
    if (this._detached()) {
      // The student left while the Motor was creating it: never open it behind their back.
      this.handoff.announceLate(late);
      return;
    }
    // The attempt already exists in the Motor and its life is spent: it is only handed over (the
    // preparing state cleared, the automatic code request armed) once the router confirms the
    // navigation. Otherwise it stays recoverable through the late notice, like a late attempt.
    this.departure?.unsubscribe();
    if (command.nodeType !== 'theoretical-challenge') {
      this.handoff.stageAttempt(attempt.attemptId, attempt.challengeId);
    }
    this.navigate(command, attempt, studentId).then(
      opened => {
        if (opened && this.auth.currentUser()?.id === studentId) {
          this.handoff.finish(attempt.attemptId);
        } else {
          this.keepAsLate(late);
        }
      },
      () => this.keepAsLate(late),
    );
  }

  /** The navigation to a created attempt did not happen: the notice offers it instead. */
  private keepAsLate(late: LateAttempt): void {
    // A newer request may already own the preparing state: only clear it when none does.
    if (!this._opening()) this.handoff.leave();
    this.handoff.announceLate(late);
  }

  /**
   * Moves to the launch screen while the gate and the Motor work. Retrying sends only the Motor
   * request again: the gate already said yes.
   * @param challengeId challenge the screen shows; the gate can have named another one
   */
  private showPreparing(
    command: OpenAttemptCommand,
    studentId: string,
    challengeId = command.challengeId,
  ): Promise<boolean> {
    this.handoff.begin(
      challengeId,
      {
        retry: () => {
          const request = this.request;
          if (this._opening() || !request) return;
          this._opening.set(true);
          this.setPending({ command, studentId, challengeId: request.challengeId });
          this.handoff.resume();
          // The retry creates the attempt the student already agreed to enter with those items.
          this.run(this.createAttempt(request, command.courseId, studentId), command, studentId);
        },
        leave: () => {
          this._detached.set(true);
        },
      },
      command.introRules,
      command.introStatement,
    );
    return this.router.navigate(['/challenges/practical/attempts', 'pending'], {
      queryParams: { desafioId: challengeId, alumnoId: studentId, ...this.backParams(command) },
    });
  }

  private openPendingScreen(
    command: OpenAttemptCommand,
    studentId: string,
    challengeId?: string,
  ): void {
    this.reattaching = this.showPreparing(command, studentId, challengeId).then(
      opened => {
        this.reattaching = null;
        if (opened && this.auth.currentUser()?.id === studentId) this.watchDeparture();
        else this.cancelReattach();
        return opened;
      },
      () => {
        this.reattaching = null;
        this.cancelReattach();
        return false;
      },
    );
  }

  /**
   * The student came back and clicked again while the attempt was still being created: returns to
   * the preparing screen of that same request, whose outcome then opens the attempt or shows its
   * refusal there. It never sends a second Motor creation: the first may already have consumed a
   * life. (The first open and the manual retry do repeat their request on a 503 for up to ~60 s,
   * because the backend dedupes by (student, node); this click never does, it only re-attaches.)
   */
  private reattach(command: OpenAttemptCommand): void {
    const pending = this.pending;
    const studentId = this.auth.currentUser()?.id;
    if (!pending || pending.studentId !== studentId) {
      // Another session must never be taken into the attempt of the previous one.
      this.toast.info(this.i18n.t('attemptPreparing.opening'));
      return;
    }
    if (
      !isSameAttempt(pending.command, command) ||
      pending.command.nodeType === 'theoretical-challenge'
    ) {
      // A different node is not this request: the click is not silent, and the original request
      // keeps its own outcome (a late attempt if the student stays away).
      this.toast.info(this.i18n.t('attemptPreparing.opening'));
      return;
    }
    if (this.reattaching) return;
    this.reattaching = this.showPreparing(
      pending.command,
      pending.studentId,
      pending.challengeId,
    ).then(
      opened => {
        this.reattaching = null;
        if (opened && this.auth.currentUser()?.id === pending.studentId) {
          this._detached.set(false);
          this.watchDeparture();
        } else {
          this.cancelReattach();
        }
        return opened && !this._detached();
      },
      () => {
        this.reattaching = null;
        this.cancelReattach();
        return false;
      },
    );
  }

  /**
   * The way back to the preparing screen was refused: the student never returned, so the attempt
   * keeps its late opening (never opens behind their back). Any screen state the attempt left
   * pending is cleared, because the student is not on it.
   */
  private cancelReattach(): void {
    this._detached.set(true);
    this.handoff.leave();
  }

  /** Keep the handoff bound to the challenge selected by the gate. */
  private followChallenge(command: OpenAttemptCommand, challengeId: string): void {
    if (!this._detached() && challengeId !== command.challengeId) this.handoff.rebind(challengeId);
  }

  /** Stop tracking the request when the student leaves the page that started it. */
  private watchDeparture(): void {
    this.departure?.unsubscribe();
    this.departure = this.router.events.subscribe(event => {
      if (event instanceof NavigationStart) {
        this.handoff.leave();
        this.departure?.unsubscribe();
      }
    });
  }

  private leavePreparing(command: OpenAttemptCommand): void {
    if (this._detached()) return;
    this.departure?.unsubscribe();
    this.handoff.leave();
    const destination = command.sectionId
      ? ['/roadmap/play', command.courseId, command.sectionId]
      : ['/courses'];
    void this.router.navigate(destination, { replaceUrl: true });
  }

  private onOpenFailure(command: OpenAttemptCommand, error: unknown): void {
    this.departure?.unsubscribe();
    if (
      command.nodeType !== 'theoretical-challenge' &&
      this.handoff.progress() !== null &&
      !this._detached()
    ) {
      this.handoff.fail(
        this.describeOpenFailure(error, command.courseId),
        error instanceof ApiError && error.problem.code === STUDENT_GIT_NOT_CONFIGURED,
        error instanceof ApiError && CHALLENGE_NOT_STARTABLE.has(failureKey(error)),
      );
      this.watchDeparture();
      return;
    }
    this.showOpenFailure(error, command.courseId, command.challengeId, command.silentRefusal);
  }

  /**
   * Challenge the attempt opens. The gate is authoritative: for a recovery node it names a
   * challenge from the course pool (the student may have already passed the one the node links),
   * and for every other node it is the node's own challenge. The command's id is only the fallback
   * for a gate that reports none.
   */
  private challengeToOpen(
    command: OpenAttemptCommand,
    eligibility: ChallengeEligibility | null | undefined,
  ): string {
    return eligibility?.challengeId ?? command.challengeId;
  }

  /**
   * Challenge to retry with when starting failed.
   * @returns the roadmap's own challenge of the node when the gate named another one; `null` when
   *          this attempt has nothing to fall back to (the error stands)
   */
  private fallbackChallengeOf(command: OpenAttemptCommand, tried: string): string | null {
    return command.challengeId !== tried ? command.challengeId : null;
  }

  /**
   * Creates the attempt on the Motor (`POST /engine-challenge/challenges/{id}/intentos`, the same
   * call as `ChallengesService.startAttempt`). It lives here, and not in the challenges feature,
   * because the roadmap shows the refusal itself, with the gate reason: the global toast is off.
   */
  private startAttempt(
    challengeId: string,
    payload: StartAttemptRequest,
  ): Observable<StartAttemptResponse> {
    return this.http.post<StartAttemptResponse>(
      `/engine-challenge/challenges/${challengeId}/intentos`,
      payload,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /** Tells the student why the node cannot be opened, in words (HU-15 CA5, HU-48). */
  private showBlocked(reason: GateReason | null, courseId?: string): void {
    this.toast.info(this.gateRefusalText(reason, courseId));
  }

  /**
   * The words of a gate reason. `no_lives` while lives are held by attempts waiting for their
   * correction says so: the student does have lives, but they are reserved, and the plain
   * sentence hides that.
   */
  private reasonText(reason: GateReason | null, courseId?: string): string {
    if (reason === 'no_lives' && courseId) {
      const balance = this.courseLives(courseId);
      const reserved = balance?.reservedLives ?? 0;
      if (reserved > 0) {
        // Singular when one is left and when one is held: "1 vida", "1 está reservada".
        const lives = balance?.lives ?? 0;
        const key = (part: string, count: number): string =>
          `attemptGate.no_lives_reserved_${part}_${count === 1 ? 'one' : 'other'}`;
        return this.i18n.t('attemptGate.no_lives_reserved', {
          lives: this.i18n.t(key('lives', lives), { count: lives }),
          reserved: this.i18n.t(key('held', reserved), { count: reserved }),
        });
      }
    }
    return this.i18n.t(`attemptGate.${reason ?? 'unknown'}`);
  }

  /**
   * The student's lives in the course, as the accounting screen last read them. A resource in
   * error throws on `value()`, so it is read only once it has one: no balance, no special text.
   */
  private courseLives(courseId: string): CourseBalance | undefined {
    const accounting = this.injector.get(AccountingService).userAccounting;
    if (!accounting.hasValue()) return undefined;
    return accounting.value()?.courses.find(course => course.courseId === courseId);
  }

  /**
   * The Motor re-evaluates the gate and refuses with `403 student-not-eligible` plus the gate
   * `reason` (e.g. `origin_unavailable`): that reason is shown like the pre-check's. Any other
   * Motor error shows the message the silenced global toast would have; a network error, the
   * generic one.
   */
  private showOpenFailure(
    error: unknown,
    courseId?: string,
    challengeId?: string,
    silentRefusal = false,
  ): void {
    if (error instanceof ApiError && error.problem.code === CHALLENGE_NOT_AVAILABLE_FOR_STUDENT) {
      this._notAvailable.set({ challengeId: challengeId ?? '' });
      // The intro shows the refusal on its own screen; every other entry point says it here.
      if (!silentRefusal) this.toast.info(this.i18n.t('challengeAudience.restrictedLocked'));
      return;
    }
    if (error instanceof ApiError && error.slug === 'student-not-eligible') {
      this.showBlocked(toGateReason(error.problem.reason) ?? 'unknown', courseId);
      return;
    }
    if (error instanceof ApiError) {
      this.toast.error(this.describeApiError(error));
      return;
    }
    this.toast.error(this.i18n.t('attemptGate.openFailed'));
  }

  /** The same messages as {@link showOpenFailure}, as text for the preparing screen. */
  private describeOpenFailure(error: unknown, courseId?: string): string {
    if (error instanceof ApiError && error.problem.code === CHALLENGE_NOT_AVAILABLE_FOR_STUDENT) {
      return this.i18n.t('challengeAudience.restrictedLocked');
    }
    if (error instanceof ApiError && error.slug === 'student-not-eligible') {
      const reason = toGateReason(error.problem.reason) ?? 'unknown';
      return this.gateRefusalText(reason, courseId);
    }
    return error instanceof ApiError
      ? this.describeApiError(error)
      : this.i18n.t('attemptGate.openFailed');
  }

  /**
   * Maps the Motor refusal to a message of ours by its type and status, never by passing the
   * server text through: the attempts are used up, a cooldown is running, or the service is down.
   */
  private describeApiError(error: ApiError): string {
    if (error.problem.code === STUDENT_GIT_NOT_CONFIGURED) {
      return this.i18n.t('attemptPreparing.failures.gitNotConfigured', {
        provider: gitProviderLabel(error.problem.params?.['provider']),
      });
    }
    const key = failureKey(error);
    const availableAt = key === 'cooldown' ? cooldownEnd(error) : null;
    if (availableAt) {
      return this.i18n.t('attemptPreparing.failures.cooldownUntil', {
        // Resolved here, not injected: the system settings it reads are only needed for this text.
        when: this.injector.get(RegionalFormatService).dateTime(availableAt),
      });
    }
    return this.i18n.t(`attemptPreparing.failures.${key}`);
  }

  /**
   * Challenge the gate names for a node, so a screen can show the same one the attempt will open
   * (a recovery node may name a challenge other than the node's own). Null when the gate cannot be
   * consulted, so the caller keeps the node's challenge.
   * @param courseId course-cohort the node belongs to
   * @param nodeId node whose entry is being prepared
   */
  challengeOfNode(courseId: string, nodeId: string): Observable<string | null> {
    return this.eligibilityOf(courseId, nodeId).pipe(
      map(eligibility => eligibility?.challengeId ?? null),
    );
  }

  /**
   * The gate's answer for a node, so a screen can refuse the entry with the reason the Motor would
   * give instead of trusting the copy of the roadmap it holds. Null when the gate cannot be
   * consulted (network, a backend without the endpoint): the caller keeps its own rules.
   * @param courseId course-cohort the node belongs to
   * @param nodeId node whose entry is being prepared
   */
  eligibilityOf(courseId: string, nodeId: string): Observable<ChallengeEligibility | null> {
    return this.evaluateGate(courseId, nodeId);
  }

  /**
   * The sentence a screen shows for a gate refusal. `no_lives` while lives are held by attempts
   * waiting for their correction says so: the student does have lives, but they are reserved.
   * @param reason the gate's reason
   * @param courseId course whose balance names the held lives
   */
  gateRefusalText(reason: GateReason | null, courseId?: string): string {
    return this.i18n.t('attemptGate.blocked', { reason: this.reasonText(reason, courseId) });
  }

  /**
   * Asks the gate with the student's own session (HU-48, T-31.6): the student pre-check endpoint
   * answers with the same `GateService`, reasons and order as the Motor's gate, for the student of
   * the token only. For a regular attempt the pre-check is not a hard block: the Motor re-evaluates
   * the gate when the attempt is created, so if the pre-check cannot be consulted (network, a
   * backend without the endpoint) it returns `null` and the attempt is requested anyway, typed from
   * the node's lives policy. A recovery (`LIVES`) node does treat it as a block: it is only offered
   * without free lives, so `null` stops the opening. Its failures are silent: the Motor's answer is
   * the one the student sees.
   */
  private evaluateGate(courseId: string, nodeId: string): Observable<ChallengeEligibility | null> {
    return this.http
      .get<ApiResponse<GateDecision>>(`/roadmap/courses/${courseId}/nodes/${nodeId}/eligibility`, {
        context: new HttpContext().set(SILENT_AUTH_CHECK, true).set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        timeout({ first: GATE_PRECHECK_TIMEOUT_MS }),
        map(response => ({
          eligible: response.data.eligible,
          reason: toGateReason(response.data.reason),
          challengeId: response.data.challengeId ?? null,
          attemptType: response.data.attemptType,
          aiAllowed: response.data.aiAllowed === true,
          allowedRetries: response.data.customParameters?.allowedRetries ?? null,
        })),
        catchError(() => of(null)),
      );
  }

  /**
   * Same tab: the theoretical attempt by id, the practical one with its challenge and student.
   * The course and unit travel as query params so the attempt can offer a way back to its unit.
   */
  private navigate(
    command: OpenAttemptCommand,
    attempt: StartAttemptResponse,
    studentId: string,
  ): Promise<boolean> {
    const back = this.backParams(command);
    return command.nodeType === 'theoretical-challenge'
      ? this.router.navigate(['/challenges/theoretical/attempts', attempt.attemptId], {
          queryParams: back,
        })
      : this.router.navigate(['/challenges/practical/attempts', attempt.attemptId], {
          queryParams: { desafioId: attempt.challengeId, alumnoId: studentId, ...back },
          // The route replaces the current entry, preserving the existing return behavior.
          replaceUrl: true,
        });
  }

  private backParams(command: OpenAttemptCommand): Record<string, string> {
    const back: Record<string, string> = command.sectionId
      ? { courseId: command.courseId, sectionId: command.sectionId }
      : { courseId: command.courseId };
    // The view that opened the attempt: the screen reads it to offer the same way back.
    if (command.returnUrl) back['returnUrl'] = command.returnUrl;
    return back;
  }
}

/**
 * Whether the attempt waits for the gate before anything shows: a practical recovery node is only
 * offered with no free lives, so its preparing screen must not open just to bounce back.
 */
function asksGateFirst(command: OpenAttemptCommand): boolean {
  return (
    command.nodeType !== 'theoretical-challenge' &&
    attemptKindOf(command.livesPolicy, command.isExam) === 'LIVES'
  );
}
