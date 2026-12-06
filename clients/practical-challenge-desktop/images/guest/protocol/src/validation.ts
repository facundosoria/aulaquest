import { createHmac, timingSafeEqual } from 'node:crypto';
import {
  err,
  ok,
  type Result,
  type VmEnvelope,
  VM_STREAMS,
  vmPortFrameSchema,
  RUN_KINDS,
  vmEnvelopeSchema,
} from '@tpi/contracts';
import {
  ISO_8601_REGEX,
  MAX_COMMAND_LENGTH,
  MAX_CWD_LENGTH,
  MAX_EXEC_ID_LENGTH,
  MAX_EXEC_LINE_BYTES,
  MAX_EXEC_OUTPUT_DATA_BYTES,
  MAX_PTY_CHUNK_BYTES,
  MAX_RUN_ID_LENGTH,
  MAX_SECRET_LENGTH,
  MIN_SECRET_LENGTH,
  UUID_REGEX,
} from './limits';
import { utf8ByteLength } from './framing';
import type {
  BridgeFrame,
  ExecCancelFrame,
  ExecDoneFrame,
  ExecFrame,
  ExecOutputFrame,
  ExecLimits,
  ExecRequestFrame,
  ExecTermination,
  JobRequest,
  PtyCommandFrame,
  PtyOutputFrame,
  SignedBridgeFrame,
} from './types';

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Validates canonical workspace-relative path:
 * - Must be a non-empty string <= MAX_CWD_LENGTH
 * - Cannot start with '/' (must be relative)
 * - Cannot contain null bytes or control characters
 * - Cannot contain backslashes
 * - Cannot contain '..' traversal segments
 * - Cannot contain empty segments (e.g. '//')
 * - Note: '.' is allowed as current workspace root.
 */
export function validateCwd(input: unknown): Result<string, string> {
  if (typeof input !== 'string' || input.length === 0) {
    return err('cwd must be a non-empty string');
  }
  if (input.length > MAX_CWD_LENGTH) {
    return err(`cwd exceeds maximum allowed length of ${MAX_CWD_LENGTH} characters`);
  }
  if (input.startsWith('/') || input.includes('\\') || input.includes('\0')) {
    return err('cwd must be relative and cannot contain backslashes or null bytes');
  }
  for (let i = 0; i < input.length; i++) {
    const code = input.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return err('cwd cannot contain control characters');
    }
  }
  if (input === '.') {
    return ok('.');
  }
  const parts = input.split('/');
  for (const part of parts) {
    if (part === '..' || part === '') {
      return err('cwd cannot contain ".." traversal segments or empty path segments');
    }
  }
  return ok(input);
}

/** Validates command string bounded within MAX_COMMAND_LENGTH. */
export function validateCommand(input: unknown): Result<string, string> {
  if (typeof input !== 'string' || input.trim().length === 0) {
    return err('command must be a non-empty string');
  }
  if (input.length > MAX_COMMAND_LENGTH) {
    return err(`command exceeds maximum allowed length of ${MAX_COMMAND_LENGTH} characters`);
  }
  return ok(input);
}

/** Validates run identifier string bounded within MAX_RUN_ID_LENGTH. */
export function validateRunId(input: unknown): Result<string, string> {
  if (typeof input !== 'string' || input.length === 0) {
    return err('runId must be a non-empty string');
  }
  if (input.length > MAX_RUN_ID_LENGTH) {
    return err(`runId exceeds maximum allowed length of ${MAX_RUN_ID_LENGTH} characters`);
  }
  for (let i = 0; i < input.length; i++) {
    const code = input.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return err('runId cannot contain control characters');
    }
  }
  return ok(input);
}

/** Validates a PTY command frame. */
export function validatePtyCommand(input: unknown): Result<PtyCommandFrame, string> {
  if (!isRecord(input)) {
    return err('PTY command frame must be a JSON object');
  }
  if (input['t'] !== 'pty-command') {
    return err('Invalid frame type, expected "pty-command"');
  }

  const cmdRes = validateCommand(input['command']);
  if (!cmdRes.ok) return cmdRes;

  const cwdRes = validateCwd(input['cwd']);
  if (!cwdRes.ok) return cwdRes;

  const startedAt = input['startedAt'];
  if (typeof startedAt !== 'string' || !ISO_8601_REGEX.test(startedAt)) {
    return err('startedAt must be a valid ISO 8601 UTC timestamp string');
  }

  const requestId = input['requestId'];
  if (
    requestId !== undefined &&
    (typeof requestId !== 'string' || requestId.length === 0 || requestId.length > 128)
  ) {
    return err('requestId, if provided, must be a string up to 128 characters');
  }

  return ok({
    t: 'pty-command',
    command: cmdRes.value,
    cwd: cwdRes.value,
    startedAt,
    ...(requestId !== undefined ? { requestId } : {}),
  });
}

/** Validates a PTY output frame. */
export function validatePtyOutput(input: unknown): Result<PtyOutputFrame, string> {
  if (!isRecord(input)) {
    return err('PTY output frame must be a JSON object');
  }
  if (input['t'] !== 'pty-output') {
    return err('Invalid frame type, expected "pty-output"');
  }

  const commandEventId = input['commandEventId'];
  if (typeof commandEventId !== 'string' || !UUID_REGEX.test(commandEventId)) {
    return err('commandEventId must be a valid UUID string');
  }

  const chunk = input['chunk'];
  if (typeof chunk !== 'string') {
    return err('chunk must be a string');
  }
  const chunkBytes = utf8ByteLength(chunk);
  if (chunkBytes > MAX_PTY_CHUNK_BYTES) {
    return err(`chunk size (${chunkBytes} bytes) exceeds limit of ${MAX_PTY_CHUNK_BYTES} bytes`);
  }

  const truncated = input['truncated'];
  if (typeof truncated !== 'boolean') {
    return err('truncated must be a boolean');
  }

  const final = input['final'];
  if (final !== undefined && typeof final !== 'boolean') {
    return err('final, if provided, must be a boolean');
  }

  const requestId = input['requestId'];
  if (
    requestId !== undefined &&
    (typeof requestId !== 'string' || requestId.length === 0 || requestId.length > 128)
  ) {
    return err('requestId, if provided, must be a string up to 128 characters');
  }

  return ok({
    t: 'pty-output',
    commandEventId,
    chunk,
    truncated,
    ...(final !== undefined ? { final } : {}),
    ...(requestId !== undefined ? { requestId } : {}),
  });
}

/** Validates a job execution request. */
export function validateJobRequest(input: unknown): Result<JobRequest, string> {
  if (!isRecord(input)) {
    return err('JobRequest must be a JSON object');
  }

  const runIdRes = validateRunId(input['runId']);
  if (!runIdRes.ok) return runIdRes;

  const kind = input['kind'];
  if (typeof kind !== 'string' || !RUN_KINDS.includes(kind as (typeof RUN_KINDS)[number])) {
    return err(`kind must be one of: ${RUN_KINDS.join(', ')}`);
  }

  let command: string | undefined;
  if (input['command'] !== undefined) {
    const cmdRes = validateCommand(input['command']);
    if (!cmdRes.ok) return cmdRes;
    command = cmdRes.value;
  }

  let cwd: string | undefined;
  if (input['cwd'] !== undefined) {
    const cwdRes = validateCwd(input['cwd']);
    if (!cwdRes.ok) return cwdRes;
    cwd = cwdRes.value;
  }

  const alias = input['alias'];
  if (
    alias !== undefined &&
    (typeof alias !== 'string' || alias.length === 0 || alias.length > 128)
  ) {
    return err('alias, if provided, must be a non-empty string up to 128 characters');
  }

  return ok({
    runId: runIdRes.value,
    kind: kind as JobRequest['kind'],
    ...(command !== undefined ? { command } : {}),
    ...(cwd !== undefined ? { cwd } : {}),
    ...(alias !== undefined ? { alias } : {}),
  });
}

// -------------------------------------------------------------------------------------------------
// Terminal Exec Frame Validators
// -------------------------------------------------------------------------------------------------

const EXEC_TERMINATIONS = new Set<ExecTermination>(['EXIT', 'SIGNAL', 'TIMEOUT', 'REJECTED']);

/** Validates execution correlation identifier string bounded within MAX_EXEC_ID_LENGTH. */
export function validateExecId(input: unknown): Result<string, string> {
  if (typeof input !== 'string' || input.length === 0) {
    return err('execId must be a non-empty string');
  }
  if (input.length > MAX_EXEC_ID_LENGTH) {
    return err(`execId exceeds maximum allowed length of ${MAX_EXEC_ID_LENGTH} characters`);
  }
  for (let i = 0; i < input.length; i++) {
    const code = input.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return err('execId cannot contain control characters');
    }
  }
  return ok(input);
}

/** Stack limits of a toolchain: positive CPUs, positive integer MB and PIDs (cgroup rules). */
function isExecLimits(value: unknown): value is ExecLimits {
  if (!isRecord(value)) return false;
  const { cpus, memoryMb, pids } = value;
  return (
    typeof cpus === 'number' &&
    Number.isFinite(cpus) &&
    cpus > 0 &&
    typeof memoryMb === 'number' &&
    Number.isInteger(memoryMb) &&
    memoryMb > 0 &&
    typeof pids === 'number' &&
    Number.isInteger(pids) &&
    pids > 0
  );
}

/** Validates an exec request frame { t: 'exec', line: string <= 512 bytes }. */
export function validateExecRequest(input: unknown): Result<ExecRequestFrame, string> {
  if (!isRecord(input)) {
    return err('Exec request frame must be a JSON object');
  }
  if (input['t'] !== 'exec') {
    return err('Invalid frame type, expected "exec"');
  }
  const line = input['line'];
  if (typeof line !== 'string' || line.trim().length === 0) {
    return err('line must be a non-empty string');
  }
  const execId = input['execId'];
  if (execId !== undefined && (typeof execId !== 'string' || !UUID_REGEX.test(execId))) {
    return err('execId, if provided, must be a UUID');
  }
  const byteLen = utf8ByteLength(line);
  if (byteLen > MAX_EXEC_LINE_BYTES) {
    return err(`line size (${byteLen} bytes) exceeds limit of ${MAX_EXEC_LINE_BYTES} bytes`);
  }
  if (
    input['toolchain'] !== undefined &&
    input['toolchain'] !== 'maven' &&
    input['toolchain'] !== 'node'
  ) {
    return err('toolchain must be maven or node');
  }
  const limits = input['limits'];
  if (limits !== undefined && !isExecLimits(limits)) {
    return err('limits must be { cpus > 0, memoryMb and pids positive integers }');
  }
  return ok({
    t: 'exec',
    line,
    ...(execId === undefined ? {} : { execId }),
    ...(input['toolchain'] === undefined ? {} : { toolchain: input['toolchain'] }),
    ...(limits === undefined
      ? {}
      : { limits: { cpus: limits.cpus, memoryMb: limits.memoryMb, pids: limits.pids } }),
  });
}

/** Validates an exec cancel frame { t: 'cancel', execId: string }. */
export function validateExecCancel(input: unknown): Result<ExecCancelFrame, string> {
  if (!isRecord(input)) {
    return err('Exec cancel frame must be a JSON object');
  }
  if (input['t'] !== 'cancel') {
    return err('Invalid frame type, expected "cancel"');
  }
  const idRes = validateExecId(input['execId']);
  if (!idRes.ok) return idRes;
  return ok({
    t: 'cancel',
    execId: idRes.value,
  });
}

/** Validates an exec output frame { t: 'exec-output', execId, stream: 'stdout'|'stderr', data <= 16 KiB }. */
export function validateExecOutput(input: unknown): Result<ExecOutputFrame, string> {
  if (!isRecord(input)) {
    return err('Exec output frame must be a JSON object');
  }
  if (input['t'] !== 'exec-output') {
    return err('Invalid frame type, expected "exec-output"');
  }
  const idRes = validateExecId(input['execId']);
  if (!idRes.ok) return idRes;

  const stream = input['stream'];
  if (stream !== 'stdout' && stream !== 'stderr') {
    return err('stream must be either "stdout" or "stderr"');
  }

  const data = input['data'];
  if (typeof data !== 'string') {
    return err('data must be a string');
  }
  const dataBytes = utf8ByteLength(data);
  if (dataBytes > MAX_EXEC_OUTPUT_DATA_BYTES) {
    return err(
      `data size (${dataBytes} bytes) exceeds limit of ${MAX_EXEC_OUTPUT_DATA_BYTES} bytes`,
    );
  }

  return ok({
    t: 'exec-output',
    execId: idRes.value,
    stream,
    data,
  });
}

/** Validates an exec done frame { t: 'exec-done', execId, exitCode, terminatedBy, truncated, reason? }. */
export function validateExecDone(input: unknown): Result<ExecDoneFrame, string> {
  if (!isRecord(input)) {
    return err('Exec done frame must be a JSON object');
  }
  if (input['t'] !== 'exec-done') {
    return err('Invalid frame type, expected "exec-done"');
  }
  const idRes = validateExecId(input['execId']);
  if (!idRes.ok) return idRes;

  const exitCode = input['exitCode'];
  if (exitCode !== null && typeof exitCode !== 'number') {
    return err('exitCode must be a number or null');
  }

  const terminatedBy = input['terminatedBy'];
  if (typeof terminatedBy !== 'string' || !EXEC_TERMINATIONS.has(terminatedBy as ExecTermination)) {
    return err('terminatedBy must be one of "EXIT", "SIGNAL", "TIMEOUT", "REJECTED"');
  }

  const truncated = input['truncated'];
  if (typeof truncated !== 'boolean') {
    return err('truncated must be a boolean');
  }

  const reason = input['reason'];
  if (reason !== undefined && (typeof reason !== 'string' || reason.length === 0)) {
    return err('reason, if provided, must be a non-empty string');
  }

  return ok({
    t: 'exec-done',
    execId: idRes.value,
    exitCode,
    terminatedBy: terminatedBy as ExecTermination,
    truncated,
    ...(reason !== undefined ? { reason } : {}),
  });
}

/** Validates any terminal exec frame according to its discriminant `t`. */
export function validateExecFrame(input: unknown): Result<ExecFrame, string> {
  if (!isRecord(input)) {
    return err('Exec frame must be a JSON object');
  }
  switch (input['t']) {
    case 'exec':
      return validateExecRequest(input);
    case 'cancel':
      return validateExecCancel(input);
    case 'exec-output':
      return validateExecOutput(input);
    case 'exec-done':
      return validateExecDone(input);
    default:
      return err(`Unknown exec frame type "${String(input['t'])}"`);
  }
}

/** Validates a host-guest channel envelope. */
export function validateEnvelope(value: unknown): Result<VmEnvelope, string> {
  const parsed = vmEnvelopeSchema.safeParse(value);
  if (!parsed.success) {
    return err(
      `Invalid VM frame envelope: ${parsed.error.issues.map((i) => i.message).join(', ')}`,
    );
  }
  const env = parsed.data as VmEnvelope;
  if (env.s === 'port' && !vmPortFrameSchema.safeParse(value).success) {
    return err('Invalid port frame');
  }
  if (!VM_STREAMS.includes(env.s)) {
    return err(`Unknown VM stream "${env.s}"`);
  }
  return ok(env);
}

// -------------------------------------------------------------------------------------------------
// HMAC-SHA256 Signing and Constant-Time Verification
// -------------------------------------------------------------------------------------------------

const macOf = (secret: string, payload: string): Buffer =>
  createHmac('sha256', secret).update(payload).digest();

/**
 * Signs a bridge frame using HMAC-SHA256 over JSON.stringify({ ...frame, n }).
 */
export function signBridgeFrame(secret: string, n: number, frame: BridgeFrame): SignedBridgeFrame {
  if (
    typeof secret !== 'string' ||
    secret.length < MIN_SECRET_LENGTH ||
    secret.length > MAX_SECRET_LENGTH
  ) {
    throw new Error(
      `HMAC secret must be between ${MIN_SECRET_LENGTH} and ${MAX_SECRET_LENGTH} characters`,
    );
  }
  if (!Number.isInteger(n) || n < 0) {
    throw new Error('Sequence counter n must be a non-negative integer');
  }
  const body = { ...frame, n };
  const mac = macOf(secret, JSON.stringify(body)).toString('hex');
  return { ...body, mac };
}

/**
 * Checks the HMAC signature and sequence number using constant-time comparison.
 * Fails closed on any discrepancy.
 */
export function verifyBridgeFrame(
  secret: string,
  value: unknown,
  expectedN: number,
): Result<SignedBridgeFrame, string> {
  if (!isRecord(value)) {
    return err('Signed bridge frame must be a JSON object');
  }
  const { mac, ...body } = value;
  if (typeof mac !== 'string' || !/^[0-9a-f]{64}$/i.test(mac)) {
    return err('Missing or invalid HMAC signature format');
  }
  if (body['n'] !== expectedN) {
    return err(`Sequence mismatch: expected n=${expectedN}, got n=${String(body['n'])}`);
  }
  const expectedBuf = macOf(secret, JSON.stringify(body));
  const givenBuf = Buffer.from(mac, 'hex');
  if (givenBuf.length !== expectedBuf.length || !timingSafeEqual(givenBuf, expectedBuf)) {
    return err('HMAC signature verification failed');
  }
  return ok(value as unknown as SignedBridgeFrame);
}
