import { readFile, rm } from 'node:fs/promises';
import {
  SETUP_STEP_IDS,
  type SetupFailureClass,
  type SetupRecord,
  type SetupStateStorePort,
} from '@tpi/core';
import { writeFileAtomic } from './atomic-write';

const FAILURE_CLASSES: readonly SetupFailureClass[] = [
  'CHECK_CONNECTION',
  'RETRY_LATER',
  'START_DOCKER',
  'DOCKER_PERMISSION',
  'FREE_DISK',
  'SESSION_ENDED',
  'ATTEMPT_CLOSED',
  'CHALLENGE_CONFIG',
  'ENVIRONMENT_BROKEN',
  'WORKSPACE_CONFLICT',
  'WORKSPACE_PROVISIONING',
  'WORKSPACE_FAILED',
];

/** The file operations the store needs, so a test can fail them. */
export interface SetupStateIo {
  read(file: string): Promise<string>;
  /** Writes `content` so a reader sees the old file or the new one, never half of it. */
  writeAtomic(file: string, content: string): Promise<void>;
  remove(file: string): Promise<void>;
}

const defaultIo: SetupStateIo = {
  read: (file) => readFile(file, 'utf8'),
  // Queued per file, fsynced, unique temporary name, bounded retry on Windows sharing errors.
  writeAtomic: (file, content) => writeFileAtomic(file, content),
  remove: (file) => rm(file, { force: true }),
};

const isText = (value: unknown): value is string => typeof value === 'string' && value !== '';
const isOptionalText = (value: unknown): boolean => value === undefined || isText(value);

/** Canonical UTC ISO timestamps are the only form this store writes. Reject impossible dates too. */
const isTimestamp = (value: unknown): value is string =>
  typeof value === 'string' &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(value) &&
  Number.isFinite(Date.parse(value)) &&
  new Date(value).toISOString() === value;
const isOptionalTimestamp = (value: unknown): boolean => value === undefined || isTimestamp(value);

/**
 * Reads a record back, strictly: a file edited by hand, truncated by a crash or written by another
 * version is not trusted, it is just "no record" (Docker is the source of truth, the file is an index).
 * Only the known fields are copied, so nothing unexpected is carried along.
 */
export function parseSetupRecord(value: unknown): SetupRecord | undefined {
  if (typeof value !== 'object' || value === null) return undefined;
  const raw = value as Record<string, unknown>;
  if (raw['version'] !== 1) return undefined;
  const lastStep = SETUP_STEP_IDS.find((id) => id === raw['lastStep']);
  const source = raw['attemptKeySource'];
  if (
    !isText(raw['sessionId']) ||
    !isText(raw['attemptKey']) ||
    !isText(raw['workspaceVolume']) ||
    !isTimestamp(raw['updatedAt']) ||
    lastStep === undefined ||
    (source !== 'exchange' && source !== 'session-fallback') ||
    !isOptionalText(raw['stackHash']) ||
    !isOptionalTimestamp(raw['provisionedAt']) ||
    !isOptionalTimestamp(raw['ideStartedAt']) ||
    !isOptionalText(raw['reportedHash'])
  ) {
    return undefined;
  }
  const failure = raw['failure'];
  let parsedFailure: SetupRecord['failure'];
  if (failure !== undefined) {
    if (typeof failure !== 'object' || failure === null) return undefined;
    const f = failure as Record<string, unknown>;
    const step = SETUP_STEP_IDS.find((id) => id === f['step']);
    const failureClass = FAILURE_CLASSES.find((c) => c === f['failureClass']);
    if (
      step === undefined ||
      failureClass === undefined ||
      !isText(f['reason']) ||
      typeof f['retryable'] !== 'boolean'
    ) {
      return undefined;
    }
    parsedFailure = {
      step,
      reason: f['reason'],
      failureClass,
      retryable: f['retryable'],
    };
  }
  const cancelled = raw['cancelled'];
  if (
    cancelled !== undefined &&
    cancelled !== 'user' &&
    cancelled !== 'session-ended' &&
    cancelled !== 'app-quit'
  ) {
    return undefined;
  }
  return {
    version: 1,
    sessionId: raw['sessionId'],
    attemptKey: raw['attemptKey'],
    attemptKeySource: source,
    workspaceVolume: raw['workspaceVolume'],
    ...(typeof raw['stackHash'] === 'string' ? { stackHash: raw['stackHash'] } : {}),
    lastStep,
    ...(parsedFailure === undefined ? {} : { failure: parsedFailure }),
    ...(cancelled === undefined ? {} : { cancelled }),
    ...(typeof raw['provisionedAt'] === 'string' ? { provisionedAt: raw['provisionedAt'] } : {}),
    ...(typeof raw['ideStartedAt'] === 'string' ? { ideStartedAt: raw['ideStartedAt'] } : {}),
    // Disk is student-editable: report delivery evidence is kept in memory only.
    updatedAt: raw['updatedAt'],
  };
}

/**
 * `userData/setup-state.json` (design `environment-setup`, section 2.3): the small, secret-free index
 * the setup keeps. `load` never rejects (a missing or damaged file is "no record"); `save` rejects
 * when the disk refuses, and the orchestrator carries on without the record.
 */
export function createFileSetupStateStore(
  file: string,
  io: SetupStateIo = defaultIo,
): SetupStateStorePort {
  return {
    async load() {
      try {
        return parseSetupRecord(JSON.parse(await io.read(file)));
      } catch {
        return undefined;
      }
    },
    save: (record) => io.writeAtomic(file, `${JSON.stringify(record, null, 2)}\n`),
    clear: () => io.remove(file),
  };
}
