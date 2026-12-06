import type { ConsentTextPort } from '@tpi/core';
import { createConsentText } from './consent-text';
// Inlined into the bundle at build time: the exact bytes of the file are what the student sees and
// what is hashed. `.gitattributes` pins its line endings so the hash is the same on every OS.
// Published versions are immutable: a change is a NEW file and a NEW version.
import consentTextV4 from './consent/consent-4.es.md?raw';

/**
 * Version of the bundled consent text. Development/fake mode only: the real flow fetches the current
 * document from the backend (`createHttpConsentText`). The bundled file is a verbatim copy of the
 * text the backend serves as version `4` (`assessment/consent/4.es.md`, normalized with LF line
 * ends), so development and production show the same Spanish text. Version 4 adds the large insertions
 * that no keyboard paste explains, the device fingerprint and the comparison between the students of one
 * challenge and course. `consent-3.es.md` (the preview window) and `consent-2.es.md` stay in the
 * repository, unchanged, as the texts the sessions paired before accepted. `consent-5.es.md` (the console
 * messages of the preview) and `consent-6.es.md` (the AI assistant events, `AI_EVENTS_CONSENT_VERSION`) and
 * `consent-7.es.md` (the DevTools console of the preview, `DEVTOOLS_CONSOLE_CONSENT_VERSION`) are
 * pinned copies of the newer backend texts: the real flow shows whichever the backend serves as current.
 * A new text is a NEW file and a new version.
 */
export const CONSENT_VERSION = '4';

export function currentConsentText(): ConsentTextPort {
  return createConsentText({ version: CONSENT_VERSION, text: consentTextV4 });
}
