import { createHash } from 'node:crypto';

/**
 * The consent document the backend publishes (`GET .../public/assessment/consent/current`). The app
 * pins what it shows and verifies `text_hash` against the text before the student accepts, so the
 * hash is computed here from the text and can never drift from it.
 *
 * DEVELOPMENT ONLY: the wording is a stand-in, not the legal text of the real backend. Its version is a
 * plain integer at or above the one that discloses the console of the preview developer tools (7), so a session paired against the
 * mock exercises the same telemetry a real session paired under the current text does.
 */
const CONSENT_VERSION = '7';

const CONSENT_TEXT = [
  'MOCK CONSENT TEXT (development only, not the real legal text).',
  '',
  'While this app is open it records, for your attempt only:',
  '- your code changes (the commits you make in the workspace),',
  '- when you copy or paste in the editor, and when the app loses or regains focus,',
  '- large blocks of text that enter a file without the paste shortcut (their size and a fingerprint, never the text),',
  '- what you type in the console of the preview developer tools: each expression (shortened, secrets removed) and its result,',
  '- a fingerprint of your computer (the key the app signs the record with),',
  '- the commands you run and the build results, with secrets removed.',
  '',
  'Your submission is compared with the other students of the same challenge and course to detect copies;',
  'matches are for a professor to review, never an accusation.',
  'The professor of your course can see this record. Nothing is sent until you accept,',
  'and you can stop at any time by closing the app.',
].join('\n');

export interface ConsentDocumentWire {
  readonly version: string;
  readonly text: string;
  readonly text_hash: string;
}

/** The body of the current consent document, in the wire names the app reads. */
export function consentDocumentToWire(): ConsentDocumentWire {
  return {
    version: CONSENT_VERSION,
    text: CONSENT_TEXT,
    text_hash: createHash('sha256').update(CONSENT_TEXT, 'utf8').digest('hex'),
  };
}
