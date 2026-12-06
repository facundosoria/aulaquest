/**
 * Weight arithmetic of the grading plan editor when the teacher moves one weight (or the weight of
 * a group of items) and the rest of the plan follows. Everything is computed in hundredths, so the
 * results carry at most two decimals and add up to exactly 100 when the plan is kept balanced.
 * The plan itself never stores a group: these helpers only return the weight of every item.
 */

/** Hundredths in one weight point. */
const CENTS_PER_POINT = 100;
/** The plan total, in hundredths. */
const TOTAL_CENTS = 100 * CENTS_PER_POINT;
/** Smallest weight an item can have: the backend refuses 0. */
const MIN_ITEM_CENTS = 1;
/** Smallest weight an item that makes room for another keeps while the total is kept at 100. */
export const AUTO_BALANCE_FLOOR = 1;

const toCents = (value: number): number =>
  Number.isFinite(value) ? Math.round(value * CENTS_PER_POINT) : 0;
const toPoints = (cents: number): number => cents / CENTS_PER_POINT;

/**
 * Spreads an amount over some weights in proportion to them (largest remainder), each getting at
 * least `floorCents` when the amount allows it; the cents a small share needs come from the biggest.
 * @param weights current weights, in points
 * @param totalCents amount to spread, in hundredths
 * @param floorCents least each one keeps, in hundredths
 * @returns the new weights, in hundredths, adding up to `totalCents`
 */
export function distributeCents(
  weights: readonly number[],
  totalCents: number,
  floorCents: number,
): number[] {
  const count = weights.length;
  if (count === 0) return [];
  const floor = Math.min(floorCents, Math.floor(totalCents / count));
  const values = weights.map(weight => (Number.isFinite(weight) ? Math.max(0, weight) : 0));
  const sum = values.reduce((total, value) => total + value, 0);
  const parts = values.map((value, index) => {
    const exact = sum > 0 ? (value * totalCents) / sum : totalCents / count;
    return { index, cents: Math.floor(exact), fraction: exact - Math.floor(exact) };
  });
  const missing = totalCents - parts.reduce((total, part) => total + part.cents, 0);
  [...parts]
    .sort((a, b) => b.fraction - a.fraction || a.index - b.index)
    .slice(0, missing)
    .forEach(part => part.cents++);

  let lifted = 0;
  for (const part of parts) {
    if (part.cents < floor) {
      lifted += floor - part.cents;
      part.cents = floor;
    }
  }
  while (lifted > 0) {
    const biggest = parts.reduce((max, part) => (part.cents > max.cents ? part : max));
    if (biggest.cents <= floor) break;
    biggest.cents--;
    lifted--;
  }
  return parts.map(part => part.cents);
}

/**
 * Sets the total weight of a group of items (one item is a group of one). The members share the
 * new total in proportion to their current weights. With `keepTotal` the other items take what is
 * left, also in proportion, each keeping at least {@link AUTO_BALANCE_FLOOR}; the new total is
 * clamped to what can be reached that way. Without it the other items stay as they are and the
 * total is only clamped to the 0.01..100 range of a weight.
 * @param weights weight of every item of the plan, in points
 * @param members positions of the items of the group
 * @param target the total the teacher asked for the group, in points
 * @param keepTotal whether the plan has to keep adding up to 100
 * @returns the weight of every item, in points with at most two decimals
 */
export function setGroupWeight(
  weights: readonly number[],
  members: readonly number[],
  target: number,
  keepTotal: boolean,
): number[] {
  const inGroup = new Set(members.filter(index => index >= 0 && index < weights.length));
  if (inGroup.size === 0) return [...weights];
  const memberIndexes = [...inGroup].sort((a, b) => a - b);
  const otherIndexes = weights.map((_, index) => index).filter(index => !inGroup.has(index));
  const floorCents = AUTO_BALANCE_FLOOR * CENTS_PER_POINT;

  const minimum = memberIndexes.length * MIN_ITEM_CENTS;
  const maximum =
    keepTotal && otherIndexes.length > 0
      ? TOTAL_CENTS - otherIndexes.length * floorCents
      : TOTAL_CENTS;
  const requested = keepTotal && otherIndexes.length === 0 ? TOTAL_CENTS : toCents(target);
  const groupCents = Math.min(Math.max(requested, minimum), Math.max(maximum, minimum));

  const next = [...weights];
  const memberCents =
    memberIndexes.length === 1
      ? [groupCents]
      : distributeCents(
          memberIndexes.map(index => weights[index]),
          groupCents,
          MIN_ITEM_CENTS,
        );
  memberIndexes.forEach((index, position) => (next[index] = toPoints(memberCents[position])));

  if (keepTotal && otherIndexes.length > 0) {
    const otherCents = distributeCents(
      otherIndexes.map(index => weights[index]),
      TOTAL_CENTS - groupCents,
      floorCents,
    );
    otherIndexes.forEach((index, position) => (next[index] = toPoints(otherCents[position])));
  }
  return next;
}

/**
 * Makes room for an item that was just added with its default weight: it keeps that weight (as far
 * as it fits) and the rest of the plan shrinks in proportion, so the total stays at 100.
 * @param weights weight of every item, the new one included
 * @param index position of the new item
 */
export function makeRoomFor(weights: readonly number[], index: number): number[] {
  return setGroupWeight(weights, [index], weights[index] ?? 0, true);
}
