import { createHash, createPrivateKey, sign, randomUUID } from 'node:crypto';
import canonicalize from 'canonicalize';

import type {
  AssessmentBatch,
  AssessmentJsonObject,
  ClientEventEnvelope,
  ClientEventInput,
} from '@tpi/contracts';

export const ASSESSMENT_GENESIS_HASH = '0'.repeat(64);
export const ASSESSMENT_MAX_EVENTS_PER_BATCH = 500;
export const ASSESSMENT_MAX_SAFE_SEQUENCE = Number.MAX_SAFE_INTEGER;
export const ASSESSMENT_MAX_PAYLOAD_BYTES = 256 * 1024;
export const ASSESSMENT_MAX_BATCH_BYTES = 1024 * 1024;

/** Contract limits as the pairing exchange delivered them; the defaults are the CON-202 ones. */
export interface AssessmentBatchLimits {
  readonly maxBatchBytes: number;
  readonly maxEventsPerBatch: number;
  readonly maxPayloadBytes: number;
}

export const DEFAULT_ASSESSMENT_BATCH_LIMITS: AssessmentBatchLimits = {
  maxBatchBytes: ASSESSMENT_MAX_BATCH_BYTES,
  maxEventsPerBatch: ASSESSMENT_MAX_EVENTS_PER_BATCH,
  maxPayloadBytes: ASSESSMENT_MAX_PAYLOAD_BYTES,
};

export interface AssessmentDeviceSigningKey {
  /** Registered key identifier returned by pairing. */
  readonly keyId: string;
  /** PKCS#8 DER Ed25519 private key encoded as padded standard Base64. */
  readonly privateKeyPkcs8Base64: string;
}

export interface AssessmentBatchOptions {
  readonly batchId?: string;
  readonly sessionId: string;
  readonly events: readonly ClientEventEnvelope[];
  readonly treeHash?: string;
  readonly prevReceiptHash: string;
  readonly clientSentAt: string;
  readonly key: AssessmentDeviceSigningKey;
  /** Session limits from pairing; the CON-202 defaults apply when absent. */
  readonly limits?: AssessmentBatchLimits;
}

export interface WorkspaceTreeEntry {
  readonly path: string;
  readonly kind: string;
  /** SHA-256 of the file bytes after IDE-007 redaction. Required for regular files. */
  readonly redactedContentHash?: string;
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const TIMESTAMP_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;

/** Creates and hashes a client event after its producer has redacted sensitive content. */
export function createAssessmentEvent(
  input: ClientEventInput,
  seq: number,
  prevHash: string,
  limits?: AssessmentBatchLimits,
): ClientEventEnvelope {
  validateEventInput(input, seq, prevHash, limits?.maxPayloadBytes ?? ASSESSMENT_MAX_PAYLOAD_BYTES);
  const payloadHash = sha256Jcs(input.payload);
  const eventHash = sha256Jcs({
    sessionId: input.sessionId,
    stream: 'CLIENT',
    seq,
    clientTs: input.clientTs,
    type: input.type,
    typeVersion: input.typeVersion,
    payloadHash,
    prevHash,
    source: input.source,
  });
  return { ...input, stream: 'CLIENT', seq, payloadHash, prevHash, hash: eventHash };
}

/** Computes CON-202 and signs its raw 32-byte SHA-256 digest with Ed25519. */
export function createSignedAssessmentBatch(options: AssessmentBatchOptions): AssessmentBatch {
  validateBatchOptions(options);
  const eventHashes = options.events.map((event) => event.hash);
  const hashInput: Record<string, unknown> = {
    sessionId: options.sessionId,
    batchId: options.batchId ?? randomUUID(),
    eventHashes,
    prevReceiptHash: options.prevReceiptHash,
  };
  if (options.treeHash !== undefined) hashInput['treeHash'] = options.treeHash;

  const batchHash = sha256Jcs(hashInput);
  const firstEvent = options.events[0];
  const lastEvent = options.events.at(-1);
  if (firstEvent === undefined || lastEvent === undefined)
    throw new RangeError('events must not be empty');
  const privateKey = createPrivateKey({
    key: Buffer.from(options.key.privateKeyPkcs8Base64, 'base64'),
    format: 'der',
    type: 'pkcs8',
  });
  const signature = sign(null, Buffer.from(batchHash, 'hex'), privateKey).toString('base64');
  const result: AssessmentBatch = {
    batchId: hashInput['batchId'] as string,
    sessionId: options.sessionId,
    stream: 'CLIENT',
    firstSeq: firstEvent.seq,
    lastSeq: lastEvent.seq,
    events: options.events,
    ...(options.treeHash === undefined ? {} : { treeHash: options.treeHash }),
    prevReceiptHash: options.prevReceiptHash,
    clientSentAt: options.clientSentAt,
    keyId: options.key.keyId,
    batchHash,
    signature,
  };
  const canonicalBatch = canonicalize(result);
  if (
    canonicalBatch === undefined ||
    Buffer.byteLength(canonicalBatch, 'utf8') > ASSESSMENT_MAX_BATCH_BYTES
  ) {
    throw new RangeError('canonical batch exceeds the 1 MiB CON-204 limit');
  }
  return result;
}

export function sha256Jcs(value: AssessmentJsonObject | Record<string, unknown>): string {
  const canonical = canonicalize(value);
  if (canonical === undefined) throw new TypeError('Value cannot be represented as JSON');
  return createHash('sha256').update(canonical, 'utf8').digest('hex');
}

/** Computes the IDE-005 workspace manifest hash from already-redacted file digests. */
export function createWorkspaceTreeHash(entries: readonly WorkspaceTreeEntry[]): string {
  const normalized = new Map<string, WorkspaceTreeEntry>();
  for (const entry of entries) {
    const path = normalizeWorkspacePath(entry.path);
    if (path.split('/').includes('.git')) continue;
    if (normalized.has(path)) throw new TypeError(`duplicate normalized workspace path: ${path}`);
    if (entry.kind === 'symlink') {
      throw new TypeError(`workspace tree cannot include symlinks: ${path}`);
    }
    if (entry.kind !== 'file')
      throw new TypeError(`unsupported workspace entry kind: ${entry.kind}`);
    if (entry.redactedContentHash === undefined || !HASH_PATTERN.test(entry.redactedContentHash)) {
      throw new TypeError(`redactedContentHash must be lowercase SHA-256 hex: ${path}`);
    }
    normalized.set(path, entry);
  }

  const manifest = [...normalized.entries()]
    .sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0))
    .map(([path, entry]) => ({ path, contentHash: entry.redactedContentHash }));
  const canonical = canonicalize(manifest);
  if (canonical === undefined)
    throw new TypeError('workspace manifest cannot be represented as JSON');
  return createHash('sha256').update(canonical, 'utf8').digest('hex');
}

function normalizeWorkspacePath(path: string): string {
  if (
    typeof path !== 'string' ||
    path.length === 0 ||
    path.includes('\\') ||
    path.startsWith('/')
  ) {
    throw new TypeError('workspace paths must be non-empty relative POSIX paths');
  }
  const normalized = path.normalize('NFC');
  if (/^[A-Za-z]:/.test(normalized) || normalized.includes('\0')) {
    throw new TypeError('workspace paths must not contain drive prefixes or NUL bytes');
  }
  const components = normalized.split('/');
  if (
    components.some(
      (component) => component.length === 0 || component === '.' || component === '..',
    )
  ) {
    throw new TypeError('workspace paths must not contain empty, dot, or parent components');
  }
  return normalized;
}

function validateEventInput(
  input: ClientEventInput,
  seq: number,
  prevHash: string,
  maxPayloadBytes: number,
): void {
  if (!UUID_PATTERN.test(input.eventId) || !UUID_PATTERN.test(input.sessionId)) {
    throw new TypeError('eventId and sessionId must be UUIDs');
  }
  if (!Number.isSafeInteger(seq) || seq < 1 || seq > ASSESSMENT_MAX_SAFE_SEQUENCE) {
    throw new RangeError('seq must be a positive JavaScript safe integer');
  }
  if (!HASH_PATTERN.test(prevHash)) throw new TypeError('prevHash must be lowercase SHA-256 hex');
  if (!input.type.trim() || !Number.isInteger(input.typeVersion) || input.typeVersion < 1) {
    throw new TypeError('type and positive typeVersion are required');
  }
  if (
    !TIMESTAMP_PATTERN.test(input.clientTs) ||
    new Date(input.clientTs).toISOString() !== input.clientTs
  ) {
    throw new TypeError('clientTs must be UTC ISO-8601 with millisecond precision');
  }
  const canonicalPayload = canonicalize(input.payload);
  if (
    canonicalPayload === undefined ||
    Buffer.byteLength(canonicalPayload, 'utf8') > maxPayloadBytes
  ) {
    throw new RangeError(`canonical payload exceeds the configured ${maxPayloadBytes} byte limit`);
  }
}

function validateLimits(limits: AssessmentBatchLimits): void {
  for (const [name, value] of Object.entries(limits)) {
    if (!Number.isSafeInteger(value) || value <= 0) {
      throw new TypeError(`${name} must be a positive safe integer`);
    }
  }
}

function validateBatchOptions(options: AssessmentBatchOptions): void {
  const limits = options.limits ?? DEFAULT_ASSESSMENT_BATCH_LIMITS;
  validateLimits(limits);
  if (!UUID_PATTERN.test(options.sessionId)) throw new TypeError('sessionId must be a UUID');
  if (options.batchId !== undefined && !UUID_PATTERN.test(options.batchId)) {
    throw new TypeError('batchId must be a UUID');
  }
  if (options.events.length === 0 || options.events.length > limits.maxEventsPerBatch) {
    throw new RangeError(`events must contain 1..${limits.maxEventsPerBatch} items`);
  }
  const [first] = options.events;
  if (first === undefined) throw new RangeError('events must not be empty');
  let expectedSeq = first.seq;
  let expectedPrevHash = first.prevHash;
  for (const event of options.events) {
    if (event.sessionId !== options.sessionId) {
      throw new TypeError('all events must belong to the batch session');
    }
    if (event.seq !== expectedSeq || event.prevHash !== expectedPrevHash) {
      throw new TypeError('events must form a contiguous sequence and hash chain');
    }
    const payloadHash = sha256Jcs(event.payload);
    if (payloadHash !== event.payloadHash) throw new TypeError('event payload hash is invalid');
    const { hash } = event;
    const recreated = createAssessmentEvent(
      {
        eventId: event.eventId,
        sessionId: event.sessionId,
        clientTs: event.clientTs,
        type: event.type,
        typeVersion: event.typeVersion,
        payload: event.payload,
        source: event.source,
      },
      event.seq,
      event.prevHash,
      limits,
    );
    if (recreated.hash !== hash) {
      throw new TypeError('event chain hash is invalid');
    }
    expectedSeq += 1;
    expectedPrevHash = event.hash;
  }
  if (Buffer.byteLength(JSON.stringify(options.events), 'utf8') > limits.maxBatchBytes) {
    throw new RangeError('batch events exceed the configured batch byte limit');
  }
  if (!HASH_PATTERN.test(options.prevReceiptHash)) {
    throw new TypeError('prevReceiptHash must be lowercase SHA-256 hex');
  }
  if (options.treeHash !== undefined && !HASH_PATTERN.test(options.treeHash)) {
    throw new TypeError('treeHash must be lowercase SHA-256 hex');
  }
  if (
    !TIMESTAMP_PATTERN.test(options.clientSentAt) ||
    new Date(options.clientSentAt).toISOString() !== options.clientSentAt
  ) {
    throw new TypeError('clientSentAt must be UTC ISO-8601 with millisecond precision');
  }
  if (!options.key.keyId.trim() || !options.key.privateKeyPkcs8Base64.trim()) {
    throw new TypeError('registered key id and private key are required');
  }
}
