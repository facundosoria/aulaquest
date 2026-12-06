import type { DecimalUsd } from './decimal-usd';

/** What the students of one course consumed together in the period. */
export interface CourseConsumption {
  courseCohortId: string;
  /** Sums of the students of the course, exact; null when an amount could not be read. */
  allocatedUsd: DecimalUsd | null;
  consumedUsd: DecimalUsd | null;
  remainingUsd: DecimalUsd | null;
  calls: number;
  tokens: number;
}
