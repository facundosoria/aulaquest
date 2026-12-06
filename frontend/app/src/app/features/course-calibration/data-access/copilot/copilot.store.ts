import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, finalize, Observable, Subscription, throwError, tap } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { failureAnswer } from '../calibration.models';
import { mayRetry } from '../course-calibration-api';
import { CopilotApi, newIdempotencyKey } from './copilot-api';
import { COPILOT_POLL_CLOCK, pollTurn, TurnPollState } from './copilot-polling';
import {
  CopilotErrorCode,
  CopilotPatchOp,
  CopilotStage,
  GuideMode,
  isCopilotErrorCode,
  OPEN_COPILOT_STAGES,
  SessionView,
  SKILL_ERROR_CODES,
  SkillErrorCode,
  TurnView,
} from './copilot.models';

/** From this many messages with the model on, the screen warns that few are left. */
export const NEAR_LIMIT_TURNS = 35;

/**
 * What the screen shows when a request or a turn fails. Always a code: the store never keeps the
 * backend's `detail` or `title` (the screen translates the code). `NETWORK`, `STILL_THINKING` and
 * `UNEXPECTED` are the front's own.
 */
export type CopilotNotice = CopilotErrorCode | 'NETWORK' | 'STILL_THINKING' | 'UNEXPECTED';

/**
 * The server's reason for one skill of the draft. `index` is its position in `skills[]` (the one it
 * would have if it were accepted); null when the reason is not tied to a position.
 */
export interface SkillProblem {
  readonly index: number | null;
  readonly code: SkillErrorCode;
}

/**
 * @param failure a failed `PATCH .../draft`
 * @returns the skill reasons of its `errors[]` (path `skills[i]`), never the text of the backend
 */
export function skillProblemsOf(failure: unknown): readonly SkillProblem[] {
  const errors = failureAnswer(failure)?.body?.['errors'];
  if (!Array.isArray(errors)) return [];
  const found: SkillProblem[] = [];
  for (const entry of errors as readonly unknown[]) {
    const record = (entry ?? {}) as Record<string, unknown>;
    const code = record['code'];
    if (!(SKILL_ERROR_CODES as readonly unknown[]).includes(code)) continue;
    const path = record['path'] ?? record['field'];
    const match = typeof path === 'string' ? /^skills\[(\d+)\]$/.exec(path) : null;
    found.push({ index: match ? Number(match[1]) : null, code: code as SkillErrorCode });
  }
  return found;
}

/** A message the teacher sent and the server has not accepted yet: kept to retry it. */
interface SendIntent {
  text: string;
  focus: string | null;
  /** The revision the teacher saw when sending: a retry sends the same body. */
  revision: number;
  /** The Idempotency-Key of this message: a retry reuses it, a new message gets a new one. */
  key: string;
}

/**
 * @param failure a failed request
 * @returns the copilot code of its body, or null when the body has none (or an unknown one)
 */
export function copilotCodeOf(failure: unknown): CopilotErrorCode | null {
  const code = failureAnswer(failure)?.body?.['code'];
  return isCopilotErrorCode(code) ? code : null;
}

/**
 * @param failure a failed handoff
 * @returns the code of the first `errors[]` entry the screen has its own text for (a challenge that
 *   cannot inherit the rubric), never the text of the backend; null when there is none
 */
export function handoffProblemOf(failure: unknown): CopilotErrorCode | null {
  const errors = failureAnswer(failure)?.body?.['errors'];
  if (!Array.isArray(errors)) return null;
  for (const entry of errors as readonly unknown[]) {
    const code = ((entry ?? {}) as Record<string, unknown>)['code'];
    if (code === 'CHALLENGE_RUBRIC_NOT_INHERITABLE') return code;
  }
  return null;
}

/**
 * State of the calibration copilot screen: one session of one course (and challenge). The store is
 * the only source of truth of the screen; the screen is a set of presentational components. Provided
 * by the page, so leaving it drops the state; the progress itself lives on the server.
 */
@Injectable()
export class CopilotStore {
  private readonly api = inject(CopilotApi);
  private readonly clock = inject(COPILOT_POLL_CLOCK);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);

  private course: string | null = null;
  private sessionId: string | null = null;
  private followSub: Subscription | null = null;
  private followingId: string | null = null;
  private followingKind: 'message' | 'opening' | 'other' = 'opening';
  private intent: SendIntent | null = null;
  private lastRead: (() => void) | null = null;
  private inflight = 0;

  /** The challenge the session works on (null for the whole course). */
  readonly challengeId = signal<string | null>(null);
  readonly session = signal<SessionView | null>(null);
  readonly loading = signal(false);
  /**
   * When the conversation started (its first turn), if entering resumed a session that already
   * had one; null for a new one. The screen says so, and offers starting again.
   */
  readonly resumedFrom = signal<string | null>(null);
  /** A write is in flight ("Guardando…"). */
  readonly saving = signal(false);
  /** The copilot's turn in progress (PENDING or RUNNING), restored after a reload too. */
  readonly pendingTurn = signal<TurnView | null>(null);
  /** The teacher's message while the server has not accepted it yet. */
  readonly optimisticText = signal<string | null>(null);
  /** The text in the composer. Kept on every failure; cleared only when the turn is accepted. */
  readonly composer = signal('');
  readonly notice = signal<CopilotNotice | null>(null);
  /** True when the last failure came from a stage opening turn (no teacher message to resend). */
  readonly openingFailed = signal(false);
  /** The draft the handoff created: once set, the page navigates to the review by cards. */
  readonly handedOffDraftId = signal<string | null>(null);
  /** The handoff is being sent: the button cannot send it again. */
  readonly handingOff = signal(false);
  /** The key of the handoff in progress or of its last retriable failure. */
  private handoffKey: { intent: string; key: string } | null = null;
  /** The key of the case generation in progress or of its last retriable failure. */
  private generateCasesKey: { intent: string; key: string } | null = null;
  /** The key of the rehearsal in progress or of its last retriable failure. */
  private rehearseKey: { intent: string; key: string } | null = null;
  /**
   * Why the last edit of the skills was rejected, one entry per skill. The skills task marks each row
   * with it, so the failure is told once and `notice` stays empty.
   */
  readonly skillProblems = signal<readonly SkillProblem[]>([]);

  readonly turns = computed(() => this.session()?.turns ?? []);
  readonly stage = computed<CopilotStage | null>(() => this.session()?.stage ?? null);
  readonly revision = computed<number | null>(() => this.session()?.revision ?? null);
  readonly draft = computed(() => this.session()?.bundle_draft ?? null);
  readonly checklist = computed(() => this.session()?.checklist ?? []);
  readonly hasPendingTurn = computed(
    () => this.pendingTurn() !== null || this.optimisticText() !== null,
  );
  readonly turnsLeft = computed(() => {
    const session = this.session();
    return session ? Math.max(0, session.turn_limit - session.turn_count) : 0;
  });
  readonly nearLimit = computed(() => (this.session()?.turn_count ?? 0) >= NEAR_LIMIT_TURNS);
  /** Whether the checklist of the current stage is complete (the server decides, not the model). */
  readonly stageComplete = computed(() => {
    const stage = this.stage();
    return this.checklist().find(item => item.stage === stage)?.complete ?? false;
  });
  /** One message at a time, in an open stage, while the limit allows it. */
  readonly canSend = computed(() => {
    const session = this.session();
    return (
      session !== null &&
      !this.hasPendingTurn() &&
      OPEN_COPILOT_STAGES.includes(session.stage) &&
      session.turn_count < session.turn_limit
    );
  });

  /**
   * Opens the course session: reads the active one, or creates it when there is none (404). A
   * session with a turn in progress resumes its poll by itself (a reload picks it up).
   *
   * @param courseId the course
   * @param challengeId the challenge, or null for the whole course
   */
  enter(courseId: string, challengeId: string | null = null): void {
    this.lastRead = () => this.enter(courseId, challengeId);
    this.course = courseId;
    this.challengeId.set(challengeId);
    this.stopFollowing();
    this.intent = null;
    this.handoffKey = null;
    this.generateCasesKey = null;
    this.rehearseKey = null;
    this.optimisticText.set(null);
    this.notice.set(null);
    this.openingFailed.set(false);
    this.handedOffDraftId.set(null);
    this.skillProblems.set([]);
    this.loading.set(true);
    this.resumedFrom.set(null);
    this.api
      .activeSession(courseId, challengeId)
      .pipe(
        tap(session => this.resumedFrom.set(session.turns[0]?.created_at ?? null)),
        catchError((failure: unknown) =>
          failureAnswer(failure)?.status === 404
            ? this.api.createSession(courseId, challengeId)
            : throwError(() => failure),
        ),
        finalize(() => this.loading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: session => this.adopt(session),
        error: failure => this.onFailure(failure),
      });
  }

  /**
   * Sends a message. It shows as pending at once; the composer clears only when the turn is
   * accepted. A failure keeps the text and the intent, so `retry` sends the same message again.
   *
   * @param text the message
   * @param focus the path the message points at (e.g. `dimensions[claridad].description`), or null
   */
  send(text: string, focus: string | null = null): void {
    const clean = text.trim();
    const session = this.session();
    if (!session || clean === '' || !this.canSend()) return;
    this.intent = { text: clean, focus, revision: session.revision, key: newIdempotencyKey() };
    this.submit();
  }

  /**
   * Sends the last message again with the SAME Idempotency-Key, so the server replays the first
   * answer instead of starting a second one. Also asks again after the poll gave up waiting.
   */
  retry(): void {
    const pending = this.pendingTurn();
    if (pending && (this.followingId === null || this.notice() === 'STILL_THINKING')) {
      this.notice.set(null);
      this.follow(pending.id);
      return;
    }
    if (!this.intent && !pending) {
      this.lastRead?.();
      return;
    }
    if (!this.intent) return;
    if (this.hasPendingTurn() && this.notice() !== 'STILL_THINKING') return;
    this.submit();
  }

  /**
   * Saves a manual edit of the draft (no model, no turn limit). A new Idempotency-Key per edit.
   *
   * @param patch the operations to apply, in order
   */
  editDraft(patch: readonly CopilotPatchOp[], onSuccess?: () => void): void {
    const session = this.session();
    if (!session || !this.course || patch.length === 0) return;
    this.notice.set(null);
    this.openingFailed.set(false);
    this.skillProblems.set([]);
    this.mutate(
      this.api.patchDraft(
        this.course,
        session.id,
        { revision: session.revision, patch: [...patch] },
        newIdempotencyKey(),
      ),
      onSuccess,
    );
  }

  /**
   * Registers how the teacher wants to be guided (first time or straight to the point), with the
   * language of the screen. It is a direct edit, so a revision conflict reads the session again.
   *
   * @param mode the chosen way of being guided
   */
  chooseGuideMode(mode: GuideMode): void {
    if (this.session()?.guide_mode === mode) return;
    this.editDraft([{ op: 'set_guide_mode', mode, lang: this.i18n.lang() }]);
  }

  /**
   * Goes to a stage. Back to a reached one always works; forward only when the current one is
   * complete (otherwise the notice says so). The draft stays as it is.
   *
   * @param stage the stage to go to
   */
  goToStage(stage: CopilotStage): void {
    const session = this.session();
    if (!session || !this.course || this.hasPendingTurn()) return;
    this.notice.set(null);
    this.openingFailed.set(false);
    this.skillProblems.set([]);
    this.mutate(this.api.goToStage(this.course, session.id, stage, session.revision));
  }

  /**
   * Asks for one conversation per target vector (a turn with progress: "armando el caso n de N").
   * A retry of the same request (session, revision and targets) after a retriable failure reuses
   * its Idempotency-Key.
   *
   * @param targets the score targets of each conversation, by dimension key
   */
  generateCases(targets: readonly Readonly<Record<string, number>>[]): void {
    const session = this.session();
    if (!session || !this.course || targets.length === 0 || this.hasPendingTurn()) return;
    this.notice.set(null);
    this.openingFailed.set(false);
    this.followingKind = 'other';
    const intent = `${session.id}|${session.revision}|${JSON.stringify(targets)}`;
    if (this.generateCasesKey?.intent !== intent) {
      this.generateCasesKey = { intent, key: newIdempotencyKey() };
    }
    const key = this.generateCasesKey.key;
    this.startTurn(
      this.api.generateCases(
        this.course,
        session.id,
        {
          revision: session.revision,
          cases: targets.map(vector => ({ targets: vector })),
        },
        key,
      ),
      failure => {
        if (!mayRetry(failure)) this.generateCasesKey = null;
        this.onFailure(failure);
      },
      () => {
        this.generateCasesKey = null;
      },
    );
  }

  /**
   * Rehearses one conversation, or all of them (no index). The scores land in the case status.
   * A retry of the same request (session, revision and index) after a retriable failure reuses
   * its Idempotency-Key.
   *
   * @param index the conversation to rehearse, or none for all
   */
  rehearse(index?: number): void {
    const session = this.session();
    if (!session || !this.course || this.hasPendingTurn()) return;
    this.notice.set(null);
    this.openingFailed.set(false);
    this.followingKind = 'other';
    const intent = `${session.id}|${session.revision}|${index ?? 'all'}`;
    if (this.rehearseKey?.intent !== intent) {
      this.rehearseKey = { intent, key: newIdempotencyKey() };
    }
    const key = this.rehearseKey.key;
    this.startTurn(
      this.api.rehearse(this.course, session.id, session.revision, index, key),
      failure => {
        if (!mayRetry(failure)) this.rehearseKey = null;
        this.onFailure(failure);
      },
      () => {
        this.rehearseKey = null;
      },
    );
  }

  /**
   * Hands the calibration over to the review by cards. Does not navigate: it sets
   * `handedOffDraftId`, and a rejected handoff (409, 422) only leaves the notice. One handoff is
   * in flight at a time, and a retry of the same intent (this session, this revision) reuses its
   * Idempotency-Key, so the server creates one calibration draft, never two.
   */
  handoff(): void {
    const session = this.session();
    if (!session || !this.course || this.handingOff()) return;
    this.notice.set(null);
    const intent = `${session.id}|${session.revision}`;
    if (this.handoffKey?.intent !== intent) {
      this.handoffKey = { intent, key: newIdempotencyKey() };
    }
    const key = this.handoffKey.key;
    this.handingOff.set(true);
    this.api
      .handoff(this.course, session.id, session.revision, key)
      .pipe(
        finalize(() => this.handingOff.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: handed => {
          this.handoffKey = null;
          this.handedOffDraftId.set(handed.calibration_draft_id);
        },
        error: failure => {
          if (!mayRetry(failure)) this.handoffKey = null;
          this.onFailure(failure);
        },
      });
  }

  /**
   * Starts again: the server deletes the session (its conversation and its draft) and a new one
   * opens in its place.
   */
  abandon(): void {
    const session = this.session();
    if (!session || !this.course) return;
    this.api
      .abandon(this.course, session.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.stopFollowing();
          this.intent = null;
          this.optimisticText.set(null);
          this.session.set(null);
          this.sessionId = null;
          this.composer.set('');
          this.notice.set(null);
          this.resumedFrom.set(null);
          if (this.course) this.enter(this.course, this.challengeId());
        },
        error: failure => this.onFailure(failure),
      });
  }

  /** Reads the session again (after a conflict, or when the poll gave up). */
  reload(): void {
    if (!this.course || !this.sessionId) return;
    this.api
      .session(this.course, this.sessionId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: session => this.adopt(session),
        error: failure => this.onFailure(failure),
      });
  }

  /** Takes a session as the server has it, and resumes the poll of a turn still in progress. */
  private adopt(session: SessionView): void {
    this.sessionId = session.id;
    this.session.set(session);
    const pending = session.pending_turn;
    if (pending && pending.id !== this.followingId) {
      this.followingKind =
        pending.phase === 'GENERATING_CASE' || pending.phase === 'REHEARSING_CASE'
          ? 'other'
          : 'opening';
      this.pendingTurn.set(pending);
      this.follow(pending.id);
    } else if (!pending && this.followingId === null) {
      this.pendingTurn.set(null);
    }
  }

  /** Sends the intent as it stands (same body, same key). */
  private submit(): void {
    const intent = this.intent;
    const session = this.session();
    if (!intent || !session || !this.course) return;
    this.notice.set(null);
    this.openingFailed.set(false);
    this.optimisticText.set(intent.text);
    this.stopFollowing();
    this.followingKind = 'message';
    this.startTurn(
      this.api.sendTurn(
        this.course,
        session.id,
        { text: intent.text, revision: intent.revision, focus: intent.focus },
        intent.key,
      ),
      failure => this.onSendFailure(failure),
    );
  }

  /** Subscribes to a request that starts a turn (202): the turn is then followed until it ends. */
  private startTurn(
    request: Observable<TurnView>,
    onError: (failure: unknown) => void,
    onAccepted?: () => void,
  ): void {
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: turn => {
        onAccepted?.();
        this.pendingTurn.set(turn);
        this.follow(turn.id);
      },
      error: onError,
    });
  }

  /** Follows a turn until it ends (replacing any poll in progress). */
  private follow(turnId: string): void {
    const sessionId = this.sessionId;
    if (!this.course || !sessionId) return;
    this.followSub?.unsubscribe();
    this.followingId = turnId;
    this.followSub = pollTurn(this.api, this.course, sessionId, turnId, {
      clock: this.clock,
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: state => this.onPoll(state),
        // Nothing is followed now: a reload sees the turn still pending and follows it again.
        error: () => {
          this.followingId = null;
          this.followSub = null;
          this.notice.set('NETWORK');
        },
      });
  }

  private stopFollowing(): void {
    this.followSub?.unsubscribe();
    this.followSub = null;
    this.followingId = null;
    this.pendingTurn.set(null);
  }

  private onPoll(state: TurnPollState): void {
    switch (state.kind) {
      case 'progress':
        this.pendingTurn.set(state.turn);
        return;
      case 'still_thinking':
        this.pendingTurn.set(state.turn);
        this.notice.set('STILL_THINKING');
        return;
      case 'finished':
        this.onFinished(state.turn, state.session);
        return;
    }
  }

  private onFinished(turn: TurnView, session: SessionView | null): void {
    const wasOpening = this.followingKind === 'opening';
    this.followingId = null;
    this.followSub = null;
    this.pendingTurn.set(null);
    this.optimisticText.set(null);
    if (session) {
      this.adopt(session);
    } else {
      this.reload();
    }
    if (turn.status === 'FAILED') {
      // A failed opening has no intent to resend: the page offers requesting the proposal instead.
      this.openingFailed.set(wasOpening);
      this.notice.set(turn.error_code ?? 'COPILOT_PROVIDER_UNAVAILABLE');
      return;
    }
    this.openingFailed.set(false);
    const sent = this.intent;
    this.intent = null;
    this.notice.set(null);
    if (sent?.text === this.composer()) {
      this.composer.set('');
    }
  }

  /**
   * A send failed. A conflict (stale revision, turn already in progress) reloads the session and
   * keeps the text. A lost answer keeps the intent for `retry`. Any other failure drops it.
   */
  private onSendFailure(failure: unknown): void {
    this.optimisticText.set(null);
    const code = copilotCodeOf(failure);
    if (code === 'COPILOT_REVISION_CONFLICT' || code === 'COPILOT_TURN_IN_PROGRESS') {
      this.intent = null;
      this.notice.set(code);
      this.reload();
      return;
    }
    if (mayRetry(failure)) {
      this.notice.set(code ?? 'NETWORK');
      return;
    }
    this.intent = null;
    this.notice.set(code ?? 'UNEXPECTED');
  }

  /** A write (draft, stage) in flight: `saving` stays on until every write ends. */
  private mutate(request: Observable<SessionView>, onSuccess?: () => void): void {
    this.inflight += 1;
    this.saving.set(true);
    request
      .pipe(
        finalize(() => {
          this.inflight -= 1;
          this.saving.set(this.inflight > 0);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: session => {
          this.adopt(session);
          onSuccess?.();
        },
        error: failure => this.onFailure(failure),
      });
  }

  /**
   * A failure of a read or a write. A revision conflict or a turn already running also reloads
   * the session. Only the code reaches the notice, never the body.
   */
  private onFailure(failure: unknown): void {
    const code = copilotCodeOf(failure);
    if (code === 'RUBRIC_BUNDLE_INVALID') {
      this.notice.set(handoffProblemOf(failure) ?? code);
      return;
    }
    const problems = code === 'COPILOT_VALIDATION' ? skillProblemsOf(failure) : [];
    if (problems.length > 0) {
      this.skillProblems.set(problems);
      return;
    }
    if (code === 'COPILOT_REVISION_CONFLICT' || code === 'COPILOT_TURN_IN_PROGRESS') {
      this.notice.set(code);
      this.reload();
      return;
    }
    this.notice.set(code ?? (mayRetry(failure) ? 'NETWORK' : 'UNEXPECTED'));
  }
}
