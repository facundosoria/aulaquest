import { describe, expect, it } from 'vitest';
import type { LogRecord, LogSink } from './log-sink';
import { createLogger, describeError, fanOutSink, formatLogLine, parseLogLevel } from './logger';
import { REDACTED } from './redact';

function memorySink(): LogSink & { records: LogRecord[] } {
  const records: LogRecord[] = [];
  return {
    records,
    write: (record) => {
      records.push(record);
    },
  };
}

const NOW = Date.UTC(2026, 9, 6, 12, 0, 0, 123);

describe('createLogger', () => {
  it('writes redacted structured records with the component and a UTC timestamp', () => {
    const sink = memorySink();
    const log = createLogger({ sink, now: () => NOW, component: 'session' });
    log.info('renewed with Bearer abcdefghijklmnop', { attempt: 2, sessionToken: 'zzz' });
    expect(sink.records).toEqual([
      {
        ts: '2026-10-06T12:00:00.123Z',
        level: 'info',
        component: 'session',
        message: `renewed with Bearer ${REDACTED}`,
        fields: { attempt: 2, sessionToken: REDACTED },
      },
    ]);
  });

  it('omits fields when there are none', () => {
    const sink = memorySink();
    createLogger({ sink, now: () => NOW }).info('hello');
    expect(sink.records[0]).not.toHaveProperty('fields');
    expect(sink.records[0]?.component).toBe('app');
  });

  it('drops records below the minimum level and lets the level change at run time', () => {
    const sink = memorySink();
    const log = createLogger({ sink, now: () => NOW, level: 'warn' });
    log.debug('d');
    log.info('i');
    log.warn('w');
    log.error('e');
    expect(sink.records.map((r) => r.level)).toEqual(['warn', 'error']);
    log.setLevel('debug');
    log.debug('d2');
    expect(sink.records.at(-1)?.message).toBe('d2');
    expect(log.level()).toBe('debug');
  });

  it('children share the sink and the level of the parent', () => {
    const sink = memorySink();
    const log = createLogger({ sink, now: () => NOW, level: 'info' });
    const child = log.child('setup');
    child.info('step');
    log.setLevel('error');
    child.warn('hidden');
    expect(sink.records.map((r) => `${r.component}:${r.message}`)).toEqual(['setup:step']);
  });

  it('bounds the message length', () => {
    const sink = memorySink();
    createLogger({ sink, now: () => NOW }).info('word '.repeat(5000));
    expect((sink.records[0]?.message ?? '').length).toBeLessThanOrEqual(4100);
    expect(sink.records[0]?.message.endsWith('[truncated]')).toBe(true);
  });

  it('never throws when the sink does', () => {
    const log = createLogger({
      sink: {
        write: () => {
          throw new Error('disk exploded');
        },
      },
      now: () => NOW,
    });
    expect(() => {
      log.error('still fine');
    }).not.toThrow();
  });
});

describe('secrets inside error messages (review P2-2)', () => {
  it('redacts an attempt key and a pairing code in the message of a logged error', () => {
    const sink = memorySink();
    const log = createLogger({ sink, now: () => NOW });
    const error = new Error('The workspace of attempt a-1001 is still in use (code ABCD-2345).');
    log.warn('provisioning failed', describeError(error));
    log.error(error.message);
    const written = JSON.stringify(sink.records);
    expect(written).not.toContain('a-1001');
    expect(written).not.toContain('ABCD-2345');
    expect(written).toContain(REDACTED);
  });

  it('redacts a session derived attempt key (s-<uuid>) in a message', () => {
    const sink = memorySink();
    createLogger({ sink, now: () => NOW }).warn(
      '"s-2c0a09f7-3b1d-4e8a-8f6c-5d4e3f2a1b0c" is not a valid attempt key.',
    );
    expect(JSON.stringify(sink.records)).not.toContain('2c0a09f7');
  });
});

describe('describeError', () => {
  it('gives the name and a redacted message, never the stack', () => {
    const error = new Error('request to https://u:pw1234567@h.test/x?token=abcdef failed');
    error.stack = 'Error: boom\n    at secret/place.ts:1:1';
    const fields = describeError(error);
    expect(fields['errorName']).toBe('Error');
    expect(String(fields['errorMessage'])).not.toContain('pw1234567');
    expect(String(fields['errorMessage'])).not.toContain('abcdef');
    expect(JSON.stringify(fields)).not.toContain('secret/place');
  });

  it('copes with values that are not errors', () => {
    expect(describeError('plain Bearer abcdefghijkl')).toEqual({
      errorName: 'NonError',
      errorMessage: `plain Bearer ${REDACTED}`,
    });
    expect(describeError(undefined)).toEqual({ errorName: 'NonError', errorMessage: '' });
  });
});

describe('formatLogLine', () => {
  it('is a single JSON line', () => {
    const line = formatLogLine({
      ts: '2026-10-06T12:00:00.000Z',
      level: 'info',
      component: 'x',
      message: 'multi\nline',
    });
    expect(line.endsWith('\n')).toBe(true);
    expect(line.slice(0, -1)).not.toContain('\n');
    expect(JSON.parse(line)).toMatchObject({ message: 'multi\nline' });
  });
});

describe('fanOutSink and parseLogLevel', () => {
  it('writes to every sink even when one throws', () => {
    const a = memorySink();
    const b = memorySink();
    const sink = fanOutSink(
      a,
      {
        write: () => {
          throw new Error('x');
        },
      },
      b,
    );
    sink.write({ ts: 't', level: 'info', component: 'c', message: 'm' });
    expect(a.records).toHaveLength(1);
    expect(b.records).toHaveLength(1);
  });

  it('parses a level name and falls back', () => {
    expect(parseLogLevel('DEBUG', 'info')).toBe('debug');
    expect(parseLogLevel('nonsense', 'info')).toBe('info');
    expect(parseLogLevel(undefined, 'warn')).toBe('warn');
  });
});
