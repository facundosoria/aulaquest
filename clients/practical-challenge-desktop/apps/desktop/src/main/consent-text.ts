import { createHash } from 'node:crypto';
import type { ConsentDocument, ConsentTextPort } from '@tpi/core';

/**
 * Builds the consent port for one versioned text. The hash is the SHA-256 of the exact UTF-8 bytes
 * of `text` as they are shown, so the server can later prove which text the student accepted
 * (DSK-004, CON-100 `SESSION_CONSENT_RECORDED`).
 */
export function createConsentText(source: { version: string; text: string }): ConsentTextPort {
  const document: ConsentDocument = {
    version: source.version,
    text: source.text,
    textHash: createHash('sha256').update(Buffer.from(source.text, 'utf8')).digest('hex'),
  };
  return { current: () => Promise.resolve(document) };
}
