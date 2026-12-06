import type {
  AdminCreditAmount,
  CreditMovementSource,
  CreditAvailability,
  CreditDirection,
  CreditFinancialQuality,
  CreditHistoryView,
  CreditPhysicalUsage,
  CreditPolicy,
  StudentCreditBalance,
  StudentCreditReservation,
  StudentCreditTotals,
} from '../../../shared/ai-credits/data-access/ai-credit.models';

/** Exact llm-service professor projections after the global case converter. */
export type ProfessorCreditBalance = { [K in keyof StudentCreditBalance]: AdminCreditAmount };
export type ProfessorCreditTotals = {
  [K in keyof StudentCreditTotals]: K extends 'settlementAdjustments'
    ? AdminCreditAmount | null
    : AdminCreditAmount;
};
export interface CourseCreditCosts {
  costUsd: string | null;
  knownCostUsd: string;
  reportedAttempts: number;
  estimatedCostAttempts: number;
  unknownCostAttempts: number;
}
export interface CourseCreditPhysicalStats {
  usage: CreditPhysicalUsage;
  costs: CourseCreditCosts;
}
export interface CourseCreditGroup {
  key: string | null;
  totals: CourseCreditPhysicalStats;
}
export interface CourseCreditPhysicalReport {
  totals: CourseCreditPhysicalStats;
  domains: CourseCreditGroup[];
  timeseries: CourseCreditGroup[];
}
export interface CourseCreditFinance {
  studentAccounts: number;
  balance: ProfessorCreditBalance;
  recordedTotals: ProfessorCreditTotals;
  financialQuality: CreditFinancialQuality;
}
export interface ProfessorCreditSummary {
  courseCohortId: string;
  asOf: string;
  policy: CreditPolicy;
  financial: CourseCreditFinance;
  physical: CourseCreditPhysicalReport;
}
export interface ProfessorCreditStudent {
  courseCohortId: string;
  asOf: string;
  policy: CreditPolicy;
  studentId: string;
  balance: ProfessorCreditBalance;
  recordedTotals: ProfessorCreditTotals;
  financialQuality: CreditFinancialQuality;
  availability: CreditAvailability;
  physical: CourseCreditPhysicalReport;
}
export interface ProfessorCreditStudentPage {
  courseCohortId: string;
  asOf: string;
  policy: CreditPolicy;
  items: ProfessorCreditStudent[];
  unconfirmedCandidates: number;
  nextCursor: string | null;
  coverage: Record<string, string>;
}
export interface ProfessorCreditReservation extends Omit<
  StudentCreditReservation,
  'original' | 'currentHeld' | 'releasedAmount'
> {
  original: AdminCreditAmount;
  currentHeld: AdminCreditAmount;
  releasedAmount: AdminCreditAmount | null;
}
export interface ProfessorCreditMovement {
  studentId: string;
  domain: string | null;
  /** Origin of an entry of credits; null on uses (see `CreditMovementSource`). */
  source?: CreditMovementSource | null;
  id: string;
  kind: string;
  occurredAt: string;
  direction: CreditDirection;
  postedDelta: AdminCreditAmount | null;
  reservation: ProfessorCreditReservation | null;
  quality: string;
  late: boolean;
  relatedAttemptId: string | null;
}
export interface ProfessorCreditHistory {
  courseCohortId: string;
  asOf: string;
  policy: CreditPolicy;
  studentId: string | null;
  view: CreditHistoryView;
  items: ProfessorCreditMovement[];
  coverage: Record<string, string>;
  nextCursor: string | null;
}
export type CreditGranularity = 'day' | 'week' | 'month';
/** The subject scopes client invalidation only; authorization is always server-side. */
export interface CourseCreditScope {
  subjectId: string;
  cohortId: string;
  from?: string;
  to?: string;
}
export interface CourseCreditQuery extends CourseCreditScope {
  granularity: CreditGranularity;
}
export interface CreditRosterSort {
  key: 'name' | 'cost' | 'allocated' | 'consumed' | 'available';
  direction: 'asc' | 'desc';
}

export interface CourseCreditRosterQuery extends CourseCreditQuery {
  page: number;
  size: number;
  search: string;
  sort: CreditRosterSort;
}

export interface ProfessorCreditRosterPage {
  items: { studentId: string; record?: ProfessorCreditStudent | null }[];
  page: { number: number; size: number; totalItems: number; totalPages: number };
}

export interface CourseCreditStudentQuery extends CourseCreditQuery {
  studentId: string;
}
export interface CourseCreditHistoryQuery extends CourseCreditScope {
  studentId?: string;
  view: CreditHistoryView;
}
/** A page of the signed-in student's own history: the session is the identity, never an id. */
export interface MyCreditHistoryQuery {
  cohortId: string;
  view: CreditHistoryView;
  /** Inclusive UTC days of a range the student chose; without them, the whole history by pages. */
  from?: string;
  to?: string;
  cursor?: string;
}

/** Credit-only OpenAPI 4.31.0 projections after case conversion. */
export interface CoursePool {
  courseCohortId: string;
  unit: 'CREDITS';
  policyVersion: 'CREDITS_V1';
  version: number;
  configured: boolean;
  asOf: string;
  total: CreditWriteAmount;
  allocated: CreditWriteAmount;
  committedOutsideAllocations: CreditWriteAmount;
  available: CreditWriteAmount;
  distributableCredits: string;
  /**
   * Whether Market can sell credit packages of this course (additive, LB5): MANAGED cohort and the
   * Market channel on. Absent on an older llm-service, which reads as "unknown".
   */
  marketSalesEnabled?: boolean;
}
export interface CreditWriteAmount {
  credits: string;
  exactCredits: string;
}
export interface CreditTopUpResult {
  id: string;
  source: 'ADMIN_TOP_UP' | 'PROFESSOR_TOP_UP';
  courseCohortId: string;
  studentId: string;
  unit: 'CREDITS';
  policyVersion: 'CREDITS_V1';
  delta: CreditWriteAmount;
  allocated: CreditWriteAmount;
  reason: string;
  createdAt: string;
}
export interface CreditBulkTopUpResult {
  operationId: string;
  courseCohortId: string;
  unit: 'CREDITS';
  policyVersion: 'CREDITS_V1';
  totalDelta: CreditWriteAmount;
  items: CreditTopUpResult[];
  coursePool: CoursePool;
}
