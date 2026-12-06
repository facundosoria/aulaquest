import { describe, expect, it } from 'vitest';

import {
  PortError,
  IdeStartupError,
  SessionEndedError,
  SessionTokenUnavailableError,
  type PortErrorCode,
} from './errors';

describe('errors', () => {
  describe('PortError', () => {
    it('sets code and message', () => {
      const error = new PortError('unavailable', 'Docker is not available');
      expect(error.code).toBe('unavailable');
      expect(error.message).toBe('Docker is not available');
      expect(error.name).toBe('PortError');
    });

    it('retryable defaults to true for unavailable', () => {
      const error = new PortError('unavailable', 'msg');
      expect(error.retryable).toBe(true);
    });

    it('retryable defaults to true for timeout', () => {
      const error = new PortError('timeout', 'msg');
      expect(error.retryable).toBe(true);
    });

    it('retryable defaults to true for network', () => {
      const error = new PortError('network', 'msg');
      expect(error.retryable).toBe(true);
    });

    it('retryable defaults to true for rate-limited', () => {
      const error = new PortError('rate-limited', 'msg');
      expect(error.retryable).toBe(true);
    });

    it('retryable defaults to false for not-found', () => {
      const error = new PortError('not-found', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for conflict', () => {
      const error = new PortError('conflict', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for denied', () => {
      const error = new PortError('denied', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for permission', () => {
      const error = new PortError('permission', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for integrity', () => {
      const error = new PortError('integrity', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for invalid-response', () => {
      const error = new PortError('invalid-response', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for disk-full', () => {
      const error = new PortError('disk-full', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable defaults to false for unknown', () => {
      const error = new PortError('unknown', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable can be overridden to true', () => {
      const error = new PortError('not-found', 'msg', { retryable: true });
      expect(error.retryable).toBe(true);
    });

    it('retryable can be overridden to false', () => {
      const error = new PortError('unavailable', 'msg', { retryable: false });
      expect(error.retryable).toBe(false);
    });

    it('retryAfterSec is optional', () => {
      const error = new PortError('rate-limited', 'msg', { retryAfterSec: 60 });
      expect(error.retryAfterSec).toBe(60);
    });

    it('retryAfterSec defaults to undefined', () => {
      const error = new PortError('unavailable', 'msg');
      expect(error.retryAfterSec).toBeUndefined();
    });

    it('cause is preserved', () => {
      const cause = new Error('root cause');
      const error = new PortError('unavailable', 'msg', { cause });
      expect(error.cause).toBe(cause);
    });

    it('cause defaults to undefined', () => {
      const error = new PortError('unavailable', 'msg');
      expect(error.cause).toBeUndefined();
    });

    it('accepts all PortErrorCode values', () => {
      const codes: PortErrorCode[] = [
        'unavailable',
        'timeout',
        'not-found',
        'conflict',
        'denied',
        'permission',
        'integrity',
        'invalid-response',
        'network',
        'rate-limited',
        'disk-full',
        'unknown',
      ];
      expect(codes).toHaveLength(12);
    });
  });

  describe('IdeStartupError', () => {
    it('sets reason for ide-exited', () => {
      const error = new IdeStartupError('ide-exited', 'IDE exited');
      expect(error.reason).toBe('ide-exited');
      expect(error.message).toBe('IDE exited');
      expect(error.name).toBe('IdeStartupError');
    });

    it('sets reason for runner-bridge', () => {
      const error = new IdeStartupError('runner-bridge', 'Runner bridge failed');
      expect(error.reason).toBe('runner-bridge');
    });

    it('retryable is false for ide-exited', () => {
      const error = new IdeStartupError('ide-exited', 'msg');
      expect(error.retryable).toBe(false);
    });

    it('retryable is true for runner-bridge', () => {
      const error = new IdeStartupError('runner-bridge', 'msg');
      expect(error.retryable).toBe(true);
    });

    it('defaults code to unknown', () => {
      const error = new IdeStartupError('ide-exited', 'msg');
      expect(error.code).toBe('unknown');
    });

    it('can override code', () => {
      const error = new IdeStartupError('ide-exited', 'msg', { code: 'unavailable' });
      expect(error.code).toBe('unavailable');
    });

    it('is an instance of PortError', () => {
      const error = new IdeStartupError('ide-exited', 'msg');
      expect(error).toBeInstanceOf(PortError);
    });
  });

  describe('SessionEndedError', () => {
    it('has default message', () => {
      const error = new SessionEndedError();
      expect(error.message).toBe('The session has ended.');
      expect(error.name).toBe('SessionEndedError');
    });

    it('accepts custom message', () => {
      const error = new SessionEndedError('Custom message');
      expect(error.message).toBe('Custom message');
    });

    it('is an instance of Error', () => {
      const error = new SessionEndedError();
      expect(error).toBeInstanceOf(Error);
    });
  });

  describe('SessionTokenUnavailableError', () => {
    it('has default message', () => {
      const error = new SessionTokenUnavailableError();
      expect(error.message).toBe('The session token cannot be made valid long enough right now.');
      expect(error.name).toBe('SessionTokenUnavailableError');
    });

    it('accepts custom message', () => {
      const error = new SessionTokenUnavailableError('Custom message');
      expect(error.message).toBe('Custom message');
    });

    it('is an instance of Error', () => {
      const error = new SessionTokenUnavailableError();
      expect(error).toBeInstanceOf(Error);
    });
  });
});
