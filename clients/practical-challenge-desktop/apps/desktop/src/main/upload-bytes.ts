// Strict decoding of a file the browser sends as base64 inside the JSON body (web mode). The main
// process never opens a path the client names: it only receives bytes and validates them here.

export type UploadFailure = 'bad-name' | 'bad-extension' | 'bad-encoding' | 'too-large';

export type DecodedUpload =
  | { readonly ok: true; readonly name: string; readonly bytes: Uint8Array }
  | { readonly ok: false; readonly error: UploadFailure };

export interface UploadRules {
  /** Lower-case extension with its dot, for example `.zip`. */
  readonly extension: string;
  readonly maxBytes: number;
}

const MAX_NAME_LENGTH = 255;
/** Room for the JSON envelope (`{"args":[{"name":"...","base64":"..."}]}`) around the base64. */
const ENVELOPE_SLACK_BYTES = 1024;
const CANONICAL_BASE64 = /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;

/** The exact length of the padded base64 text of `maxBytes` bytes. */
export const maxBase64Length = (maxBytes: number): number => Math.ceil(maxBytes / 3) * 4;

/** The request-body limit for an upload channel: the longest base64, the longest name and the envelope. */
export const uploadBodyLimit = (maxBytes: number): number =>
  maxBase64Length(maxBytes) + MAX_NAME_LENGTH + ENVELOPE_SLACK_BYTES;

const validName = (name: string, extension: string): UploadFailure | undefined => {
  if (name === '' || name.length > MAX_NAME_LENGTH || /[\\/\0]/.test(name)) return 'bad-name';
  return name.toLowerCase().endsWith(extension) ? undefined : 'bad-extension';
};

/**
 * Validates the name and decodes the base64 of an upload received from the renderer. The base64
 * length is compared with the limit BEFORE any decoding, and only canonical padded base64 is
 * accepted (whitespace, other alphabets and non-zero trailing bits are refused).
 */
export function decodeUpload(upload: unknown, rules: UploadRules): DecodedUpload {
  if (typeof upload !== 'object' || upload === null || Array.isArray(upload)) {
    return { ok: false, error: 'bad-encoding' };
  }
  const { name, base64 } = upload as { name?: unknown; base64?: unknown };
  if (typeof name !== 'string' || typeof base64 !== 'string') {
    return { ok: false, error: 'bad-encoding' };
  }
  const nameError = validName(name, rules.extension);
  if (nameError !== undefined) return { ok: false, error: nameError };
  if (base64.length > maxBase64Length(rules.maxBytes)) return { ok: false, error: 'too-large' };
  if (base64.length % 4 !== 0 || !CANONICAL_BASE64.test(base64)) {
    return { ok: false, error: 'bad-encoding' };
  }
  const bytes = Buffer.from(base64, 'base64');
  // Rejects non-zero trailing bits, which the regex cannot see.
  if (bytes.toString('base64') !== base64) return { ok: false, error: 'bad-encoding' };
  if (bytes.byteLength > rules.maxBytes) return { ok: false, error: 'too-large' };
  return { ok: true, name, bytes };
}
