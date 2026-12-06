import { HttpContext } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import type { I18nParams } from '../../../../core/i18n';

import { SokobanFailureKind, classifySokobanFailure } from './sokoban-errors';
import { SokobanApiService, sokobanPublicLevelEndpoint } from './sokoban-api.service';
import {
  SokobanAttemptState,
  SokobanBlockedGate,
  SokobanCell,
  SokobanDirection,
  SokobanLevel,
} from './sokoban.models';

/** What the screen is showing. */
export type SokobanPhase = 'loading' | 'ready' | 'not-configured' | 'error';

/** Kind of an entry of the event log; each one has its own glyph, never only a color. */
export type SokobanLogKind =
  'start' | 'wall' | 'blocked' | 'gate-ok' | 'gate-fail' | 'win' | 'info' | 'error';

/** One line of the event log, kept as a translation key so a language switch retranslates it. */
export interface SokobanLogEntry {
  readonly id: number;
  readonly kind: SokobanLogKind;
  readonly messageKey: string;
  readonly params?: I18nParams;
}

/** The gate whose snippet popup is open and the move that landed on it. */
export interface SokobanPendingGate {
  readonly gate: SokobanBlockedGate;
  readonly direction: SokobanDirection;
}

/** Maximum entries kept in the event log. */
export const SOKOBAN_LOG_LIMIT = 50;

const STEP: Record<SokobanDirection, SokobanCell> = {
  up: { row: -1, col: 0 },
  down: { row: 1, col: 0 },
  left: { row: 0, col: -1 },
  right: { row: 0, col: 1 },
};

const sameCell = (a: SokobanCell, b: SokobanCell): boolean => a.row === b.row && a.col === b.col;

/** Drops the transient `blockedByGate` flag: it describes one answer, not the state. */
const withoutBlockedGate = (state: SokobanAttemptState): SokobanAttemptState => {
  const { blockedByGate: _blockedByGate, ...rest } = state;
  return rest;
};

/**
 * State and orchestration of one Sokoban game. The server is the only
 * authority: every action sends a direction or a snippet and the screen
 * renders the state that comes back, with no local prediction. The event log
 * is derived from comparing the previous and the returned state.
 *
 * Provided by the page, so a new visit starts from scratch.
 */
@Injectable()
export class SokobanGameStore {
  private readonly http = inject(HttpGenericService);
  private readonly api = inject(SokobanApiService);

  private readonly challengeId = signal<string | undefined>(undefined);
  private nextLogId = 0;

  /** Public level of the challenge (no patterns). Disabled until a challenge is opened. */
  readonly levelResource = this.http.resource<SokobanLevel>(() => {
    const id = this.challengeId();
    return id
      ? {
          url: sokobanPublicLevelEndpoint(id),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /** State of the attempt as the server last returned it. */
  readonly attempt = signal<SokobanAttemptState | null>(null);
  /** Failure of the call that starts the attempt, if any. */
  private readonly startFailure = signal<SokobanFailureKind | null>(null);
  private readonly starting = signal(false);
  /** A move, a reset or a resync is in flight. */
  readonly busy = signal(false);
  /** The gate whose snippet popup is open. */
  readonly pendingGate = signal<SokobanPendingGate | null>(null);
  /** A gate attempt is in flight. */
  readonly gateSubmitting = signal(false);
  /** What the last failed snippet is missing. */
  readonly gateFeedback = signal<readonly string[]>([]);
  /** Unexpected failure of the last gate attempt, shown in the popup. */
  readonly gateFailure = signal<SokobanFailureKind | null>(null);
  /** Whether the reset confirmation is open. */
  readonly resetConfirmOpen = signal(false);
  /** The box reached the goal during this visit (drives the confetti). */
  readonly justSolved = signal(false);
  /** Translation key of the last unexpected failure of a move or reset. */
  readonly actionErrorKey = signal<string | null>(null);
  /** Translation key of the notice that the game was synced with the server, or null. */
  readonly syncNoticeKey = signal<string | null>(null);
  /** Event log, newest first. */
  readonly events = signal<readonly SokobanLogEntry[]>([]);

  readonly level = computed(() =>
    this.levelResource.hasValue() ? (this.levelResource.value() ?? null) : null,
  );

  readonly phase = computed<SokobanPhase>(() => {
    const failure = this.levelFailure() ?? this.startFailure();
    if (failure === 'level-not-configured') return 'not-configured';
    if (failure) return 'error';
    return this.level() && this.attempt() ? 'ready' : 'loading';
  });

  readonly solved = computed(() => this.attempt()?.solved ?? false);

  /** Whether any popup is up; the keyboard of the game stays out of their way. */
  readonly overlayOpen = computed(() => this.pendingGate() !== null || this.resetConfirmOpen());

  /** No input reaches the server while this is true. */
  readonly inputLocked = computed(
    () => this.phase() !== 'ready' || this.busy() || this.overlayOpen() || this.solved(),
  );

  /** Ids of the gates already solved. */
  readonly unlockedGateIds = computed(() => new Set(this.attempt()?.unlockedGateIds ?? []));

  private readonly levelFailure = computed<SokobanFailureKind | null>(() => {
    const error = this.levelResource.error();
    return error ? classifySokobanFailure(error) : null;
  });

  constructor() {
    // Once the level is known, the attempt starts (idempotent on the server).
    effect(() => {
      const id = this.challengeId();
      if (id && this.level()) untracked(() => this.beginAttempt(id));
    });
  }

  /**
   * Opens the game of a challenge, discarding any previous one.
   * @param challengeId challenge identifier
   */
  open(challengeId: string): void {
    this.attempt.set(null);
    this.startFailure.set(null);
    this.events.set([]);
    this.pendingGate.set(null);
    this.resetConfirmOpen.set(false);
    this.justSolved.set(false);
    this.actionErrorKey.set(null);
    this.syncNoticeKey.set(null);
    this.challengeId.set(challengeId);
  }

  /** Retries whatever failed: the level read or the start of the attempt. */
  retry(): void {
    const id = this.challengeId();
    if (!id) return;
    this.startFailure.set(null);
    if (this.levelFailure()) this.levelResource.reload();
    else this.beginAttempt(id);
  }

  /**
   * Asks the server for one step. A wall, a blocked push or a locked gate come
   * back as ordinary answers; a locked gate opens the snippet popup.
   * @param direction the requested direction
   */
  move(direction: SokobanDirection): void {
    const id = this.challengeId();
    const before = this.attempt();
    if (!id || !before || this.inputLocked()) return;
    this.busy.set(true);
    this.actionErrorKey.set(null);
    this.syncNoticeKey.set(null);
    this.api.move(id, direction).subscribe({
      next: after => {
        this.busy.set(false);
        this.attempt.set(withoutBlockedGate(after));
        this.logMove(before, after, direction);
      },
      error: () => this.failAction('sokoban.errors.move'),
    });
  }

  /**
   * Sends the snippet of the open gate. A failed snippet keeps the popup open
   * with what is missing; a passed one applies the move the server resolved.
   * @param code the snippet written by the student
   */
  submitGate(code: string): void {
    const id = this.challengeId();
    const pending = this.pendingGate();
    if (!id || !pending || this.gateSubmitting()) return;
    this.gateSubmitting.set(true);
    this.gateFailure.set(null);
    this.api.attemptGate(id, pending.gate.id, { code, direction: pending.direction }).subscribe({
      next: result => {
        this.gateSubmitting.set(false);
        if (!result.passed) {
          this.gateFeedback.set(result.failedChecks);
          this.log('gate-fail', 'sokoban.log.gateFail', { topic: pending.gate.topic });
          return;
        }
        this.applyAfterGate(result.state, pending);
      },
      error: (error: unknown) => this.failGate(error, id),
    });
  }

  /** Closes the snippet popup without sending anything. */
  cancelGate(): void {
    if (this.gateSubmitting()) return;
    this.closeGate();
  }

  /** Opens the confirmation that precedes a reset. */
  requestReset(): void {
    if (this.busy() || this.pendingGate()) return;
    this.resetConfirmOpen.set(true);
  }

  /** Closes the reset confirmation. */
  cancelReset(): void {
    this.resetConfirmOpen.set(false);
  }

  /** Returns the attempt to the initial layout once the student confirmed. */
  confirmReset(): void {
    const id = this.challengeId();
    if (!id || this.busy()) return;
    this.busy.set(true);
    this.actionErrorKey.set(null);
    this.syncNoticeKey.set(null);
    this.api.reset(id).subscribe({
      next: state => {
        this.busy.set(false);
        this.resetConfirmOpen.set(false);
        this.justSolved.set(false);
        this.attempt.set(withoutBlockedGate(state));
        this.log('info', 'sokoban.log.reset');
      },
      error: () => {
        this.resetConfirmOpen.set(false);
        this.failAction('sokoban.errors.reset');
      },
    });
  }

  private beginAttempt(id: string): void {
    if (this.attempt() || this.starting() || this.startFailure()) return;
    this.starting.set(true);
    this.api.start(id).subscribe({
      next: state => {
        this.starting.set(false);
        this.attempt.set(withoutBlockedGate(state));
        const resumed = state.gatesResolved > 0 || state.solved;
        this.log('start', resumed ? 'sokoban.log.resumed' : 'sokoban.log.started', {
          resolved: state.gatesResolved,
          total: state.totalGates,
        });
      },
      error: (error: unknown) => {
        this.starting.set(false);
        this.startFailure.set(classifySokobanFailure(error));
      },
    });
  }

  private logMove(
    before: SokobanAttemptState,
    after: SokobanAttemptState,
    direction: SokobanDirection,
  ): void {
    const gate = after.blockedByGate;
    if (gate) {
      this.openGate({ gate, direction });
      this.log('blocked', 'sokoban.log.blocked', { topic: gate.topic });
      return;
    }
    if (after.solved && !before.solved) {
      this.celebrate();
      return;
    }
    if (sameCell(before.player, after.player)) {
      this.log(
        'wall',
        this.isBoxAhead(before, direction) ? 'sokoban.log.boxStuck' : 'sokoban.log.wall',
      );
    }
  }

  private applyAfterGate(
    state: SokobanAttemptState | undefined,
    pending: SokobanPendingGate,
  ): void {
    const before = this.attempt();
    if (state) this.attempt.set(withoutBlockedGate(state));
    this.closeGate();
    this.log('gate-ok', 'sokoban.log.gateOk', { topic: pending.gate.topic });
    if (state?.solved && !before?.solved) this.celebrate();
  }

  private celebrate(): void {
    this.justSolved.set(true);
    this.log('win', 'sokoban.log.win');
  }

  private failGate(error: unknown, challengeId: string): void {
    this.gateSubmitting.set(false);
    const kind = classifySokobanFailure(error);
    if (kind !== 'gate-position-mismatch') {
      this.gateFailure.set(kind);
      return;
    }
    // The server disagrees about where the player is: take its word for it.
    this.closeGate();
    this.log('error', 'sokoban.log.mismatch');
    // The log only reaches screen readers: whoever looks at the board needs to see it too.
    this.syncNoticeKey.set('sokoban.log.mismatch');
    this.busy.set(true);
    this.api.start(challengeId).subscribe({
      next: state => {
        this.busy.set(false);
        this.attempt.set(withoutBlockedGate(state));
      },
      error: () => this.failAction('sokoban.errors.move'),
    });
  }

  private failAction(messageKey: string): void {
    this.busy.set(false);
    this.actionErrorKey.set(messageKey);
    this.log('error', messageKey);
  }

  private openGate(pending: SokobanPendingGate): void {
    this.gateFeedback.set([]);
    this.gateFailure.set(null);
    this.pendingGate.set(pending);
  }

  private closeGate(): void {
    this.pendingGate.set(null);
    this.gateFeedback.set([]);
    this.gateFailure.set(null);
  }

  private isBoxAhead(state: SokobanAttemptState, direction: SokobanDirection): boolean {
    const step = STEP[direction];
    return sameCell(
      { row: state.player.row + step.row, col: state.player.col + step.col },
      state.box,
    );
  }

  private log(kind: SokobanLogKind, messageKey: string, params?: I18nParams): void {
    const entry: SokobanLogEntry = { id: this.nextLogId++, kind, messageKey, params };
    this.events.update(events => [entry, ...events].slice(0, SOKOBAN_LOG_LIMIT));
  }
}
