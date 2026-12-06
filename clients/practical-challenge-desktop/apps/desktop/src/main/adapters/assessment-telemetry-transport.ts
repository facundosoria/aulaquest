import type { AssessmentBatch } from '@tpi/contracts';
import type { TelemetryAck, TelemetryBatch, TelemetryTransportPort } from '@tpi/core';
import { randomUUID } from 'node:crypto';

interface AssessmentReceipt {
  readonly batchId: string;
  readonly acceptedFirstSeq: number;
  readonly acceptedLastSeq: number;
  readonly nextExpectedSeq: number;
  readonly serverTs: string;
  readonly serverHash: string;
  readonly sessionState: string;
  readonly heartbeatIntervalSec: number;
  readonly skewMs: number;
  readonly verdicts: readonly {
    readonly code: string;
    readonly fromSeq: number;
    readonly toSeq: number;
  }[];
}

interface AssessmentProblem {
  readonly type?: string;
  readonly last_accepted_seq?: number;
  readonly last_accepted_hash?: string;
  readonly last_receipt_hash?: string;
}

export interface AssessmentTelemetryTransportOptions {
  readonly apiGatewayUrl: string;
  readonly getSessionToken: () => Promise<string | undefined>;
  readonly contractVersion: string;
  readonly fetch?: typeof fetch;
  readonly requestId?: () => string;
}

/** HTTP adapter for signed assessment batches. Tokens are only sent as headers. */
export class AssessmentTelemetryTransport implements TelemetryTransportPort {
  private readonly fetchImpl: typeof fetch;
  private readonly requestId: () => string;
  private readonly baseUrl: string;

  constructor(private readonly options: AssessmentTelemetryTransportOptions) {
    this.baseUrl = options.apiGatewayUrl.replace(/\/+$/, '');
    this.fetchImpl = options.fetch ?? fetch;
    this.requestId = options.requestId ?? randomUUID;
    if (!/^\d+\.\d+$/.test(options.contractVersion)) {
      throw new TypeError('Assessment contract version must use MAJOR.MINOR');
    }
  }

  async sendBatch(batch: TelemetryBatch): Promise<TelemetryAck> {
    const token = await this.options.getSessionToken();
    if (token === undefined || token.length === 0) {
      return { accepted: false, problemType: 'https://tpi.utn.frc/errors/session-revoked' };
    }
    const request = batch.body;
    const response = await this.fetchImpl(this.batchUrl(request.sessionId), {
      method: 'POST',
      headers: this.headers(token),
      body: JSON.stringify(toWireBatch(request)),
    });
    if (!response.ok) {
      const retryAfter = response.headers.get('Retry-After');
      const problem = await readProblem(response);
      return {
        accepted: false,
        problemType: problem.type ?? 'about:blank',
        status: response.status,
        ...(retryAfter === null ? {} : { retryAfterSec: Number(retryAfter) }),
        ...(problem.last_accepted_seq === undefined
          ? {}
          : { lastAcceptedSeq: problem.last_accepted_seq }),
        ...(problem.last_accepted_hash === undefined
          ? {}
          : { lastAcceptedHash: problem.last_accepted_hash }),
        ...(problem.last_receipt_hash === undefined
          ? {}
          : { lastReceiptHash: problem.last_receipt_hash }),
      };
    }
    const receipt = parseReceipt(await response.json());
    if (receipt === undefined) {
      return {
        accepted: false,
        problemType: 'https://tpi.utn.frc/errors/invalid-response',
        status: response.status,
      };
    }
    return { accepted: true, ...receipt };
  }

  async isReachable(): Promise<boolean> {
    try {
      const response = await this.fetchImpl(`${this.baseUrl}/api/practical-challenge/public/ping`, {
        method: 'GET',
        headers: { 'X-Request-Id': this.requestId() },
      });
      return response.ok;
    } catch {
      return false;
    }
  }

  private batchUrl(sessionId: string): string {
    return `${this.baseUrl}/api/practical-challenge/assessment/sessions/${encodeURIComponent(sessionId)}/batches`;
  }

  private headers(token: string): Record<string, string> {
    return {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      'X-Assessment-Contract': this.options.contractVersion,
      'X-Request-Id': this.requestId(),
    };
  }
}

async function readProblem(response: Response): Promise<AssessmentProblem> {
  try {
    const value: unknown = await response.json();
    if (!isRecord(value)) return {};
    const lastAcceptedSeq = value['last_accepted_seq'];
    const lastAcceptedHash = value['last_accepted_hash'];
    const lastReceiptHash = value['last_receipt_hash'];
    return {
      ...(typeof value['type'] === 'string' ? { type: value['type'] } : {}),
      ...(typeof lastAcceptedSeq === 'number' &&
      Number.isSafeInteger(lastAcceptedSeq) &&
      lastAcceptedSeq >= 0
        ? { last_accepted_seq: lastAcceptedSeq }
        : {}),
      ...(typeof lastAcceptedHash === 'string' && /^[0-9a-f]{64}$/.test(lastAcceptedHash)
        ? { last_accepted_hash: lastAcceptedHash }
        : {}),
      ...(typeof lastReceiptHash === 'string' && /^[0-9a-f]{64}$/.test(lastReceiptHash)
        ? { last_receipt_hash: lastReceiptHash }
        : {}),
    };
  } catch {
    return {};
  }
}

function toWireBatch(batch: AssessmentBatch): Record<string, unknown> {
  return {
    batch_id: batch.batchId,
    session_id: batch.sessionId,
    stream: batch.stream,
    first_seq: batch.firstSeq,
    last_seq: batch.lastSeq,
    events: batch.events.map((event) => ({
      event_id: event.eventId,
      session_id: event.sessionId,
      stream: event.stream,
      seq: event.seq,
      client_ts: event.clientTs,
      type: event.type,
      type_version: event.typeVersion,
      // Payload keys are event data, part of the JCS hash, and must remain unchanged.
      payload: event.payload,
      payload_hash: event.payloadHash,
      prev_hash: event.prevHash,
      hash: event.hash,
      source: event.source,
    })),
    ...(batch.treeHash === undefined ? {} : { tree_hash: batch.treeHash }),
    prev_receipt_hash: batch.prevReceiptHash,
    client_sent_at: batch.clientSentAt,
    key_id: batch.keyId,
    batch_hash: batch.batchHash,
    signature: batch.signature,
  };
}

function parseReceipt(value: unknown): AssessmentReceipt | undefined {
  if (!isRecord(value) || !Array.isArray(value['verdicts'])) return undefined;
  const batchId = value['batch_id'];
  const acceptedFirstSeq = value['accepted_first_seq'];
  const acceptedLastSeq = value['accepted_last_seq'];
  const nextExpectedSeq = value['next_expected_seq'];
  const serverTs = value['server_ts'];
  const serverHash = value['server_hash'];
  const sessionState = value['session_state'];
  const heartbeatIntervalSec = value['heartbeat_interval_sec'];
  const skewMs = value['skew_ms'];
  if (
    typeof batchId !== 'string' ||
    !isSafeInteger(acceptedFirstSeq) ||
    !isSafeInteger(acceptedLastSeq) ||
    !isSafeInteger(nextExpectedSeq) ||
    typeof serverTs !== 'string' ||
    typeof serverHash !== 'string' ||
    !/^[0-9a-f]{64}$/.test(serverHash) ||
    typeof sessionState !== 'string' ||
    !isSafeInteger(heartbeatIntervalSec) ||
    !isSafeInteger(skewMs)
  ) {
    return undefined;
  }
  const verdicts: AssessmentReceipt['verdicts'][number][] = [];
  const rawVerdicts = value['verdicts'];
  if (!Array.isArray(rawVerdicts)) return undefined;
  for (const rawVerdict of rawVerdicts) {
    if (!isRecord(rawVerdict)) return undefined;
    const code = rawVerdict['code'];
    const fromSeq = rawVerdict['from_seq'];
    const toSeq = rawVerdict['to_seq'];
    if (typeof code !== 'string' || !isSafeInteger(fromSeq) || !isSafeInteger(toSeq))
      return undefined;
    verdicts.push({ code, fromSeq, toSeq });
  }
  return {
    batchId,
    acceptedFirstSeq,
    acceptedLastSeq,
    nextExpectedSeq,
    serverTs,
    serverHash,
    sessionState,
    heartbeatIntervalSec,
    skewMs,
    verdicts,
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value);
}
