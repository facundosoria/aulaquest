import { StringDecoder } from 'node:string_decoder';
import { Transform, type TransformCallback } from 'node:stream';
import {
  MAX_VM_FRAME_BYTES,
  VM_CHANNEL_VERSION,
  VM_STREAMS,
  utf8ByteLength,
  vmEnvelopeSchema,
  type VmEnvelope,
  type VmStream,
} from '@tpi/contracts';
import {
  FrameTooLargeError,
  InvalidEnvelopeError,
  MalformedFrameError,
  UnknownStreamError,
  VersionMismatchError,
} from './errors';

export interface FrameDecoderOptions {
  /** Maximum allowed bytes per frame (default MAX_VM_FRAME_BYTES = 512 KiB). */
  readonly maxFrameBytes?: number | undefined;
}

/**
 * Validates and encodes a VmEnvelope into a wire-ready newline-delimited JSON string.
 *
 * Enforces:
 * - Version must be exactly VM_CHANNEL_VERSION (1).
 * - Stream must be in the approved VM_STREAMS allowlist.
 * - Wire byte length must not exceed MAX_VM_FRAME_BYTES.
 * - Envelope schema validation.
 */
export function encodeFrame(frame: unknown): string {
  if (frame === null || typeof frame !== 'object' || Array.isArray(frame)) {
    throw new MalformedFrameError('Frame to encode must be a non-null object');
  }

  const record = frame as Record<string, unknown>;

  // Explicit version check
  const v = record['v'];
  if (v === undefined || v !== VM_CHANNEL_VERSION) {
    throw new VersionMismatchError(v, VM_CHANNEL_VERSION);
  }

  // Explicit stream allowlist check (DSK-037 fail-closed)
  const s = record['s'];
  if (typeof s !== 'string' || !VM_STREAMS.includes(s as VmStream)) {
    throw new UnknownStreamError(s);
  }

  // Explicit envelope type check
  const t = record['t'];
  if (typeof t !== 'string' || t.length === 0 || t.length > 64) {
    throw new InvalidEnvelopeError('Envelope "t" must be a non-empty string up to 64 characters', {
      t,
    });
  }

  // Explicit envelope id check if present
  const id = record['id'];
  if (id !== undefined && (typeof id !== 'string' || id.length === 0 || id.length > 128)) {
    throw new InvalidEnvelopeError(
      'Envelope "id" must be a non-empty string up to 128 characters when provided',
      { id },
    );
  }

  const schemaResult = vmEnvelopeSchema.safeParse(frame);
  if (!schemaResult.success) {
    throw new InvalidEnvelopeError(
      `Invalid frame structure: ${schemaResult.error.issues.map((i) => i.message).join(', ')}`,
      { issues: schemaResult.error.issues },
    );
  }

  const json = JSON.stringify(frame);
  const bytes = utf8ByteLength(json);

  if (bytes > MAX_VM_FRAME_BYTES) {
    throw new FrameTooLargeError(bytes, MAX_VM_FRAME_BYTES);
  }

  return `${json}\n`;
}

/**
 * Decodes and validates a single raw JSON frame line.
 *
 * Enforces:
 * - Length does not exceed MAX_VM_FRAME_BYTES.
 * - Valid JSON syntax.
 * - Version must be exactly VM_CHANNEL_VERSION (1).
 * - Stream must be in approved allowlist.
 * - Envelope conforms to VmEnvelope contract.
 */
export function decodeFrame(line: string): VmEnvelope {
  const lineBytes = utf8ByteLength(line);
  if (lineBytes > MAX_VM_FRAME_BYTES) {
    throw new FrameTooLargeError(lineBytes, MAX_VM_FRAME_BYTES);
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(line);
  } catch (err) {
    throw new MalformedFrameError(
      `Invalid JSON frame: ${err instanceof Error ? err.message : String(err)}`,
    );
  }

  if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new MalformedFrameError('Parsed frame is not a valid JSON object');
  }

  const record = parsed as Record<string, unknown>;

  // Explicit version verification
  const v = record['v'];
  if (v === undefined || v !== VM_CHANNEL_VERSION) {
    throw new VersionMismatchError(v, VM_CHANNEL_VERSION);
  }

  // Explicit stream allowlist verification (DSK-037 fail-closed)
  const s = record['s'];
  if (typeof s !== 'string' || !VM_STREAMS.includes(s as VmStream)) {
    throw new UnknownStreamError(s);
  }

  // Validate envelope schema
  const schemaResult = vmEnvelopeSchema.safeParse(parsed);
  if (!schemaResult.success) {
    throw new InvalidEnvelopeError(
      `Invalid frame structure: ${schemaResult.error.issues.map((i) => i.message).join(', ')}`,
      { issues: schemaResult.error.issues },
    );
  }

  return schemaResult.data;
}

/**
 * Streaming parser that splits incoming byte/string chunks on newlines
 * while strictly enforcing the MAX_VM_FRAME_BYTES buffer ceiling.
 *
 * If a frame line exceeds maxFrameBytes without a newline, it immediately
 * fails closed with a FrameTooLargeError instead of buffering unboundedly.
 */
export class StreamingFrameDecoder {
  private readonly maxFrameBytes: number;
  private readonly stringDecoder = new StringDecoder('utf8');
  private pendingText: string = '';
  private pendingByteLength: number = 0;
  private isOverflowing: boolean = false;

  constructor(options: FrameDecoderOptions = {}) {
    this.maxFrameBytes = options.maxFrameBytes ?? MAX_VM_FRAME_BYTES;
  }

  get bufferedByteLength(): number {
    return this.pendingByteLength;
  }

  /**
   * Feeds a chunk of text or binary data.
   * Returns all complete decoded VmEnvelopes parsed from this chunk.
   */
  push(chunk: string | Uint8Array): VmEnvelope[] {
    const chunkStr =
      typeof chunk === 'string' ? chunk : this.stringDecoder.write(Buffer.from(chunk));
    const chunkBytes = utf8ByteLength(chunkStr);

    if (this.pendingByteLength + chunkBytes > this.maxFrameBytes) {
      const totalBytes = this.pendingByteLength + chunkBytes;
      this.pendingText = '';
      this.pendingByteLength = 0;
      this.isOverflowing = true;
      throw new FrameTooLargeError(totalBytes, this.maxFrameBytes);
    }

    this.pendingText += chunkStr;
    this.pendingByteLength += chunkBytes;

    const frames: VmEnvelope[] = [];

    for (;;) {
      const newlineIdx = this.pendingText.indexOf('\n');
      if (newlineIdx === -1) {
        break;
      }

      const line = this.pendingText.slice(0, newlineIdx);
      this.pendingText = this.pendingText.slice(newlineIdx + 1);
      this.pendingByteLength = utf8ByteLength(this.pendingText);

      if (this.isOverflowing) {
        this.isOverflowing = false;
        continue;
      }

      // Skip whitespace-only lines (keep-alives or stray newlines)
      if (line.trim() === '') {
        continue;
      }

      const decoded = decodeFrame(line);
      frames.push(decoded);
    }

    return frames;
  }

  /**
   * Finalizes the decoder when the underlying stream ends.
   * If there is unparsed trailing data, throws MalformedFrameError for truncated frame.
   */
  end(): VmEnvelope[] {
    const trailing = this.stringDecoder.end();
    if (trailing.length > 0) {
      this.pendingText += trailing;
      this.pendingByteLength += utf8ByteLength(trailing);
    }

    if (this.pendingText.trim() !== '') {
      const truncatedData = this.pendingText;
      this.pendingText = '';
      this.pendingByteLength = 0;
      throw new MalformedFrameError(
        'Truncated frame: unexpected end of stream before trailing newline',
        { trailingData: truncatedData },
      );
    }

    this.pendingText = '';
    this.pendingByteLength = 0;
    return [];
  }

  reset(): void {
    this.pendingText = '';
    this.pendingByteLength = 0;
    this.isOverflowing = false;
  }
}

/**
 * Node.js Transform stream that accepts binary/text chunks and emits decoded VmEnvelope objects.
 */
export class FrameDecoderStream extends Transform {
  private readonly decoder: StreamingFrameDecoder;

  constructor(options: FrameDecoderOptions = {}) {
    super({
      readableObjectMode: true,
      writableObjectMode: false,
    });
    this.decoder = new StreamingFrameDecoder(options);
  }

  override _transform(
    chunk: Buffer | string,
    _encoding: BufferEncoding,
    callback: TransformCallback,
  ): void {
    try {
      const frames = this.decoder.push(chunk);
      for (const frame of frames) {
        this.push(frame);
      }
      callback();
    } catch (err) {
      callback(err instanceof Error ? err : new Error(String(err)));
    }
  }

  override _flush(callback: TransformCallback): void {
    try {
      const frames = this.decoder.end();
      for (const frame of frames) {
        this.push(frame);
      }
      callback();
    } catch (err) {
      callback(err instanceof Error ? err : new Error(String(err)));
    }
  }
}

/**
 * Node.js Transform stream that accepts VmEnvelope objects and emits newline-delimited wire strings.
 */
export class FrameEncoderStream extends Transform {
  constructor() {
    super({
      writableObjectMode: true,
      readableObjectMode: false,
    });
  }

  override _transform(
    frame: unknown,
    _encoding: BufferEncoding,
    callback: TransformCallback,
  ): void {
    try {
      const encoded = encodeFrame(frame);
      this.push(encoded);
      callback();
    } catch (err) {
      callback(err instanceof Error ? err : new Error(String(err)));
    }
  }
}
