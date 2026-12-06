/**
 * Manual coin adjustments of the whole organization, for the audit screen of the ADMIN
 * (tpi-accounting#477). One entry per student: an adjustment to 30 students is 30 entries that
 * share the `grantId`, and each one is voided on its own.
 */
import { PAGE_SIZE } from '../../../../../core/pagination';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import {
  accountingErrorCode,
  type CoinGrantPolicy,
} from '../../../../accounting/data-access/coin-adjustment';

/** Rows per page of the tab, the dense-table default. */
export const COIN_GRANTS_AUDIT_PAGE_SIZE: number = PAGE_SIZE.dense;

export type CoinGrantEntryOperation = 'CREDIT' | 'DEBIT';

/** One ledger entry of a manual adjustment, as Accounting answers it (read in camelCase). */
export interface CoinGrantEntryDto {
  ledgerEntryId: string;
  grantId: string;
  courseId: string;
  studentId: string;
  operation: CoinGrantEntryOperation;
  /** Signed: positive when it credits, negative when it debits. */
  amount: number;
  /** Code of the concept, e.g. `CLASS_PARTICIPATION`. */
  concept: string;
  /** What the student read: the label of the concept. */
  conceptLabel: string | null;
  /** Text written with "Otro motivo"; null with any other concept. */
  reason: string | null;
  /** Person who made the adjustment. */
  requestedBy: string;
  /** `PROFESSOR` or `ADMIN`. */
  requestedByRole: string | null;
  createdDatetime: string;
  /** Voided entries stay: a compensating entry undoes them and they are marked. */
  voided: boolean;
  voidedDatetime: string | null;
  voidedBy: string | null;
  /** The compensating entry (`COINS_REVERSAL`) that voided it; null while in force. */
  voidEntryId: string | null;
}

/** Page of `GET /accounting/coin-grants/entries`, as every Accounting page. */
export interface CoinGrantEntriesPage {
  content: CoinGrantEntryDto[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Filters of the tab; an empty one does not filter. */
export interface CoinGrantsAuditQuery {
  courseId: string;
  requestedBy: string;
  studentId: string;
  /** ISO-8601 with zone, inclusive; empty for no lower bound. */
  from: string;
  /** ISO-8601 with zone, exclusive; empty for no upper bound. */
  to: string;
  page: number;
  pageSize: number;
}

/**
 * A day and time of the period filter (`yyyy-MM-ddTHH:mm`, local) as Accounting takes it: an
 * instant with its zone. Empty stays empty.
 */
export function toZonedInstant(local: string): string {
  if (!local) return '';
  const instant = new Date(local);
  return Number.isNaN(instant.getTime()) ? '' : instant.toISOString();
}

/** `GET /accounting/coin-grants/policy`: the policy of a cohort, plus whether the ADMIN may void. */
export interface CoinGrantOrganizationPolicy extends CoinGrantPolicy {
  canVoid: boolean;
}

/** Longest reason of a void Accounting keeps: the description of a ledger entry. */
export const MAX_COIN_GRANT_VOID_REASON = 100;

/** Body of `POST .../coin-grants/entries/{ledgerEntryId}/void` (sent in camelCase). */
export interface CoinGrantVoidRequest {
  /** Same id on a retry: Accounting answers the first result and writes nothing. */
  voidId: string;
  /** Optional; without it the entry reads "Anulación de un ajuste manual". */
  reason?: string;
}

/**
 * Why a void failed, as the suffix of `admin.backoffice.audit.coinGrants.void.errors.<kind>`.
 * Read by `code`, then by status; never by the message of the backend.
 */
export type CoinGrantVoidFailure =
  | 'alreadyVoided'
  | 'idConflict'
  | 'insufficientBalance'
  | 'balanceOverflow'
  | 'notAuthor'
  | 'notFound'
  | 'archived'
  | 'inactive'
  | 'forbidden'
  | 'session'
  | 'retry';

const VOID_FAILURE_BY_CODE: Readonly<Record<string, CoinGrantVoidFailure>> = {
  ACCOUNTING_COIN_GRANT_ALREADY_VOIDED: 'alreadyVoided',
  ACCOUNTING_COIN_GRANT_VOID_ID_CONFLICT: 'idConflict',
  ACCOUNTING_COIN_GRANT_VOID_INSUFFICIENT_BALANCE: 'insufficientBalance',
  ACCOUNTING_COIN_GRANT_VOID_BALANCE_OVERFLOW: 'balanceOverflow',
  ACCOUNTING_COIN_GRANT_VOID_NOT_AUTHOR: 'notAuthor',
  ACCOUNTING_COIN_GRANT_ENTRY_NOT_FOUND: 'notFound',
  ACCOUNTING_COIN_GRANT_COHORT_ARCHIVED: 'archived',
  ACCOUNTING_ACCOUNT_INACTIVE: 'inactive',
};

export function toCoinGrantVoidFailure(error: unknown): CoinGrantVoidFailure {
  const code = accountingErrorCode(error);
  const known = code ? VOID_FAILURE_BY_CODE[code] : undefined;
  if (known) return known;
  const status = httpStatusOf(error);
  if (status === 401) return 'session';
  if (status === 403) return 'forbidden';
  if (status === 404) return 'notFound';
  return 'retry';
}

/** The list no longer matches the ledger: it is read again so the entry shows how it is now. */
export function voidFailureNeedsReload(failure: CoinGrantVoidFailure): boolean {
  return failure === 'alreadyVoided' || failure === 'notFound';
}
