/** JSON values accepted by RFC 8785 canonicalization. */
export type AssessmentJsonValue =
  | string
  | number
  | boolean
  | null
  | readonly AssessmentJsonValue[]
  | { readonly [key: string]: AssessmentJsonValue };

export type AssessmentJsonObject = { readonly [key: string]: AssessmentJsonValue };

export const ASSESSMENT_STREAMS = ['CLIENT', 'SERVER'] as const;
export type AssessmentStream = (typeof ASSESSMENT_STREAMS)[number];

export const CLIENT_EVENT_SOURCES = ['AGENT', 'APP', 'IDE', 'RUNNER'] as const;
export type ClientEventSource = (typeof CLIENT_EVENT_SOURCES)[number];

/**
 * Capture health events: a capturer stopped or resumed recording. They belong to the shared
 * catalog so producers, read models and the spec name the same types.
 */
export const CAPTURE_INTERRUPTED = 'CAPTURE_INTERRUPTED';
export const CAPTURE_RESUMED = 'CAPTURE_RESUMED';
export const CAPTURE_HEALTH_TYPES = [CAPTURE_INTERRUPTED, CAPTURE_RESUMED] as const;
export type CaptureHealthType = (typeof CAPTURE_HEALTH_TYPES)[number];

export interface CaptureHealthPayload {
  readonly component: string;
  /** What the producer observed; absent when it could not tell (unknown is explicit). */
  readonly reason?: string;
}

/** Fields provided by a capture producer before the sequencer assigns chain metadata. */
export interface ClientEventInput {
  readonly eventId: string;
  readonly sessionId: string;
  readonly clientTs: string;
  readonly type: string;
  readonly typeVersion: number;
  readonly payload: AssessmentJsonObject;
  readonly source: ClientEventSource;
}

/** Client event envelope; backend-only fields are intentionally not representable here. */
export interface ClientEventEnvelope extends ClientEventInput {
  readonly stream: 'CLIENT';
  readonly seq: number;
  readonly payloadHash: string;
  readonly prevHash: string;
  readonly hash: string;
}

/** CON-202 client batch shape. */
export interface AssessmentBatch {
  readonly batchId: string;
  readonly sessionId: string;
  readonly stream: 'CLIENT';
  readonly firstSeq: number;
  readonly lastSeq: number;
  readonly events: readonly ClientEventEnvelope[];
  readonly treeHash?: string;
  readonly prevReceiptHash: string;
  readonly clientSentAt: string;
  readonly keyId: string;
  readonly batchHash: string;
  readonly signature: string;
}
