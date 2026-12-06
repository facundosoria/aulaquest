import { createHash, sign } from 'node:crypto';

export const GENESIS = '0'.repeat(64);
export const MAX_BODY = 1_048_576;
const loneSurrogate = /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/u;

// RFC 8785 over already-parsed I-JSON values, not a lossless arbitrary JSON parser.
// JSON.stringify supplies ECMAScript binary64 formatting and string escaping.
export function canonical(value, depth = 0) {
  if (depth > 100) throw new Error('Unsupported JSON depth');
  if (value === null || typeof value === 'boolean') return JSON.stringify(value);
  if (typeof value === 'string') {
    if (loneSurrogate.test(value)) throw new Error('Unpaired surrogate');
    return JSON.stringify(value);
  }
  if (typeof value === 'number' && Number.isFinite(value)) return JSON.stringify(value);
  if (Array.isArray(value)) {
    if (Object.keys(value).length !== value.length) throw new Error('Sparse JSON array');
    return `[${value.map(item => canonical(item, depth + 1)).join(',')}]`;
  }
  if (typeof value === 'object' && Object.getPrototypeOf(value) === Object.prototype) {
    return `{${Object.keys(value).sort().map(key =>
      `${canonical(key, depth + 1)}:${canonical(value[key], depth + 1)}`).join(',')}}`;
  }
  throw new Error('Unsupported JSON value');
}

export const sha256 = value => createHash('sha256').update(value).digest('hex');
export const hashJson = value => sha256(canonical(value));

export function eventHash(event) {
  return hashJson({ sessionId: event.session_id, stream: event.stream, seq: event.seq,
    clientTs: event.client_ts, type: event.type, typeVersion: event.type_version,
    payloadHash: event.payload_hash, prevHash: event.prev_hash, source: event.source });
}

export function uuid(seed) {
  const hex = sha256(seed).slice(0, 32).split('');
  hex[12] = '4';
  hex[16] = '8';
  const text = hex.join('');
  return `${text.slice(0, 8)}-${text.slice(8, 12)}-${text.slice(12, 16)}-${text.slice(16, 20)}-${text.slice(20)}`;
}

export function buildBatch({ session, head, size, contentBytes, timestamp, runId, seed, privateKey,
  nearLimit = false }) {
  if (!Number.isInteger(size) || size < 1 || size > 500
      || !Number.isSafeInteger(head.seq + size) || head.seq < 0) throw new Error('Invalid sequence or size');
  const batchId = uuid(`${runId}:${seed}:${session.session_id}:${head.seq}:batch`);
  function construct(bytes) {
    let previous = head.event_hash;
    const events = Array.from({ length: size }, (_, index) => {
      const seq = head.seq + index + 1;
      const chunks = Array.from({ length: Math.ceil(bytes / 64) }, (_, chunk) =>
        sha256(`${seed}:${session.session_id}:${seq}:${chunk}`)).join('');
      const content = `// synthetic fixture ${seq}\n` + chunks.slice(0, bytes);
      const payload = { path: `synthetic/File${seq % 8}.txt`, content,
        contentHash: sha256(content) };
      const event = { event_id: uuid(`${runId}:${seed}:${session.session_id}:${seq}`),
        session_id: session.session_id, stream: 'CLIENT', seq, client_ts: timestamp,
        type: 'FILE_SNAPSHOT', type_version: 1, payload, payload_hash: hashJson(payload),
        prev_hash: previous, source: 'AGENT' };
      event.hash = eventHash(event);
      previous = event.hash;
      return event;
    });
    const batch_hash = hashJson({ batchId, sessionId: session.session_id,
      eventHashes: events.map(event => event.hash), prevReceiptHash: head.receipt_hash });
    return { batch_id: batchId, session_id: session.session_id, stream: 'CLIENT',
      first_seq: events[0].seq, last_seq: events.at(-1).seq, events,
      prev_receipt_hash: head.receipt_hash, client_sent_at: timestamp, key_id: session.key_id,
      batch_hash, signature: sign(null, Buffer.from(batch_hash, 'hex'), privateKey).toString('base64') };
  }
  let batch = construct(contentBytes);
  if (nearLimit) {
    // ASCII content changes JSON size linearly. Keep 1 KiB of headroom below the wire limit.
    const spare = MAX_BODY - 1024 - Buffer.byteLength(JSON.stringify(batch));
    batch = construct(contentBytes + Math.floor(spare / size));
  }
  const body = JSON.stringify(batch);
  if (Buffer.byteLength(body) > MAX_BODY
      || batch.events.some(event => Buffer.byteLength(canonical(event.payload)) > 262_144)) {
    throw new Error('Batch exceeds contract limits');
  }
  return { batch, body };
}

export function verifyReceipt(receipt, batch) {
  const expectedHash = sha256(batch.prev_receipt_hash + batch.batch_hash + receipt.server_ts);
  if (receipt.batch_id !== batch.batch_id || receipt.session_id !== batch.session_id
      || receipt.accepted_first_seq !== batch.first_seq || receipt.accepted_last_seq !== batch.last_seq
      || receipt.next_expected_seq !== batch.last_seq + 1 || receipt.server_hash !== expectedHash
      || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(receipt.server_ts)
      || !Number.isFinite(Date.parse(receipt.server_ts))
      || new Date(receipt.server_ts).toISOString() !== receipt.server_ts
      || receipt.session_state !== 'ACTIVE' || !Array.isArray(receipt.verdicts)
      || receipt.verdicts.length !== 0 || !Number.isInteger(receipt.heartbeat_interval_sec)
      || receipt.heartbeat_interval_sec < 1 || !Number.isSafeInteger(receipt.skew_ms)) {
    throw new Error('Invalid receipt');
  }
  return { seq: batch.last_seq, event_hash: batch.events.at(-1).hash,
    receipt_hash: receipt.server_hash };
}
