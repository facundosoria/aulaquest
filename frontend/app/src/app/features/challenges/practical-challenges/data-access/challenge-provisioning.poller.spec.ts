import { TestBed } from '@angular/core/testing';

import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ChallengeProvisioningStatusResponse } from './challenge-authoring.models';
import { ChallengeAuthoringService } from './challenge-authoring.service';
import {
  ChallengeProvisioningPoller,
  PROVISIONING_POLL_INITIAL_MS,
  PROVISIONING_POLL_MAX_MS,
  isChallengeProvisioningConflict,
} from './challenge-provisioning.poller';

describe('isChallengeProvisioningConflict', () => {
  const PROVISIONING_TYPE = 'https://tpi.utn.frc/errors/challenge-provisioning';

  it('recognizes the refusal of a repository still being created, as response or ApiError', () => {
    expect(
      isChallengeProvisioningConflict({ status: 409, error: { type: PROVISIONING_TYPE } }),
    ).toBe(true);
    const problem = { type: PROVISIONING_TYPE, status: 409 } as ProblemDetails;
    expect(isChallengeProvisioningConflict(new ApiError(problem, null))).toBe(true);
  });

  it('leaves every other failure to the page', () => {
    expect(
      isChallengeProvisioningConflict({ status: 409, error: { type: 'https://x/stale-template' } }),
    ).toBe(false);
    expect(
      isChallengeProvisioningConflict({ status: 404, error: { type: PROVISIONING_TYPE } }),
    ).toBe(false);
    expect(isChallengeProvisioningConflict(undefined)).toBe(false);
  });
});

describe('ChallengeProvisioningPoller', () => {
  const reply = (
    status: ChallengeProvisioningStatusResponse['status'],
    extra: Partial<ChallengeProvisioningStatusResponse> = {},
  ): ChallengeProvisioningStatusResponse => ({
    challengeId: 'challenge-1',
    status,
    retryable: true,
    errorCode: null,
    baselineMatches: null,
    updatedAt: '2026-10-17T10:00:00Z',
    ...extra,
  });

  const service = {
    provisioningStatus: vi.fn(),
    retryProvisioning: vi.fn(),
  };

  const create = (): ChallengeProvisioningPoller => {
    TestBed.configureTestingModule({
      providers: [
        ChallengeProvisioningPoller,
        { provide: ChallengeAuthoringService, useValue: service },
      ],
    });

    return TestBed.inject(ChallengeProvisioningPoller);
  };

  beforeEach(() => {
    vi.useFakeTimers();
    service.provisioningStatus.mockReset();
    service.retryProvisioning.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  it('never requests the status when nothing reports provisioning', () => {
    const poller = create();

    expect(poller.status()).toBeNull();

    poller.observe('challenge-1', 'READY');
    vi.advanceTimersByTime(60_000);

    expect(poller.status()).toBe('READY');
    expect(service.provisioningStatus).not.toHaveBeenCalled();
  });

  it('polls after 1 s, backs off to 3 s and stops on READY', () => {
    service.provisioningStatus
      .mockReturnValueOnce(of(reply('PROVISIONING')))
      .mockReturnValueOnce(of(reply('PROVISIONING')))
      .mockReturnValueOnce(of(reply('PROVISIONING')))
      .mockReturnValueOnce(of(reply('PROVISIONING')))
      .mockReturnValue(of(reply('READY', { baselineMatches: true })));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');

    expect(poller.status()).toBe('PROVISIONING');
    expect(service.provisioningStatus).not.toHaveBeenCalled();

    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS - 1);
    expect(service.provisioningStatus).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);

    // 1000 * 1.5 = 1500, then 2250, then capped at 3000.
    vi.advanceTimersByTime(1500);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(2250);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(3);

    vi.advanceTimersByTime(PROVISIONING_POLL_MAX_MS - 1);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(3);

    vi.advanceTimersByTime(1);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(4);

    vi.advanceTimersByTime(PROVISIONING_POLL_MAX_MS);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(5);

    expect(poller.status()).toBe('READY');
    expect(poller.baselineMatches()).toBe(true);

    vi.advanceTimersByTime(60_000);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(5);
  });

  it('stops on FAILED and exposes the error', () => {
    service.provisioningStatus.mockReturnValue(
      of(
        reply('FAILED', {
          errorCode: 'GITHUB_RATE_LIMIT',
          retryable: true,
        }),
      ),
    );

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);
    vi.advanceTimersByTime(60_000);

    expect(poller.status()).toBe('FAILED');
    expect(poller.errorCode()).toBe('GITHUB_RATE_LIMIT');
    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('shows a FAILED challenge reported by the detail without polling', () => {
    const poller = create();

    poller.observe('challenge-1', 'FAILED', 'GITHUB_AUTH');

    expect(poller.status()).toBe('FAILED');
    expect(poller.errorCode()).toBe('GITHUB_AUTH');

    vi.advanceTimersByTime(60_000);

    expect(service.provisioningStatus).not.toHaveBeenCalled();
  });

  it('stops polling when the page is destroyed', () => {
    service.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);

    TestBed.resetTestingModule();
    vi.advanceTimersByTime(60_000);

    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('ignores a stale PROVISIONING read after READY was observed', () => {
    service.provisioningStatus.mockReturnValue(of(reply('READY')));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(poller.status()).toBe('READY');

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(60_000);

    expect(poller.status()).toBe('READY');
    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('keeps polling through transient errors and gives up on a missing challenge', () => {
    service.provisioningStatus
      .mockReturnValueOnce(throwError(() => ({ status: 503 })))
      .mockReturnValueOnce(throwError(() => ({ status: 404 })));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(1500);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(60_000);

    expect(service.provisioningStatus).toHaveBeenCalledTimes(2);
  });

  it('fails without retrying when the challenge is not found', () => {
    service.provisioningStatus.mockReturnValue(throwError(() => ({ status: 404 })));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(poller.status()).toBe('FAILED');
    expect(poller.errorCode()).toBe('not-found');
    expect(poller.retryable()).toBe(false);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('fails without retrying when access to the challenge is denied', () => {
    service.provisioningStatus.mockReturnValue(throwError(() => ({ status: 403 })));

    const poller = create();

    poller.observe('challenge-1', 'PROVISIONING');
    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(poller.status()).toBe('FAILED');
    expect(poller.errorCode()).toBe('access-denied');
    expect(poller.retryable()).toBe(false);
    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('honours Retry-After for the first read after a refused write', () => {
    service.provisioningStatus.mockReturnValue(of(reply('READY')));

    const poller = create();

    poller.markProvisioning('challenge-1', 4);

    expect(poller.status()).toBe('PROVISIONING');

    vi.advanceTimersByTime(3999);
    expect(service.provisioningStatus).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);

    expect(service.provisioningStatus).toHaveBeenCalledTimes(1);
    expect(poller.status()).toBe('READY');
  });

  it('retries a FAILED provisioning and resumes the polling', () => {
    service.retryProvisioning.mockReturnValue(of(reply('PROVISIONING')));
    service.provisioningStatus.mockReturnValue(of(reply('READY')));

    const poller = create();

    poller.observe('challenge-1', 'FAILED', 'GITHUB_5XX');
    poller.retry();

    expect(service.retryProvisioning).toHaveBeenCalledWith('challenge-1');
    expect(poller.status()).toBe('PROVISIONING');

    vi.advanceTimersByTime(PROVISIONING_POLL_INITIAL_MS);

    expect(poller.status()).toBe('READY');
  });

  it('flags a rejected retry and stays FAILED', () => {
    service.retryProvisioning.mockReturnValue(throwError(() => ({ status: 429 })));

    const poller = create();

    poller.observe('challenge-1', 'FAILED', 'GITHUB_5XX');
    poller.retry();

    expect(poller.status()).toBe('FAILED');
    expect(poller.retryFailed()).toBe(true);
    expect(poller.retrying()).toBe(false);
  });
});
