import { BackendItemMovement } from '../../accounting/data-access/accounting-http/backend-accounting.dto';

/** Net charges Accounting actually recorded for this attempt, accounting for returned charges. */
export function consumedItemsFromLedger(
  movements: readonly BackendItemMovement[],
  attemptId: string,
): BackendItemMovement[] {
  const balances = new Map<string, { count: number; movement: BackendItemMovement }>();
  for (const movement of movements) {
    if (movement.challengeId !== attemptId) continue;
    const type = movement.movementType;
    const spent =
      type === 'RECTIFICATION_SPENT' || (type === 'RESOLVED' && movement.chargeSpent !== false);
    const restored = type === 'CHARGE_RESTORED' || type === 'RECTIFICATION_RESTORED';
    if (!spent && !restored) continue;
    const current = balances.get(movement.itemInstanceId);
    balances.set(movement.itemInstanceId, {
      count: (current?.count ?? 0) + (spent ? 1 : -1),
      movement: spent ? movement : (current?.movement ?? movement),
    });
  }
  return [...balances.values()].filter(item => item.count > 0).map(item => item.movement);
}

/**
 * The recap of the items with the charges each one had right after this attempt spent it. The
 * ledger records the balance of every movement, so an item spent here shows the balance of that
 * moment, not the one the account has today (Motor's recap carries the current one). An item the
 * ledger does not show as spent here keeps the recap's own value.
 * @param recap the recap items, already marked as used or not
 * @param spent the charges this attempt spent, from {@link consumedItemsFromLedger}
 * @returns the recap with `remainingUses` taken from the ledger where it has the item
 */
export function recapWithAttemptBalances<T extends { id: string; remainingUses: number | null }>(
  recap: readonly T[],
  spent: readonly BackendItemMovement[],
): T[] {
  const balances = new Map(
    spent.map(movement => [movement.itemInstanceId, movement.remainingUsesAfter]),
  );
  return recap.map(item => {
    const after = balances.get(item.id);
    return after === undefined ? item : { ...item, remainingUses: after };
  });
}
