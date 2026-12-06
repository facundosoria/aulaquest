/**
 * Whole-credit arithmetic of the course credits screens, on the exact integers llm-service sends
 * as text. BigInt keeps every figure exact; nothing here is a balance of its own: the available
 * credits always come from `distributable_credits` as sent.
 */

/** Credits move in multiples of ten (`CREDITS_V1`). */
const STEP = 10n;

/** A non-negative whole number of credits as text, or null when it is not one. */
export function wholeCredits(value: string | null | undefined): bigint | null {
  const text = value?.trim() ?? '';
  return /^\d+$/.test(text) ? BigInt(text) : null;
}

/** How "Repartir todo en partes iguales" divides the available credits. */
export interface EqualSplit {
  /** Credits each student receives: a multiple of ten, rounded down. */
  readonly perStudent: string;
  readonly students: number;
  /** `perStudent × students`, what the operation distributes. */
  readonly total: string;
  /** What stays available: `available − total`. */
  readonly leftover: string;
}

/**
 * Divides the available credits among the students in equal parts, each rounded down to a multiple
 * of ten, e.g. 500 000 among 30 is 16 660 each, 499 800 in all, 200 left.
 *
 * @param distributable `distributable_credits` as sent.
 * @param students how many students receive.
 * @returns the split, or null when there are no students or the amount is not a whole number. A
 *   split of 0 per student is returned as such: the screen says it cannot be applied.
 */
export function equalSplit(distributable: string, students: number): EqualSplit | null {
  const available = wholeCredits(distributable);
  if (available === null || !Number.isSafeInteger(students) || students <= 0) return null;
  const count = BigInt(students);
  const perStudent = (available / count / STEP) * STEP;
  const total = perStudent * count;
  return {
    perStudent: perStudent.toString(),
    students,
    total: total.toString(),
    leftover: (available - total).toString(),
  };
}

/**
 * Whether giving `credits` to each of `recipients` students needs more than the course has.
 *
 * @param credits credits per student, as typed (an invalid amount never exceeds: its own error
 *   says so).
 * @param recipients chosen students.
 * @param distributable `distributable_credits` as sent; unknown never blocks.
 */
export function exceedsDistributable(
  credits: string,
  recipients: number,
  distributable: string | null | undefined,
): boolean {
  const amount = wholeCredits(credits);
  const available = wholeCredits(distributable);
  if (amount === null || available === null || recipients <= 0) return false;
  return amount * BigInt(recipients) > available;
}

/** The fields of a Market pool that count towards the course's credits in Market. */
export interface MarketPoolCommitment {
  readonly state: string;
  readonly allocatedCredits: number;
}

/**
 * Credits of the course committed in Market: the `allocated_credits` of open and closing pools
 * (free, reserved and restricted; what was already delivered left the pool).
 *
 * @param pools every pool of the course, all pages.
 * @returns the sum as text.
 */
export function marketCredits(pools: readonly MarketPoolCommitment[]): string {
  return pools
    .filter(pool => pool.state === 'OPEN' || pool.state === 'CLOSING')
    .reduce((sum, pool) => sum + BigInt(pool.allocatedCredits), 0n)
    .toString();
}

/**
 * Multiplies whole credits: a package size by a number of packages, or a share by students.
 *
 * @returns the product as text, or null when either factor is not a whole number.
 */
export function multiplyCredits(credits: string, times: number | string): string | null {
  const amount = wholeCredits(credits);
  const factor = wholeCredits(String(times));
  return amount === null || factor === null ? null : (amount * factor).toString();
}
