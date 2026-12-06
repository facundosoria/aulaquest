import { describe, expect, it } from 'vitest';

import { LOG_LEVELS, type LogLevel, type LogRecord, type LogSink } from './log-sink';
import type { LogFieldValue } from './redact';

describe('log-sink', () => {
  describe('LOG_LEVELS', () => {
    it('contains exactly 4 levels', () => {
      expect(LOG_LEVELS).toHaveLength(4);
    });

    it('contains debug', () => {
      expect(LOG_LEVELS).toContain('debug');
    });

    it('contains info', () => {
      expect(LOG_LEVELS).toContain('info');
    });

    it('contains warn', () => {
      expect(LOG_LEVELS).toContain('warn');
    });

    it('contains error', () => {
      expect(LOG_LEVELS).toContain('error');
    });

    it('is ordered lowest to highest', () => {
      expect([...LOG_LEVELS]).toEqual(['debug', 'info', 'warn', 'error']);
    });
  });

  describe('LogRecord', () => {
    it('has ts, level, component, message', () => {
      const record: LogRecord = {
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
      };
      expect(record.ts).toBe('2024-01-01T00:00:00Z');
      expect(record.level).toBe('info');
      expect(record.component).toBe('session');
      expect(record.message).toBe('Session started');
    });

    it('has optional fields', () => {
      const record: LogRecord = {
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
        fields: { attemptId: 'attempt-1' },
      };
      expect(record.fields).toEqual({ attemptId: 'attempt-1' });
    });

    it('fields is optional', () => {
      const record: LogRecord = {
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
      };
      expect(record.fields).toBeUndefined();
    });
  });

  describe('LogSink', () => {
    it('has write method', () => {
      const sink: LogSink = {
        write: () => {},
      };
      expect(typeof sink.write).toBe('function');
    });

    it('write accepts a LogRecord', () => {
      const sink: LogSink = {
        write: (record: LogRecord) => {
          expect(record).toBeDefined();
        },
      };
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'test',
        message: 'test',
      });
    });
  });

  describe('LogLevel', () => {
    it('accepts all 4 values', () => {
      const levels: LogLevel[] = ['debug', 'info', 'warn', 'error'];
      expect(levels).toHaveLength(4);
    });
  });

  describe('LogFieldValue', () => {
    it('accepts string', () => {
      const value: LogFieldValue = 'text';
      expect(value).toBe('text');
    });

    it('accepts number', () => {
      const value: LogFieldValue = 42;
      expect(value).toBe(42);
    });

    it('accepts boolean', () => {
      const value: LogFieldValue = true;
      expect(value).toBe(true);
    });

    it('accepts null', () => {
      const value: LogFieldValue = null;
      expect(value).toBeNull();
    });
  });
});
