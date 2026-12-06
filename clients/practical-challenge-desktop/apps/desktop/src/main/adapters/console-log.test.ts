import { describe, expect, it, vi } from 'vitest';

import { createConsoleLogSink } from './console-log';

describe('console-log', () => {
  describe('createConsoleLogSink', () => {
    it('returns object with write method', () => {
      const target = {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn(),
      };
      const sink = createConsoleLogSink(target);
      expect(typeof sink.write).toBe('function');
    });

    it('write calls console.debug for debug level', () => {
      const debug = vi.fn();
      const sink = createConsoleLogSink({
        debug,
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'debug',
        component: 'test',
        message: 'debug msg',
      });
      expect(debug).toHaveBeenCalledTimes(1);
    });

    it('write calls console.info for info level', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'test',
        message: 'info msg',
      });
      expect(info).toHaveBeenCalledTimes(1);
    });

    it('write calls console.warn for warn level', () => {
      const warn = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info: vi.fn(),
        warn,
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'warn',
        component: 'test',
        message: 'warn msg',
      });
      expect(warn).toHaveBeenCalledTimes(1);
    });

    it('write calls console.error for error level', () => {
      const error = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error,
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'error',
        component: 'test',
        message: 'error msg',
      });
      expect(error).toHaveBeenCalledTimes(1);
    });

    it('write formats message with component in brackets', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
      });
      expect(info).toHaveBeenCalledWith('[session] Session started');
    });

    it('write includes fields as JSON when present', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
        fields: { attemptId: 'attempt-1' },
      });
      expect(info).toHaveBeenCalledWith('[session] Session started {"attemptId":"attempt-1"}');
    });

    it('write omits fields when undefined', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'session',
        message: 'Session started',
      });
      expect(info).toHaveBeenCalledWith('[session] Session started');
      expect(info).not.toHaveBeenCalledWith(expect.stringContaining('undefined'));
    });

    it('write handles multiple fields', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'test',
        message: 'msg',
        fields: { a: 1, b: 'two', c: true },
      });
      expect(info).toHaveBeenCalledWith('[test] msg {"a":1,"b":"two","c":true}');
    });

    it('write handles empty fields object', () => {
      const info = vi.fn();
      const sink = createConsoleLogSink({
        debug: vi.fn(),
        info,
        warn: vi.fn(),
        error: vi.fn(),
      });
      sink.write({
        ts: '2024-01-01T00:00:00Z',
        level: 'info',
        component: 'test',
        message: 'msg',
        fields: {},
      });
      expect(info).toHaveBeenCalledWith('[test] msg {}');
    });
  });
});
