import { describe, expect, it } from 'vitest';

import { decodeStarterText } from './starter-text';

describe('starter-text', () => {
  describe('decodeStarterText', () => {
    it('decodes valid UTF-8 text', () => {
      const bytes = new TextEncoder().encode('public class Main {}');
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('public class Main {}');
      }
    });

    it('returns ok result for valid text', () => {
      const bytes = new TextEncoder().encode('hello');
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
    });

    it('rejects too-large input', () => {
      const largeBytes = new Uint8Array(1024 * 1024 + 1);
      largeBytes.fill(65); // 'A'
      const result = decodeStarterText(largeBytes);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error).toBe('too-large');
      }
    });

    it('rejects NUL bytes', () => {
      const bytes = new Uint8Array([72, 0, 105]); // "H\0i"
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error).toBe('not-text');
      }
    });

    it('rejects invalid UTF-8', () => {
      const bytes = new Uint8Array([0xff, 0xfe, 0xfd]);
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error).toBe('not-text');
      }
    });

    it('accepts empty input', () => {
      const bytes = new Uint8Array(0);
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('');
      }
    });

    it('accepts max bytes exactly', () => {
      const maxBytes = 64 * 1024; // AUTHORING_LIMITS.maxStarterBytes
      const bytes = new Uint8Array(maxBytes);
      bytes.fill(65); // 'A'
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
    });

    it('rejects max bytes + 1', () => {
      const maxBytes = 64 * 1024 + 1;
      const bytes = new Uint8Array(maxBytes);
      bytes.fill(65); // 'A'
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error).toBe('too-large');
      }
    });

    it('handles ASCII text', () => {
      const bytes = new TextEncoder().encode('ABCDEFG');
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('ABCDEFG');
      }
    });

    it('handles multi-byte UTF-8 characters', () => {
      const bytes = new TextEncoder().encode('ñáéíóú');
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('ñáéíóú');
      }
    });

    it('handles newlines and tabs', () => {
      const bytes = new TextEncoder().encode('line1\nline2\ttab');
      const result = decodeStarterText(bytes);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('line1\nline2\ttab');
      }
    });

    it('respects custom maxBytes parameter', () => {
      const bytes = new TextEncoder().encode('hello');
      const result = decodeStarterText(bytes, 3);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error).toBe('too-large');
      }
    });

    it('accepts text within custom maxBytes', () => {
      const bytes = new TextEncoder().encode('hi');
      const result = decodeStarterText(bytes, 3);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value).toBe('hi');
      }
    });
  });
});
