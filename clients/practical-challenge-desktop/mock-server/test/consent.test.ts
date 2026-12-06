import { describe, expect, it } from 'vitest';
import { createHash } from 'node:crypto';

import { consentCoversDevtoolsConsole, consentCoversInsertion } from '@tpi/contracts';

import { consentDocumentToWire } from '../src/consent';

describe('consent', () => {
  describe('consentDocumentToWire', () => {
    it('returns the version that discloses the developer tools console, as a plain integer', () => {
      const wire = consentDocumentToWire();
      expect(wire.version).toBe('7');
      expect(consentCoversInsertion(wire.version)).toBe(true);
      expect(consentCoversDevtoolsConsole(wire.version)).toBe(true);
    });

    it('discloses what is typed in the console of the preview developer tools', () => {
      const { text } = consentDocumentToWire();
      expect(text).toContain('console of the preview developer tools');
    });

    it('discloses the insertions, the device fingerprint and the comparison between students', () => {
      const { text } = consentDocumentToWire();
      expect(text).toContain('without the paste shortcut');
      expect(text).toContain('fingerprint of your computer');
      expect(text).toContain('compared with the other students');
    });

    it('returns non-empty text', () => {
      const wire = consentDocumentToWire();
      expect(wire.text.length).toBeGreaterThan(0);
    });

    it('returns SHA-256 hash as hex', () => {
      const wire = consentDocumentToWire();
      expect(wire.text_hash).toMatch(/^[a-f0-9]{64}$/);
    });

    it('hash matches SHA-256 of text', () => {
      const wire = consentDocumentToWire();
      const expectedHash = createHash('sha256').update(wire.text, 'utf8').digest('hex');
      expect(wire.text_hash).toBe(expectedHash);
    });

    it('text contains mock consent notice', () => {
      const wire = consentDocumentToWire();
      expect(wire.text).toContain('MOCK CONSENT TEXT');
    });

    it('text mentions recording', () => {
      const wire = consentDocumentToWire();
      expect(wire.text.toLowerCase()).toContain('record');
    });

    it('text mentions professor', () => {
      const wire = consentDocumentToWire();
      expect(wire.text.toLowerCase()).toContain('professor');
    });

    it('text mentions accept', () => {
      const wire = consentDocumentToWire();
      expect(wire.text.toLowerCase()).toContain('accept');
    });

    it('text mentions stop', () => {
      const wire = consentDocumentToWire();
      expect(wire.text.toLowerCase()).toContain('stop');
    });

    it('returns consistent result across calls', () => {
      const wire1 = consentDocumentToWire();
      const wire2 = consentDocumentToWire();
      expect(wire1.version).toBe(wire2.version);
      expect(wire1.text).toBe(wire2.text);
      expect(wire1.text_hash).toBe(wire2.text_hash);
    });
  });
});
