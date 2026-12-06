/**
 * llm-service credit economy V2 projections (`credit-economy.openapi.json` 0.6.0), after the global
 * camelCase interceptor. Every amount is an exact CREDITS_V1 decimal string; none is ever summed or
 * recomputed on the client. Lot, hold, evidence and credential details are deliberately absent.
 */

/** Cohort mode: TRACKING keeps the V1 screens, MANAGED shows spendable and accounting balances. */
export type CreditEconomyMode = 'TRACKING' | 'MANAGED';

/** Funding origin of a source (`credit_funding_sources.kind`). Open: future values are possible. */
export type CreditFundingKind = 'ADMIN' | 'TEACHER' | 'LEGACY_UNKNOWN';

/** How the rights were acquired (`credit_lots.acquisition`). Open: future values are possible. */
export type CreditAcquisition = 'FREE' | 'DIRECT_PURCHASE' | 'AUCTION' | 'LEGACY_UNKNOWN';

/** Backing state of a source. Only ACTIVE backing makes its rights spendable. */
export type CreditBackingState = 'ACTIVE' | 'FROZEN' | 'REVIEW_REQUIRED' | 'RETIRED';

/** Review state of a funding source. */
export type CreditApprovalState = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED';

/** Terminal disposition of a market order; null while the delivered purchase is untouched. */
export type CreditPurchaseDisposition = 'CLOSED_UNDELIVERED' | 'WITHDRAWN_AFTER_DELIVERY';

/** `GET /economy` and `GET /funding/economy`: the cohort financial position. */
export interface CourseCreditEconomy {
  courseCohortId: string;
  /** Kept open on the wire; read it through `creditEconomyMode`. */
  mode: string;
  version: number;
  policyVersion: string;
  finances: CourseCreditFinances;
}

export interface CourseCreditFinances {
  total: string;
  institutional: string;
  teacher: string;
  assigned: string;
  market: string;
  frozen: string;
  distributable: string;
}

/** Accounting `available` and spendable `usable` are distinct on purpose. */
export interface StudentCreditPositionBalance {
  assigned: string;
  consumed: string;
  reserved: string;
  available: string;
  usable: string;
}

export interface StudentCreditAcquired {
  gross: string;
  priorConsumption: string;
  reserved: string;
  free: string;
  protectedTotal: string;
}

export interface StudentCreditRestrictions {
  frozen: string;
  purchasedFrozen: string;
  reason: string | null;
  /** Restricted rights outside reservations: never add it to `reserved`. */
  frozenUnreserved: string;
}

export interface StudentCreditReduction {
  minimumAbsolute: string;
  maximum: string;
}

/** One group of the student's rights by funding origin, acquisition and backing. */
export interface StudentCreditSourceBalance {
  funding: string;
  acquisition: string;
  backing: string;
  reason: string | null;
  restrictedAt: string | null;
  assigned: string;
  consumed: string;
  reserved: string;
  usable: string;
  frozenUnreserved: string;
}

/**
 * A delivered market purchase. `orderId` is the commercial reference used to link to Market. The
 * wire also carries `technically_eligible`; it is left untyped because this UI never decides
 * refund eligibility.
 */
export interface StudentCreditPurchase {
  orderId: string;
  delivered: string;
  withdrawn: string;
  remaining: string;
  disposition: string | null;
}

/** `GET /me` and `GET /students/{student}`. */
export interface StudentCreditPosition {
  courseCohortId: string;
  studentId: string;
  /** Added in 0.5.0; an older server omits it, so it is read through `creditEconomyMode`. */
  mode?: string;
  policyVersion: string;
  balance: StudentCreditPositionBalance;
  acquired: StudentCreditAcquired;
  restrictions: StudentCreditRestrictions;
  reduction: StudentCreditReduction;
  breakdown?: StudentCreditSourceBalance[];
  purchases?: StudentCreditPurchase[];
}

/** `GET /me/history`: up to 100 public postings, one row per posting. */
export interface CreditEconomyMovement {
  id: string;
  operation: string;
  dimension: string;
  amount: string;
  occurredAt: string;
  domain: string | null;
}

/** `GET /funding/sources` and `GET /funding/requests/me`. Never carries a credential. */
export interface CreditFundingSource {
  id: string;
  kind: string;
  responsible: string | null;
  requested: string;
  funded: string;
  approval: string;
  backing: string;
  reason: string | null;
  version: number;
}

/** `GET /funding/limits`. */
export interface CreditFundingPolicy {
  id: string;
  /** COHORT or BACKING_GROUP today; kept open on the wire. */
  kind: string;
  subject: string;
  limit: string;
  used: string;
  remaining: string;
  version: number;
}

/** `GET /economy/activation`: the MANAGED preconditions, all checked by the service. */
export interface CreditActivationDiagnosis {
  mode: string;
  version: number;
  reconciled: boolean;
  backed: boolean;
  drained: boolean;
  configured: boolean;
}

/** Durable identity of an accepted command. Acceptance is not approval nor funding. */
export interface CreditCommandResult {
  id: string;
}

/** `POST /funding/requests`: a teacher asks to back the cohort with a personal key. */
export interface CreditFundingRequestInput {
  credential: string;
  /** Exact USD, up to four decimals, as a string. */
  amountUsd: string;
  evidence: string;
}

/** `POST /funding/cancellations`: the teacher withdraws a pending request. */
export interface CreditFundingCancellationInput {
  source: string;
  evidence: string;
}

/** `POST /funding/admin-contribution`. */
export interface CreditAdminContributionInput {
  amountUsd: string;
  version: number;
  evidence: string;
}

/** `POST /funding/decisions`. */
export interface CreditFundingDecisionInput {
  source: string;
  approve: boolean;
  sourceVersion: number;
  cohortVersion: number;
  evidence: string;
}

/** `POST /funding/limits`. */
export interface CreditFundingLimitInput {
  kind: 'COHORT' | 'BACKING_GROUP';
  subject: string;
  amountUsd: string;
  version: number;
  evidence: string;
}

/** `POST /funding/backing`: freeze or reactivate a source. A credential only goes with ACTIVE. */
export interface CreditFundingBackingInput {
  source: string;
  state: 'ACTIVE' | 'FROZEN' | 'REVIEW_REQUIRED';
  credential?: string;
  sourceVersion: number;
  cohortVersion: number;
  evidence: string;
}

/** `POST /funding/substitutions`: institutional replacement of a source's backing. */
export interface CreditFundingSubstitutionInput {
  source: string;
  amountUsd: string;
  sourceVersion: number;
  cohortVersion: number;
  evidence: string;
}

/** `POST /economy/checkpoint`. */
export interface CreditCheckpointInput {
  reference: string;
}

/** `POST /economy/activation`. */
export interface CreditActivationInput {
  checkpointReference: string;
  transitionReference: string;
  compatibilityReference: string;
  reason: string;
  version: number;
}
