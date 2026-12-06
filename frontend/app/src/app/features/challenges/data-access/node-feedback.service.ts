import { HttpContext, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { catchError, defer, map, of, switchMap, type Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { I18nPort } from '../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { pollUntil } from './settlement-polling';

/** Newest own attempts read to find whether Accounting settled the one just finished. */
/**
 * The engine's largest page of own attempts (`MAX_OWN_ATTEMPTS_PAGE_SIZE`), newest first. The
 * attempt looked for is the one just delivered, so it is on this page unless the student opened
 * more than this many attempts since.
 */
const SETTLEMENT_ATTEMPTS_PAGE = 48;

/** Result of the latest counted attempt returned by the challenge engine. */
export interface NodeCountedAttempt {
  state: string;
  countedAttemptId: string | null;
  countedScore: number | null;
  /** Top of the scale the counted score is on (`max_score`); 100 for an engine that does not send it. */
  maxScore?: number | null;
  verdict: string | null;
  attemptsLeft: number | null;
  /** ISO instant when hidden results become visible (`results_visible_at`); set only for `RESULTS_HIDDEN`. */
  resultsVisibleAt?: string | null;
}

/** One correction finding; wire keys are converted to camelCase by the shared interceptor. */
export interface AttemptFeedbackItem {
  severity: string;
  message: string;
  code: string | null;
  file: string | null;
  line: number | null;
}

/** Correction summary returned by the challenge engine. */
export interface AttemptFeedbackSummary {
  feedbackState: string;
  summaryItems: AttemptFeedbackItem[];
  /** Grading and item-consumption result included by Motor in summary responses. */
  result?: AttemptFeedbackResult | null;
  /**
   * Set by the front, never by Motor: the wait ended before Accounting settled the attempt, so a
   * reserved item outside the consumed list may still be spent. The recap shows it as pending.
   */
  itemsPending?: boolean;
}

export interface AttemptFeedbackResult {
  /** `PASSED` or `FAILED` once graded. */
  verdict?: string | null;
  /**
   * The official grade, on 100 and already rounded the way the challenge says; null while the
   * correction is pending or the score is hidden.
   */
  score?: number | null;
  /** Top of the scale `score` is on; 100 when Motor does not send it. */
  maxScore?: number | null;
  reservedItems?:
    readonly { itemInstanceId: string; itemEffect: string; multiplier?: number | null }[] | null;
  consumedItemIds?: readonly string[] | null;
  experience?: number | null;
  coins?: number | string | null;
  totalCoinsAwarded?: number | string | null;
  experienceBreakdown?: {
    modifiers?:
      | readonly {
          type: string;
          effect?: string;
          multiplier?: number;
          bonusXp?: number;
        }[]
      | null;
  } | null;
}

/**
 * The official grade of an attempt, as Motor keeps it (rounded as the challenge says), on 100.
 * Only a score on 100 is taken: on another scale the front could not compare it with its own.
 * @param result the result in Motor's summary
 * @returns the grade on 100, or null when Motor has none to give
 */
export function officialScoreOf(result: AttemptFeedbackResult | null | undefined): number | null {
  const score = result?.score;
  if (typeof score !== 'number' || !Number.isFinite(score)) return null;
  const top = result?.maxScore;
  return top == null || top === 100 ? score : null;
}

/**
 * The grade the header shows (N-05): Motor's official one only while it is the rounding of ours.
 * Our grade changes by rectification (an accepted appeal, an integrity annulment) before Motor
 * hears of it; a difference of a whole point or more means Motor's is stale, so ours stays.
 * @param official Motor's grade on 100, null when it has none
 * @param own the attempt's own grade on 100, null when it has none
 * @returns the grade on 100 to show, null when neither has one
 */
export function shownGradeOf(
  official: number | null | undefined,
  own: number | null | undefined,
): number | null {
  if (official === null || official === undefined) return own ?? null;
  if (own === null || own === undefined) return official;
  return Math.abs(official - own) < 1 ? official : own;
}

/** The fields of `GET /engine-challenge/attempts/me` read to tell a delivered or settled attempt. */
interface OwnAttemptsPage {
  content: readonly {
    detail: {
      attemptId: string;
      status?: string;
      accountingSettlement?: unknown;
      accountingRejection?: unknown;
    };
  }[];
}

/** Statuses of an attempt still open: nothing was delivered yet. */
const OPEN_ATTEMPT_STATUSES: ReadonlySet<string> = new Set(['PROVISIONING', 'STARTED']);

/**
 * Whether the summary already tells the fate of every reserved item: there is none, or each one
 * is in the consumed list. A reserved item outside it may still be waiting for Accounting.
 */
export function itemOutcomeKnown(summary: AttemptFeedbackSummary): boolean {
  const result = summary.result;
  const consumed = new Set(result?.consumedItemIds ?? []);
  return (result?.reservedItems ?? []).every(item => consumed.has(item.itemInstanceId));
}

/** One challenge item in the recap, with its authoritative consumption and remaining-charge state. */
export interface AttemptItemRecapItem {
  id: string;
  effect: string;
  kind: 'shield' | 'xp-boost' | 'coins-boost' | 'chest';
  used: boolean;
  /** Accounting had not settled the attempt yet: whether the item was spent is still unknown. */
  pending: boolean;
  remainingUses: number | null;
  maxCharges: number | null;
  bonusXp: number | null;
  /** The name of the item in the catalog, the one the entry dialog shows; null when the inventory does not say. */
  name: string | null;
  /**
   * A boost that went in but had nothing to multiply: the attempt earned no coins (or no XP), so
   * the recap does not say the boost added to them. Absent when the gain is unknown.
   */
  noGain?: boolean;
}

/** The icon of each item effect; an effect without its own icon shows a chest. */
export const ITEM_RECAP_KINDS: Readonly<Record<string, AttemptItemRecapItem['kind']>> = {
  ABSORB_FAILURE: 'shield',
  BOOST_XP: 'xp-boost',
  BOOST_COINS: 'coins-boost',
};

/**
 * Navigation state the roadmap sets when it opens the practical review of an attempt whose item
 * recap it already played, so the review does not play it again.
 */
export const ITEM_RECAP_SEEN_STATE = 'itemRecapSeen';

/** The charges an item has left, as the student's inventory reads them. */
export interface ItemCharges {
  itemInstanceId: string;
  remainingUses?: number | null;
  maxCharges?: number | null;
  /** The catalog name of the item, when the inventory gives it. */
  itemName?: string | null;
}

/**
 * The recap of the items an attempt entered with: whether each was used, or is still pending, and
 * the charges it has left.
 * @param summary   the attempt's summary, from {@link NodeFeedbackService.settledSummary}
 * @param inventory the student's items, or `null` while they are not read: a used item missing
 *   from a read inventory has no charges left
 */
export function itemRecapItems(
  summary: AttemptFeedbackSummary | null | undefined,
  inventory: readonly ItemCharges[] | null,
): AttemptItemRecapItem[] {
  const result = summary?.result;
  if (!result) return [];
  const consumed = result.consumedItemIds ?? [];
  const xpBonus =
    result.experienceBreakdown?.modifiers?.find(modifier => modifier.type === 'ITEM_XP_BOOST')
      ?.bonusXp ?? null;
  return (result.reservedItems ?? []).map(item => {
    const used = itemWasUsed(result, item);
    const pending = !!summary.itemsPending && !consumed.includes(item.itemInstanceId);
    const charges = inventory?.find(entry => entry.itemInstanceId === item.itemInstanceId);
    return {
      id: item.itemInstanceId,
      effect: item.itemEffect,
      kind: ITEM_RECAP_KINDS[item.itemEffect] ?? 'chest',
      used,
      pending,
      remainingUses: pending
        ? null
        : (charges?.remainingUses ?? (used && inventory !== null ? 0 : null)),
      maxCharges: charges?.maxCharges ?? null,
      bonusXp: item.itemEffect === 'BOOST_XP' ? xpBonus : null,
      name: charges?.itemName ?? null,
    };
  });
}

/**
 * Whether a reserved item was spent in the attempt. A shield only absorbs a failure: Motor lists
 * it among the consumed items of a passed attempt too, while Accounting keeps its charge, so a
 * passed attempt never spent it.
 */
export function itemWasUsed(
  result: AttemptFeedbackResult,
  item: { itemInstanceId: string; itemEffect: string },
): boolean {
  if (!(result.consumedItemIds ?? []).includes(item.itemInstanceId)) return false;
  return item.itemEffect !== 'ABSORB_FAILURE' || result.verdict !== 'PASSED';
}

@Injectable({ providedIn: 'root' })
export class NodeFeedbackService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  countedAttempt(
    courseId: string,
    nodeId: string,
    challengeId: string,
    options?: { quiet?: boolean },
  ): Observable<NodeCountedAttempt> {
    const context = options?.quiet ? new HttpContext().set(SKIP_ERROR_TOAST, true) : undefined;
    return this.http.get<NodeCountedAttempt>(
      `/engine-challenge/courses/${encodeURIComponent(courseId)}/students/me/nodes/${encodeURIComponent(nodeId)}/challenges/${encodeURIComponent(challengeId)}/counted-attempt`,
      context ? { context } : undefined,
    );
  }

  /** @param options `quiet` skips the global toast, for a screen that shows the failure itself. */
  summary(attemptId: string, options?: { quiet?: boolean }): Observable<AttemptFeedbackSummary> {
    const headers = new HttpHeaders({ 'Accept-Language': this.i18n.lang() });
    return this.http.get<AttemptFeedbackSummary>(
      `/engine-challenge/attempts/${encodeURIComponent(attemptId)}/summary`,
      {
        headers,
        ...(options?.quiet ? { context: new HttpContext().set(SKIP_ERROR_TOAST, true) } : {}),
      },
    );
  }

  /**
   * The official grade of an attempt (N-05): the one Motor keeps, rounded as the challenge says.
   * Quiet and never failing: without it the screen keeps the grade it already had.
   * @param attemptId the attempt
   * @returns the grade on 100, or null when Motor could not give it
   */
  officialScore(attemptId: string): Observable<number | null> {
    return this.summary(attemptId, { quiet: true }).pipe(
      map(summary => officialScoreOf(summary.result)),
      catchError(() => of(null)),
    );
  }

  /**
   * The summary of an attempt just finished, once its items are settled. Motor closes the attempt
   * first and records which reserved items were spent only when Accounting settles it, a few
   * seconds later: read before that, a spent shield looks unused. So while a reserved item is not
   * in the consumed list, this waits for the attempt's settlement (or the end of the window) and
   * reads the summary again. When the window ends unsettled and an item is still unaccounted for,
   * the summary comes with `itemsPending`. Quiet: the screen handles a failure itself.
   */
  settledSummary(attemptId: string): Observable<AttemptFeedbackSummary> {
    return this.summary(attemptId, { quiet: true }).pipe(
      switchMap(summary =>
        itemOutcomeKnown(summary)
          ? of(summary)
          : pollUntil(this.accountingSettled(attemptId), settled => settled).pipe(
              switchMap(settled =>
                this.summary(attemptId, { quiet: true }).pipe(
                  map(next =>
                    settled === true || itemOutcomeKnown(next)
                      ? next
                      : { ...next, itemsPending: true },
                  ),
                ),
              ),
            ),
      ),
    );
  }

  /**
   * Whether the student delivered the attempt: it is among their newest ones and no longer open.
   * Quiet, and false when it cannot be told: entering a practical and leaving it untouched must
   * not open the result of an older attempt.
   */
  attemptDelivered(attemptId: string): Observable<boolean> {
    return this.ownAttempt(attemptId).pipe(
      map(detail => !!detail?.status && !OPEN_ATTEMPT_STATUSES.has(detail.status)),
      catchError(() => of(false)),
    );
  }

  /** One read of whether Accounting settled (or rejected) the attempt; `undefined` on failure. */
  private accountingSettled(attemptId: string): Observable<boolean | undefined> {
    return this.ownAttempt(attemptId).pipe(
      map(detail => !!detail && (!!detail.accountingSettlement || !!detail.accountingRejection)),
      catchError(() => of(undefined)),
    );
  }

  /** The attempt among the student's newest ones, quietly; `undefined` when it is not there. */
  private ownAttempt(
    attemptId: string,
  ): Observable<OwnAttemptsPage['content'][number]['detail'] | undefined> {
    return defer(() =>
      this.http.get<OwnAttemptsPage>(
        `/engine-challenge/attempts/me?page=0&size=${SETTLEMENT_ATTEMPTS_PAGE}`,
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      ),
    ).pipe(map(page => page.content.find(entry => entry.detail.attemptId === attemptId)?.detail));
  }
}
