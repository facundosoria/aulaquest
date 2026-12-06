import type { ExchangeRequest, ExchangeResponse, RefreshRequest, RefreshResponse } from './pairing';
import type { SubmitRequestBody, SubmitResponse } from './submit';
import type { DeadlineUploadClaim, DeadlineUploadRequestBody } from './deadline-upload';
import type { AuthoringLaunchRequest, TemplateSyncRequest } from './challenge-authoring';
import type { RunEvent } from './run-events';

/**
 * Translation layer between the app's camelCase models and the snake_case wire (org convention:
 * `snake-case-wire-java` / `snake-case-wire-angular`). It is the ONLY place casing changes for the
 * platform HTTP bodies: the rest of the app keeps camelCase.
 *
 * The mapping is explicit, not a blind recursive converter, because some keys are DATA and must
 * survive verbatim (a service's `env` keys are environment variable names). Every wire name is
 * greppable here and pinned by `wire.test.ts`.
 */

const asRecord = (value: unknown): Record<string, unknown> | undefined =>
  value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : undefined;

const mapArray = (value: unknown, map: (item: unknown) => unknown): unknown =>
  Array.isArray(value) ? value.map(map) : value;

/** Generic camelCase -> snake_case for payloads WITHOUT data keys (see the caveat below). */
export function camelToSnake(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(camelToSnake);
  const record = asRecord(value);
  if (record === undefined) return value;
  const out: Record<string, unknown> = {};
  for (const [key, item] of Object.entries(record)) {
    const snake = key.replace(/([a-z0-9])([A-Z])/g, '$1_$2').toLowerCase();
    out[snake] = camelToSnake(item);
  }
  return out;
}

/**
 * Generic snake_case -> camelCase for payloads WITHOUT data keys. NEVER apply it to a map whose
 * keys are data (a service's `env`, dynamic error maps): those keys must survive verbatim.
 */
export function snakeToCamel(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(snakeToCamel);
  const record = asRecord(value);
  if (record === undefined) return value;
  const out: Record<string, unknown> = {};
  for (const [key, item] of Object.entries(record)) {
    const camel = key.replace(/_([a-z0-9])/g, (_match, letter: string) => letter.toUpperCase());
    out[camel] = snakeToCamel(item);
  }
  return out;
}

/** Renames the listed keys and leaves every other key untouched. */
function renameKeys(value: unknown, names: Readonly<Record<string, string>>): unknown {
  const record = asRecord(value);
  if (record === undefined) return value;
  const out: Record<string, unknown> = {};
  for (const [key, item] of Object.entries(record)) {
    out[names[key] ?? key] = item;
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// CON-400 stack (the `stack` inside the exchange response)
// ---------------------------------------------------------------------------------------------

const LIMITS_WIRE_TO_APP = { memory_mb: 'memoryMb', timeout_sec: 'timeoutSec' } as const;
const LIMITS_APP_TO_WIRE = { memoryMb: 'memory_mb', timeoutSec: 'timeout_sec' } as const;
const PORT_WIRE_TO_APP = { container_port: 'containerPort', host_port: 'hostPort' } as const;
const PORT_APP_TO_WIRE = { containerPort: 'container_port', hostPort: 'host_port' } as const;
const HEALTH_WIRE_TO_APP = { timeout_sec: 'timeoutSec' } as const;
const HEALTH_APP_TO_WIRE = { timeoutSec: 'timeout_sec' } as const;

/** The keys of a record that a translator does not map: a v2 stack keeps them so its parser can refuse them. */
const unmapped = (
  record: Record<string, unknown>,
  known: readonly string[],
): Record<string, unknown> =>
  Object.fromEntries(Object.entries(record).filter(([key]) => !known.includes(key)));

const STACK_KEYS = ['schema_version', 'toolchains', 'services', 'ports', 'network'] as const;
const TOOLCHAIN_KEYS = ['alias', 'image', 'workdir', 'kinds', 'limits'] as const;
const V2_TOOLCHAIN_KEYS = [
  'runner_profile',
  'component',
  'readiness',
  'depends_on',
  'preview_path',
  'host_publication',
  'tasks',
  'command',
  'display_name',
  'technology_id',
  'framework',
  'api',
] as const;
const API_WIRE_TO_APP = { openapi_path: 'openapiPath', base_path: 'basePath' } as const;
const API_APP_TO_WIRE = { openapiPath: 'openapi_path', basePath: 'base_path' } as const;
const READINESS_WIRE_TO_APP = { timeout_sec: 'timeoutSec' } as const;
const READINESS_APP_TO_WIRE = { timeoutSec: 'timeout_sec' } as const;
const DEPENDENCY_WIRE_TO_APP = {
  component_id: 'componentId',
  proxy_prefix: 'proxyPrefix',
} as const;
const DEPENDENCY_APP_TO_WIRE = {
  componentId: 'component_id',
  proxyPrefix: 'proxy_prefix',
} as const;

const toolchainFromWire =
  (stackVersion: unknown) =>
  (item: unknown): unknown => {
    const record = asRecord(item);
    if (record === undefined) return item;
    const v2 = stackVersion === 2;
    return {
      alias: record['alias'],
      image: record['image'],
      workdir: record['workdir'],
      kinds: record['kinds'],
      limits: renameKeys(record['limits'], LIMITS_WIRE_TO_APP),
      ...(v2 && record['runner_profile'] !== undefined
        ? { runnerProfile: record['runner_profile'] }
        : {}),
      ...(v2 && record['component'] !== undefined ? { component: record['component'] } : {}),
      ...(v2 && record['readiness'] !== undefined
        ? { readiness: renameKeys(record['readiness'], READINESS_WIRE_TO_APP) }
        : {}),
      ...(v2 && record['depends_on'] !== undefined
        ? {
            dependsOn: mapArray(record['depends_on'], (dependency) =>
              renameKeys(dependency, DEPENDENCY_WIRE_TO_APP),
            ),
          }
        : {}),
      ...(v2 && record['preview_path'] !== undefined
        ? { previewPath: record['preview_path'] }
        : {}),
      ...(v2 && record['host_publication'] !== undefined
        ? { hostPublication: record['host_publication'] }
        : {}),
      ...(v2 && record['tasks'] !== undefined ? { tasks: record['tasks'] } : {}),
      ...(v2 && record['command'] !== undefined ? { command: record['command'] } : {}),
      ...(v2 && record['display_name'] !== undefined
        ? { displayName: record['display_name'] }
        : {}),
      ...(v2 && record['technology_id'] !== undefined
        ? { technologyId: record['technology_id'] }
        : {}),
      ...(v2 && record['framework'] !== undefined ? { framework: record['framework'] } : {}),
      ...(v2 && record['api'] !== undefined
        ? { api: renameKeys(record['api'], API_WIRE_TO_APP) }
        : {}),
      ...(v2 ? unmapped(record, [...TOOLCHAIN_KEYS, ...V2_TOOLCHAIN_KEYS]) : {}),
    };
  };
const toolchainToWire = (item: unknown): unknown => {
  const record = asRecord(item);
  if (record === undefined) return item;
  return {
    alias: record['alias'],
    image: record['image'],
    workdir: record['workdir'],
    kinds: record['kinds'],
    limits: renameKeys(record['limits'], LIMITS_APP_TO_WIRE),
    ...(record['runnerProfile'] === undefined ? {} : { runner_profile: record['runnerProfile'] }),
    ...(record['component'] === undefined ? {} : { component: record['component'] }),
    ...(record['readiness'] === undefined
      ? {}
      : { readiness: renameKeys(record['readiness'], READINESS_APP_TO_WIRE) }),
    ...(record['dependsOn'] === undefined
      ? {}
      : {
          depends_on: mapArray(record['dependsOn'], (dependency) =>
            renameKeys(dependency, DEPENDENCY_APP_TO_WIRE),
          ),
        }),
    ...(record['previewPath'] === undefined ? {} : { preview_path: record['previewPath'] }),
    ...(record['hostPublication'] === undefined
      ? {}
      : { host_publication: record['hostPublication'] }),
    ...(record['tasks'] === undefined ? {} : { tasks: record['tasks'] }),
    ...(record['command'] === undefined ? {} : { command: record['command'] }),
    ...(record['displayName'] === undefined ? {} : { display_name: record['displayName'] }),
    ...(record['technologyId'] === undefined ? {} : { technology_id: record['technologyId'] }),
    ...(record['framework'] === undefined ? {} : { framework: record['framework'] }),
    ...(record['api'] === undefined ? {} : { api: renameKeys(record['api'], API_APP_TO_WIRE) }),
  };
};

/** Lowercase aliases of the components whose host ports the engine allocates (v2 `AUTO`). */
function autoAliasesOf(toolchains: unknown): ReadonlySet<string> {
  const aliases = new Set<string>();
  if (!Array.isArray(toolchains)) return aliases;
  for (const item of toolchains) {
    const record = asRecord(item);
    if (record?.['hostPublication'] === 'AUTO' && typeof record['alias'] === 'string') {
      aliases.add(record['alias'].toLowerCase());
    }
  }
  return aliases;
}

/** A port of an `AUTO` component has no `host_port` on the wire: the 0 it carries is internal. */
const portToWire =
  (auto: ReadonlySet<string>) =>
  (item: unknown): unknown => {
    const renamed = asRecord(renameKeys(item, PORT_APP_TO_WIRE));
    const owner = asRecord(item)?.['toolchain'];
    if (renamed === undefined || typeof owner !== 'string' || !auto.has(owner.toLowerCase())) {
      return renamed ?? item;
    }
    return Object.fromEntries(Object.entries(renamed).filter(([key]) => key !== 'host_port'));
  };
const SERVICE_KEYS = ['alias', 'image', 'env', 'ports', 'health', 'limits'] as const;

const serviceFromWire =
  (stackVersion: unknown) =>
  (item: unknown): unknown => {
    const record = asRecord(item);
    if (record === undefined) return item;
    return {
      alias: record['alias'],
      image: record['image'],
      // `env` keys are data (environment variable names): they survive verbatim.
      env: record['env'],
      ports: record['ports'],
      health: renameKeys(record['health'], HEALTH_WIRE_TO_APP),
      limits: renameKeys(record['limits'], LIMITS_WIRE_TO_APP),
      ...(stackVersion === 2 ? unmapped(record, SERVICE_KEYS) : {}),
    };
  };
const serviceToWire = (item: unknown): unknown => {
  const record = asRecord(item);
  if (record === undefined) return item;
  return {
    alias: record['alias'],
    image: record['image'],
    env: record['env'],
    ports: record['ports'],
    health: renameKeys(record['health'], HEALTH_APP_TO_WIRE),
    limits: renameKeys(record['limits'], LIMITS_APP_TO_WIRE),
  };
};

/** Snake wire stack -> the camelCase shape `parseStack` validates. `env` keys are untouched. */
export function stackFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    schemaVersion: record['schema_version'],
    toolchains: mapArray(record['toolchains'], toolchainFromWire(record['schema_version'])),
    // v1 used to drop every unknown key, so this one has to be mapped explicitly or it is lost.
    ...(record['schema_version'] === 2 ? {} : { runnerImages: record['runner_images'] ?? [] }),
    services: mapArray(record['services'], serviceFromWire(record['schema_version'])),
    ports: mapArray(record['ports'], (item) => renameKeys(item, PORT_WIRE_TO_APP)),
    network: record['network'],
    ...(record['schema_version'] === 2 ? unmapped(record, STACK_KEYS) : {}),
  };
}

/** The camelCase stack (or the loose record the exchange response carries) -> its snake wire shape. */
export function stackToWire(stack: unknown): Record<string, unknown> {
  const record = asRecord(stack);
  if (record === undefined) return {};
  const runnerImages = record['runnerImages'];
  return {
    schema_version: record['schemaVersion'],
    toolchains: mapArray(record['toolchains'], toolchainToWire),
    ...(Array.isArray(runnerImages) && runnerImages.length > 0
      ? { runner_images: runnerImages }
      : {}),
    services: mapArray(record['services'], serviceToWire),
    ports: mapArray(record['ports'], portToWire(autoAliasesOf(record['toolchains']))),
    network: record['network'],
  };
}

// ---------------------------------------------------------------------------------------------
// CON-200..205 pairing, consent and renewal
// ---------------------------------------------------------------------------------------------

/** `ExchangeRequest` (CON-205) -> wire body. */
export function exchangeRequestToWire(request: ExchangeRequest): Record<string, unknown> {
  return {
    code: request.code,
    device_public_key: request.devicePublicKey,
    install_id: request.installId,
    consent: {
      version: request.consent.version,
      accepted_at: request.consent.acceptedAt,
      text_hash: request.consent.textHash,
    },
    app_version: request.appVersion,
    os: request.os,
    // Only `true` travels: an absent member already means "not advertised", so a false adds nothing
    // a naive reader could mistake for a registered capability.
    ...(request.supportsDeadlineUpload === true ? { supports_deadline_upload: true } : {}),
  };
}

/** Wire `ai_budget` -> the camelCase shape of `aiBudgetSchema`; a value that is not an object is left for the schema to refuse. */
function aiBudgetFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    turnsUsed: record['turns_used'],
    turnsMax: record['turns_max'],
    stepsUsed: record['steps_used'],
  };
}

/** Wire body -> the camelCase shape `exchangeResponseSchema` validates. */
export function exchangeResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  const repo = asRecord(record['repo']);
  const limits = asRecord(record['limits']);
  return {
    sessionId: record['session_id'],
    sessionToken: record['session_token'],
    expiresAt: record['expires_at'],
    keyId: record['key_id'],
    heartbeatIntervalSec: record['heartbeat_interval_sec'],
    repo:
      repo === undefined
        ? record['repo']
        : {
            url: repo['url'],
            branch: repo['branch'],
            ...(repo['author_login'] === undefined ? {} : { authorLogin: repo['author_login'] }),
            ...(repo['author_email'] === undefined ? {} : { authorEmail: repo['author_email'] }),
          },
    stack: stackFromWire(record['stack']),
    // The delivered object itself, before the lossy `stackFromWire` (the input of `stackHash`).
    stackWire: record['stack'],
    ...(record['attempt_id'] === undefined ? {} : { attemptId: record['attempt_id'] }),
    // A null deadline is the pending activation state: no academic timer exists yet.
    ...(record['attempt_deadline'] === undefined || record['attempt_deadline'] === null
      ? {}
      : { attemptDeadline: record['attempt_deadline'] }),
    ...(record['activation_supported'] === undefined
      ? {}
      : { activationSupported: record['activation_supported'] as boolean }),
    ...(record['activation_required'] === undefined
      ? {}
      : { activationRequired: record['activation_required'] as boolean }),
    ...(record['activation_state'] === undefined
      ? {}
      : {
          activationState: record['activation_state'] as 'PENDING' | 'ACTIVE' | 'NOT_REQUIRED',
        }),
    ...(record['activated_at'] === undefined || record['activated_at'] === null
      ? {}
      : { activatedAt: record['activated_at'] as string }),
    aiPolicy: record['ai_policy'],
    // Wire `attempt_mode` is PRACTICE or ASSESSMENT; EVALUATION is only the internal value (parseAttemptMode).
    ...(record['attempt_mode'] === undefined ? {} : { attemptMode: record['attempt_mode'] }),
    ...(record['assistant_requires_student_key'] === undefined
      ? {}
      : { assistantRequiresStudentKey: record['assistant_requires_student_key'] }),
    ...(record['ai_budget'] === undefined
      ? {}
      : { aiBudget: aiBudgetFromWire(record['ai_budget']) }),
    limits:
      limits === undefined
        ? record['limits']
        : {
            maxBatchBytes: limits['max_batch_bytes'],
            maxEventsPerBatch: limits['max_events_per_batch'],
            maxPayloadBytes: limits['max_payload_bytes'],
            flushGraceSec: limits['flush_grace_sec'],
          },
    ...(record['exercise_kind'] === undefined ? {} : { exerciseKind: record['exercise_kind'] }),
    ...(record['answer_path'] === undefined ? {} : { answerPath: record['answer_path'] }),
    ...(record['ide_tutorial'] === undefined ? {} : { ideTutorial: record['ide_tutorial'] }),
  };
}

/** Wire `submission` of the lifecycle status -> the camelCase shape `sessionSubmissionSchema` validates. */
function sessionSubmissionFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    mode: record['mode'],
    ...(record['submitted_sha'] === undefined ? {} : { submittedSha: record['submitted_sha'] }),
    ...(record['frozen_at'] === undefined ? {} : { frozenAt: record['frozen_at'] }),
    ...(record['dispatch_status'] === undefined
      ? {}
      : { dispatchStatus: record['dispatch_status'] }),
  };
}

/** Wire body of the public session lifecycle status -> the camelCase shape its schema validates. */
export function sessionLifecycleStatusFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    sessionId: record['session_id'],
    attemptId: record['attempt_id'],
    sessionState: record['session_state'],
    connection: record['connection'],
    lastSignalAt: record['last_signal_at'],
    heartbeatIntervalSec: record['heartbeat_interval_sec'],
    tokenExpiresAt: record['token_expires_at'],
    workspaceStatus: record['workspace_status'],
    workspaceReadyAt: record['workspace_ready_at'],
    activationSupported: record['activation_supported'],
    activationRequired: record['activation_required'],
    activationState: record['activation_state'],
    activatedAt: record['activated_at'],
    activationDeadline: record['activation_deadline'],
    deadline: record['deadline'],
    preparationDeadlineAt: record['preparation_deadline_at'],
    technicalDeadlineAt: record['technical_deadline_at'],
    absoluteDeadlineAt: record['absolute_deadline_at'],
    technicalAbortedAt: record['technical_aborted_at'],
    technicalAbortReason: record['technical_abort_reason'],
    cleanupState: record['cleanup_state'],
    cleanupReason: record['cleanup_reason'],
    closedAt: record['closed_at'],
    closeReason: record['close_reason'],
    acceptingPendingActivityUntil: record['accepting_pending_activity_until'],
    ...(record['accepts_late_delivery'] === undefined
      ? {}
      : { acceptsLateDelivery: record['accepts_late_delivery'] }),
    deadlineUploadUntil: record['deadline_upload_until'],
    // A null receipt (the backend omits it while waiting) is the same as an absent one.
    ...(record['submission'] === undefined || record['submission'] === null
      ? {}
      : { submission: sessionSubmissionFromWire(record['submission']) }),
  };
}

/** `RefreshRequest` (CON-201) -> wire body. */
export function refreshRequestToWire(request: RefreshRequest): Record<string, unknown> {
  return { signed_at: request.signedAt, signature: request.signature };
}

/** `SubmitRequestBody` (CON-208, S3-HU16) -> wire body. */
export function submitRequestToWire(request: SubmitRequestBody): Record<string, unknown> {
  return {
    session_id: request.sessionId,
    signed_at: request.signedAt,
    signature: request.signature,
  };
}

/** Wire body -> the camelCase shape `submitRequestSchema` validates (the mock server reads it). */
export function submitRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    sessionId: record['session_id'],
    signedAt: record['signed_at'],
    signature: record['signature'],
  };
}

/** Wire body -> the camelCase shape `refreshResponseSchema` validates. */
export function refreshResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { sessionToken: record['session_token'], expiresAt: record['expires_at'] };
}

/** Wire body of the web-side pairing code route (CON-205) -> camelCase. */
export function pairingCodeResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { code: record['code'], expiresAt: record['expires_at'], launchUri: record['launch_uri'] };
}

/** Wire exchange body -> the camelCase shape the mock server validates. */
export function exchangeRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  const consent = asRecord(record['consent']);
  return {
    code: record['code'],
    devicePublicKey: record['device_public_key'],
    installId: record['install_id'],
    consent:
      consent === undefined
        ? record['consent']
        : {
            version: consent['version'],
            acceptedAt: consent['accepted_at'],
            textHash: consent['text_hash'],
          },
    appVersion: record['app_version'],
    os: record['os'],
    ...(record['supports_deadline_upload'] === undefined
      ? {}
      : { supportsDeadlineUpload: record['supports_deadline_upload'] }),
  };
}

/** Wire refresh body -> the camelCase shape the mock server validates. */
export function refreshRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { signedAt: record['signed_at'], signature: record['signature'] };
}

/** The exchange response the mock server answers: camelCase -> wire. */
export function exchangeResponseToWire(response: ExchangeResponse): Record<string, unknown> {
  return {
    session_id: response.sessionId,
    session_token: response.sessionToken,
    expires_at: response.expiresAt,
    key_id: response.keyId,
    heartbeat_interval_sec: response.heartbeatIntervalSec,
    repo: {
      url: response.repo.url,
      branch: response.repo.branch,
      ...(response.repo.authorLogin === undefined
        ? {}
        : { author_login: response.repo.authorLogin }),
      ...(response.repo.authorEmail === undefined
        ? {}
        : { author_email: response.repo.authorEmail }),
    },
    // What was retained as delivered is what goes back out (the mock answers a hand-written wire body).
    stack: response.stackWire,
    ...(response.attemptId === undefined ? {} : { attempt_id: response.attemptId }),
    // Only the tutorial carries the mark; a normal exchange has no such field.
    ...(response.ideTutorial === true ? { ide_tutorial: true } : {}),
    ...(response.attemptDeadline === undefined
      ? {}
      : { attempt_deadline: response.attemptDeadline }),
    ...(response.activationSupported === undefined
      ? {}
      : { activation_supported: response.activationSupported }),
    ...(response.activationRequired === undefined
      ? {}
      : { activation_required: response.activationRequired }),
    ...(response.activationState === undefined
      ? {}
      : { activation_state: response.activationState }),
    ...(response.activatedAt === undefined ? {} : { activated_at: response.activatedAt }),
    ai_policy: response.aiPolicy,
    ...(response.attemptMode === undefined ? {} : { attempt_mode: response.attemptMode }),
    ...(response.assistantRequiresStudentKey === undefined
      ? {}
      : { assistant_requires_student_key: response.assistantRequiresStudentKey }),
    ...(response.aiBudget === undefined
      ? {}
      : {
          ai_budget: {
            turns_used: response.aiBudget.turnsUsed,
            turns_max: response.aiBudget.turnsMax,
            steps_used: response.aiBudget.stepsUsed,
          },
        }),
    limits: {
      max_batch_bytes: response.limits.maxBatchBytes,
      max_events_per_batch: response.limits.maxEventsPerBatch,
      max_payload_bytes: response.limits.maxPayloadBytes,
      flush_grace_sec: response.limits.flushGraceSec,
    },
  };
}

/** Refresh response camelCase -> wire. */
export function refreshResponseToWire(response: RefreshResponse): Record<string, unknown> {
  return { session_token: response.sessionToken, expires_at: response.expiresAt };
}

/** Pairing code response camelCase -> wire. */
export function pairingCodeResponseToWire(response: {
  readonly code: string;
  readonly expiresAt: string;
  readonly launchUri: string;
}): Record<string, unknown> {
  return { code: response.code, expires_at: response.expiresAt, launch_uri: response.launchUri };
}

// ---------------------------------------------------------------------------------------------
// CON-208 submit
// ---------------------------------------------------------------------------------------------

/** Wire body -> the camelCase shape `submitResponseSchema` validates. Absent members stay absent. */
export function submitResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    attemptId: record['attempt_id'],
    ...(record['submitted_sha'] === undefined ? {} : { submittedSha: record['submitted_sha'] }),
    mode: record['mode'],
    ...(record['frozen_at'] === undefined ? {} : { frozenAt: record['frozen_at'] }),
    alreadyFrozen: record['already_frozen'],
    ...(record['dispatch_status'] === undefined
      ? {}
      : { dispatchStatus: record['dispatch_status'] }),
    ...(record['late'] === undefined ? {} : { late: record['late'] }),
  };
}

/** The submit response the mock server answers: camelCase -> wire. */
export function submitResponseToWire(response: SubmitResponse): Record<string, unknown> {
  return {
    attempt_id: response.attemptId,
    ...(response.submittedSha === undefined ? {} : { submitted_sha: response.submittedSha }),
    mode: response.mode,
    ...(response.frozenAt === undefined ? {} : { frozen_at: response.frozenAt }),
    already_frozen: response.alreadyFrozen,
    ...(response.dispatchStatus === undefined ? {} : { dispatch_status: response.dispatchStatus }),
    ...(response.late === undefined ? {} : { late: response.late }),
  };
}

// ---------------------------------------------------------------------------------------------
// Deadline-only upload of one sealed commit
// ---------------------------------------------------------------------------------------------

/** `DeadlineUploadRequestBody` -> wire body. */
export function deadlineUploadRequestToWire(
  request: DeadlineUploadRequestBody,
): Record<string, unknown> {
  return {
    session_id: request.sessionId,
    commit_sha: request.commitSha,
    signed_at: request.signedAt,
    signature: request.signature,
  };
}

/** Wire body -> the camelCase shape `deadlineUploadRequestSchema` validates (the mock server reads it). */
export function deadlineUploadRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    sessionId: record['session_id'],
    commitSha: record['commit_sha'],
    signedAt: record['signed_at'],
    signature: record['signature'],
  };
}

/** Wire body -> the camelCase shape `deadlineUploadClaimSchema` validates. */
export function deadlineUploadClaimFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { uploadId: record['upload_id'], uploadUntil: record['upload_until'] };
}

/** The claim the mock server answers: camelCase -> wire. */
export function deadlineUploadClaimToWire(claim: DeadlineUploadClaim): Record<string, unknown> {
  return { upload_id: claim.uploadId, upload_until: claim.uploadUntil };
}

// ---------------------------------------------------------------------------------------------
// Challenge authoring (professor): launch, create and template sync
// ---------------------------------------------------------------------------------------------

/** `AuthoringLaunchRequest` -> wire body (`code` is already single-word). */
export function authoringLaunchRequestToWire(
  request: AuthoringLaunchRequest,
): Record<string, unknown> {
  return { code: request.code };
}

/** Wire body -> the camelCase shape `authoringLaunchRequestSchema` validates. */
export function authoringLaunchRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { code: record['code'] };
}

/** Wire body -> the camelCase shape `authoringLaunchResponseSchema` validates. */
export function authoringLaunchResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    authoringSessionToken: record['authoring_session_token'],
    expiresAt: record['expires_at'],
    role: record['role'],
    challengeId: record['challenge_id'],
    courseId: record['course_id'],
    metadata: record['metadata'],
  };
}

/** `AuthoringLaunchResponse` (camelCase, or the mock's record) -> wire body. */
export function authoringLaunchResponseToWire(response: unknown): Record<string, unknown> {
  const record = asRecord(response) ?? {};
  return {
    authoring_session_token: record['authoringSessionToken'],
    expires_at: record['expiresAt'],
    role: record['role'],
    challenge_id: record['challengeId'],
    course_id: record['courseId'],
    metadata: record['metadata'],
  };
}

/** `TemplateSyncRequest` -> wire body. */
export function templateSyncRequestToWire(request: TemplateSyncRequest): Record<string, unknown> {
  return {
    files: request.files,
    ...(request.deletedPaths === undefined ? {} : { deleted_paths: request.deletedPaths }),
  };
}

/** Wire body -> the camelCase shape `templateSyncRequestSchema` validates. */
export function templateSyncRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return { files: record['files'], deletedPaths: record['deleted_paths'] };
}

/** Wire body -> the camelCase shape `templateSyncResponseSchema` validates (`timestamp` is the backend's name). */
export function templateSyncResponseFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    commitSha: record['commit_sha'],
    branch: record['branch'],
    committedAt: record['timestamp'],
  };
}

/** `TemplateSyncResponse` (camelCase, or the mock's record) -> wire body. */
export function templateSyncResponseToWire(response: unknown): Record<string, unknown> {
  const record = asRecord(response) ?? {};
  return {
    commit_sha: record['commitSha'],
    branch: record['branch'],
    timestamp: record['committedAt'],
  };
}

/** Wire body of `POST /challenges` -> the camelCase shape the mock validates. */
export function createChallengeRequestFromWire(wire: unknown): unknown {
  const record = asRecord(wire);
  if (record === undefined) return wire;
  return {
    challengeId: record['challenge_id'],
    courseId: record['course_id'],
    title: record['title'],
    statement: record['statement'],
    difficulty: record['difficulty'],
    type: record['type'],
    language: record['language'],
  };
}

/** The mock's create response (camelCase) -> wire body, the shape of the backend's `PracticalChallengeResponse`. */
export function createChallengeResponseToWire(response: unknown): Record<string, unknown> {
  const record = asRecord(response) ?? {};
  return {
    id: record['id'],
    title: record['title'],
    statement: record['statement'],
    difficulty: record['difficulty'],
    type: record['type'],
    language: record['language'],
    repository_url: record['repositoryUrl'],
    version_commit_sha: record['versionCommitSha'],
  };
}

// ---------------------------------------------------------------------------------------------
// CON-104 / CON-110 runner and egress events (shipped by the telemetry transport)
// ---------------------------------------------------------------------------------------------

function runPayloadToWire(payload: RunEvent['payload']): Record<string, unknown> {
  if ('destinationHost' in payload) {
    return {
      origin: payload.origin,
      ...(payload.runId === undefined ? {} : { run_id: payload.runId }),
      destination_host: payload.destinationHost,
      destination_port: payload.destinationPort,
      protocol: payload.protocol,
      count: payload.count,
    };
  }
  return {
    run_id: payload.runId,
    kind: payload.kind,
    toolchain_alias: payload.toolchainAlias,
    image_digest: payload.imageDigest,
    command: payload.command,
    ...(payload.serverPort === undefined ? {} : { server_port: payload.serverPort }),
    ...('exitCode' in payload
      ? {
          exit_code: payload.exitCode,
          duration_ms: payload.durationMs,
          terminated_by: payload.terminatedBy,
          ...(payload.testSummary === undefined ? {} : { test_summary: payload.testSummary }),
        }
      : {}),
  };
}

/** A `RUN_STARTED`/`RUN_FINISHED`/`EGRESS_BLOCKED` event -> its wire shape (CON-104, CON-110). */
export function runEventToWire(event: RunEvent): Record<string, unknown> {
  return {
    type: event.type,
    type_version: event.typeVersion,
    payload: runPayloadToWire(event.payload),
  };
}
