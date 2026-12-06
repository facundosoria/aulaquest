import { describe, expect, it } from 'vitest';
import { PortError } from './errors';
import {
  ATTEMPT_LABEL_KEY,
  SESSION_LABEL_KEY,
  attemptLabels,
  hasSessionLabel,
  sessionLabels,
} from './labels';

describe('sessionLabels', () => {
  it('adds tpi.session and keeps extra labels', () => {
    const labels = sessionLabels('abc', { role: 'ide' });
    expect(labels).toEqual({ role: 'ide', [SESSION_LABEL_KEY]: 'abc' });
    expect(SESSION_LABEL_KEY).toBe('tpi.session');
  });

  it('does not let extras override the session label', () => {
    expect(sessionLabels('abc', { 'tpi.session': 'other' })['tpi.session']).toBe('abc');
  });

  it('rejects an empty session id', () => {
    expect(() => sessionLabels('  ')).toThrow(RangeError);
  });

  it('matches only the owning session', () => {
    const labels = sessionLabels('abc');
    expect(hasSessionLabel(labels, 'abc')).toBe(true);
    expect(hasSessionLabel(labels, 'xyz')).toBe(false);
    expect(hasSessionLabel({}, 'abc')).toBe(false);
  });
});

describe('PortError', () => {
  it('marks unavailable and timeout as retryable by default', () => {
    expect(new PortError('unavailable', 'x').retryable).toBe(true);
    expect(new PortError('timeout', 'x').retryable).toBe(true);
    expect(new PortError('denied', 'x').retryable).toBe(false);
  });

  it('marks the registry failures of a pull as retryable, a full disk as not', () => {
    expect(new PortError('network', 'x').retryable).toBe(true);
    expect(new PortError('rate-limited', 'x').retryable).toBe(true);
    expect(new PortError('disk-full', 'x').retryable).toBe(false);
  });

  it('carries the Retry-After the remote asked for, only when it asked', () => {
    expect(new PortError('rate-limited', 'x', { retryAfterSec: 30 }).retryAfterSec).toBe(30);
    expect(new PortError('rate-limited', 'x').retryAfterSec).toBeUndefined();
  });

  it('allows overriding retryable and keeps the cause', () => {
    const cause = new Error('boom');
    const error = new PortError('unknown', 'x', { retryable: true, cause });
    expect(error.retryable).toBe(true);
    expect(error.cause).toBe(cause);
    expect(error.name).toBe('PortError');
    expect(error).toBeInstanceOf(Error);
  });
});

describe('attemptLabels', () => {
  it('adds tpi.attempt next to tpi.session and keeps extra labels', () => {
    const labels = attemptLabels('sess-1', 'a-42', { 'tpi.role': 'repository-provisioner' });
    expect(labels).toEqual({
      'tpi.role': 'repository-provisioner',
      [SESSION_LABEL_KEY]: 'sess-1',
      [ATTEMPT_LABEL_KEY]: 'a-42',
    });
    expect(ATTEMPT_LABEL_KEY).toBe('tpi.attempt');
  });

  it('does not let extras override the identity labels', () => {
    const labels = attemptLabels('sess-1', 'a-42', {
      'tpi.session': 'other',
      'tpi.attempt': 'other',
    });
    expect(labels['tpi.session']).toBe('sess-1');
    expect(labels['tpi.attempt']).toBe('a-42');
  });

  it('rejects an empty attempt key', () => {
    expect(() => attemptLabels('sess-1', ' ')).toThrow(RangeError);
  });
});
