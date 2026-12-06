/**
 * `EDITOR_INSERTION`: a large block of text entered a file without the keyboard paste the editor capture
 * records (drag and drop, a menu paste, a command). The IDE agent emits it, so `source` is `AGENT`. The payload
 * carries the size and the same sanitized fingerprint as a paste, never the text; the backend catalogs the
 * same type (`AssessmentClientEventCatalog`) and rejects any payload that carries the text.
 *
 * It is disclosed only by consent version `INSERTION_CONSENT_VERSION` onward, which also says that the
 * submissions, the paste fingerprints and the computer of the students of one challenge are compared.
 */

export const EDITOR_INSERTION = 'EDITOR_INSERTION';

/** The only reason an insertion event carries: no keyboard paste explains the text. */
export const EDITOR_INSERTION_REASON = 'NO_KEYBOARD_PASTE';

/** The first consent version that discloses the insertion events. */
export const INSERTION_CONSENT_VERSION = 4;

export interface EditorInsertionPayload {
  /** Path of the edited file, relative to the project. */
  readonly path: string;
  /** Code points of the inserted text. */
  readonly insertedChars: number;
  readonly insertedLines: number;
  /** Lowercase SHA-256 of the sanitized text, computed exactly like the paste fingerprint. */
  readonly textHash: string;
  readonly reason: typeof EDITOR_INSERTION_REASON;
}

/**
 * True when the consent the student accepted discloses the insertion events. Versions are plain integers
 * (`"3"`, `"4"`); a legacy label such as `2026-1`, an absent value or anything else is not, so a session
 * paired under version 2 or 3, or by a build that did not keep the version, reports no insertion.
 */
export function consentCoversInsertion(consentVersion: string | undefined): boolean {
  if (consentVersion === undefined || !/^\d{1,9}$/.test(consentVersion)) return false;
  return Number(consentVersion) >= INSERTION_CONSENT_VERSION;
}
