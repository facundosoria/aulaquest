import { describe, expect, it } from 'vitest';
import { deriveAttemptIdentity, stackHashOf, workspaceVolumeName } from './attempt';

const SESSION_ID = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';

describe('deriveAttemptIdentity (DSK-017, design section 3)', () => {
  it('uses the attempt id of the exchange when it carries one', () => {
    expect(deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId: '1001' })).toEqual({
      key: 'a-1001',
      source: 'exchange',
      workspaceVolume: 'tpi-ws-a-1001',
    });
  });

  it('falls back to the session while the exchange has no attempt id', () => {
    expect(deriveAttemptIdentity({ sessionId: SESSION_ID })).toEqual({
      key: `s-${SESSION_ID}`,
      source: 'session-fallback',
      workspaceVolume: `tpi-ws-s-${SESSION_ID}`,
    });
  });

  it('is stable for one attempt across sessions, and different per session in the fallback', () => {
    const one = deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId: 'att-7' });
    const other = deriveAttemptIdentity({ sessionId: 'another-session', attemptId: 'att-7' });
    expect(other.key).toBe(one.key);
    expect(deriveAttemptIdentity({ sessionId: 'another-session' }).key).not.toBe(
      deriveAttemptIdentity({ sessionId: SESSION_ID }).key,
    );
  });

  it.each(['', ' ', 'has space', 'a/b', '../x', '-leading-dash', 'a:b', 'ñ'])(
    'does not trust an attempt id that is not a safe resource name (%j)',
    (attemptId) => {
      expect(deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId }).source).toBe(
        'session-fallback',
      );
    },
  );

  it('keeps a stable exchange identity for safe ids longer than 36 characters', () => {
    const attemptId = 'x'.repeat(37);
    const hashText = (text: string) => (text === attemptId ? 'a' : 'b').repeat(64);
    const one = deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId }, hashText);
    const other = deriveAttemptIdentity({ sessionId: 'another-session', attemptId }, hashText);
    expect(one.key).toBe(`a-h-${hashText(attemptId).slice(0, 40)}`);
    expect(
      deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId: 'y'.repeat(37) }, hashText).key,
    ).not.toBe(one.key);
    expect(one.source).toBe('exchange');
    expect(other.key).toBe(one.key);
    expect(one.key.length).toBeLessThanOrEqual(66);
  });

  it('names the volume after the key', () => {
    expect(workspaceVolumeName('a-1001')).toBe('tpi-ws-a-1001');
  });

  it('refuses a long attempt id when no hash function is available', () => {
    expect(() =>
      deriveAttemptIdentity({ sessionId: SESSION_ID, attemptId: 'x'.repeat(37) }),
    ).toThrow(RangeError);
  });

  it('refuses a long attempt id when the hasher does not return a SHA-256 hex digest', () => {
    expect(() =>
      deriveAttemptIdentity(
        { sessionId: SESSION_ID, attemptId: 'x'.repeat(37) },
        () => 'not-a-hash',
      ),
    ).toThrow(/requires a SHA-256 hash function/);
  });
});

describe('stackHashOf (CON-101, CON-002)', () => {
  // Independently computed: printf '{"a":1}' | sha256sum
  const KNOWN = '015abd7f5cc57a2dd94b7590f04ad8084273905ee33ec5cebeae62276a97f862';

  it('hashes the JCS text of the delivered object, whatever the key order', () => {
    const seen: string[] = [];
    const hashText = (text: string): string => {
      seen.push(text);
      return KNOWN;
    };
    expect(stackHashOf({ a: 1 }, hashText)).toBe(KNOWN);
    expect(stackHashOf({ a: 1 }, hashText)).toBe(KNOWN);
    expect(seen).toEqual(['{"a":1}', '{"a":1}']);
    stackHashOf({ b: [2, 1], a: { d: 1, c: 2 } }, hashText);
    expect(seen[2]).toBe('{"a":{"c":2,"d":1},"b":[2,1]}');
  });

  it('keeps the keys the app does not know (the reason stackWire exists)', () => {
    const texts: string[] = [];
    stackHashOf({ schema_version: 1, x_future: true }, (text) => (texts.push(text), KNOWN));
    expect(texts[0]).toBe('{"schema_version":1,"x_future":true}');
  });
});
