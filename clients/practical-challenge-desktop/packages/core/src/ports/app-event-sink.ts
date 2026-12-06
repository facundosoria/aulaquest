import type { Digest } from '@tpi/contracts';
import type { ImageOrigin } from './image-source';

/**
 * Events the APP (not the agent, not the Runner) produces about the environment: CON-101 and
 * CON-111, `source: 'APP'`, `stream: CLIENT`. Only the typed payloads live here; the envelope (ids,
 * sequence, signature chain, CON-001) is added by the telemetry transport, which is owned by the
 * telemetry agent (desktop PR #9). The app hands events to it through `AppEventSink`.
 */

/** CON-101. Every digest is `sha256:<64 hex>`; `stackHash` is lowercase hex, 64 characters. */
export interface EnvReportedPayload {
  readonly appVersion: string;
  readonly os: string;
  readonly dockerVersion: string;
  /** The digest of the IDE image that actually started (registry digest, or the image id of a local build). */
  readonly ideImageDigest: Digest;
  /** The verified digests of the toolchain images that actually run: sorted, unique. */
  readonly toolchainImageDigests: readonly Digest[];
  /** SHA-256 (lowercase hex) of the RFC 8785 canonical JSON of the stack as delivered (CON-002). */
  readonly stackHash: string;
}

export type EnvDegradedComponent = 'DOCKER' | 'IDE' | 'TOOLCHAIN' | 'SERVICE';

/** CON-111. */
export interface EnvDegradedPayload {
  readonly component: EnvDegradedComponent;
  /** A short machine-readable reason (`daemon-unavailable`). Never a message, a path or a URL. */
  readonly reason: string;
  /** ISO-8601 UTC, millisecond precision. */
  readonly detectedAt: string;
}

/** CON-111. Both instants are ISO-8601 UTC with millisecond precision. */
export interface IdeRestartedPayload {
  readonly previousStartedAt: string;
  readonly restartedAt: string;
  /** `APP_RESTART` after the app was restarted, `USER_RESTART` when the student prepared the environment again. */
  readonly reason?: string;
}

/**
 * Facts about an event that the app keeps for itself (its log, its screen) and that are NOT part of
 * the wire payload. The transport sends `payload` and nothing else.
 */
export interface EnvReportedAnnotations {
  /**
   * What `ideImageDigest` is. In a development build it is the id of a locally built image, which no
   * registry can resolve; a contract field for it (`ideImageOrigin`) is only proposed (design section
   * 5), so until the contract accepts it, it stays here.
   */
  readonly ideImageOrigin: ImageOrigin;
}

interface AppEventBase {
  readonly typeVersion: 1;
  readonly source: 'APP';
}

export interface EnvReportedEvent extends AppEventBase {
  readonly type: 'ENV_REPORTED';
  readonly payload: EnvReportedPayload;
  readonly annotations: EnvReportedAnnotations;
}

export interface EnvDegradedEvent extends AppEventBase {
  readonly type: 'ENV_DEGRADED';
  readonly payload: EnvDegradedPayload;
}

export interface IdeRestartedEvent extends AppEventBase {
  readonly type: 'IDE_RESTARTED';
  readonly payload: IdeRestartedPayload;
}

/**
 * PROPOSED, not yet in CON-111 (review F11): the student quit the app while an attempt (or the setup)
 * was in progress, which behaves as a suspend. It gives the teacher an explanation for the gap that
 * follows instead of an unexplained silence. Until the contract owners accept a type for it, the
 * transport must keep it local (queue and log) and not put it on the wire.
 */
export interface AppQuitPayload {
  /** ISO-8601 UTC, millisecond precision. */
  readonly quitAt: string;
  readonly during: 'attempt' | 'setup';
}

export interface AppQuitEvent extends AppEventBase {
  readonly type: 'APP_QUIT';
  readonly payload: AppQuitPayload;
}

export type AppEvent = EnvReportedEvent | EnvDegradedEvent | IdeRestartedEvent | AppQuitEvent;

/**
 * What a sink did with an event. `handed`: the transport has it. `queued`: it is held in memory
 * until a transport takes it, so the caller must not treat it as delivered.
 */
export type AppEventReceipt = 'handed' | 'queued';

/**
 * Where the app hands its events (design `environment-setup`, section 10). It never blocks the
 * setup: a sink that cannot deliver now queues. It rejects only when it cannot even queue.
 *
 * Serves: DSK-015, DSK-019.
 */
export interface AppEventSink {
  append(event: AppEvent): Promise<AppEventReceipt>;
}
