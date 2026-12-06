import { describe, expect, it } from 'vitest';
import { SETUP_STEP_IDS, STATE_OF_STEP, STEP_OF_STATE, type SetupRunningKind } from './types';

const RUNNING_KINDS: readonly SetupRunningKind[] = [
  'VALIDATING',
  'PULLING_IMAGES',
  'PREPARING_WORKSPACE',
  'PROVISIONING_REPOSITORY',
  'STARTING_IDE',
  'REPORTING',
];

describe('setup step/state maps', () => {
  it('maps every running state to a declared step', () => {
    expect(Object.keys(STEP_OF_STATE).sort()).toEqual([...RUNNING_KINDS].sort());
    for (const state of RUNNING_KINDS) {
      expect(SETUP_STEP_IDS).toContain(STEP_OF_STATE[state]);
    }
  });

  it('maps every step to a running state', () => {
    expect(Object.keys(STATE_OF_STEP).sort()).toEqual([...SETUP_STEP_IDS].sort());
    for (const step of SETUP_STEP_IDS) {
      expect(RUNNING_KINDS).toContain(STATE_OF_STEP[step]);
    }
  });

  it('are inverses of each other', () => {
    for (const state of RUNNING_KINDS) {
      expect(STATE_OF_STEP[STEP_OF_STATE[state]]).toBe(state);
    }
    for (const step of SETUP_STEP_IDS) {
      expect(STEP_OF_STATE[STATE_OF_STEP[step]]).toBe(step);
    }
  });
});
