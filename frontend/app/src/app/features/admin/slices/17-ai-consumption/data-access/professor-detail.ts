import { DecimalUsd, percentOf, sumUsd } from './decimal-usd';
import { UserConsumption } from './ai-consumption.models';

/** What one professor consumed in one of their courses, with its share of the professor's total. */
export interface ProfessorCourseShare {
  courseCohortId: string;
  consumedUsd: DecimalUsd;
  calls: number;
  tokens: number;
  /** Percentage of the professor's total; null when the total is zero or cannot be read. */
  sharePct: number | null;
}

/**
 * Consumption of one professor across the courses the service listed for them. The 3.7.0 contract
 * only brings totals per user and course, so this is everything the detail can say: there is no
 * monthly breakdown per professor yet.
 */
export interface ProfessorDetail {
  userId: string;
  /** Sum of every course, exact; null when an amount could not be read. */
  consumedUsd: DecimalUsd | null;
  calls: number;
  tokens: number;
  /** One entry per course, in the order the service sent them (highest consumption first). */
  courses: ProfessorCourseShare[];
}

/**
 * Gathers the rows of one professor into their detail. The rows come from the professors query, one
 * per user and course; the ones of other users are ignored.
 *
 * @param rows rows of the professors query, as the service returned them; null or undefined while
 *   the answer has not arrived.
 * @param userId professor to describe; null or undefined when none is picked.
 * @returns the detail, or null when there are no rows, no professor, or no row of theirs.
 */
export function professorDetailOf(
  rows: readonly (UserConsumption | null | undefined)[] | null | undefined,
  userId: string | null | undefined,
): ProfessorDetail | null {
  if (!rows?.length || !userId) {
    return null;
  }
  const own = rows.filter((row): row is UserConsumption => row?.userId === userId);
  if (own.length === 0) {
    return null;
  }
  const consumedUsd = sumUsd(own.map(row => row.consumedUsd));
  return {
    userId,
    consumedUsd,
    calls: own.reduce((total, row) => total + row.calls, 0),
    tokens: own.reduce((total, row) => total + row.tokens, 0),
    courses: own.map(row => ({
      courseCohortId: row.courseCohortId,
      consumedUsd: row.consumedUsd,
      calls: row.calls,
      tokens: row.tokens,
      sharePct: consumedUsd === null ? null : percentOf(row.consumedUsd, consumedUsd),
    })),
  };
}
