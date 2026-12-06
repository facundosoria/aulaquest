import { computed, inject, signal, type Signal, type WritableSignal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

import { combineLatest, map } from 'rxjs';

import { todayDateValue } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  creditRangeIsValid,
  hasCreditValue,
} from '../../../shared/ai-credits/data-access/ai-credit-format';
import { domainLabel } from '../../admin/slices/17-ai-consumption/data-access/ai-domain-labels';
import { formatUsd } from '../../admin/slices/17-ai-consumption/data-access/decimal-usd';
import { CohortContextFacade } from './cohort-context.facade';
import type {
  CourseCreditGroup,
  CourseCreditQuery,
  CreditGranularity,
  CourseCreditCosts,
  ProfessorCreditStudent,
} from './course-ai-credit.models';
import { foldText } from '../../../core/utils/fold-text';

/**
 * Milliseconds between the silent reads of the credit pages (`pollEvery`: no button, no message),
 * like the coin balance of the market: a top-up or a use of the tutor shows up by itself.
 */
export const COURSE_CREDITS_POLL_MS = 15_000;

/**
 * Orders two decimal strings as the backend sent them, digit by digit, without turning money into
 * a number. A balance can be negative (debt). Returns a negative, zero or positive value like a
 * comparator.
 */
export function compareCreditDecimal(a: string, b: string): number {
  const aNegative = a.startsWith('-') && /[1-9]/.test(a);
  const bNegative = b.startsWith('-') && /[1-9]/.test(b);
  if (aNegative !== bNegative) return aNegative ? -1 : 1;
  const magnitude = compareDecimalMagnitude(a.replace(/^[-+]/, ''), b.replace(/^[-+]/, ''));
  return aNegative ? -magnitude : magnitude;
}

/** Orders two unsigned decimal strings digit by digit. */
function compareDecimalMagnitude(a: string, b: string): number {
  const [aInt = '', aFrac = ''] = a.split('.');
  const [bInt = '', bFrac = ''] = b.split('.');
  const left = aInt.replace(/^0+(?=\d)/, '');
  const right = bInt.replace(/^0+(?=\d)/, '');
  if (left.length !== right.length) return left.length - right.length;
  if (left !== right) return left < right ? -1 : 1;
  const size = Math.max(aFrac.length, bFrac.length);
  const leftFrac = aFrac.padEnd(size, '0');
  const rightFrac = bFrac.padEnd(size, '0');
  return leftFrac === rightFrac ? 0 : leftFrac < rightFrac ? -1 : 1;
}

/** Known cost of a group: the reported total, or its known subtotal when the total is unknown. */
export function knownCourseCreditCost(costs: CourseCreditCosts): string {
  return costs.costUsd ?? costs.knownCostUsd;
}

/** Features with recorded use, most expensive first by the backend's own cost figures. */
export function courseCreditDomainsByCost(domains: CourseCreditGroup[]): CourseCreditGroup[] {
  return domains
    .filter(domain => domain.totals.usage.recordedAttempts > 0)
    .sort((a, b) =>
      compareCreditDecimal(
        knownCourseCreditCost(b.totals.costs),
        knownCourseCreditCost(a.totals.costs),
      ),
    );
}

export interface CourseCreditContext {
  readonly cohortId: Signal<string | null>;
  readonly studentId: Signal<string | null>;
  readonly aiEnabled: Signal<boolean>;
  readonly query: Signal<CourseCreditQuery | undefined>;
  /** Since, as typed; it starts empty. */
  readonly from: WritableSignal<string>;
  /** Until, as typed; it starts on today, which still asks for the whole history. */
  readonly to: WritableSignal<string>;
  /** Only one of the two days typed: a range that can neither be applied nor cleared yet. */
  readonly halfRange: Signal<boolean>;
  readonly range: WritableSignal<{ from?: string; to?: string }>;
  readonly rangeError: WritableSignal<boolean>;
  readonly granularity: WritableSignal<CreditGranularity>;
  readonly canWrite: Signal<boolean>;
  applyRange(): boolean;
  clearRange(): void;
  setGranularity(value: string): void;
}

/** Route/session-scoped read query shared by the two professor containers. */
export function createCourseCreditContext(): CourseCreditContext {
  const route = inject(ActivatedRoute);
  const facade = inject(CohortContextFacade);
  const session = inject(TokenStoreService);
  const params = toSignal(
    combineLatest(route.pathFromRoot.map(part => part.paramMap)).pipe(
      map(maps => ({
        cohortId: maps.map(p => p.get('cohortId')).find(Boolean) ?? null,
        studentId: maps.map(p => p.get('studentId')).find(Boolean) ?? null,
      })),
    ),
    {
      initialValue: {
        cohortId:
          route.pathFromRoot.map(p => p.snapshot.paramMap.get('cohortId')).find(Boolean) ?? null,
        studentId: route.snapshot.paramMap.get('studentId'),
      },
    },
  );
  /** The day Until opens on, fixed for the life of the page like the rest of its range. */
  const today = todayDateValue();
  const from = signal('');
  const to = signal(today);
  /**
   * The days as typed. No Since and Until still on today, as the fields open, is the whole history
   * up to now, so it asks for no range at all, the same as two empty days.
   */
  const typed = computed(() =>
    !from() && to() === today ? { from: '', to: '' } : { from: from(), to: to() },
  );
  const halfRange = computed(() => !typed().from !== !typed().to);
  const range = signal<{ from?: string; to?: string }>({});
  const rangeError = signal(false);
  const granularity = signal<CreditGranularity>('day');
  const cohortId = computed(() => params().cohortId);
  const studentId = computed(() => params().studentId);
  const aiEnabled = computed(
    () => facade.cohort()?.id === cohortId() && facade.cohort()?.aiEnabled === true,
  );
  const query = computed<CourseCreditQuery | undefined>(() => {
    const subjectId = session.userId();
    const id = cohortId();
    return id && subjectId && aiEnabled() && !facade.isStudent()
      ? { subjectId, cohortId: id, ...range(), granularity: granularity() }
      : undefined;
  });
  return {
    cohortId,
    studentId,
    aiEnabled,
    query,
    from,
    to,
    halfRange,
    range,
    rangeError,
    granularity,
    canWrite: facade.canWrite,
    applyRange(): boolean {
      const days = typed();
      const valid = creditRangeIsValid(days.from, days.to);
      rangeError.set(!valid);
      if (valid) range.set(days.from && days.to ? { from: days.from, to: days.to } : {});
      return valid;
    },
    clearRange(): void {
      from.set('');
      to.set(today);
      rangeError.set(false);
      range.set({});
    },
    setGranularity(value: string): void {
      if (value === 'day' || value === 'week' || value === 'month') granularity.set(value);
    },
  };
}
export function canRetryCourseCredits(error: unknown): boolean {
  return ![401, 403].includes(httpStatusOf(error) ?? 0);
}

/** A failed HTTP read that can be retried automatically on the next poll. */
export function isTransientCourseCreditsFailure(error: unknown): boolean {
  const status = httpStatusOf(error);
  return status !== null && (status === 0 || status === 408 || status >= 500);
}

/**
 * Field-by-field equality of two flat credit queries. Unlike comparing serialized text, it does not
 * depend on key order, and a missing key equals one set to `undefined`.
 */
export function sameCreditQuery<T extends object>(a: T | undefined, b: T | undefined): boolean {
  if (a === b) return true;
  if (!a || !b) return false;
  const keys = new Set([...Object.keys(a), ...Object.keys(b)]) as Set<keyof T>;
  return [...keys].every(key => a[key] === b[key]);
}
/**
 * USD written exactly like the AI consumption screens (`formatUsd`): every significant decimal of
 * the server's string, never rounded, so a small nonzero cost never reads as zero.
 */
export function courseCreditUsd(value: string | null, i18n: I18nPort): string {
  return value === null ? i18n.t('aiCredits.unknown') : formatUsd(value, i18n.locale());
}
/** One name per feature across the AI screens: the AI consumption labels (unknown keys as code). */
export function courseCreditDomain(domain: string | null, i18n: I18nPort): string {
  return domainLabel(domain ?? '', i18n);
}

/** A known subtotal must never be presented as the complete model cost. */
export function courseCreditCost(costs: CourseCreditCosts, i18n: I18nPort): string {
  return costs.costUsd === null
    ? i18n.t('courseAiCredits.physical.incomplete', {
        value: courseCreditUsd(costs.knownCostUsd, i18n),
      })
    : courseCreditUsd(costs.costUsd, i18n);
}

/**
 * Availability statuses that need attention. They only exist in a course that limits by credits
 * (ENFORCE): an account there opens itself on the student's first AI use, from their credits or an
 * initial allocation of the course pool, so "not initialized" does not block; a pool that cannot
 * open it, or no credits left, does.
 */
const BLOCKING_STATUSES: ReadonlySet<string> = new Set([
  'PENDING_COURSE_POOL',
  'INSUFFICIENT_BUDGET',
]);

/**
 * Only a state the professor should know about. A block comes first, because it is what stops the
 * student; then spending over the allocation; then the account that opens on first use. A course
 * without limits never initializes accounts, so an account there reads "not initialized" even with
 * credits: that says nothing and is not shown.
 */
export function courseCreditStudentAlert(student: ProfessorCreditStudent, i18n: I18nPort): string {
  const status = student.availability.status;
  if (BLOCKING_STATUSES.has(status)) return i18n.t('aiCredits.availability.status.' + status);
  if (hasCreditValue(student.balance.debt.exactCredits))
    return i18n.t('courseAiCredits.students.status.overspent');
  return status === 'INITIALIZATION_REQUIRED'
    ? i18n.t('aiCredits.availability.status.' + status)
    : '';
}

/** Accent-insensitive name matching shared by professor student lists. */
export function searchableCreditName(value: string): string {
  return foldText(value);
}
