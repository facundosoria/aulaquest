/**
 * Typed errors for the VM <-> Main Channel Protocol.
 *
 * All errors extend ProtocolError with an explicit machine-readable `code`.
 * Unknown streams, protocol version mismatch, oversized frames, and malformed frames
 * trigger fail-closed termination of the channel (DSK-037).
 */

export type ProtocolErrorCode =
  | 'VERSION_MISMATCH'
  | 'FRAME_TOO_LARGE'
  | 'MALFORMED_FRAME'
  | 'INVALID_ENVELOPE'
  | 'UNKNOWN_STREAM'
  | 'QUOTA_EXCEEDED'
  | 'BACKPRESSURE_EXCEEDED'
  | 'CHANNEL_CLOSED'
  | 'STREAM_TIMEOUT';

export class ProtocolError extends Error {
  readonly code: ProtocolErrorCode;
  readonly details?: Readonly<Record<string, unknown>> | undefined;

  constructor(
    code: ProtocolErrorCode,
    message: string,
    details?: Readonly<Record<string, unknown>>,
  ) {
    super(message);
    this.name = 'ProtocolError';
    this.code = code;
    this.details = details;
    Object.setPrototypeOf(this, new.target.prototype);
  }
}

/** Thrown when the protocol version is missing or differs from VM_CHANNEL_VERSION (1). */
export class VersionMismatchError extends ProtocolError {
  constructor(receivedVersion: unknown, expectedVersion: number = 1) {
    super(
      'VERSION_MISMATCH',
      `Unsupported protocol version: ${String(receivedVersion)} (expected: ${expectedVersion})`,
      { receivedVersion, expectedVersion },
    );
    this.name = 'VersionMismatchError';
  }
}

/** Thrown when a frame or line exceeds MAX_VM_FRAME_BYTES (512 KiB). */
export class FrameTooLargeError extends ProtocolError {
  constructor(actualBytes: number, maxBytes: number) {
    super(
      'FRAME_TOO_LARGE',
      `Frame exceeds maximum allowed size of ${maxBytes} bytes (actual: ${actualBytes})`,
      { actualBytes, maxBytes },
    );
    this.name = 'FrameTooLargeError';
  }
}

/** Thrown when raw data is not valid JSON or is truncated at EOF. */
export class MalformedFrameError extends ProtocolError {
  constructor(message: string, details?: Readonly<Record<string, unknown>>) {
    super('MALFORMED_FRAME', message, details);
    this.name = 'MalformedFrameError';
  }
}

/** Thrown when the JSON does not satisfy the base VmEnvelope schema. */
export class InvalidEnvelopeError extends ProtocolError {
  constructor(message: string, details?: Readonly<Record<string, unknown>>) {
    super('INVALID_ENVELOPE', message, details);
    this.name = 'InvalidEnvelopeError';
  }
}

/** Thrown when a frame arrives on an unapproved/unknown stream (DSK-037). */
export class UnknownStreamError extends ProtocolError {
  constructor(stream: unknown) {
    super(
      'UNKNOWN_STREAM',
      `Unknown or unapproved VM stream: "${String(stream)}" (DSK-037 fail-closed)`,
      { stream },
    );
    this.name = 'UnknownStreamError';
  }
}

/** Thrown when payload size, in-flight count, or rate limits exceed quota. */
export class QuotaExceededError extends ProtocolError {
  constructor(quotaType: string, message: string, details?: Readonly<Record<string, unknown>>) {
    super('QUOTA_EXCEEDED', message, { quotaType, ...details });
    this.name = 'QuotaExceededError';
  }
}

/** Thrown when backpressure buffers exceed safety high-watermark thresholds. */
export class BackpressureError extends ProtocolError {
  constructor(message: string, details?: Readonly<Record<string, unknown>>) {
    super('BACKPRESSURE_EXCEEDED', message, details);
    this.name = 'BackpressureError';
  }
}

/** Thrown when attempting an operation on a closed or terminated channel. */
export class ChannelClosedError extends ProtocolError {
  constructor(message: string = 'Channel is closed') {
    super('CHANNEL_CLOSED', message);
    this.name = 'ChannelClosedError';
  }
}

/** Thrown when a request-response cycle or stream handshake times out. */
export class StreamTimeoutError extends ProtocolError {
  constructor(message: string, details?: Readonly<Record<string, unknown>>) {
    super('STREAM_TIMEOUT', message, details);
    this.name = 'StreamTimeoutError';
  }
}
