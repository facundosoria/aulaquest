import type {
  AdminCreditAmount,
  CreditFinancialQuality,
  CreditPhysicalUsage,
  CreditPolicy,
} from '../../../../../shared/ai-credits/data-access/ai-credit.models';

/**
 * Models of the credit reads the "Créditos" screen of the admin uses (llm-service, Servicio de LLM / Inteligencia Artificial,
 * OpenAPI 4.27.0): the course summary `/courses/{course_cohort_id}/ai-consumption/credits`
 * (`ProfessorCreditSummary`, which ADMIN may read for any course) and the conversion policy
 * `/admin/consumption/credit-policy` (`AdminCreditPolicy`). No student is listed.
 *
 * The wire is snake_case; `caseConverterInterceptor` turns the keys into camelCase, so these models
 * are camelCase. Amounts, exact credits and the factor are decimal strings: the screen shows them as
 * they arrive and never converts, adds or rounds them.
 */

/** Policy of the conversion, with the formula and units only ADMIN reads. Not editable. */
export interface AdminCreditPolicy extends CreditPolicy {
  sourceUnit: 'USD';
  targetUnit: 'CREDITS';
  formula: string;
  editable: false;
  effectiveFrom: string | null;
  historicalRepresentation: 'DERIVED_WITH_CREDITS_V1';
}

/** Balance of the course: its student accounts added up by the service. */
export interface AdminCreditBalance {
  allocated: AdminCreditAmount;
  consumed: AdminCreditAmount;
  reserved: AdminCreditAmount;
  available: AdminCreditAmount;
  debt: AdminCreditAmount;
  commitmentShortfall: AdminCreditAmount;
}

/** Totals the ledger recorded. `settlementAdjustments` is null when there is no breakdown. */
export interface AdminCreditTotals {
  historicalConsumption: AdminCreditAmount;
  settledConsumption: AdminCreditAmount;
  topUps: AdminCreditAmount;
  settlementAdjustments: AdminCreditAmount | null;
}

/** Money side of the course: how many accounts it has and their balance. */
export interface CourseCreditFinance {
  studentAccounts: number;
  balance: AdminCreditBalance;
  recordedTotals: AdminCreditTotals;
  financialQuality: CreditFinancialQuality;
}

/** Physical cost of the provider; `costUsd` null when part of it is unknown. */
export interface CourseCreditCosts {
  costUsd: string | null;
  knownCostUsd: string;
  reportedAttempts: number;
  estimatedCostAttempts: number;
  unknownCostAttempts: number;
}

/** Tokens and physical cost of a group of attempts. */
export interface CourseCreditPhysicalStats {
  usage: CreditPhysicalUsage;
  costs: CourseCreditCosts;
}

/** One group of the physical report: a feature, or a period; `key` null when not reported. */
export interface CourseCreditGroup {
  key: string | null;
  totals: CourseCreditPhysicalStats;
}

/** Physical side of the course: totals, by feature and by period. */
export interface CourseCreditPhysicalReport {
  totals: CourseCreditPhysicalStats;
  domains: CourseCreditGroup[];
  timeseries: CourseCreditGroup[];
}

/**
 * Credits of one course. The period only filters `physical`: `financial` is the current balance of
 * the course accounts, not the balance at the end of the period.
 */
export interface AdminCourseCreditSummary {
  courseCohortId: string;
  asOf: string;
  policy: CreditPolicy;
  financial: CourseCreditFinance;
  physical: CourseCreditPhysicalReport;
}

/** Query of the course summary. Inclusive UTC days; the screen sends both or neither. */
export interface AdminCourseCreditQuery {
  courseCohortId: string;
  from?: string;
  to?: string;
}
