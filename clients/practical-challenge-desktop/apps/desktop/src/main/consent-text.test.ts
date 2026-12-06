import { describe, expect, it } from 'vitest';
import { createHash } from 'node:crypto';

import { createConsentText } from './consent-text';

describe('consent-text', () => {
  describe('createConsentText', () => {
    it('returns object with current method', () => {
      const port = createConsentText({ version: '2026-1', text: 'Test consent' });
      expect(typeof port.current).toBe('function');
    });

    it('current returns a promise', () => {
      const port = createConsentText({ version: '2026-1', text: 'Test consent' });
      const result = port.current();
      expect(result).toBeInstanceOf(Promise);
    });

    it('current resolves with ConsentDocument', async () => {
      const port = createConsentText({ version: '2026-1', text: 'Test consent' });
      const doc = await port.current();
      expect(doc.version).toBe('2026-1');
      expect(doc.text).toBe('Test consent');
    });

    it('ConsentDocument has version', async () => {
      const port = createConsentText({ version: 'v2', text: 'Hello' });
      const doc = await port.current();
      expect(doc.version).toBe('v2');
    });

    it('ConsentDocument has text', async () => {
      const port = createConsentText({ version: 'v1', text: 'Hello world' });
      const doc = await port.current();
      expect(doc.text).toBe('Hello world');
    });

    it('ConsentDocument has textHash as SHA-256 hex', async () => {
      const text = 'Test consent text';
      const port = createConsentText({ version: 'v1', text });
      const doc = await port.current();
      expect(doc.textHash).toMatch(/^[a-f0-9]{64}$/);
    });

    it('textHash matches SHA-256 of text', async () => {
      const text = 'Hello world';
      const port = createConsentText({ version: 'v1', text });
      const doc = await port.current();
      const expectedHash = createHash('sha256').update(Buffer.from(text, 'utf8')).digest('hex');
      expect(doc.textHash).toBe(expectedHash);
    });

    it('different text produces different hash', async () => {
      const port1 = createConsentText({ version: 'v1', text: 'Text A' });
      const port2 = createConsentText({ version: 'v1', text: 'Text B' });
      const doc1 = await port1.current();
      const doc2 = await port2.current();
      expect(doc1.textHash).not.toBe(doc2.textHash);
    });

    it('same text produces same hash', async () => {
      const port1 = createConsentText({ version: 'v1', text: 'Same text' });
      const port2 = createConsentText({ version: 'v1', text: 'Same text' });
      const doc1 = await port1.current();
      const doc2 = await port2.current();
      expect(doc1.textHash).toBe(doc2.textHash);
    });

    it('handles empty text', async () => {
      const port = createConsentText({ version: 'v1', text: '' });
      const doc = await port.current();
      expect(doc.text).toBe('');
      expect(doc.textHash).toMatch(/^[a-f0-9]{64}$/);
    });
  });
});
