import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import {
  EMPTY,
  Observable,
  concat,
  defer,
  filter,
  forkJoin,
  ignoreElements,
  map,
  merge,
  of,
  switchMap,
  take,
  tap,
  timeout,
  timer,
  catchError,
} from 'rxjs';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ACCOUNTING_ENDPOINTS } from '../../../accounting/data-access/accounting-http/accounting-endpoints';
import { historyParams } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import {
  BackendAccountState,
  BackendCoinsMovement,
  BackendHistoryPage,
  BackendInventory,
  BackendInventoryItem,
  BackendLivesMovement,
  GRADE_CORRECTION_TYPES,
} from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { itemArt } from '../../../accounting/data-access/item-art';
import { readAllPages } from '../../../accounting/data-access/read-all-pages';
import {
  MotorAttemptResult,
  MotorExperienceBreakdown,
} from '../../practical-review/data-access/attempt-feedback.models';
import {
  AttemptLifeOutcomeState,
  isLifeOutcomeResultsHidden,
} from '../../data-access/attempt-life-outcome.models';
import {
  AttemptEconomicBreakdown,
  EconomicAccountNow,
  EconomicBlockStatus,
  EconomicBreakdownSource,
  EconomicItemSummary,
  lifeOutcomeStateFromBreakdown,
} from '../../data-access/attempt-economic-breakdown.models';
import {
  AttemptEconomicBreakdownService,
  LIST_ECONOMIC_BREAKDOWN_OPTIONS,
} from '../../data-access/attempt-economic-breakdown.service';
import { ITEM_RECAP_KINDS, officialScoreOf } from '../../data-access/node-feedback.service';
import {
  SETTLEMENT_READ_TIMEOUT_MS,
  SETTLEMENT_WINDOW_MS,
  pollUntil,
} from '../../data-access/settlement-polling';
import {
  ABSORB_FAILURE_EFFECT,
  AttemptItemsView,
  ConsumedItem,
  LifeOutcome,
  inferLifeOutcome,
  shieldAbsorbedFailure,
} from './attempt-summary';

/** How long the reward animation plays before the account is read again. */
export const REWARD_ANIMATION_MS = 2000;

/** How much sooner one ledger read gives up than the ask that reads both ledgers. */
const LEDGER_TIMEOUT_MARGIN_MS = 500;

/**
 * How long one ledger read may take. It runs out a little before the ask that reads both ledgers
 * ({@link SETTLEMENT_READ_TIMEOUT_MS}), so a ledger that does not answer leaves only its own part
 * unknown: the ask's timeout would drop the other ledger's answer too.
 */
export const LEDGER_READ_TIMEOUT_MS = SETTLEMENT_READ_TIMEOUT_MS - LEDGER_TIMEOUT_MARGIN_MS;

/**
 * Motor status of an attempt whose correction is done (`GET .../intentos/{attemptId}`). Motor
 * keeps the attempt in another status while it corrects it.
 */
export const MOTOR_STATUS_COMPLETED = 'COMPLETED';

/** Motor status of an attempt waiting for a professor's manual correction. */
export const MOTOR_STATUS_PENDING_MANUAL = 'PENDING_MANUAL';

/** Motor verdict of an attempt the student passed. */
export const MOTOR_VERDICT_PASSED = 'PASSED';

/** Motor verdict of an attempt the student did not pass. */
export const MOTOR_VERDICT_FAILED = 'FAILED';

/** What Motor says about the attempt: passed, failed, or nothing the screen can trust yet. */
export type AttemptVerdict = 'passed' | 'failed' | 'unknown';

/**
 * Reads Motor's verdict without guessing: an empty or unexpected value is unknown, not failed.
 * Motor's `status = FAILED` is not read here on purpose: it means the attempt was closed WITHOUT a
 * verdict (expired, cancelled, abandoned).
 * @param verdict the verdict field of the attempt in Motor
 * @returns the verdict the screen can tell the student
 */
export const verdictOf = (verdict: string | null | undefined): AttemptVerdict =>
  verdict === MOTOR_VERDICT_PASSED
    ? 'passed'
    : verdict === MOTOR_VERDICT_FAILED
      ? 'failed'
      : 'unknown';

/** Entries per page of each ledger read: the most the Accounting history endpoints accept. */
export const LEDGER_PAGE_SIZE = 100;

/**
 * Most pages read of each ledger. The reads cover only the attempt's window (`from` a little before
 * the delivery, `to` a little after Motor is done), so the attempt's entries are there whatever came
 * after; the cap keeps a busy account from firing many requests, and a ledger cut by it leaves the
 * summary unconfirmed instead of incomplete.
 */
export const LEDGER_MAX_PAGES = 5;

/**
 * How long before the delivery the ledger reads start. Motor and Accounting stamp their times
 * with their own clocks, so a small margin keeps a skew from leaving the attempt's entries out.
 */
export const LEDGER_FROM_MARGIN_MS = 2 * 60_000;

/** How the settlement reads the attempt: waiting right after a delivery, or once when reopened. */
export interface SettleOptions {
  /**
   * The page opened on an attempt delivered before. If it was delivered longer ago than
   * {@link SETTLEMENT_WINDOW_MS}, Motor and Accounting are read once, without waiting.
   */
  reopened?: boolean;
  /**
   * When the page's own service says the attempt was delivered (`AttemptResult.submittedAt`, with a
   * zone). It decides whether a reopened attempt is recent; without it Motor's zoneless time is
   * read as Buenos Aires time (see {@link deliveryInstant}).
   */
  deliveredAt?: string | null;
}

/** What Motor says about the attempt, kept for the summary of the challenge. */
export interface AttemptFacts {
  /** Position among the student's attempts; null for recovery and LLM attempts. */
  attemptNumber: number | null;
  /** When the student delivered. */
  submittedAt: string | null;
  /** How long the student took, in seconds. */
  durationSeconds: number | null;
  /** How long the attempt allowed, in seconds; null when Motor sends no time limit. */
  limitSeconds?: number | null;
  /** Cohort Motor names for the attempt, which owns its Accounting account; null when it does not say. */
  courseId: string | null;
  /**
   * N-05: the official grade on 100, rounded as the challenge says; null while Motor hides it or
   * keeps it on another scale.
   */
  officialScore?: number | null;
}

/** What the ledgers say about the lives of the attempt, next to the account change. */
export interface AttemptSettlementDetails {
  facts: AttemptFacts;
  /** What happened to the lives; an inference, see {@link inferLifeOutcome}. */
  lifeOutcome: LifeOutcome;
  /** The coins ledger could not be read, so the coins of the attempt are unknown. */
  coinsUnavailable?: boolean;
  /** Lives the student has now, from the account; the newest lives entry when it could not be read. */
  livesNow: number | null;
  /** Most lives the student can have in the course, from the account; null when it could not be read. */
  maxLives: number | null;
  coinsStatus?: EconomicBlockStatus;
  livesStatus?: EconomicBlockStatus;
  livesDelta?: number | null;
  itemsStatus?: EconomicBlockStatus;
  breakdownItems?: readonly EconomicItemSummary[];
  accountNow?: EconomicAccountNow | null;
  breakdownSource?: EconomicBreakdownSource;
  lifeOutcomeState?: AttemptLifeOutcomeState;
  legacyFallback?: boolean;
  legacyItems?: AttemptItemsView;
}

/** What the attempt changed in the student's account, from the ledgers, and the XP from Motor. */
export interface AttemptSettlementSettled extends AttemptSettlementDetails {
  kind: 'settled';
  /** Signed coins delta of the attempt's entries: positive credits, negative debits; null when unknown. */
  coins: number | null;
  /** Signed lives delta of the attempt's entries: -1 when a life was lost; null when unknown. */
  lives: number | null;
  /** Experience Motor awarded; absent while Motor does not report it. */
  xp?: number;
  /**
   * Where that experience comes from, as Motor breaks it down; absent while the score is hidden or
   * on an attempt closed before Motor kept the breakdown.
   */
  experienceBreakdown?: MotorExperienceBreakdown | null;
  /** Whether an entry is a reversal from a grade change ("Ajuste por cambio de nota"). */
  adjusted: boolean;
  /** Whether Motor's verdict is PASSED; unknown counts as not passed, for the coins. */
  passed: boolean;
  /** Motor's verdict, with "unknown" apart from "failed". */
  verdict: AttemptVerdict;
}

/** The attempt ended with no change in coins, lives or XP (items may still have applied). */
export interface AttemptSettlementNothing extends AttemptSettlementDetails {
  kind: 'nothing';
  /** Motor's verdict: it does not depend on the ledger. */
  verdict: AttemptVerdict;
  /** Experience Motor awarded (0 here); absent while Motor does not report it. */
  xp?: number;
  /**
   * Whether an entry is a reversal from a grade change: a credit and its adjustment debit can net
   * to 0, which is not "nothing to multiply". Absent counts as false.
   */
  adjusted?: boolean;
}

/** A professor corrects the attempt by hand: nothing to show yet. */
export interface AttemptSettlementPendingManual {
  kind: 'pending-manual';
}

/** Motor or Accounting did not answer in time; the facts are kept when Motor did answer. */
export interface AttemptSettlementTimeout {
  kind: 'timeout';
  facts?: AttemptFacts;
  /** Motor's verdict when it answered and only Accounting did not; absent when Motor did not. */
  verdict?: AttemptVerdict;
  /**
   * `unconfirmed`: Accounting answered that the account's ledgers do not exist (404), so waiting
   * would not help and nothing can be confirmed; or Motor reports that Accounting rejected the
   * liquidation (`accountingRejection`), so the movements will not come.
   * `unverified`: the result is final but the attempt predates lives tracking (Motor reports its
   * life outcome as `UNVERIFIED`), so no lives effect exists to report and nothing arrives by
   * waiting. Absent: the movements were only late.
   */
  reason?: 'unconfirmed' | 'unverified';
  /**
   * What is known even so, so the summary marks only the missing values. Absent when the wait
   * ended before Motor finished the correction: then nothing past the facts is known.
   */
  lifeOutcome?: LifeOutcome;
  livesNow?: number | null;
  maxLives?: number | null;
  /** Experience Motor awarded once the correction was done; absent when Motor did not say yet. */
  xp?: number;
  /** Coins the ledgers already confirmed for the attempt; absent when they are still unknown. */
  coins?: number;
  coinsStatus?: EconomicBlockStatus;
  livesStatus?: EconomicBlockStatus;
  livesDelta?: number | null;
  itemsStatus?: EconomicBlockStatus;
  breakdownItems?: readonly EconomicItemSummary[];
  accountNow?: EconomicAccountNow | null;
  breakdownSource?: EconomicBreakdownSource;
  lifeOutcomeState?: AttemptLifeOutcomeState;
  legacyFallback?: boolean;
  legacyItems?: AttemptItemsView;
}

/** The final answer of the settlement. */
export type AttemptSettlement =
  | AttemptSettlementSettled
  | AttemptSettlementNothing
  | AttemptSettlementPendingManual
  | AttemptSettlementTimeout;

/** What the settlement shows while it runs: the correction, then the movements, then the answer. */
export type AttemptSettlementStep =
  AttemptSettlement | { kind: 'correcting' } | { kind: 'settling' };

/** Movements of the attempt found in the ledgers. */
interface AttemptMovements {
  coins: number;
  lives: number;
  /** Entries of the attempt in the coins and lives ledgers. */
  count: number;
  /** Coins entries of the attempt. */
  coinEntries: number;
  adjusted: boolean;
  /** The lives entries of the attempt, newest first. */
  lifeEntries: BackendLivesMovement[];
  /** Lives after the newest lives entry, whatever caused it: the fallback when the account fails. */
  newestLivesAfter: number | null;
  /** The coins or the lives ledger failed; that part is unknown and the others still show. */
  coinsUnavailable: boolean;
  livesUnavailable: boolean;
  /** Accounting answered 404 for that ledger: asking again cannot make it appear. */
  coinsMissing: boolean;
  livesMissing: boolean;
  /** A ledger had more entries than the pages read, so the attempt's may be missing. */
  cut: boolean;
}

/** The lives of the account, read once the wait for the ledgers ended. */
interface AccountLives {
  livesNow: number | null;
  maxLives: number | null;
}

/** Bounds of the ledger reads, ISO-8601 in UTC; an undefined bound is not sent. */
interface LedgerWindow {
  from: string | undefined;
  to: string | undefined;
}

/** A ledger read that failed: `missing` when Accounting answered 404, `failed` otherwise. */
type LedgerFailure = 'missing' | 'failed';

/** What one ledger read gave: its merged page, or why it failed. */
type LedgerRead<T> = BackendHistoryPage<T> | LedgerFailure;

/** The page of a ledger read, or an empty list when it failed. */
function contentOf<T>(read: LedgerRead<T>): T[] {
  return typeof read === 'string' ? [] : read.content;
}

/**
 * Sums the ledger entries of one attempt. Matches by `sourceReferenceId`, which is the attempt
 * id, and reads the signed deltas as they are stored.
 * @param coins   the coins entries, newest first
 * @param lives   the lives entries, newest first
 * @param attemptId the attempt the entries must belong to
 * @returns the net change and whether it is a grade adjustment
 */
export function summarizeMovements(
  coins: readonly BackendCoinsMovement[],
  lives: readonly BackendLivesMovement[],
  attemptId: string,
): Pick<AttemptMovements, 'coins' | 'lives' | 'count' | 'coinEntries' | 'adjusted'> {
  const ownCoins = coins.filter(entry => entry.sourceReferenceId === attemptId);
  const ownLives = lives.filter(entry => entry.sourceReferenceId === attemptId);
  return {
    coins: ownCoins.reduce((sum, entry) => sum + entry.amount, 0),
    lives: ownLives.reduce((sum, entry) => sum + entry.quantity, 0),
    count: ownCoins.length + ownLives.length,
    coinEntries: ownCoins.length,
    adjusted:
      ownCoins.some(
        entry =>
          entry.movementType === 'COINS_REVERSAL' || GRADE_CORRECTION_TYPES.has(entry.movementType),
      ) ||
      ownLives.some(
        entry =>
          entry.movementType === 'LIFE_REVERSAL' || GRADE_CORRECTION_TYPES.has(entry.movementType),
      ),
  };
}

/**
 * What Motor says about the attempt, for the summary.
 * @param motor Motor's answer for the attempt
 * @returns the attempt number, delivery time, duration, time limit and cohort
 */
export function factsOf(motor: MotorAttemptResult): AttemptFacts {
  return {
    attemptNumber: typeof motor.attemptNumber === 'number' ? motor.attemptNumber : null,
    submittedAt: motor.submittedAt ?? null,
    durationSeconds:
      typeof motor.resolutionDurationSeconds === 'number' ? motor.resolutionDurationSeconds : null,
    limitSeconds: limitSecondsOf(motor.timeLimitMinutes),
    courseId: motor.courseId ?? null,
    // Only when Motor gives it: a hidden or not yet graded score leaves the field out.
    ...officialScoreField(motor),
  };
}

/**
 * N-05: the official grade of the attempt, as a field of its facts.
 * @param motor Motor's answer for the attempt
 * @returns `officialScore` when Motor gives one on 100, else nothing
 */
function officialScoreField(motor: MotorAttemptResult): Pick<AttemptFacts, 'officialScore'> {
  const official = officialScoreOf({ score: motor.score, maxScore: Number(motor.maxScore ?? 100) });
  return official === null ? {} : { officialScore: official };
}

/**
 * How long the attempt allowed, from the limit Motor froze on it (`time_limit_minutes`, the
 * node's override when it has one). The challenge intro is not used: it gives the version's limit
 * and ignores the node's.
 * @param minutes Motor's `time_limit_minutes`
 * @returns the seconds, or null when Motor sends no limit or one that is not positive
 */
function limitSecondsOf(minutes: number | null | undefined): number | null {
  return typeof minutes === 'number' && Number.isFinite(minutes) && minutes > 0
    ? Math.round(minutes * 60)
    : null;
}

/**
 * When the student delivered, in milliseconds, for the ledger window. Motor sends `submitted_at`
 * as a date-time without a zone in Buenos Aires local time (UTC-3; checked against the theoretical
 * service, which sends the same instant with `Z`). It is read as UTC on purpose: that instant is
 * three hours earlier than the real one, which only widens the window and never leaves the
 * attempt's entries out, whatever zone Motor runs on. Not for display: the date pipes read a
 * value without a zone as local time, which is right for students in Argentina.
 * @param submittedAt Motor's `submitted_at`
 * @returns the instant, or null when it is missing or unreadable
 */
export function submittedInstant(submittedAt: string | null | undefined): number | null {
  return instantOf(submittedAt, 'Z');
}

/** Offset of Argentina, where Motor stamps its zoneless times; the country has no daylight saving. */
const MOTOR_ZONE = '-03:00';

/** Whether a date-time carries its zone (`Z` or an offset). */
const ZONED = /(?:Z|[+-]\d{2}:?\d{2})$/i;

/**
 * A Motor date-time with its zone written out, for display: a zoneless value is Buenos Aires
 * time, and the date pipes would read it in the browser's zone instead.
 * @param value a Motor date-time, usually without a zone
 * @returns the same instant with its zone, or null when it is missing
 */
export function motorDateTime(value: string | null | undefined): string | null {
  if (!value) return null;
  return ZONED.test(value) ? value : `${value}${MOTOR_ZONE}`;
}

/**
 * When the student delivered, in milliseconds, for deciding whether the delivery is recent. Unlike
 * {@link submittedInstant}, this is the real instant: the ledger window may be wider than the
 * delivery, but "delivered moments ago" must not be off by three hours. It takes the delivery
 * time of the theoretical service (it carries `Z`) and, when that is missing, reads Motor's
 * zoneless `submitted_at` as Buenos Aires time.
 * @param deliveredAt the delivery time of the theoretical service, with a zone
 * @param motorSubmittedAt Motor's `submitted_at`, without a zone
 * @returns the instant, or null when neither can be read
 */
export function deliveryInstant(
  deliveredAt: string | null | undefined,
  motorSubmittedAt: string | null | undefined,
): number | null {
  return instantOf(deliveredAt, 'Z') ?? instantOf(motorSubmittedAt, MOTOR_ZONE);
}

/**
 * Whether a delivery happened within the settlement window, so Motor and Accounting may still be
 * writing what it leaves. An unknown delivery time counts as recent: waiting is the safe side.
 * @param delivered the instant of the delivery (see {@link deliveryInstant}), or null
 * @returns whether the delivery is recent
 */
export function isRecentDelivery(delivered: number | null): boolean {
  return delivered === null || Date.now() - delivered < SETTLEMENT_WINDOW_MS;
}

/** Parses a date-time, taking `assumedZone` for a value that carries none. */
function instantOf(value: string | null | undefined, assumedZone: string): number | null {
  if (!value) return null;
  const instant = Date.parse(ZONED.test(value) ? value : `${value}${assumedZone}`);
  return Number.isNaN(instant) ? null : instant;
}

/**
 * Lower bound of the ledger reads: a margin before the delivery, ISO-8601 in UTC (`Z`), which is
 * what the Accounting history endpoints take as `from`.
 * @param motor Motor's answer for the attempt
 * @returns the bound, or undefined when the delivery time is unknown (the newest pages are read)
 */
export function ledgerFrom(motor: MotorAttemptResult): string | undefined {
  const instant = submittedInstant(motor.submittedAt);
  return instant === null ? undefined : new Date(instant - LEDGER_FROM_MARGIN_MS).toISOString();
}

/**
 * Upper bound of the ledger reads, so the movements of later attempts do not push this one's past
 * the page cap. It starts at the latest of Motor's delivery, correction and rectification times,
 * read as Buenos Aires time (the latest reading of a zoneless time, the opposite side of
 * {@link submittedInstant}), and adds the settlement window and the clock margin: Accounting
 * writes the attempt's entries within that window after Motor is done.
 * @param motor Motor's answer for the attempt
 * @returns the bound, or undefined when none of those times is known (no upper bound is sent)
 */
export function ledgerTo(motor: MotorAttemptResult): string | undefined {
  const instants = [motor.submittedAt, motor.completedAt, motor.rectification?.rectifiedAt]
    .map(value => instantOf(value, MOTOR_ZONE))
    .filter((instant): instant is number => instant !== null);
  if (instants.length === 0) return undefined;
  const latest = Math.max(...instants);
  return new Date(latest + SETTLEMENT_WINDOW_MS + LEDGER_FROM_MARGIN_MS).toISOString();
}

/** Both bounds of the ledger reads for an attempt. */
function ledgerWindowOf(motor: MotorAttemptResult): LedgerWindow {
  return { from: ledgerFrom(motor), to: ledgerTo(motor) };
}

/** Coins Motor awarded, as a number; null while Motor hides or does not report them. */
function motorCoinsOf(motor: MotorAttemptResult): number | null {
  if (motor.coins === null || motor.coins === undefined || motor.coins === '') return null;
  const coins = Number(motor.coins);
  return Number.isFinite(coins) ? coins : null;
}

/**
 * Whether Motor reports Accounting's answer on the liquidation, applied or rejected (Motor #491).
 * Accounting names Motor as the source for "was this attempt settled" (Accounting #399).
 */
function liquidationAnswered(motor: MotorAttemptResult): boolean {
  return !!motor.accountingSettlement || !!motor.accountingRejection;
}

/**
 * Whether this Motor sends the liquidation fields, as null while Accounting has not answered. Motor
 * versions that predate them omit the keys: the wait then guesses from the ledgers alone.
 */
function reportsLiquidation(motor: MotorAttemptResult): boolean {
  return 'accountingSettlement' in motor || 'accountingRejection' in motor;
}

/**
 * Whether the ledgers cannot answer however long the wait: a 404 on the ledger the summary needs
 * (wrong course, or no account yet) or a ledger cut by the page cap. Asking again cannot heal either,
 * so the wait stops at once, also when consumed items would otherwise wait for the liquidation.
 */
function isLedgerUnrecoverable(movements: AttemptMovements, motor: MotorAttemptResult): boolean {
  if (movements.cut) return true;
  if (movements.coinsMissing && movements.livesMissing) return true;
  const motorCoins = motorCoinsOf(motor);
  if (movements.coinsMissing && motorCoins !== null && motorCoins !== 0) return true;
  const failed = verdictOf(motor.verdict) === 'failed';
  if (movements.livesMissing && failed) return true;
  return false;
}

/**
 * Whether the ledgers already hold everything the attempt leaves in them, so the wait can end.
 * Motor's newest answer ends it first when it reports Accounting's answer on the liquidation
 * (see {@link liquidationAnswered}); without it, the ledgers are read as follows. The coins are in
 * when the ledger has the attempt's entry Motor announced (none is expected when Motor awarded 0;
 * any coins or lives entry counts while Motor hides the amount). On a failed attempt the life is
 * in when the lives ledger has its entry, or when Motor (read again by its own wait) says a
 * consumed item absorbed the failure.
 * @param movements the movements read
 * @param motor     Motor's answer for the attempt when its correction ended
 * @param current   Motor's newest answer, which may name the shield the first one did not
 * @returns whether the summary is complete
 */
function isSettled(
  movements: AttemptMovements,
  motor: MotorAttemptResult,
  current: MotorAttemptResult = motor,
): boolean {
  if (liquidationAnswered(current)) return true;
  if (isLedgerUnrecoverable(movements, motor)) return true;
  const motorCoins = motorCoinsOf(motor);
  const failed = verdictOf(motor.verdict) === 'failed';
  const coinsIn =
    movements.coinsMissing ||
    (!movements.coinsUnavailable &&
      (motorCoins === null ? movements.count > 0 : motorCoins === 0 || movements.coinEntries > 0));
  const livesIn =
    !failed ||
    (!movements.livesUnavailable && movements.lifeEntries.length > 0) ||
    shieldAbsorbedFailure(current);
  return coinsIn && livesIn;
}

/** Whether a merged page holds fewer entries than the ledger has: the page cap cut it. */
function isCut(page: BackendHistoryPage<unknown>): boolean {
  return page.content.length < page.totalElements;
}

/**
 * The experience Motor reports for the attempt, as a field to spread: absent when Motor sends none
 * (it hides it with the grade, or the correction is not done), so the summary says it is not
 * confirmed instead of "no XP".
 */
function experienceOf(motor: MotorAttemptResult): { xp?: number } {
  return typeof motor.experience === 'number' ? { xp: motor.experience } : {};
}

/** The answer when the account cannot be read at all, keeping what Motor said. */
function unconfirmedOf(motor: MotorAttemptResult): AttemptSettlementTimeout {
  return {
    kind: 'timeout',
    facts: factsOf(motor),
    verdict: verdictOf(motor.verdict),
    reason: 'unconfirmed',
    ...experienceOf(motor),
  };
}

/** The timeout answer, keeping what Motor said when it did answer. */
function timeoutOf(motor: MotorAttemptResult | undefined): AttemptSettlementTimeout {
  return motor
    ? {
        kind: 'timeout',
        facts: factsOf(motor),
        verdict: verdictOf(motor.verdict),
        ...experienceOf(motor),
      }
    : { kind: 'timeout' };
}

/** Context of a settlement call: the screen explains a delay itself, so no global toast. */
function quietContext(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

/**
 * Reads what an attempt changed in the student's account once it is corrected, and what Motor says
 * about it. It asks Motor for the attempt until its correction is done, then Accounting for the
 * coins and lives movements that carry the attempt's id. It never fails: a late or failed answer
 * becomes `timeout`, and the screen keeps showing the grade meanwhile. The items of the attempt are
 * not read here: the page takes them from Motor's summary (`NodeFeedbackService.settledSummary`).
 */
@Injectable({ providedIn: 'root' })
export class AttemptSettlementService {
  private readonly http = inject(HttpGenericService);
  private readonly accounting = inject(AccountingService);
  private readonly economicBreakdown = inject(AttemptEconomicBreakdownService);

  /**
   * Emits the steps of the settlement: `correcting` while Motor corrects, `settling` once the
   * correction is done and the movements are awaited, then one final answer. After a `settled`
   * answer the student's account is read again, once the animation has played. A reopened attempt
   * delivered longer ago than the window is read once instead: its movements are written already.
   * @param courseId    the cohort the page was opened with, which owns the Accounting account;
   *                    null falls back to the cohort Motor names for the attempt (`course_id`)
   * @param challengeId the challenge of the attempt, part of the Motor path
   * @param attemptId   the attempt to settle
   * @param options     whether the page reopened an attempt delivered before
   * @returns the steps, ending with the final answer
   */
  settle(
    courseId: string | null,
    challengeId: string,
    attemptId: string,
    options: SettleOptions = {},
  ): Observable<AttemptSettlementStep> {
    if (!options.reopened) return this.awaitSettlement(courseId, challengeId, attemptId);
    return concat(
      of<AttemptSettlementStep>({ kind: 'correcting' }),
      this.readAttempt(challengeId, attemptId).pipe(
        timeout(SETTLEMENT_READ_TIMEOUT_MS),
        catchError(() => of(undefined)),
        switchMap((result): Observable<AttemptSettlementStep> => {
          // Delivered moments ago (the student reloaded the page): the movements may still come.
          if (isRecentDelivery(deliveryInstant(options.deliveredAt, result?.submittedAt))) {
            if (result?.status === MOTOR_STATUS_PENDING_MANUAL) {
              return of({ kind: 'pending-manual' });
            }
            if (result?.status === MOTOR_STATUS_COMPLETED) {
              return concat(
                of<AttemptSettlementStep>({ kind: 'settling' }),
                this.settleMovements(courseId, challengeId, attemptId, result),
              );
            }
            return this.awaitSettlement(courseId, challengeId, attemptId).pipe(
              // The wait starts with its own `correcting`, already shown.
              filter(step => step.kind !== 'correcting'),
            );
          }
          if (result?.status === MOTOR_STATUS_PENDING_MANUAL) return of({ kind: 'pending-manual' });
          if (result?.status !== MOTOR_STATUS_COMPLETED) return of(timeoutOf(result));
          const cohort = courseId ?? result.courseId;
          return concat(
            of<AttemptSettlementStep>({ kind: 'settling' }),
            this.settleFromBreakdown(cohort, challengeId, attemptId, result, true),
          );
        }),
      ),
    );
  }

  /** Waits for the correction and then for the movements, asking again while they are missing. */
  private awaitSettlement(
    courseId: string | null,
    challengeId: string,
    attemptId: string,
  ): Observable<AttemptSettlementStep> {
    const correction$ = pollUntil(
      this.readAttempt(challengeId, attemptId),
      result =>
        result.status === MOTOR_STATUS_COMPLETED || result.status === MOTOR_STATUS_PENDING_MANUAL,
    );
    return concat(
      of<AttemptSettlementStep>({ kind: 'correcting' }),
      correction$.pipe(
        switchMap((result): Observable<AttemptSettlementStep> => {
          if (result?.status === MOTOR_STATUS_PENDING_MANUAL) {
            return of({ kind: 'pending-manual' });
          }
          if (result?.status !== MOTOR_STATUS_COMPLETED) {
            return of(timeoutOf(undefined));
          }
          return concat(
            of<AttemptSettlementStep>({ kind: 'settling' }),
            this.settleMovements(courseId, challengeId, attemptId, result),
          );
        }),
      ),
    );
  }

  /** Waits for the attempt's movements and turns them into the final answer. */
  private settleMovements(
    courseId: string | null,
    challengeId: string,
    attemptId: string,
    motor: MotorAttemptResult,
  ): Observable<AttemptSettlement> {
    const cohort = courseId ?? motor.courseId;
    return this.settleFromBreakdown(cohort, challengeId, attemptId, motor, false).pipe(
      switchMap(outcome => {
        // Only a real change reloads the global HUD account, after the animation has played.
        return outcome.kind === 'settled'
          ? concat(
              of<AttemptSettlement>(outcome),
              timer(REWARD_ANIMATION_MS).pipe(
                tap(() => this.accounting.userAccounting.reload()),
                ignoreElements(),
              ),
            )
          : of(outcome);
      }),
    );
  }

  /**
   * Resolves settlement from Motor's `/economic-breakdown` endpoint.
   * Falls back to {@link settleFromLegacyLedgers} ONLY when Motor returns `source = DISABLED` or 404.
   * `UNAVAILABLE` / `MISMATCH` and transport errors return the unconfirmed state, never legacy inference.
   */
  private settleFromBreakdown(
    cohort: string | null,
    challengeId: string,
    attemptId: string,
    motor: MotorAttemptResult,
    singleRead: boolean,
  ): Observable<AttemptSettlement> {
    const expectedRevision = motor.rectification?.resultRevision ?? motor.resultRevision ?? null;
    const options = singleRead
      ? { ...LIST_ECONOMIC_BREAKDOWN_OPTIONS, expectedRevision }
      : { expectedRevision };

    return this.economicBreakdown.resolve(attemptId, options).pipe(
      switchMap((state): Observable<AttemptSettlement> => {
        const isDisabled = state.kind === 'parsed' && state.breakdown.source === 'DISABLED';
        const isNotFound = state.kind === 'unavailable' && state.reason === 'not-found';
        if (isDisabled || isNotFound) {
          // Rollout fallback while Motor economic-breakdown flag is off; remove once flag is on everywhere.
          return this.settleFromLegacyLedgers(
            cohort,
            challengeId,
            attemptId,
            motor,
            singleRead,
          ).pipe(map(step => ({ ...step, legacyFallback: true })));
        }
        if (state.kind === 'parsed') {
          return of(this.settlementFromBreakdown(state.breakdown, motor));
        }
        if (state.kind === 'timeout') {
          if (state.lastBreakdown) {
            // The wait also ends on coins or items still pending: lives already confirmed in the
            // last answer stay confirmed, and hidden exam results stay RESULTS_HIDDEN instead of
            // falling back to a retryable unconfirmed-lives timeout.
            const lives = this.lifeOutcomeOfBreakdown(state.lastBreakdown, motor);
            return of({
              ...this.settlementFromBreakdown(state.lastBreakdown, motor),
              lifeOutcomeState:
                lives.kind === 'confirmed' || isLifeOutcomeResultsHidden(lives)
                  ? lives
                  : { kind: 'timeout', retryable: state.retryable },
            });
          }
          return of({
            ...unconfirmedOf(motor),
            lifeOutcomeState: { kind: 'timeout', retryable: state.retryable },
          });
        }
        if (state.kind === 'rejected') {
          return of({
            ...unconfirmedOf(motor),
            lifeOutcomeState: {
              kind: 'rejected',
              reason: state.reason,
              retryable: state.retryable,
            },
          });
        }
        if (state.kind === 'stale-revision') {
          return of({
            ...unconfirmedOf(motor),
            lifeOutcomeState: {
              kind: 'stale-revision',
              attemptId: state.attemptId,
              expectedRevision: state.expectedRevision,
              actualRevision: state.actualRevision,
              retryable: state.retryable,
            },
          });
        }
        if (state.kind === 'unavailable') {
          return of({
            ...unconfirmedOf(motor),
            lifeOutcomeState: {
              kind: 'unavailable',
              reason: state.reason,
              retryable: state.retryable,
            },
          });
        }
        return of({
          ...unconfirmedOf(motor),
          lifeOutcomeState: {
            kind: 'error',
            statusCode: state.statusCode,
            retryable: state.retryable,
          },
        });
      }),
    );
  }

  private lifeOutcomeOfBreakdown(
    breakdown: AttemptEconomicBreakdown,
    motor: MotorAttemptResult,
  ): AttemptLifeOutcomeState {
    const raw = lifeOutcomeStateFromBreakdown(breakdown);
    const resultsHidden =
      breakdown.source === 'PENDING_CLOSURE' &&
      motor.status === MOTOR_STATUS_COMPLETED &&
      motor.score === null &&
      motor.verdict === null;
    return resultsHidden && raw.kind === 'pending'
      ? { ...raw, pendingReason: 'RESULTS_HIDDEN' }
      : raw;
  }

  /** Builds {@link AttemptSettlement} directly from Motor's economic breakdown without ledger calls. */
  private settlementFromBreakdown(
    breakdown: AttemptEconomicBreakdown,
    motor: MotorAttemptResult,
  ): AttemptSettlement {
    const facts = factsOf(motor);
    const verdict = verdictOf(motor.verdict);
    const xp = typeof motor.experience === 'number' ? motor.experience : undefined;

    if (breakdown.source === 'UNAVAILABLE' || breakdown.source === 'MISMATCH') {
      return {
        ...unconfirmedOf(motor),
        lifeOutcomeState: lifeOutcomeStateFromBreakdown(breakdown),
      };
    }

    const lifeOutcomeState = this.lifeOutcomeOfBreakdown(breakdown, motor);

    const livesStatus = breakdown.lives?.status ?? 'PENDING';
    const coinsStatus = breakdown.coins?.status ?? 'PENDING';
    const itemsStatus = breakdown.items?.status ?? 'PENDING';

    const netLifeDelta =
      livesStatus === 'CONFIRMED' ? (breakdown.lives?.netLifeDelta ?? null) : null;
    const breakdownItems =
      itemsStatus === 'CONFIRMED' ? (breakdown.items?.summary ?? []) : undefined;

    let lifeOutcome: LifeOutcome = 'unknown';
    if (livesStatus === 'CONFIRMED' && netLifeDelta !== null) {
      const shielded =
        verdict === 'failed' &&
        netLifeDelta >= 0 &&
        (Boolean(
          breakdownItems?.some(
            item => item.itemEffect === ABSORB_FAILURE_EFFECT && item.netChargesSpent > 0,
          ),
        ) ||
          shieldAbsorbedFailure(motor));
      lifeOutcome = netLifeDelta < 0 ? 'lost' : shielded ? 'shielded' : 'unchanged';
    }

    const coins = coinsStatus === 'CONFIRMED' ? (breakdown.coins?.netAmount ?? null) : null;
    const accountNow = breakdown.accountNow;
    const livesNow = accountNow?.currentLives ?? null;
    const maxLives = accountNow?.maxLives ?? null;

    if (
      breakdown.source === 'PENDING_CLOSURE' ||
      livesStatus === 'PENDING' ||
      coinsStatus === 'PENDING' ||
      itemsStatus === 'PENDING'
    ) {
      return {
        kind: 'timeout',
        facts,
        verdict,
        lifeOutcome,
        livesNow,
        maxLives,
        ...experienceOf(motor),
        ...(coins !== null ? { coins } : {}),
        coinsStatus,
        livesStatus,
        livesDelta: netLifeDelta,
        itemsStatus,
        ...(breakdownItems !== undefined ? { breakdownItems } : {}),
        accountNow,
        breakdownSource: breakdown.source,
        lifeOutcomeState,
      };
    }

    const changed =
      (coins !== null && coins !== 0) ||
      (netLifeDelta !== null && netLifeDelta !== 0) ||
      (xp ?? 0) > 0 ||
      (breakdownItems?.length ?? 0) > 0;

    if (!changed && coinsStatus === 'CONFIRMED' && livesStatus === 'CONFIRMED') {
      return {
        kind: 'nothing',
        verdict,
        ...experienceOf(motor),
        adjusted: breakdown.reversed === true || breakdown.settlementStatus === 'RECTIFIED',
        facts,
        lifeOutcome,
        coinsUnavailable: false,
        livesNow,
        maxLives,
        coinsStatus,
        livesStatus,
        livesDelta: netLifeDelta,
        itemsStatus,
        breakdownItems: breakdownItems ?? [],
        accountNow,
        breakdownSource: breakdown.source,
        lifeOutcomeState,
      };
    }

    return {
      kind: 'settled',
      coins,
      lives: netLifeDelta,
      xp,
      experienceBreakdown: motor.experienceBreakdown,
      adjusted: breakdown.reversed === true || breakdown.settlementStatus === 'RECTIFIED',
      passed: verdict === 'passed',
      verdict,
      facts,
      lifeOutcome,
      coinsUnavailable: coinsStatus === 'UNKNOWN',
      livesNow,
      maxLives,
      coinsStatus,
      livesStatus,
      livesDelta: netLifeDelta,
      itemsStatus,
      ...(breakdownItems !== undefined ? { breakdownItems } : {}),
      accountNow,
      breakdownSource: breakdown.source,
      lifeOutcomeState,
    };
  }

  /**
   * Rollout fallback while Motor's `economic-breakdown` flag is off (`source = DISABLED` or 404);
   * remove this function once the flag is enabled everywhere.
   */
  private settleFromLegacyLedgers(
    cohort: string | null,
    challengeId: string,
    attemptId: string,
    motor: MotorAttemptResult,
    singleRead: boolean,
  ): Observable<AttemptSettlement> {
    // Without a cohort there is no account to read: say it cannot be confirmed instead of guessing one.
    if (!cohort) return of(unconfirmedOf(motor));
    if (singleRead) {
      // Each ledger gives up on its own (`readLedger`), so a slow one never drops the other.
      return this.readLedgers(cohort, attemptId, ledgerWindowOf(motor)).pipe(
        catchError(() => of(undefined)),
        // Motor was just read, so its answer already names the shield if there was one.
        switchMap(movements => this.withAccount(cohort, movements, motor, attemptId, motor)),
      );
    }
    return defer(() => {
      // Motor's newest answer. Motor names the consumed shield and Accounting's answer on the
      // liquidation only once Accounting settles, so a wait of its own reads Motor again: on a
      // failed attempt, and on any attempt when this Motor sends the liquidation fields. It runs
      // beside the ledgers' wait and ends with it: a slow or failing Motor never fails a ledger ask.
      let current = motor;
      const awaitsShield = verdictOf(motor.verdict) === 'failed' && !shieldAbsorbedFailure(motor);
      const awaitsLiquidation = reportsLiquidation(motor) && !liquidationAnswered(motor);
      const motor$ =
        awaitsShield || awaitsLiquidation
          ? pollUntil<MotorAttemptResult>(
              this.readAttempt(challengeId, attemptId).pipe(
                tap((read: MotorAttemptResult | undefined) => {
                  if (read) current = read;
                }),
              ),
              // Each read updates `current`, so the shield reaches the ledgers' wait as soon as Motor
              // names it; the poll itself goes on to the liquidation when this Motor reports one.
              read =>
                liquidationAnswered(read) || (!awaitsLiquidation && shieldAbsorbedFailure(read)),
            ).pipe(ignoreElements())
          : EMPTY;
      // The ledgers can be complete before Accounting spends the items (a shield, a boost with
      // nothing to multiply): the inventory read at the end would still show their old charges.
      // While this Motor reports the liquidation, the items wait for its answer too.
      const itemsSettled = (): boolean =>
        (current.consumedItemIds?.length ?? 0) === 0 ||
        !reportsLiquidation(current) ||
        liquidationAnswered(current);
      const ledgers$ = pollUntil(
        this.readLedgers(cohort, attemptId, ledgerWindowOf(motor)),
        movements =>
          isLedgerUnrecoverable(movements, motor) ||
          (isSettled(movements, motor, current) && itemsSettled()),
      );
      return merge(motor$, ledgers$).pipe(
        take(1),
        // The account is read once, when the wait is over: its lives are the ones to show.
        switchMap(movements => this.withAccount(cohort, movements, motor, attemptId, current)),
      );
    });
  }

  /** Reads the account and inventory once, then turns the movements read last into the final answer. */
  private withAccount(
    courseId: string,
    movements: AttemptMovements | undefined,
    motor: MotorAttemptResult,
    attemptId: string,
    current: MotorAttemptResult,
  ): Observable<AttemptSettlement> {
    const hasReservedItems = (current.reservedItems?.length ?? 0) > 0;
    return forkJoin({
      account: this.readAccount(courseId),
      inventory: hasReservedItems ? this.readInventory(courseId) : of(null),
    }).pipe(
      map(({ account, inventory }) =>
        this.outcomeOf(movements, motor, attemptId, current, account, inventory),
      ),
    );
  }

  /**
   * The final answer for the movements read last; `undefined` movements mean every ask failed.
   * @param motor     Motor's answer when its correction ended
   * @param current   Motor's newest answer, for the shield
   * @param account   the lives of the account, or null when it could not be read
   * @param inventory the student's inventory, or null when it was not read or failed
   */
  private outcomeOf(
    movements: AttemptMovements | undefined,
    motor: MotorAttemptResult,
    attemptId: string,
    current: MotorAttemptResult,
    account: AccountLives | null,
    inventory: readonly BackendInventoryItem[] | null,
  ): AttemptSettlement {
    const facts = factsOf(motor);
    const verdict = verdictOf(motor.verdict);
    const xp = typeof motor.experience === 'number' ? motor.experience : undefined;
    // Without the lives ledger a lost life cannot be seen: only Motor's shield is still known.
    const lifeOutcome = inferLifeOutcome(
      verdict,
      movements?.lifeEntries ?? [],
      shieldAbsorbedFailure(current),
      attemptId,
    );
    // The account is the truth: lives regenerate without leaving an entry, so the newest entry read
    // could be stale. It is only the fallback.
    const livesNow = account?.livesNow ?? movements?.newestLivesAfter ?? null;
    const maxLives = account?.maxLives ?? null;
    const consumedIds = new Set(current.consumedItemIds ?? []);
    // A shield Motor lists on a passed attempt kept its charge: Accounting never spent it.
    const spent = (item: { itemInstanceId: string; itemEffect?: string | null }): boolean =>
      consumedIds.has(item.itemInstanceId) &&
      (item.itemEffect !== ABSORB_FAILURE_EFFECT || current.verdict !== MOTOR_VERDICT_PASSED);
    const drawn = (item: { itemInstanceId: string; itemEffect?: string | null }): ConsumedItem => {
      const owned = inventory?.find(entry => entry.itemInstanceId === item.itemInstanceId);
      const effect = item.itemEffect ?? '';
      return {
        id: item.itemInstanceId,
        effect,
        name: owned?.itemName ?? null,
        art: owned
          ? itemArt(owned.itemType, owned.maxCharges, {
              shape: owned.iconShape,
              variant: owned.iconVariant,
            })
          : { kind: ITEM_RECAP_KINDS[effect] ?? 'chest', tier: 1 },
        remainingUses: owned?.remainingUses ?? (inventory !== null && spent(item) ? 0 : null),
        maxCharges: owned?.maxCharges ?? null,
      };
    };
    const reserved = current.reservedItems;
    // Only an explicit list from Motor says which items were used (an empty one: none). Without
    // `reservedItems` the items are unknown, not none, so the summary must not say the student
    // entered without items.
    const legacyItems: AttemptItemsView | undefined = reserved
      ? {
          consumed: reserved.filter(spent).map(drawn),
          kept: reserved.filter(item => !spent(item)).map(drawn),
          pending: false,
        }
      : undefined;
    // A timeout still carries what is known, so the summary marks only what is missing. Motor hides
    // the experience with the grade (null): that is not "no XP", so it stays absent, unconfirmed.
    const timedOut = (reason?: 'unconfirmed'): AttemptSettlementTimeout => ({
      kind: 'timeout',
      facts,
      verdict,
      ...(reason ? { reason } : {}),
      lifeOutcome,
      livesNow,
      maxLives,
      legacyItems,
      ...experienceOf(motor),
    });
    // Accounting rejected the liquidation: its movements will not come, so nothing can be confirmed.
    // A confirmation wins over a rejection: then the ledgers hold the attempt's movements.
    if (current.accountingRejection && !current.accountingSettlement) {
      return timedOut('unconfirmed');
    }
    if (!movements) return timedOut();
    // Neither the coins nor the lives could be read: a 404 will not change, a failure may be late.
    if (movements.coinsUnavailable && movements.livesUnavailable) {
      return timedOut(movements.coinsMissing || movements.livesMissing ? 'unconfirmed' : undefined);
    }
    // A ledger cut by the page cap may hide the attempt's entries: nothing can be confirmed.
    if (movements.cut) return timedOut();
    const motorCoins = motorCoinsOf(motor);
    // The coins Motor announced are not in the ledger yet: showing 0 would be false.
    if (
      !movements.coinsUnavailable &&
      motorCoins !== null &&
      motorCoins !== 0 &&
      movements.coinEntries === 0
    ) {
      return timedOut();
    }
    // Experience alone is a change too: Motor reports it even when there are no coins or lives to move.
    const changed = movements.coins !== 0 || movements.lives !== 0 || (xp ?? 0) > 0;
    // An empty ledger on a passed or undecided attempt whose coins Motor hides is not an answer:
    // the window ended before Accounting recorded anything, so it stays unconfirmed. A failed one
    // shows its summary, with the life unknown when the ledger has no trace of it.
    if (
      !changed &&
      !movements.coinsUnavailable &&
      movements.count === 0 &&
      motorCoins === null &&
      verdict !== 'failed'
    ) {
      return timedOut();
    }
    const details: AttemptSettlementDetails = {
      facts,
      lifeOutcome,
      coinsUnavailable: movements.coinsUnavailable,
      livesNow,
      maxLives,
      legacyItems,
    };
    if (!changed) {
      return {
        kind: 'nothing',
        verdict,
        ...experienceOf(motor),
        adjusted: movements.adjusted,
        ...details,
      };
    }
    return {
      kind: 'settled',
      coins: movements.coins,
      lives: movements.lives,
      xp,
      experienceBreakdown: motor.experienceBreakdown,
      adjusted: movements.adjusted,
      passed: verdict === 'passed',
      verdict,
      ...details,
    };
  }

  /** One read of the attempt in Motor; `undefined` when the request failed. */
  private readAttempt(
    challengeId: string,
    attemptId: string,
  ): Observable<MotorAttemptResult | undefined> {
    const path =
      `/engine-challenge/challenges/${encodeURIComponent(challengeId)}` +
      `/intentos/${encodeURIComponent(attemptId)}`;
    return defer(() => this.http.get<MotorAttemptResult>(path, { context: quietContext() })).pipe(
      catchError(() => of(undefined)),
    );
  }

  /**
   * One read of the coins and lives movements of the attempt's window. Each request fails on its
   * own, and gives up on its own when it does not answer: a failure or a hang only leaves its part
   * unknown and never cancels the other (a plain `forkJoin` would drop the sibling on the first
   * error, and the ask's timeout would drop both). Motor and the account are not read here, so a
   * slow one never fails a ledger ask.
   * @param window bounds of the reads (see {@link ledgerFrom} and {@link ledgerTo})
   */
  private readLedgers(
    courseId: string,
    attemptId: string,
    window: LedgerWindow,
  ): Observable<AttemptMovements> {
    // Deferred like `readAttempt`: each ask of the wait builds its own requests, so a retry is a new
    // read and not a replay of the first one.
    return defer(() =>
      forkJoin({
        coins: this.readLedger<BackendCoinsMovement>(
          ACCOUNTING_ENDPOINTS.myCoinsMovements(courseId),
          courseId,
          window,
        ),
        lives: this.readLedger<BackendLivesMovement>(
          ACCOUNTING_ENDPOINTS.myLivesMovements(courseId),
          courseId,
          window,
        ),
      }).pipe(
        map(({ coins, lives }): AttemptMovements => {
          const coinRows = contentOf(coins);
          const lifeRows = contentOf(lives);
          const base = summarizeMovements(coinRows, lifeRows, attemptId);
          return {
            ...base,
            lifeEntries: lifeRows.filter(entry => entry.sourceReferenceId === attemptId),
            newestLivesAfter: lifeRows[0]?.livesAfter ?? null,
            coinsUnavailable: typeof coins === 'string',
            livesUnavailable: typeof lives === 'string',
            coinsMissing: coins === 'missing',
            livesMissing: lives === 'missing',
            cut: [coins, lives].some(read => typeof read !== 'string' && isCut(read)),
          };
        }),
      ),
    );
  }

  /** One read of the lives of the account; null when it failed or did not answer in time. */
  private readAccount(courseId: string): Observable<AccountLives | null> {
    return defer(() =>
      this.http.get<BackendAccountState>(ACCOUNTING_ENDPOINTS.myAccount(courseId), {
        context: quietContext(),
      }),
    ).pipe(
      timeout(SETTLEMENT_READ_TIMEOUT_MS),
      map((account): AccountLives => ({
        livesNow: account?.currentLives ?? null,
        maxLives: account?.maxLives ?? null,
      })),
      catchError(() => of(null)),
    );
  }

  /** One read of the student's inventory; null when it failed or did not answer in time. */
  private readInventory(courseId: string): Observable<readonly BackendInventoryItem[] | null> {
    return defer(() =>
      this.http.get<BackendInventory>(ACCOUNTING_ENDPOINTS.myItems(courseId), {
        context: quietContext(),
      }),
    ).pipe(
      timeout(SETTLEMENT_READ_TIMEOUT_MS),
      map(inventory => inventory?.items ?? []),
      catchError(() => of(null)),
    );
  }

  /**
   * Every page of one ledger inside the window, at most {@link LEDGER_MAX_PAGES}, merged into one
   * page whose `totalElements` still tells when the cap cut it. A failure answers why instead of
   * failing: `missing` for a 404 (the course has no such account), `failed` for anything else,
   * including no answer within {@link LEDGER_READ_TIMEOUT_MS}.
   */
  private readLedger<T extends { id: string }>(
    url: string,
    courseId: string,
    { from, to }: LedgerWindow,
  ): Observable<LedgerRead<T>> {
    return readAllPages<BackendHistoryPage<T>>(
      page =>
        this.http.get<BackendHistoryPage<T>>(url, {
          params: historyParams({ courseId, page, size: LEDGER_PAGE_SIZE, from, to }),
          context: quietContext(),
        }),
      row => row.id,
      first => first.totalPages,
      (first, content) => ({ ...first, content }),
      LEDGER_MAX_PAGES,
    ).pipe(
      timeout(LEDGER_READ_TIMEOUT_MS),
      catchError((error: unknown) =>
        of<LedgerFailure>(httpStatusOf(error) === 404 ? 'missing' : 'failed'),
      ),
    );
  }
}
