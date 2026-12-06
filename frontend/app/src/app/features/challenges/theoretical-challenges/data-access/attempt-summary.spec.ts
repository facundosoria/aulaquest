import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { describe, expect, it, vi } from 'vitest';

import type {
  BackendInventoryItem,
  BackendLivesMovement,
} from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import type { AttemptItemRecapItem } from '../../data-access/node-feedback.service';

import {
  attemptItemsOf,
  durationParts,
  ITEMS_CONFIRMING_MAX_MS,
  inferLifeOutcome,
  itemsNoteKey,
  itemsPendingNoteKey,
  itemsWaitExpired,
  lifeOutcomeWithItems,
  resolveConfirmedLifeOutcome,
  shieldAbsorbedFailure,
} from './attempt-summary';
import type { ConsumedItem } from './attempt-summary';

const ATTEMPT = '00000000-0000-4000-8000-000000000001';

const life = (
  sourceReferenceId: string | null,
  quantity: number,
  movementType: BackendLivesMovement['movementType'] = 'CHALLENGE_DEDUCT',
): BackendLivesMovement => ({
  id: `life-${sourceReferenceId}-${movementType}`,
  quantity,
  livesAfter: 2,
  movementType,
  sourceReferenceId,
  description: null,
  createdDatetime: '2026-10-27T10:00:00Z',
  reversionOfId: null,
  reversedByEntryId: null,
});

const recapItem = (overrides: Partial<AttemptItemRecapItem> = {}): AttemptItemRecapItem => ({
  id: 'inst-1',
  effect: 'ABSORB_FAILURE',
  kind: 'shield',
  used: true,
  pending: false,
  remainingUses: 0,
  maxCharges: 1,
  bonusXp: null,
  name: null,
  ...overrides,
});

const owned = (overrides: Partial<BackendInventoryItem> = {}): BackendInventoryItem => ({
  itemInstanceId: 'inst-1',
  itemName: 'Escudo de roble',
  itemType: 'SHIELD',
  applicableChallengeScope: 'ALL',
  usableInExams: true,
  status: 'CONSUMED',
  createdDatetime: '2026-10-27T09:00:00Z',
  maxCharges: 3,
  remainingUses: 0,
  iconShape: 2,
  iconVariant: null,
  ...overrides,
});

const consumedShield: ConsumedItem = {
  id: 'inst-1',
  effect: 'ABSORB_FAILURE',
  name: null,
  art: { kind: 'shield', tier: 1 },
  remainingUses: 0,
  maxCharges: 1,
};

describe('shieldAbsorbedFailure', () => {
  it('reads a reserved shield that Motor consumed', () => {
    expect(
      shieldAbsorbedFailure({
        reservedItems: [{ itemInstanceId: 'inst-1', itemEffect: 'ABSORB_FAILURE' }],
        consumedItemIds: ['inst-1'],
      }),
    ).toBe(true);
  });

  it('ignores a consumed item that does not absorb a failure, and a shield that was kept', () => {
    expect(
      shieldAbsorbedFailure({
        reservedItems: [
          { itemInstanceId: 'inst-1', itemEffect: 'ABSORB_FAILURE' },
          { itemInstanceId: 'inst-2', itemEffect: 'BOOST_XP' },
        ],
        consumedItemIds: ['inst-2'],
      }),
    ).toBe(false);
  });

  it('answers false on a Motor that does not report items yet', () => {
    expect(shieldAbsorbedFailure({})).toBe(false);
    expect(shieldAbsorbedFailure({ reservedItems: null, consumedItemIds: null })).toBe(false);
  });
});

describe('inferLifeOutcome', () => {
  it('reads a life lost from the deduction in the ledger', () => {
    expect(inferLifeOutcome('failed', [life(ATTEMPT, -1)], false, ATTEMPT)).toBe('lost');
  });

  it('reads the shield as the protection when a failed attempt consumed one and lost no life', () => {
    expect(inferLifeOutcome('failed', [], true, ATTEMPT)).toBe('shielded');
  });

  it('prefers the ledger: a life lost wins even if a shield was consumed', () => {
    expect(inferLifeOutcome('failed', [life(ATTEMPT, -1)], true, ATTEMPT)).toBe('lost');
  });

  it('never says "no life at stake": a failed attempt with no trace stays unknown', () => {
    expect(inferLifeOutcome('failed', [], false, ATTEMPT)).toBe('unknown');
  });

  it('leaves the lives unchanged for a passed attempt', () => {
    expect(inferLifeOutcome('passed', [], true, ATTEMPT)).toBe('unchanged');
  });

  it('ignores the deductions of other attempts', () => {
    expect(inferLifeOutcome('failed', [life('other', -1)], false, ATTEMPT)).toBe('unknown');
  });

  it('does not count a deduction the professor reversed', () => {
    const reversed = [life(ATTEMPT, -1), life(ATTEMPT, 1, 'LIFE_REVERSAL')];

    expect(inferLifeOutcome('failed', reversed, false, ATTEMPT)).toBe('unknown');
  });

  it('says nothing without a verdict and without a deduction', () => {
    expect(inferLifeOutcome('unknown', [], false, ATTEMPT)).toBe('unknown');
  });

  it('uses explicit Motor life-outcome confirmation when provided without inferring from passed or ledger absence', () => {
    expect(
      resolveConfirmedLifeOutcome(
        {
          kind: 'pending',
          attemptId: ATTEMPT,
          status: 'PENDING',
          pendingReason: null,
          lifeDelta: null,
          reason: null,
          resultRevision: 1,
          confirmedAt: null,
        },
        'passed',
        false,
      ),
    ).toBe('unknown');

    expect(
      resolveConfirmedLifeOutcome(
        {
          kind: 'confirmed',
          attemptId: ATTEMPT,
          status: 'CONFIRMED_NO_LOSS',
          outcome: 'no-loss',
          lifeDelta: 0,
          reason: 'REWARDS_SUPPRESSED',
          resultRevision: 1,
          confirmedAt: '2026-10-27T10:00:05Z',
        },
        'failed',
        false,
      ),
    ).toBe('unchanged');

    expect(
      resolveConfirmedLifeOutcome(
        {
          kind: 'confirmed',
          attemptId: ATTEMPT,
          status: 'CONFIRMED_LOSS',
          outcome: 'loss',
          lifeDelta: -1,
          reason: 'ATTEMPT_FAILED',
          resultRevision: 1,
          confirmedAt: '2026-10-27T10:00:05Z',
        },
        'failed',
        false,
      ),
    ).toBe('lost');
  });
});

describe('lifeOutcomeWithItems', () => {
  it('turns an unknown life of a failed attempt into shielded when a shield was consumed', () => {
    expect(lifeOutcomeWithItems('unknown', 'failed', [consumedShield])).toBe('shielded');
  });

  it('keeps every other outcome as the settlement inferred it', () => {
    expect(lifeOutcomeWithItems('lost', 'failed', [consumedShield])).toBe('lost');
    expect(lifeOutcomeWithItems('unknown', 'unknown', [consumedShield])).toBe('unknown');
    expect(
      lifeOutcomeWithItems('unknown', 'failed', [{ ...consumedShield, effect: 'BOOST_XP' }]),
    ).toBe('unknown');
  });
});

describe('attemptItemsOf', () => {
  it('lists only the consumed items, never the kept or the pending ones', () => {
    const view = attemptItemsOf(
      [
        recapItem(),
        recapItem({ id: 'inst-2', effect: 'BOOST_XP', kind: 'xp-boost', used: false }),
        recapItem({ id: 'inst-3', used: false, pending: true, remainingUses: null }),
      ],
      null,
    );

    expect(view.consumed.map(item => item.id)).toEqual(['inst-1']);
    expect(view.pending).toBe(true);
  });

  it('takes the name and the sprite of the inventory, as the backpack draws them', () => {
    const [item] = attemptItemsOf([recapItem()], [owned({ iconVariant: 'emerald' })]).consumed;

    expect(item?.name).toBe('Escudo de roble');
    expect(item?.art).toEqual({ kind: 'shield', tier: 2, variant: 'emerald' });
  });

  it('draws an item missing from the inventory by its effect, with no name', () => {
    expect(attemptItemsOf([recapItem()], [owned({ itemInstanceId: 'other' })]).consumed).toEqual([
      consumedShield,
    ]);
  });

  it('answers no items and nothing pending for an attempt without items', () => {
    expect(attemptItemsOf([], [])).toEqual({ consumed: [], pending: false });
  });
});

describe('durationParts', () => {
  it('splits seconds into hours, minutes and seconds', () => {
    expect(durationParts(3725)).toEqual({ hours: 1, minutes: 2, seconds: 5 });
    expect(durationParts(45)).toEqual({ hours: 0, minutes: 0, seconds: 45 });
  });

  it('returns null for a missing or negative duration', () => {
    expect(durationParts(null)).toBeNull();
    expect(durationParts(undefined)).toBeNull();
    expect(durationParts(-3)).toBeNull();
  });
});

describe('the note under the items of an attempt graded by hand', () => {
  it('says the items stay reserved while the professor grades, not that they could not be read', () => {
    expect(itemsNoteKey({ consumed: [], pending: true, awaitingReview: true }, false, false)).toBe(
      'attemptResult.reward.items.awaitingReview',
    );
  });

  it('falls back to the pending note otherwise', () => {
    expect(itemsNoteKey({ consumed: [], pending: true }, true, false)).toBe(
      'attemptResult.reward.items.pending',
    );
    expect(itemsNoteKey({ consumed: [], pending: false }, true, false)).toBeNull();
    expect(itemsNoteKey(null, true, false)).toBeNull();
  });
});

describe('the note under the items while Accounting settles them', () => {
  it('says the items are still confirmed only while the attempt has no final result', () => {
    expect(itemsPendingNoteKey(true, true, false)).toBe('attemptResult.reward.items.pending');
  });

  it('says there is no news once the attempt is final, whatever Accounting still holds', () => {
    expect(itemsPendingNoteKey(true, false, false)).toBe('attemptResult.reward.items.noNews');
  });

  it('stops saying it is confirmed when the wait ran out', () => {
    expect(itemsPendingNoteKey(true, true, true)).toBe('attemptResult.reward.items.noNews');
  });

  it('shows no note when no item is pending', () => {
    expect(itemsPendingNoteKey(false, true, false)).toBeNull();
    expect(itemsPendingNoteKey(false, false, true)).toBeNull();
  });

  it('expires the wait after the time cap while the attempt keeps waiting', () => {
    vi.useFakeTimers();
    try {
      const waiting = signal(true);
      const expired = TestBed.runInInjectionContext(() => itemsWaitExpired(waiting));
      TestBed.flushEffects();
      expect(expired()).toBe(false);

      vi.advanceTimersByTime(ITEMS_CONFIRMING_MAX_MS - 1);
      expect(expired()).toBe(false);

      vi.advanceTimersByTime(1);
      expect(expired()).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('starts the wait again when a new wait begins after a final result', () => {
    vi.useFakeTimers();
    try {
      const waiting = signal(true);
      const expired = TestBed.runInInjectionContext(() => itemsWaitExpired(waiting));
      TestBed.flushEffects();
      vi.advanceTimersByTime(ITEMS_CONFIRMING_MAX_MS);
      expect(expired()).toBe(true);

      waiting.set(false);
      TestBed.flushEffects();
      expect(expired()).toBe(false);

      waiting.set(true);
      TestBed.flushEffects();
      vi.advanceTimersByTime(ITEMS_CONFIRMING_MAX_MS - 1);
      expect(expired()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });
});
