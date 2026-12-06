import { effect, signal } from '@angular/core';
import type { Signal } from '@angular/core';
import type {
  BackendInventoryItem,
  BackendLivesMovement,
} from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { lostALife } from '../../../accounting/data-access/attempt-rewards';
import { ItemArt, itemArt } from '../../../accounting/data-access/item-art';
import type { AttemptLifeOutcomeState } from '../../data-access/attempt-life-outcome.models';
import type { AttemptItemRecapItem } from '../../data-access/node-feedback.service';
import type { MotorAttemptResult } from '../../practical-review/data-access/attempt-feedback.models';
import { splitDuration } from '../../practical-review/data-access/attempt-feedback.rules';
import type { AttemptVerdict } from './attempt-settlement.service';

/** Motor `item_effect` of an item that absorbs a failed attempt, so no life is lost. */
export const ABSORB_FAILURE_EFFECT = 'ABSORB_FAILURE';

/** What happened to the student's lives in the attempt. */
export type LifeOutcome =
  /** A failed attempt that cost a life. */
  | 'lost'
  /** A failed attempt where a shield absorbed the life. */
  | 'shielded'
  /** A passed attempt: the lives stay as they were. */
  | 'unchanged'
  /**
   * There is not enough information to say: no verdict, or a failed attempt with no trace of the
   * life in the ledgers (Accounting may still be writing it, or there was no life at stake).
   */
  | 'unknown';

/**
 * Whether Motor says a consumed item absorbed the failure: an `ABSORB_FAILURE` item that is both
 * reserved and consumed. Motor lists it among the consumed items of a passed attempt too, where it
 * absorbed nothing, so the caller only reads this for a failed attempt.
 * @param motor Motor's answer for the attempt
 * @returns whether the shield saved the life; false while Motor does not report items
 */
export function shieldAbsorbedFailure(
  motor: Pick<MotorAttemptResult, 'reservedItems' | 'consumedItemIds'>,
): boolean {
  const consumed = new Set(motor.consumedItemIds ?? []);
  return (motor.reservedItems ?? []).some(
    item => consumed.has(item.itemInstanceId) && item.itemEffect === ABSORB_FAILURE_EFFECT,
  );
}

/**
 * Resolves the life outcome from Motor's authoritative `/attempts/{attemptId}/life-outcome` state.
 * Never infers confirmation from `verdict === 'passed'`, ledger absence, `rewards_suppressed`,
 * `life_at_stake`, `subtract_live`, timeouts, or errors.
 */
export function resolveConfirmedLifeOutcome(
  lifeOutcome: AttemptLifeOutcomeState | null | undefined,
  verdict: AttemptVerdict,
  shielded: boolean,
): LifeOutcome {
  if (lifeOutcome?.kind !== 'confirmed' || lifeOutcome.outcome === 'unknown') {
    return 'unknown';
  }
  if (lifeOutcome.outcome === 'loss') {
    return 'lost';
  }
  if (verdict === 'failed' && shielded) {
    return 'shielded';
  }
  return 'unchanged';
}

/**
 * Infers what happened to the lives of an attempt.
 *
 * This is an INFERENCE, not a field: Motor decides whether a failed attempt costs a life, and
 * Accounting does not expose that decision. What the front can see is the trace each outcome
 * leaves:
 *
 * - a `CHALLENGE_DEDUCT` entry in the lives ledger (net of its reversals) means a life was lost;
 * - otherwise, on a failed attempt, a consumed item that absorbs the failure (Motor's
 *   `ABSORB_FAILURE` among `consumed_item_ids`) means the shield protected the life;
 * - a failed attempt with neither trace stays `unknown`: Accounting may still be writing the
 *   deduction, or there was no life at stake, and the ledgers cannot tell those apart;
 * - a passed attempt leaves the lives unchanged.
 *
 * The life resolution of the attempt, requested to Accounting in
 * https://github.com/2026-P4-BE/tpi-accounting/issues/427, would replace this guess and say
 * "no life at stake" for certain.
 * @param verdict  the verdict Motor gave
 * @param lives    the newest lives movements
 * @param shielded whether a consumed item absorbed the failure
 * @param attemptId the attempt
 * @returns the life outcome
 */
export function inferLifeOutcome(
  verdict: AttemptVerdict,
  lives: readonly BackendLivesMovement[],
  shielded: boolean,
  attemptId: string,
  lifeOutcome?: AttemptLifeOutcomeState | null,
): LifeOutcome {
  if (lifeOutcome !== undefined && lifeOutcome !== null) {
    return resolveConfirmedLifeOutcome(lifeOutcome, verdict, shielded);
  }
  if (lostALife(lives, attemptId)) return 'lost';
  if (verdict === 'passed') return 'unchanged';
  if (verdict === 'failed' && shielded) return 'shielded';
  return 'unknown';
}

/**
 * The life outcome once the items of the attempt are known. The settlement reads Motor while it
 * waits, and Motor names the consumed shield only after Accounting settles: when the window ended
 * before that, the summary of the items (read until the settlement) still tells it.
 * @param outcome the settlement's inference
 * @param verdict the verdict Motor gave
 * @param items   the items the attempt consumed
 * @returns the outcome, `shielded` when a consumed shield explains a failed attempt with no lost life
 */
export function lifeOutcomeWithItems(
  outcome: LifeOutcome,
  verdict: AttemptVerdict,
  items: readonly ConsumedItem[],
): LifeOutcome {
  return outcome === 'unknown' &&
    verdict === 'failed' &&
    items.some(item => item.effect === ABSORB_FAILURE_EFFECT)
    ? 'shielded'
    : outcome;
}

/** An item the attempt consumed, drawn as the inventory draws it. */
export interface ConsumedItem {
  /** The instance of the item (not the offer it came from). */
  id: string;
  /** Motor `item_effect`, e.g. `ABSORB_FAILURE`. */
  effect: string;
  /** Name the inventory gives the item; null when it is not there (the effect names it then). */
  name: string | null;
  /** The sprite of the inventory: kind, shape and colour. */
  art: ItemArt;
  /** Charges left after the attempt; 0 when it was used up, null when it cannot be told. */
  remainingUses: number | null;
  /** Charges each unit was created with; null when the inventory does not say. */
  maxCharges: number | null;
}

/** The items column of the summary. */
export interface AttemptItemsView {
  /** The items the attempt consumed: a charge lost, or used up. */
  consumed: readonly ConsumedItem[];
  /** Accounting had not settled the attempt: whether some item was spent is still unknown. */
  pending: boolean;
  /**
   * The items the attempt entered with and kept (a shield that did not have to absorb a failure),
   * for the recap; the summary lists only the consumed ones. Absent when the source does not say.
   */
  kept?: readonly ConsumedItem[];
  /** A professor still grades the attempt: its items stay reserved until the grade arrives. */
  awaitingReview?: boolean;
}

/**
 * The items the attempt consumed, for the summary. The source is Motor's summary of the attempt,
 * through {@link AttemptItemRecapItem} (`NodeFeedbackService.itemRecapItems`): an item kept (also a
 * shield Motor lists on a passed attempt) or still pending is not listed. The inventory adds the
 * name, the sprite and the charges, as the backpack shows them; without it the effect draws it.
 * @param recap     the recap of the attempt's items
 * @param inventory the student's items, or null while they are not read
 * @returns the consumed items and whether some item is still pending
 */
export function attemptItemsOf(
  recap: readonly AttemptItemRecapItem[],
  inventory: readonly BackendInventoryItem[] | null,
): AttemptItemsView {
  const consumed = recap
    .filter(item => item.used && !item.pending)
    .map((item): ConsumedItem => {
      const owned = inventory?.find(entry => entry.itemInstanceId === item.id);
      return {
        id: item.id,
        effect: item.effect,
        name: owned?.itemName ?? null,
        art: owned
          ? itemArt(owned.itemType, owned.maxCharges, {
              shape: owned.iconShape,
              variant: owned.iconVariant,
            })
          : { kind: item.kind, tier: 1 },
        remainingUses: item.remainingUses,
        maxCharges: item.maxCharges,
      };
    });
  return { consumed, pending: recap.some(item => item.pending) };
}

/** How long the "still confirming" note may stay before it says nothing new. */
export const ITEMS_CONFIRMING_MAX_MS = 15_000;

/**
 * Whether the wait for the items has run out: true once `waiting` has stayed true for
 * {@link ITEMS_CONFIRMING_MAX_MS}, and false again as soon as it stops waiting. Call it in an
 * injection context (a field initializer), the timer is cleared with the component.
 * @param waiting whether the attempt still has no final result
 * @returns a signal that turns true when the wait runs out
 */
export function itemsWaitExpired(waiting: Signal<boolean>): Signal<boolean> {
  const expired = signal(false);
  effect(onCleanup => {
    if (!waiting()) {
      expired.set(false);
      return;
    }
    const timer = setTimeout(() => expired.set(true), ITEMS_CONFIRMING_MAX_MS);
    onCleanup(() => clearTimeout(timer));
  });
  return expired.asReadonly();
}

/**
 * The note under the items while Accounting has not settled them. It says the items are still
 * being confirmed only while the attempt has no final result and the wait is short; afterwards, or
 * once the attempt is final, it says there is no news yet, so a note never sticks around.
 * @param pending  whether the items summary still has an item pending
 * @param waiting  whether the attempt still has no final result
 * @param expired  whether the wait ran out (see {@link itemsWaitExpired})
 * @returns the i18n key of the note, or null when no item is pending
 */
export function itemsPendingNoteKey(
  pending: boolean,
  waiting: boolean,
  expired: boolean,
): string | null {
  if (!pending) return null;
  return waiting && !expired
    ? 'attemptResult.reward.items.pending'
    : 'attemptResult.reward.items.noNews';
}

/**
 * The note under the items column: while a professor grades the attempt its items stay reserved,
 * which is not a failed read nor a late confirmation; otherwise {@link itemsPendingNoteKey}.
 * @param items   the items column, or null when it could not be read
 * @param waiting whether the attempt still has no final result
 * @param expired whether the wait ran out (see {@link itemsWaitExpired})
 * @returns the i18n key of the note, or null when there is nothing to note
 */
export function itemsNoteKey(
  items: AttemptItemsView | null,
  waiting: boolean,
  expired: boolean,
): string | null {
  if (items?.awaitingReview) return 'attemptResult.reward.items.awaitingReview';
  return itemsPendingNoteKey(items?.pending === true, waiting, expired);
}

/** A duration split for display. */
export interface DurationParts {
  hours: number;
  minutes: number;
  seconds: number;
}

/**
 * Splits a duration in seconds into hours, minutes and seconds, rounded to the whole second. The
 * split is the one of the practical review ({@link splitDuration}).
 * @param totalSeconds Motor `resolution_duration_seconds`
 * @returns the parts, or null when the duration is missing or negative
 */
export function durationParts(totalSeconds: number | null | undefined): DurationParts | null {
  if (typeof totalSeconds !== 'number' || !Number.isFinite(totalSeconds) || totalSeconds < 0) {
    return null;
  }
  return splitDuration(Math.round(totalSeconds) * 1000);
}
