import { canonicalizeJcs, err, isDigest, ok, type Digest, type Result } from '@tpi/contracts';
import type {
  AppQuitEvent,
  EnvDegradedComponent,
  EnvDegradedEvent,
  EnvReportedEvent,
  EnvReportedPayload,
  IdeRestartedEvent,
} from './ports/app-event-sink';
import type { ImageOrigin } from './ports/image-source';

/**
 * Builders of the events the app hands to telemetry about the environment (DSK-015, DSK-019;
 * CON-101, CON-111). Pure: the facts are gathered by the setup, the envelope is the transport's.
 */

const STACK_HASH_PATTERN = /^[0-9a-f]{64}$/;

export interface EnvReportInput {
  readonly appVersion: string;
  readonly os: string;
  readonly dockerVersion: string;
  /** The IDE image that actually started, and what its digest is. */
  readonly ide: { readonly digest: Digest; readonly origin: ImageOrigin };
  /** Verified digests of the toolchain images that actually run (any order, duplicates allowed). */
  readonly toolchainImageDigests: readonly Digest[];
  /** Lowercase hex SHA-256 of the JCS of the stack as delivered. */
  readonly stackHash: string;
}

/**
 * `ENV_REPORTED` (CON-101). Every digest must be `sha256:<64 hex>` and `stackHash` 64 lowercase hex
 * characters: a value that is not is reported as an error, never repaired. The toolchain digests come
 * out sorted and unique, so the same environment always reports the same payload.
 *
 * The origin of the IDE image (registry digest or local build id) is NOT part of the payload: it
 * rides in `annotations`, for the app's own log and screen, until the contract has a field for it.
 */
export function buildEnvReportedEvent(
  input: EnvReportInput,
): Result<EnvReportedEvent, readonly string[]> {
  const problems: string[] = [];
  const text = (value: string, field: string): void => {
    if (value.trim() === '') problems.push(`${field} must not be empty`);
  };
  text(input.appVersion, 'appVersion');
  text(input.os, 'os');
  text(input.dockerVersion, 'dockerVersion');
  if (!isDigest(input.ide.digest))
    problems.push('ideImageDigest must be sha256:<64 lowercase hex>');
  input.toolchainImageDigests.forEach((digest, index) => {
    if (!isDigest(digest)) {
      problems.push(`toolchainImageDigests[${String(index)}] must be sha256:<64 lowercase hex>`);
    }
  });
  if (!STACK_HASH_PATTERN.test(input.stackHash)) {
    problems.push('stackHash must be 64 lowercase hex characters');
  }
  if (problems.length > 0) return err(problems);

  const payload: EnvReportedPayload = {
    appVersion: input.appVersion,
    os: input.os,
    dockerVersion: input.dockerVersion,
    ideImageDigest: input.ide.digest,
    toolchainImageDigests: [...new Set(input.toolchainImageDigests)].sort(),
    stackHash: input.stackHash,
  };
  return ok({
    type: 'ENV_REPORTED',
    typeVersion: 1,
    source: 'APP',
    payload,
    annotations: { ideImageOrigin: input.ide.origin },
  });
}

/**
 * The de-duplication key of a report (design 2.4): the SHA-256 of the JCS canonical JSON of the
 * payload, per session. `hashText` hashes the UTF-8 bytes of a string; the core has no crypto.
 */
export function envReportHash(
  payload: EnvReportedPayload,
  hashText: (text: string) => string,
): string {
  return hashText(canonicalizeJcs(payload));
}

const iso = (epochMs: number): string => new Date(epochMs).toISOString();

/** `ENV_DEGRADED` (CON-111): something that was running stopped unexpectedly. */
export function buildEnvDegradedEvent(input: {
  readonly component: EnvDegradedComponent;
  readonly reason: string;
  readonly detectedAtMs: number;
}): EnvDegradedEvent {
  return {
    type: 'ENV_DEGRADED',
    typeVersion: 1,
    source: 'APP',
    payload: {
      component: input.component,
      reason: input.reason,
      detectedAt: iso(input.detectedAtMs),
    },
  };
}

/** `APP_QUIT` (proposed): the student quit during an attempt or the setup, before the release starts. */
export function buildAppQuitEvent(input: {
  readonly quitAtMs: number;
  readonly during: 'attempt' | 'setup';
}): AppQuitEvent {
  return {
    type: 'APP_QUIT',
    typeVersion: 1,
    source: 'APP',
    payload: { quitAt: iso(input.quitAtMs), during: input.during },
  };
}

/** `IDE_RESTARTED` (CON-111): the IDE container was started again over the same workspace. */
export function buildIdeRestartedEvent(input: {
  readonly previousStartedAt: string;
  readonly restartedAtMs: number;
  readonly reason?: string;
}): IdeRestartedEvent {
  return {
    type: 'IDE_RESTARTED',
    typeVersion: 1,
    source: 'APP',
    payload: {
      previousStartedAt: input.previousStartedAt,
      restartedAt: iso(input.restartedAtMs),
      ...(input.reason === undefined ? {} : { reason: input.reason }),
    },
  };
}
