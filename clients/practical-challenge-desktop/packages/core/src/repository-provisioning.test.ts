import { describe, expect, it } from 'vitest';
import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY } from './labels';
import {
  PROVISION_FAILURE_INFO,
  PROVISION_FAILURE_REASONS,
  REPOSITORY_PROVISIONER_ROLE,
  WORKSPACE_PROVISIONING_BUDGET_MS,
  isProvisionFailureReason,
  provisionFailure,
  repositoryProvisionerLabels,
} from './repository-provisioning';

describe('provision failure taxonomy (design 6.5)', () => {
  it('has the 17 closed reasons, each with metadata', () => {
    expect([...PROVISION_FAILURE_REASONS].sort()).toEqual(
      [
        'network',
        'unavailable',
        'timeout',
        'repo-not-ready',
        'workspace-provisioning',
        'workspace-failed',
        'auth-rejected',
        'session-ended',
        'attempt-not-active',
        'access-denied',
        'egress-blocked',
        'workspace-conflict',
        'disk-full',
        'daemon-unavailable',
        'docker-permission',
        'cancelled',
        'internal',
      ].sort(),
    );
    expect(Object.keys(PROVISION_FAILURE_INFO).sort()).toEqual(
      [...PROVISION_FAILURE_REASONS].sort(),
    );
  });

  it.each([
    ['network', 'yes', 'CHECK_CONNECTION'],
    ['unavailable', 'yes', 'RETRY_LATER'],
    ['timeout', 'yes', 'RETRY_LATER'],
    ['repo-not-ready', 'yes', 'RETRY_LATER'],
    ['workspace-provisioning', 'yes', 'WORKSPACE_PROVISIONING'],
    ['workspace-failed', 'no', 'WORKSPACE_FAILED'],
    ['auth-rejected', 'once', 'RETRY_LATER'],
    ['session-ended', 'no', 'SESSION_ENDED'],
    ['attempt-not-active', 'no', 'ATTEMPT_CLOSED'],
    ['access-denied', 'no', 'ENVIRONMENT_BROKEN'],
    ['egress-blocked', 'no', 'ENVIRONMENT_BROKEN'],
    ['workspace-conflict', 'no', 'WORKSPACE_CONFLICT'],
    ['disk-full', 'no', 'FREE_DISK'],
    ['daemon-unavailable', 'no', 'START_DOCKER'],
    ['docker-permission', 'no', 'DOCKER_PERMISSION'],
    ['cancelled', 'no', 'CANCELLED'],
    ['internal', 'no', 'ENVIRONMENT_BROKEN'],
  ] as const)('%s: retry %s, class %s', (reason, retry, failureClass) => {
    expect(PROVISION_FAILURE_INFO[reason]).toEqual({ retry, failureClass });
  });

  it('builds a failed outcome whose retryable flag follows the table', () => {
    expect(provisionFailure('network')).toEqual({
      kind: 'failed',
      reason: 'network',
      retryable: true,
    });
    expect(provisionFailure('auth-rejected').retryable).toBe(true);
    expect(provisionFailure('workspace-conflict').retryable).toBe(false);
  });

  it('carries retryAfterSec and a detail only when given', () => {
    expect(provisionFailure('unavailable', { retryAfterSec: 30, detail: 'HTTP 503' })).toEqual({
      kind: 'failed',
      reason: 'unavailable',
      retryable: true,
      retryAfterSec: 30,
      detail: 'HTTP 503',
    });
  });

  it('recognises reasons', () => {
    expect(isProvisionFailureReason('network')).toBe(true);
    expect(isProvisionFailureReason('exploded')).toBe(false);
  });

  it('waits for the backend preparation for its two-minute limit, not less', () => {
    // The server keeps preparing a repository for two minutes; a shorter client budget would give
    // up on an attempt the backend still considers pending (and a client timeout is not a cancel).
    expect(WORKSPACE_PROVISIONING_BUDGET_MS).toBe(120_000);
  });
});

describe('repositoryProvisionerLabels (A5)', () => {
  it('carries session, attempt and the provisioner role', () => {
    expect(repositoryProvisionerLabels('sess-1', 'a-7')).toEqual({
      [SESSION_LABEL_KEY]: 'sess-1',
      [ATTEMPT_LABEL_KEY]: 'a-7',
      'tpi.role': REPOSITORY_PROVISIONER_ROLE,
    });
    expect(REPOSITORY_PROVISIONER_ROLE).toBe('repository-provisioner');
  });
});
