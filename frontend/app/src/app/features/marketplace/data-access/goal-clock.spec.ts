import { describe, expect, it } from 'vitest';

import { auctionStage } from './auction-stage';
import { goalClock } from './goal-clock';

describe('goalClock', () => {
  it('reads the deadline of the platform as UTC, whatever the zone of the browser', () => {
    expect(goalClock({ status: 'OPEN', closesAt: '2026-11-06T04:06:00' })).toEqual({
      status: 'OPEN',
      startsAt: null,
      endsAt: '2026-11-06T04:06:00.000Z',
    });
  });

  it('honours an explicit offset', () => {
    expect(goalClock({ status: 'OPEN', closesAt: '2026-11-06T04:06:00-03:00' }).endsAt).toBe(
      '2026-11-06T07:06:00.000Z',
    );
  });

  it('has no end for a deadline it cannot read', () => {
    expect(goalClock({ status: 'OPEN', closesAt: 'soon' }).endsAt).toBeNull();
  });

  it('is closed for the stage once the goal is not OPEN, even before its deadline', () => {
    const now = Date.parse('2026-11-05T12:00:00Z');
    const open = goalClock({ status: 'OPEN', closesAt: '2026-11-06T04:06:00' });
    const funded = goalClock({ status: 'FUNDED', closesAt: '2026-11-06T04:06:00' });

    expect(auctionStage(open, now).stage).not.toBe('closed');
    expect(auctionStage(funded, now).stage).toBe('closed');
  });
});
