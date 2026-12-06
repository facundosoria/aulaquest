import { describe, expect, it } from 'vitest';

import { BackendItemMovement } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { consumedItemsFromLedger, recapWithAttemptBalances } from './consumed-item-ledger';

function movement(
  id: string,
  movementType: BackendItemMovement['movementType'],
  chargeSpent?: boolean,
): BackendItemMovement {
  return {
    id: `${id}-${movementType}`,
    itemInstanceId: id,
    itemName: id,
    itemType: 'BOOST_XP',
    movementType,
    chargeSpent,
    remainingUsesAfter: 0,
    maxCharges: 1,
    challengeId: 'attempt',
    orderId: 'order',
    createdDatetime: '2026-01-01',
  };
}

describe('consumedItemsFromLedger', () => {
  it('counts actual spent charges and removes restored charges, independent of Motor predictions', () => {
    const records = [
      movement('xp', 'RESOLVED', true),
      movement('shield', 'RESOLVED', false),
      movement('restored', 'RESOLVED', true),
      movement('restored', 'CHARGE_RESTORED', false),
      movement('coin', 'RECTIFICATION_SPENT', true),
      { ...movement('other', 'RESOLVED', true), challengeId: 'different' },
    ];
    expect(consumedItemsFromLedger(records, 'attempt').map(item => item.itemInstanceId)).toEqual([
      'xp',
      'coin',
    ]);
  });
  it('accepts the pre-extension endpoint, which only exposes spent RESOLVED entries', () => {
    expect(consumedItemsFromLedger([movement('legacy', 'RESOLVED')], 'attempt')).toHaveLength(1);
  });
});

describe('recapWithAttemptBalances', () => {
  it('shows the charges an item had right after the attempt, not the account balance today', () => {
    const spent = { ...movement('pocion', 'RESOLVED', true), remainingUsesAfter: 5 };
    const recap = [
      { id: 'pocion', remainingUses: 2 },
      { id: 'otro', remainingUses: 7 },
    ];

    const result = recapWithAttemptBalances(recap, [spent]);

    expect(result).toEqual([
      { id: 'pocion', remainingUses: 5 },
      { id: 'otro', remainingUses: 7 },
    ]);
  });

  it('keeps the recap value when the ledger shows no spend of the item', () => {
    const recap = [{ id: 'escudo', remainingUses: 3 }];

    expect(recapWithAttemptBalances(recap, [])).toEqual(recap);
  });
});
