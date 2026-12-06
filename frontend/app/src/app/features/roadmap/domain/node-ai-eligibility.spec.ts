import { describe, expect, it } from 'vitest';

import { nodeAiOverrideState } from './node-ai-eligibility';

describe('nodeAiOverrideState', () => {
  const ready = {
    calibrationStatus: 'APPROVED',
    aiEnabled: true,
  } as const;

  it('allows the override on a calibrated course with AI on', () => {
    expect(nodeAiOverrideState(ready)).toEqual({ allowed: true, reason: null });
  });

  it('blocks a node the backend froze, before any course reason', () => {
    expect(nodeAiOverrideState({ ...ready, aiLocked: true })).toEqual({
      allowed: false,
      reason: 'locked',
    });
    expect(nodeAiOverrideState({ aiLocked: true })).toEqual({ allowed: false, reason: 'locked' });
  });

  it('reads AI asked for but not approved as not calibrated', () => {
    for (const calibrationStatus of ['PENDING', 'REJECTED'] as const) {
      expect(nodeAiOverrideState({ ...ready, aiEnabled: false, calibrationStatus })).toEqual({
        allowed: false,
        reason: 'not-calibrated',
      });
    }
  });

  it('reads a course that never asked for AI as disabled', () => {
    expect(nodeAiOverrideState({ ...ready, aiEnabled: false, calibrationStatus: null })).toEqual({
      allowed: false,
      reason: 'ai-disabled',
    });
    expect(nodeAiOverrideState({})).toEqual({ allowed: false, reason: 'ai-disabled' });
  });

  it('reads only `aiEnabled`: a course with AI on is allowed whatever its calibration says', () => {
    // The backend keeps `ai_enabled` off until the calibration is approved, so this pins that
    // contract: if it ever stops holding, this is the line to revisit.
    expect(nodeAiOverrideState({ aiEnabled: true, calibrationStatus: 'PENDING' })).toEqual({
      allowed: true,
      reason: null,
    });
  });
});
