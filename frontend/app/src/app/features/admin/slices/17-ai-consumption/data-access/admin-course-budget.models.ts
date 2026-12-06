import type { CreditAmount } from '../../../../../shared/ai-credits/data-access/ai-credit.models';

import type { CourseBudget } from './ai-consumption.models';

/** Complete monetary GET response (llm-service OpenAPI 4.31.1). */
export interface AdminCourseBudgetSnapshot extends CourseBudget {
  courseCohortId: string;
  enforcement: 'INFORMATIVE';
  updatedBy?: string;
  updatedAt?: string;
}

/** The course pool, distinct from the sum of student accounts and the legacy USD pool. */
export interface AdminCourseCreditPool {
  courseCohortId: string;
  unit: 'CREDITS';
  policyVersion: 'CREDITS_V1';
  version: number;
  configured: boolean;
  asOf: string;
  total: CreditAmount;
  allocated: CreditAmount;
  committedOutsideAllocations: CreditAmount;
  available: CreditAmount;
  distributableCredits: string;
  /** Whether Market can sell credit packages of this course (additive); absent means unknown. */
  marketSalesEnabled?: boolean;
}

/** One reviewed absolute replacement; never retargeted when the selected cohort changes. */
export interface CourseBudgetChange {
  readonly courseCohortId: string;
  readonly previousTotalUsd: string;
  readonly previousVersion: number;
  readonly totalUsd: string;
  readonly reason: string;
}
