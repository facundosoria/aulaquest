import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { environment } from '../../../environments/environment';
import { ApiError, ProblemDetails } from '../models/problem-details.model';
import { LoggerService } from './logger.service';

describe('LoggerService', () => {
  let logger: LoggerService;
  let errorLines: string[];
  let debugLines: string[];

  const tooManyAttempts = new ApiError(
    {
      type: 'https://tpi.utn.frc/errors/too-many-attempts',
      title: 'Too many attempts',
      status: 429,
      detail: 'Too many attempts for user 42.',
      instance: '/api/users/me/secondary-email',
      requestId: 'req-429',
      code: 'USERS_TOO_MANY_ATTEMPTS',
      params: { retryAfterSeconds: 30 },
      timestamp: '2031-01-02T03:04:05Z',
    } satisfies ProblemDetails,
    'too-many-attempts',
  );

  const lastEntry = (lines: string[]): Record<string, unknown> =>
    JSON.parse(lines[lines.length - 1]) as Record<string, unknown>;

  const originalProduction = environment.production;

  beforeEach(() => {
    environment.production = false;
    errorLines = [];
    debugLines = [];
    vi.spyOn(console, 'error').mockImplementation((line: string) => {
      errorLines.push(line);
    });
    vi.spyOn(console, 'debug').mockImplementation((line: string) => {
      debugLines.push(line);
    });
    logger = TestBed.inject(LoggerService);
  });

  afterEach(() => {
    environment.production = originalProduction;
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
  });

  it('summarizes an HTTP error passed as data instead of serializing it', () => {
    logger.error('failed', tooManyAttempts);

    const raw = errorLines[0];
    expect(lastEntry(errorLines)['data']).toBe(
      '/api/users/me/secondary-email 429 USERS_TOO_MANY_ATTEMPTS',
    );
    expect(raw).not.toContain('Too many attempts for user 42');
    expect(raw).not.toContain('retryAfterSeconds');
    expect(raw).not.toContain('2031-01-02');
  });

  it('summarizes an HTTP error nested in a payload and keeps the rest', () => {
    logger.error('purchase failed', { offerId: 7, error: tooManyAttempts });

    expect(lastEntry(errorLines)['data']).toEqual({
      offerId: 7,
      error: '/api/users/me/secondary-email 429 USERS_TOO_MANY_ATTEMPTS',
    });
  });

  it('still redacts sensitive keys', () => {
    logger.error('x', { password: 'hunter2', nested: { token: 'abc' }, ok: 1 });

    expect(lastEntry(errorLines)['data']).toEqual({
      password: '[REDACTED]',
      nested: { token: '[REDACTED]' },
      ok: 1,
    });
  });

  it('includes the session id in development', () => {
    logger.debug('hello');

    expect(lastEntry(debugLines)['sessionId']).toEqual(expect.any(String));
  });

  it('leaves the session id out in production and prints only code and request id', () => {
    environment.production = true;

    logger.error('failed', tooManyAttempts);

    const entry = lastEntry(errorLines);
    expect(entry).not.toHaveProperty('sessionId');
    expect(entry['data']).toBe('code=USERS_TOO_MANY_ATTEMPTS request_id=req-429');
  });

  it('emits nothing below error in production', () => {
    environment.production = true;

    logger.debug('hello');

    expect(debugLines).toHaveLength(0);
  });

  it('serializes standard JavaScript error properties instead of empty data', () => {
    const inner = new Error('Underlying network failure');
    const error = new TypeError('Cannot read properties of undefined', { cause: inner });
    logger.error('Unhandled application error', error);

    const entry = lastEntry(errorLines);
    const data = entry['data'] as Record<string, unknown>;
    expect(data['name']).toBe('TypeError');
    expect(data['message']).toBe('Cannot read properties of undefined');
    expect(typeof data['stack']).toBe('string');
    expect(data['cause']).toMatchObject({
      name: 'Error',
      message: 'Underlying network failure',
    });
  });

  it('redacts secrets inside error messages and stacks', () => {
    logger.error('failed', new Error('Request failed: Bearer abc.def password=hunter2'));

    const data = lastEntry(errorLines)['data'] as Record<string, string>;
    expect(data['message']).not.toContain('abc.def');
    expect(data['message']).not.toContain('hunter2');
    expect(data['message']).toContain('[REDACTED]');
  });

  it('redacts a quoted secret with spaces and an Authorization bearer header whole', () => {
    logger.error(
      'failed',
      new Error('bad password="my secret pass" Authorization: Bearer abc.def'),
    );

    const message = (lastEntry(errorLines)['data'] as Record<string, string>)['message'];
    expect(message).not.toContain('secret pass');
    expect(message).not.toContain('abc.def');
    expect(message).toContain('Authorization: [REDACTED]');
  });

  it('redacts a secret whose quote is never closed and secrets in plain string values', () => {
    logger.error('failed', {
      detail: 'Bearer abc.def',
      note: 'cut here password="my secret',
      list: ['token=xyz'],
    });

    const data = lastEntry(errorLines)['data'] as Record<string, unknown>;
    expect(JSON.stringify(data)).not.toMatch(/abc\.def|my secret|xyz/);
    expect(data['detail']).toBe('Bearer [REDACTED]');
  });

  it('does not recurse forever on a circular cause', () => {
    const error = new Error('loop');
    error.cause = error;

    expect(() => logger.error('failed', error)).not.toThrow();
    const data = lastEntry(errorLines)['data'] as Record<string, unknown>;
    expect(data['cause']).toBe('[Circular]');
  });

  it('logs an object that appears twice without a cycle in full both times', () => {
    const user = { id: 'u1', name: 'Ana' };
    logger.error('shared', { owner: user, reviewer: user });

    const data = lastEntry(errorLines)['data'] as Record<string, unknown>;
    expect(data['owner']).toEqual({ id: 'u1', name: 'Ana' });
    expect(data['reviewer']).toEqual({ id: 'u1', name: 'Ana' });
  });

  it('keeps the own properties of a custom error', () => {
    const error = Object.assign(new Error('boom'), { code: 'E_X', token: 'secret-value' });
    logger.error('failed', error);

    const data = lastEntry(errorLines)['data'] as Record<string, unknown>;
    expect(data['code']).toBe('E_X');
    expect(data['token']).toBe('[REDACTED]');
  });
});
