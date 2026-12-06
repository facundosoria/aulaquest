/**
 * Runner events (CON-104). Only the typed payloads live here: the event envelope (CON-001: ids,
 * sequence, signature chain) is added by the telemetry agent when the events enter the chain.
 */

import type { RunLauncher } from './ai-events';

export const RUN_KINDS = ['BUILD', 'RUN', 'TEST'] as const;
export type RunKind = (typeof RUN_KINDS)[number];

/** Why a run ended. `DAEMON_ERROR` means the container engine failed while the run was in progress. */
export const RUN_TERMINATIONS = ['EXIT', 'TIMEOUT', 'OOM', 'CANCELLED', 'DAEMON_ERROR'] as const;
export type RunTermination = (typeof RUN_TERMINATIONS)[number];

/**
 * UNTRUSTED, informational only. It is parsed from the student's own stdout (the command runs in
 * a container the student controls), so it must never be used for grading or any decision; the
 * backend grades from its own trusted sources.
 */
export interface TestSummary {
  readonly passed: number;
  readonly failed: number;
  readonly skipped: number;
}

/**
 * Outcome of a development build as the runner's Maven observer could classify it. `UNKNOWN` is a
 * first-class answer: a non-zero exit code is never assumed to be a compilation error.
 */
export const BUILD_OUTCOMES = [
  'SUCCESS',
  'UP_TO_DATE',
  'COMPILE_ERROR',
  'TEST_COMPILE_ERROR',
  'TEST_FAILED',
  'DEPENDENCY',
  'CANCELLED',
  'TIMEOUT',
  'OOM',
  'DAEMON_ERROR',
  'UNKNOWN',
] as const;
export type BuildOutcome = (typeof BUILD_OUTCOMES)[number];

/** What the observer saw, with the marker ids that decided the outcome (bounded, for review). */
export interface BuildObservation {
  readonly outcome: BuildOutcome;
  /** Last Maven plugin goal the build reached, e.g. `compiler:3.13.0:testCompile`. */
  readonly lastGoal?: string;
  readonly evidence: readonly string[];
}

/** Fields shared by both events. */
export interface RunEventBase {
  readonly runId: string;
  readonly kind: RunKind;
  readonly toolchainAlias: string;
  /** The digest the toolchain image is pinned to in the stack (`sha256:<hex>`). */
  readonly imageDigest: string;
  /** The command line as requested, argv joined by single spaces (display form, not for execution). */
  readonly command: string;
  /**
   * The container port a long-lived dev server (`ng serve`, `vite`) listens on. Present only on the
   * runs of a declared-port server, which keep `kind=RUN`; absent on every one-shot run. The host
   * port is allocated per run and is not reported.
   */
  readonly serverPort?: number;
}

export interface RunStartedPayload extends RunEventBase {
  /**
   * Who started the run: `AGENT` for the assistant's terminal, `STUDENT` otherwise. Only present for a
   * session whose consent discloses it (version 6 on); the app removes it for older consents.
   */
  readonly launchedBy?: RunLauncher;
}

export interface RunFinishedPayload extends RunEventBase {
  /** `null` when the process never produced one (daemon error, killed before it could report). */
  readonly exitCode: number | null;
  readonly durationMs: number;
  readonly terminatedBy: RunTermination;
  readonly testSummary?: TestSummary;
  /** Maven build classification when the run observed a build or test phase. */
  readonly build?: BuildObservation;
}

export interface RunStartedEvent {
  readonly type: 'RUN_STARTED';
  readonly typeVersion: 1;
  readonly payload: RunStartedPayload;
}

export interface RunFinishedEvent {
  readonly type: 'RUN_FINISHED';
  readonly typeVersion: 1;
  readonly payload: RunFinishedPayload;
}

/** Who attempted the blocked connection (CON-110). */
export const EGRESS_ORIGINS = ['RUNNER', 'IDE'] as const;
export type EgressOrigin = (typeof EGRESS_ORIGINS)[number];

/**
 * Transport of a blocked connection as the egress proxy saw it: `tcp` is a `CONNECT` tunnel (HTTPS
 * and anything else), `http` a plain proxied request. CON-110 leaves the values open.
 */
export const EGRESS_PROTOCOLS = ['tcp', 'http'] as const;
export type EgressProtocol = (typeof EGRESS_PROTOCOLS)[number];

/**
 * `EGRESS_BLOCKED` (CON-110). `count` is aggregated per destination within a batch window; the
 * payload never carries request bodies or URLs, only where the connection was headed.
 */
export interface EgressBlockedPayload {
  readonly origin: EgressOrigin;
  /** The run that made the attempt, when it could be attributed (best effort). */
  readonly runId?: string;
  readonly destinationHost: string;
  readonly destinationPort: number;
  readonly protocol: EgressProtocol;
  readonly count: number;
}

export interface EgressBlockedEvent {
  readonly type: 'EGRESS_BLOCKED';
  readonly typeVersion: 1;
  readonly payload: EgressBlockedPayload;
}

export type RunEvent = RunStartedEvent | RunFinishedEvent | EgressBlockedEvent;
