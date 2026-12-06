import { describe, expect, it } from 'vitest';
import {
  GOAL_DETAIL_POLL_MS,
  GOAL_SETTLING_POLL_MS,
  goalDetailPollInterval,
  goalIsSettling,
  goalIsTerminal,
} from './goal-live-refresh';

describe('goal-live-refresh', () => {
  it('defines GOAL_DETAIL_POLL_MS as 5000 ms', () => {
    expect(GOAL_DETAIL_POLL_MS).toBe(5_000);
  });

  it('defines GOAL_SETTLING_POLL_MS as 2000 ms', () => {
    expect(GOAL_SETTLING_POLL_MS).toBe(2_000);
  });

  describe('goalIsSettling', () => {
    it.each<string>(['SETTLING', 'FORFEITING'])(
      'is true for in-progress settlement status %s',
      status => {
        expect(goalIsSettling(status)).toBe(true);
      },
    );

    it.each<string>(['DRAFT', 'OPEN', 'FUNDED', 'FAILED', 'CANCELLED', 'COMPLETED'])(
      'is false for non-settling status %s',
      status => {
        expect(goalIsSettling(status)).toBe(false);
      },
    );

    it('is false for nullish values', () => {
      expect(goalIsSettling(null)).toBe(false);
      expect(goalIsSettling(undefined)).toBe(false);
    });
  });

  describe('goalIsTerminal', () => {
    it.each<string>(['FUNDED', 'FAILED', 'CANCELLED'])('is true for terminal status %s', status => {
      expect(goalIsTerminal(status)).toBe(true);
    });

    it.each<string>(['DRAFT', 'OPEN', 'SETTLING', 'FORFEITING', 'COMPLETED'])(
      'is false for non-terminal status %s',
      status => {
        expect(goalIsTerminal(status)).toBe(false);
      },
    );

    it('is false for nullish values', () => {
      expect(goalIsTerminal(null)).toBe(false);
      expect(goalIsTerminal(undefined)).toBe(false);
    });
  });

  describe('goalDetailPollInterval', () => {
    it.each<string>(['SETTLING', 'FORFEITING'])(
      'returns 2000 ms for settlement status %s',
      status => {
        expect(goalDetailPollInterval(status)).toBe(GOAL_SETTLING_POLL_MS);
        expect(goalDetailPollInterval(status)).toBe(2_000);
      },
    );

    it('returns 5000 ms for OPEN status', () => {
      expect(goalDetailPollInterval('OPEN')).toBe(GOAL_DETAIL_POLL_MS);
      expect(goalDetailPollInterval('OPEN')).toBe(5_000);
    });

    it.each<string>(['FUNDED', 'FAILED', 'CANCELLED', 'DRAFT', 'COMPLETED'])(
      'returns null for terminal or inactive status %s',
      status => {
        expect(goalDetailPollInterval(status)).toBeNull();
      },
    );

    it('returns null for nullish values', () => {
      expect(goalDetailPollInterval(null)).toBeNull();
      expect(goalDetailPollInterval(undefined)).toBeNull();
    });
  });
});
