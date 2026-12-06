import { describe, expect, it } from 'vitest';

import { AssessmentSessionStatus } from './assessment-pairing.models';
import {
  WORKSPACE_PROVISIONING_POLL_MS,
  knownWorkspaceStatus,
  sessionPollIntervalMs,
} from './workspace-status';

const status = (workspaceStatus?: unknown): AssessmentSessionStatus =>
  ({ session: 'NONE', workspaceStatus }) as AssessmentSessionStatus;

describe('knownWorkspaceStatus', () => {
  it.each(['PROVISIONING', 'READY', 'FAILED'] as const)('reads %s', value => {
    expect(knownWorkspaceStatus(status(value))).toBe(value);
  });

  it('treats a missing, null or unknown value as no state', () => {
    expect(knownWorkspaceStatus(null)).toBeNull();
    expect(knownWorkspaceStatus(status())).toBeNull();
    expect(knownWorkspaceStatus(status(null))).toBeNull();
    expect(knownWorkspaceStatus(status('SOMETHING_NEW'))).toBeNull();
  });
});

describe('sessionPollIntervalMs', () => {
  it('reads every 2 s only while the repository is provisioning', () => {
    expect(sessionPollIntervalMs(status('PROVISIONING'), 10_000)).toBe(
      WORKSPACE_PROVISIONING_POLL_MS,
    );
    expect(WORKSPACE_PROVISIONING_POLL_MS).toBe(2_000);
  });

  it('keeps the regular cadence for every other state', () => {
    for (const value of ['READY', 'FAILED', null, undefined, 'SOMETHING_NEW']) {
      expect(sessionPollIntervalMs(status(value), 10_000)).toBe(10_000);
    }
    expect(sessionPollIntervalMs(null, 10_000)).toBe(10_000);
  });
});
