import { Injectable, computed, signal } from '@angular/core';

import type { IntroRules } from '../../../courses/data-access/challenge-intro-facts';

/** What the preparing screen shows while the attempt is being created. */
export interface PracticalLaunchProgress {
  readonly challengeId: string;
  readonly introRules?: IntroRules;
  readonly introStatement?: string;
  /** `preparing` while the request is in flight; `failed` once it was refused. */
  readonly phase: 'preparing' | 'failed';
  /** Why it failed, in words for the student; null while preparing. */
  readonly failure: string | null;
  /** The refusal is fixed by linking a Git account in the profile, not by retrying alone. */
  readonly gitLinkRequired?: boolean;
  /** Retrying will not help by itself (e.g. the challenge is not published), so it is not the main action. */
  readonly retryIsSecondary?: boolean;
  /**
   * Whether the node lets this attempt use the assistant, as the gate answered it. Absent while
   * the gate was not consulted, so the screen says nothing it does not know.
   */
  readonly aiAllowed?: boolean;
}

/** What the starter of the attempt lets the screen do. */
export interface PracticalLaunchHandlers {
  /** Sends the request again after a failure. */
  readonly retry: () => void;
  /**
   * The screen was left. The request is NOT dropped (the attempt may already exist in the Motor,
   * with its life consumed): whoever started it keeps it alive and announces the attempt when it
   * arrives, see {@link PracticalLaunchHandoff.announceLate}.
   */
  readonly leave: () => void;
}

/** An attempt that was created after the student had already left the preparing screen. */
export interface LateAttempt {
  readonly attemptId: string;
  /** Query parameters the attempt page needs (challenge, student, way back). */
  readonly queryParams: Readonly<Record<string, string>>;
}

/** The authenticated student this hand-over belongs to, or the not-yet-bound/unscoped state. */
interface SessionIdentity {
  /**
   * False until the auth lifecycle binds an identity. Directly constructed instances (unit tests,
   * isolated tools) keep the legacy unscoped behaviour.
   */
  readonly known: boolean;
  readonly userId: string | null;
}

interface PendingLaunch {
  readonly ownerId: string | null;
  readonly progress: PracticalLaunchProgress;
}

interface OwnedLateAttempt extends LateAttempt {
  readonly ownerId: string | null;
}

/** The attempt the preparing screen created, with the challenge and rules it was launched from. */
interface LaunchedAttempt {
  readonly attemptId: string;
  readonly challengeId: string;
  readonly ownerId: string | null;
  readonly introRules?: IntroRules;
  readonly introStatement?: string;
}

/** The introduction fields a launch carries along. */
interface IntroFields {
  readonly introRules?: IntroRules;
  readonly introStatement?: string;
}

interface CodeRequest {
  readonly attemptId: string;
  readonly ownerId: string | null;
}

interface StagedLateOpen extends CodeRequest {
  /**
   * Session boundary the stage was created in. Any session change starts a new boundary, so a
   * navigation that resolves after a logout or an account switch can never confirm this stage,
   * even if the same student signs back in before the router answers.
   */
  readonly epoch: number;
}

/** How long a preparing screen just left still names the challenge of the attempt that follows. */
const LEFT_WINDOW_MS = 10_000;

/**
 * Hand-over between whoever starts a practical attempt (the roadmap and the course entry points)
 * and the launch screens. The starter shows the preparing screen as soon as the student clicks,
 * while the attempt is still being created, and tells it how it ended; when the attempt id
 * arrives, the attempt screen learns that it must ask for the pairing code on its own, once.
 *
 * Every late attempt is kept until the student explicitly opens or dismisses it: consecutive late
 * results must all stay recoverable, because each one already exists in the Motor and may have
 * consumed a life.
 *
 * The hand-over is bound to the authenticated student by {@link bindSession}. No state of a
 * previous student (preparing progress, automatic code request or late attempts) is ever exposed
 * to the next one, even when the Motor answers after a logout or an account switch. Late attempts
 * that arrive for a signed-out student are quarantined: they stay hidden from every other identity
 * and become available again only if that same student signs back in.
 *
 * It lives in memory on purpose: after a reload there is nothing in flight, the preparing screen
 * says so, and the attempt screen never asks for a code the student did not expect (a new code
 * invalidates the previous one).
 */
@Injectable({ providedIn: 'root' })
export class PracticalLaunchHandoff {
  private readonly pending = signal<PendingLaunch | null>(null);
  private readonly session = signal<SessionIdentity>({ known: false, userId: null });
  private readonly lateState = signal<readonly OwnedLateAttempt[]>([]);

  /** The attempt being created for the current student, or null when nothing is in flight. */
  readonly progress = computed(() => {
    const current = this.pending();
    return current && this.belongsToCurrentSession(current.ownerId) ? current.progress : null;
  });

  /**
   * The preparing screen the student just left, while its attempt was still being created. The
   * router destroys that screen (which calls `leave`) before the starter hands the attempt over,
   * so the hand-over reads the challenge from here. It only counts for a few seconds.
   */
  private readonly left = signal<LaunchedAttempt | null>(null);
  private leftTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly staged = signal<LaunchedAttempt | null>(null);

  /** The attempt the preparing screen handed over last, with the challenge it was created for. */
  private readonly finished = signal<LaunchedAttempt | null>(null);

  /**
   * Challenge whose preparing screen leads to this attempt: the staged attempt while the router
   * moves, or the attempt handed over after navigation. Null for an attempt opened another way.
   * @param attemptId attempt on the screen
   * @returns the challenge id, or null
   */
  launchedChallengeOf(attemptId: string | undefined): string | null {
    if (!attemptId) return null;
    const handed = this.finished();
    if (handed?.attemptId === attemptId && this.belongsToCurrentSession(handed.ownerId)) {
      return handed.challengeId;
    }
    const candidate = this.staged() ?? this.left();
    return candidate?.attemptId === attemptId && this.belongsToCurrentSession(candidate.ownerId)
      ? candidate.challengeId
      : null;
  }

  /** Rules attached to this launch, scoped to the current session and attempt. */
  introRulesOf(attemptId?: string): IntroRules | undefined {
    return this.introOf(attemptId, source => source.introRules);
  }

  /** Statement attached to this launch, scoped to the current session and attempt. */
  introStatementOf(attemptId?: string): string | undefined {
    return this.introOf(attemptId, source => source.introStatement);
  }

  /**
   * One field of the introduction for an attempt: from the launch in flight, else from the screen
   * just left, else from the attempt already handed over, always of the current session.
   */
  private introOf<T>(
    attemptId: string | undefined,
    pick: (source: IntroFields) => T,
  ): T | undefined {
    const progress = this.progress();
    if (!attemptId || this.staged()?.attemptId === attemptId)
      return progress ? pick(progress) : undefined;
    for (const candidate of [this.left(), this.finished()]) {
      if (candidate?.attemptId === attemptId && this.belongsToCurrentSession(candidate.ownerId)) {
        return pick(candidate);
      }
    }
    return undefined;
  }

  /** Every late attempt of the current student, oldest first. */
  readonly lateAttempts = computed<readonly LateAttempt[]>(() =>
    this.visibleLateAttempts().map(({ attemptId, queryParams }) => ({ attemptId, queryParams })),
  );

  /** The oldest late attempt of the current student, or null when there is none. */
  readonly lateAttempt = computed<LateAttempt | null>(() => this.lateAttempts()[0] ?? null);

  /**
   * Attempt whose automatic code request is armed for the student signed in right now, or null.
   * The attempt page watches it: a late attempt is armed only after the router confirms the
   * navigation, so a page created while the navigation is still in flight never spends the request
   * (and never sends a pairing-code POST) for a navigation that may yet fail.
   */
  readonly codeRequestAttemptId = computed<string | null>(() => {
    const request = this.codeRequest();
    return request !== null && this.belongsToCurrentSession(request.ownerId)
      ? request.attemptId
      : null;
  });

  private handlers: PracticalLaunchHandlers | null = null;
  private readonly codeRequest = signal<CodeRequest | null>(null);
  /** Late attempt whose navigation is still waiting for the router's verdict. */
  private stagedLateOpen: StagedLateOpen | null = null;
  /** Generational marker of the current session boundary, advanced by every session change. */
  private sessionEpoch = 0;

  /**
   * Binds the hand-over to the authenticated student. The auth lifecycle calls it when a session
   * is adopted and when it ends; repeating the same identity (a silent refresh) is a no-op.
   * @param userId authenticated student, or null once the session ended
   */
  bindSession(userId: string | null): void {
    const current = this.session();
    if (current.known && current.userId === userId) {
      return;
    }
    const pending = this.pending();
    const handlers = this.handlers;
    this.session.set({ known: true, userId });
    this.sessionEpoch += 1;
    this.handlers = null;
    this.pending.set(null);
    this.codeRequest.set(null);
    this.finished.set(null);
    this.clearLeft();
    this.staged.set(null);
    this.stagedLateOpen = null;
    if (pending !== null) {
      // The request outlives the session: tell the starter so a late answer is announced
      // (and quarantined) instead of opening an attempt for whoever is signed in next.
      handlers?.leave();
    }
  }

  /**
   * Starts showing the preparing screen for a challenge.
   * @param challengeId challenge whose attempt is being created
   * @param handlers how the screen retries or drops the request
   */
  begin(
    challengeId: string,
    handlers: PracticalLaunchHandlers,
    introRules?: IntroRules,
    introStatement?: string,
  ): void {
    // The screen just left is not cleared: its attempt can still arrive and must keep its own
    // challenge and rules, not the ones of this new launch (the window expires on its own).
    this.staged.set(null);
    this.handlers = handlers;
    this.pending.set({
      ownerId: this.session().userId,
      progress: {
        challengeId,
        phase: 'preparing',
        failure: null,
        ...(introRules ? { introRules } : {}),
        ...(introStatement ? { introStatement } : {}),
      },
    });
  }

  /** Stages the created attempt before navigation, without arming its code request. */
  stageAttempt(attemptId: string, challengeId: string): void {
    const current = this.pending();
    if (
      current?.progress.phase !== 'preparing' ||
      current.progress.challengeId !== challengeId ||
      !this.belongsToCurrentSession(current.ownerId)
    )
      return;
    this.staged.set({
      attemptId,
      challengeId,
      ownerId: current.ownerId,
      introRules: current.progress.introRules,
      introStatement: current.progress.introStatement,
    });
  }

  /**
   * The gate said whether the node lets this attempt use the AI assistant. Only the node's
   * effective permission travels: nothing is decided here.
   * @param allowed effective node AI permission the gate answered
   */
  describeAi(allowed: boolean): void {
    this.updateProgress(current => ({ ...current, aiAllowed: allowed }));
  }

  /**
   * The gate named another challenge than the node's own: the screen follows it.
   * @param challengeId challenge the attempt is really being created for
   */
  rebind(challengeId: string): void {
    this.updateProgress(current => ({ ...current, challengeId }));
  }

  /** Goes back to preparing after the student retried. */
  resume(): void {
    this.updateProgress(current => ({
      ...current,
      phase: 'preparing',
      failure: null,
      gitLinkRequired: false,
      retryIsSecondary: false,
    }));
  }

  /**
   * The request was refused.
   * @param failure the reason, in words
   * @param gitLinkRequired whether the student must link a Git account before trying again
   * @param retryIsSecondary whether retrying alone is unlikely to help, so it is demoted
   */
  fail(failure: string, gitLinkRequired = false, retryIsSecondary = false): void {
    this.updateProgress(current => ({
      ...current,
      phase: 'failed',
      failure,
      gitLinkRequired,
      retryIsSecondary,
    }));
  }

  /**
   * The attempt exists: the preparing screen is done and the attempt screen asks for a code.
   * @param attemptId attempt that was created
   */
  finish(attemptId: string): void {
    const recent = this.left();
    if (recent?.attemptId === attemptId) {
      // The attempt came from the screen just left. A launch that started since (another
      // challenge) is not this attempt's: its pending state, handlers and staged attempt stay.
      this.clearLeft();
      this.codeRequest.set({ attemptId, ownerId: recent.ownerId });
      this.finished.set({
        attemptId,
        challengeId: recent.challengeId,
        ownerId: recent.ownerId,
        introRules: recent.introRules,
        introStatement: recent.introStatement,
      });
      return;
    }
    const current = this.pending();
    const staged = this.staged();
    this.handlers = null;
    this.pending.set(null);
    this.clearLeft();
    this.staged.set(null);
    this.codeRequest.set({ attemptId, ownerId: current?.ownerId ?? null });
    // Challenge, owner and rules come from the launch in flight, when it is this attempt's.
    this.finished.set(
      current && (!staged || staged.attemptId === attemptId)
        ? {
            attemptId,
            challengeId: current.progress.challengeId,
            ownerId: current.ownerId,
            introRules: current.progress.introRules,
            introStatement: current.progress.introStatement,
          }
        : null,
    );
  }

  /** The student asked to try again after a failure. */
  retry(): void {
    if (this.progress()?.phase === 'failed') {
      this.handlers?.retry();
    }
  }

  /**
   * The preparing screen was left. Nothing is dropped: the starter keeps its request and, if the
   * attempt arrives later, announces it so the student can open it.
   */
  leave(): void {
    const current = this.pending();
    const handlers = this.handlers;
    this.handlers = null;
    this.pending.set(null);
    const staged = this.staged();
    this.clearLeft();
    this.staged.set(null);
    if (
      current?.progress.phase === 'preparing' &&
      staged?.challengeId === current.progress.challengeId
    ) {
      this.left.set(staged);
      this.leftTimer = setTimeout(() => this.clearLeft(), LEFT_WINDOW_MS);
    }
    if (current && this.belongsToCurrentSession(current.ownerId)) {
      handlers?.leave();
    }
  }

  private clearLeft(): void {
    if (this.leftTimer !== null) clearTimeout(this.leftTimer);
    this.leftTimer = null;
    this.left.set(null);
  }

  /**
   * The attempt was created after the student left: keeps it so a persistent notice can offer it.
   * It is attributed to the student named by the attempt (the Motor start command carries it) so a
   * completion that arrives after a logout or an account switch never reaches the wrong student.
   * @param attempt the attempt that exists now
   */
  announceLate(attempt: LateAttempt): void {
    const ownerId = attempt.queryParams['alumnoId'] ?? this.session().userId;
    this.lateState.update(current => [
      ...current.filter(item => item.attemptId !== attempt.attemptId),
      { attemptId: attempt.attemptId, queryParams: attempt.queryParams, ownerId },
    ]);
  }

  /**
   * The student closed a late attempt without opening it.
   * @param attemptId attempt to forget; the oldest one when omitted
   */
  dismissLate(attemptId?: string): void {
    const target = this.pickVisibleLateAttempt(attemptId);
    if (target === null) {
      return;
    }
    this.lateState.update(current => current.filter(item => item.attemptId !== target.attemptId));
    if (this.codeRequest()?.attemptId === target.attemptId) {
      this.codeRequest.set(null);
    }
    if (this.stagedLateOpen?.attemptId === target.attemptId) {
      this.stagedLateOpen = null;
    }
  }

  /**
   * The student chose to open a late attempt: the attempt page then asks for the pairing code
   * by itself, once, as it does after the normal flow.
   * @param attemptId attempt to open; the oldest one when omitted
   * @returns the attempt to open, or null when there is none
   */
  takeLate(attemptId?: string): LateAttempt | null {
    const target = this.prepareLateOpen(attemptId);
    if (target !== null) {
      this.confirmLateOpen(target.attemptId);
    }
    return target;
  }

  /**
   * Stages opening a late attempt without consuming its notice or arming its code request yet.
   * The notice is only forgotten, and the request only armed, once the router confirms the
   * navigation (see {@link confirmLateOpen}). A refused navigation releases the stage with
   * {@link cancelLateOpen}, so the attempt stays recoverable and no code request is spent on a
   * page the student never saw.
   * @param attemptId attempt to open; the oldest one when omitted
   * @returns the attempt to open, or null when there is none
   */
  prepareLateOpen(attemptId?: string): LateAttempt | null {
    const target = this.pickVisibleLateAttempt(attemptId);
    if (target === null) {
      return null;
    }
    this.stagedLateOpen = {
      attemptId: target.attemptId,
      ownerId: target.ownerId,
      epoch: this.sessionEpoch,
    };
    return { attemptId: target.attemptId, queryParams: target.queryParams };
  }

  /**
   * The router confirmed the navigation: the late attempt was opened, so its notice is gone and
   * the page may request the pairing code. Only the stage created by this very navigation, in the
   * current session boundary, may be confirmed: a stale verdict from before a logout or an account
   * switch is ignored, so it can never consume a quarantined notice or arm a request in the new
   * session (not even for the same student). One quarantined by a session change therefore stays
   * recoverable for its own student.
   * @param attemptId attempt whose navigation succeeded
   */
  confirmLateOpen(attemptId: string): void {
    const staged = this.stagedLateOpen;
    if (staged?.attemptId !== attemptId || staged.epoch !== this.sessionEpoch) {
      return;
    }
    this.stagedLateOpen = null;
    const target = this.pickVisibleLateAttempt(attemptId);
    if (target?.ownerId !== staged.ownerId) {
      return;
    }
    this.codeRequest.set({ attemptId, ownerId: target.ownerId });
    this.lateState.update(current => current.filter(item => item.attemptId !== attemptId));
  }

  /**
   * The router refused or failed the navigation: the notice is kept and no code request was ever
   * armed, because the attempt page was not confirmed. Releasing the stage is enough for the
   * student to try again without losing the automatic request.
   * @param attemptId attempt whose navigation did not happen
   */
  cancelLateOpen(attemptId: string): void {
    if (this.stagedLateOpen?.attemptId === attemptId) {
      this.stagedLateOpen = null;
    }
  }

  /**
   * Whether the attempt screen must request the pairing code by itself. True once per start.
   * @param attemptId attempt the screen was opened for
   * @returns true only for the attempt that was just created from the preparing screen and, for a
   * late attempt, only after the router confirmed its navigation
   */
  consumeCodeRequest(attemptId: string): boolean {
    const request = this.codeRequest();
    if (request?.attemptId !== attemptId) {
      return false;
    }
    const session = this.session();
    if (session.known && (session.userId === null || request.ownerId !== session.userId)) {
      return false;
    }
    this.codeRequest.set(null);
    return true;
  }

  private updateProgress(
    update: (current: PracticalLaunchProgress) => PracticalLaunchProgress,
  ): void {
    const current = this.pending();
    if (current === null || !this.belongsToCurrentSession(current.ownerId)) {
      return;
    }
    this.pending.set({ ...current, progress: update(current.progress) });
  }

  /** True when no identity was bound yet, or when the owner is the student signed in right now. */
  private belongsToCurrentSession(ownerId: string | null): boolean {
    const session = this.session();
    return !session.known || (session.userId !== null && session.userId === ownerId);
  }

  private visibleLateAttempts(): readonly OwnedLateAttempt[] {
    const session = this.session();
    if (!session.known) {
      return this.lateState();
    }
    if (session.userId === null) {
      return [];
    }
    return this.lateState().filter(item => item.ownerId === session.userId);
  }

  private pickVisibleLateAttempt(attemptId?: string): OwnedLateAttempt | null {
    const visible = this.visibleLateAttempts();
    return attemptId === undefined
      ? (visible[0] ?? null)
      : (visible.find(item => item.attemptId === attemptId) ?? null);
  }
}
