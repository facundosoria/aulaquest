import { describe, expect, it } from 'vitest';
import { sanitizeLogLine } from './log-line';
import { REDACTED } from './redact';

describe('sanitizeLogLine', () => {
  it('re-redacts the message and the fields of a JSON record', () => {
    const line = JSON.stringify({
      ts: '2026-10-06T12:00:00.000Z',
      level: 'info',
      component: 'session',
      message: 'renewed with Bearer abcdefghijklmnop',
      fields: { attempt: 2, consentPayload: 'I accept the terms', nested: { a: 1 } },
    });
    const out = JSON.parse(sanitizeLogLine(line)) as Record<string, unknown>;
    expect(out['message']).toBe(`renewed with Bearer ${REDACTED}`);
    expect(out['fields']).toEqual({ attempt: 2, consentPayload: REDACTED, nested: '[object]' });
    expect(out['component']).toBe('session');
  });

  it('drops keys it does not know (a record from a newer or edited file)', () => {
    const out = JSON.parse(
      sanitizeLogLine(
        JSON.stringify({ ts: 't', level: 'warn', component: 'c', message: 'm', payload: 'secret' }),
      ),
    ) as Record<string, unknown>;
    expect(out).not.toHaveProperty('payload');
  });

  it('redacts and bounds a line that is not a JSON record', () => {
    const out = sanitizeLogLine(`plain Bearer abcdefghijklmnop ${'x'.repeat(5000)}`);
    expect(out).not.toContain('abcdefghijklmnop');
    expect(out.length).toBeLessThanOrEqual(2100);
    expect(sanitizeLogLine('{"truncated": ')).toBe('{"truncated": ');
  });

  it('keeps a record with an unknown level readable', () => {
    const out = JSON.parse(
      sanitizeLogLine(JSON.stringify({ ts: 't', level: 'fatal', component: 'c', message: 'm' })),
    ) as Record<string, unknown>;
    expect(out['level']).toBe('error');
  });
});
