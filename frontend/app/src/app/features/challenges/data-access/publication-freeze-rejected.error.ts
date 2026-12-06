import { HttpErrorResponse } from '@angular/common/http';

/** Freeze states the engine answers with a 409 body that is not a problem document. */
const REFUSED_FREEZE_STATUSES: ReadonlySet<string> = new Set(['REJECTED', 'SUPERSEDED']);

/**
 * The practical service refused to freeze the draft (for example its composition is not publishable). The
 * engine answers 409 with `{ status, diagnostics }`, which is not a problem document, so without this error the
 * refusal reads as a generic invalid-state conflict. Only stable diagnostic codes are kept (see
 * {@link diagnosticCode}); they choose the text the teacher reads, and the backend message is never shown.
 */
export class PublicationFreezeRejectedError extends Error {
  constructor(
    readonly freezeStatus: string,
    readonly diagnostics: readonly string[],
  ) {
    super(`The publication freeze was refused (${freezeStatus})`);
    this.name = 'PublicationFreezeRejectedError';
  }

  /** The refusal carried by a failed freeze request, or null when the failure is something else. */
  static from(error: unknown): PublicationFreezeRejectedError | null {
    if (!(error instanceof HttpErrorResponse) || error.status !== 409) return null;
    const body: unknown = error.error;
    if (!body || typeof body !== 'object') return null;
    const record = body as Record<string, unknown>;
    const status = record['status'];
    if (typeof status !== 'string' || !REFUSED_FREEZE_STATUSES.has(status)) return null;
    const diagnostics = Array.isArray(record['diagnostics'])
      ? record['diagnostics'].map(diagnosticCode).filter((code): code is string => code !== null)
      : [];
    return new PublicationFreezeRejectedError(status, diagnostics);
  }
}

/** A stable diagnostic code: upper-case words joined by underscores. */
const DIAGNOSTIC_CODE = /^[A-Z][A-Z0-9_]*$/;

/**
 * The stable code of one freeze diagnostic. The engine relays each one as `"CODE: message"`, or
 * `"CODE (componentId): message"` when it names a component; the practical service sends
 * `{ code, component_id, message }`; older bodies send the bare code. Only the code is kept, so the
 * backend message never reaches the screen and callers compare codes, not sentences.
 * @param item one entry of `diagnostics`
 * @returns the code, or null when the entry carries none
 */
export function diagnosticCode(item: unknown): string | null {
  const raw =
    typeof item === 'string'
      ? item
      : typeof (item as { code?: unknown } | null)?.code === 'string'
        ? (item as { code: string }).code
        : null;
  if (raw === null) return null;
  const code = raw
    .trim()
    .split(/:|\s\(/, 1)[0]
    .trim();
  return DIAGNOSTIC_CODE.test(code) ? code : null;
}
