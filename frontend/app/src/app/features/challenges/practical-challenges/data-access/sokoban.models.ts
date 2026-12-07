/**
 * Wire contracts of the Sokoban "code gates" minigame (el equipo del módulo). The backend speaks
 * snake_case and the case-converter interceptor hands these shapes to the app
 * in camelCase, so the interfaces below mirror the Java DTOs one to one.
 */

/** The four moves the server accepts. */
export type SokobanDirection = 'up' | 'down' | 'left' | 'right';

/** Every direction, in the order the controls are announced. */
export const SOKOBAN_DIRECTIONS: readonly SokobanDirection[] = ['up', 'down', 'left', 'right'];

/** A zero-based grid position. */
export interface SokobanCell {
  readonly row: number;
  readonly col: number;
}

/** A gate as the student sees it: topic and statement, never the patterns. */
export interface SokobanGate extends SokobanCell {
  readonly id: string;
  readonly topic: string;
  readonly description: string;
}

/** The level of a challenge without any answer-related data. */
export interface SokobanLevel {
  readonly challengeId: string;
  readonly gridWidth: number;
  readonly gridHeight: number;
  readonly walls: readonly SokobanCell[];
  readonly playerStart: SokobanCell;
  readonly boxStart: SokobanCell;
  readonly goal: SokobanCell;
  readonly gates: readonly SokobanGate[];
}

/** The gate that stopped the last move, so the snippet popup can open. */
export interface SokobanBlockedGate {
  readonly id: string;
  readonly topic: string;
  readonly description: string;
}

/**
 * Attempt state of the student. The server is the only authority: the screen
 * renders exactly what comes back and never predicts a move.
 */
export interface SokobanAttemptState {
  readonly challengeId: string;
  readonly player: SokobanCell;
  readonly playerDir: SokobanDirection;
  readonly box: SokobanCell;
  readonly unlockedGateIds: readonly string[];
  readonly gatesResolved: number;
  readonly totalGates: number;
  readonly solved: boolean;
  /** Informative only: it is not connected to the grading flow. */
  readonly score: number;
  readonly startedAt: string;
  readonly completedAt?: string;
  /** Present only in a move response that was stopped by a locked gate. */
  readonly blockedByGate?: SokobanBlockedGate;
}

/** Body of a gate attempt: the snippet and the move that lands on the gate. */
export interface SokobanGateAttemptRequest {
  readonly code: string;
  readonly direction: SokobanDirection;
}

/** Outcome of a gate attempt. A failed one carries only what is missing. */
export interface SokobanGateAttemptResult {
  readonly passed: boolean;
  readonly failedChecks: readonly string[];
  /** Present only when the attempt passed. */
  readonly state?: SokobanAttemptState;
}
