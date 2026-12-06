import { LiveAnnouncer } from '@angular/cdk/a11y';
import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  DestroyRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { Subscription } from 'rxjs';

import {
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import { auctionView } from '../../data-access/auction-bid-rules';
import { auctionStage } from '../../data-access/auction-stage';
import { parseMarketDateTime } from '../../data-access/offer-publication';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import {
  isBidAttemptInProgressError,
  isStudentExcludedError,
} from '../../data-access/market-api-error';
import {
  AuctionBidRequest,
  AuctionBidWithdrawalResponse,
  AuctionOwnBidResponse,
  StudentAuctionDetail,
} from '../../data-access/course-auctions-student.models';
import { CourseAuctionsStudentService } from '../../data-access/course-auctions-student.service';
import {
  auctionDetailPollInterval,
  auctionIsSettled,
} from '../../data-access/auction-live-refresh';
import { AuctionStatus } from '../../data-access/auction-manage.models';
import { FlashValue, createMarketChangeFlash } from '../../data-access/market-change-flash';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { injectStudentMarketLink } from '../../data-access/student-market-link';
import { resolveAuctionBenefit } from '../../data-access/market-benefit';
import { MarketBenefitComponent } from '../../ui/market-benefit/market-benefit.component';
import { AuctionBidPanelComponent } from '../../ui/auction-bid-panel/auction-bid-panel.component';
import {
  AuctionRankingComponent,
  AuctionResult,
} from '../../ui/auction-ranking/auction-ranking.component';
import { AuctionRulesComponent } from '../../ui/auction-rules/auction-rules.component';
import { AuctionTimeComponent } from '../../ui/auction-time/auction-time.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';

const KEY = 'marketplace.studentAuctions.';

/** Auction identifiers are UUIDs (tpi-market contract); non-UUID route segments are never valid. */
const AUCTION_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Own bid statuses that count as the student taking part in the auction. */
const PARTICIPATING_STATUSES: ReadonlySet<string> = new Set([
  'ACTIVE',
  'OUTBID',
  'WINNING',
  'HOLD_REQUESTED',
]);

const CONFIRMED_STATUSES: ReadonlySet<string> = new Set(['ACTIVE', 'OUTBID', 'WINNING']);

/** Initial delay before the first status poll of a pending auction bid. */
export const BID_INITIAL_POLL_DELAY_MS = 800;

/**
 * Growing delays (ms) for polling getOwnBid when a bid is PENDING.
 * Total polling window spans ~30s (800ms initial + 29s across 9 retries).
 */
export const BID_POLL_DELAYS: readonly number[] = [
  1000, 1000, 2000, 2000, 3000, 5000, 5000, 5000, 5000,
];

/** Toast detail of a successful withdrawal: by the auction's re-bid rule, then by the refund. */
const WITHDRAW_SUCCESS_DETAIL_KEYS = {
  final: { done: 'withdrawSuccessDetail', refundPending: 'withdrawSuccessRefundPendingDetail' },
  rebid: {
    done: 'withdrawSuccessRebidDetail',
    refundPending: 'withdrawSuccessRebidRefundPendingDetail',
  },
} as const;

/**
 * One auction of the course as an enrolled student sees it, open or closed: its rules, the clock,
 * the ranking of bids and the panel to bid or raise the bid. The auction comes from its detail
 * route, the ranking from its own route and the own bid from its own query. The ranking is a
 * nicety: if it cannot be read the screen shows what the student has, without a message. A closed
 * auction tells the student's result (won, or coins released). Bidding keeps the hold validation:
 * a pending bid is followed until Accounting confirms or rejects the hold.
 */
@Component({
  selector: 'app-auction-detail-student-page',
  host: { 'data-market-viewport': '' },
  imports: [
    AuctionBidPanelComponent,
    AuctionRankingComponent,
    AuctionRulesComponent,
    AuctionTimeComponent,
    ErrorStateComponent,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
    MarketBenefitComponent,
    MarketHeaderComponent,
    PageComponent,
    TPipe,
  ],
  template: `
    <app-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
    />

    <app-page
      [title]="pageTitle()"
      [titleLevel]="2"
      titleHidden
      [backLink]="listLink()"
      [backLabel]="'marketplace.studentAuctions.detail.back' | t"
    >
      <div class="detail-page" [attr.aria-busy]="auctionResource.isLoading()">
        @if (auctionResource.isLoading() && !auctionResource.hasValue()) {
          <div class="loading" aria-hidden="true">
            <generic-skeleton variant="card" />
            <generic-skeleton variant="card" />
          </div>
        } @else if (notFound()) {
          <generic-empty-state
            [title]="'marketplace.studentAuctions.detail.notFoundTitle' | t"
            [description]="'marketplace.studentAuctions.detail.notFoundDescription' | t"
          />
        } @else if (auctionResource.error()) {
          <app-error-state
            [title]="'marketplace.studentAuctions.loadFailedTitle' | t"
            [description]="'marketplace.studentAuctions.loadFailedDescription' | t"
            [retryLabel]="'marketplace.studentAuctions.retry' | t"
            (retry)="retry()"
          />
        } @else if (auction(); as a) {
          @if (outcome(); as o) {
            <generic-callout
              [tone]="o.tone"
              [live]="false"
              [title]="'marketplace.studentAuctions.detail.result.title' | t"
            >
              {{ 'marketplace.studentAuctions.detail.result.' + o.key | t: { amount: o.amount } }}
            </generic-callout>
          }

          <div class="detail" [attr.data-stage]="stage().stage">
            <div class="main-col">
              <generic-card class="info-card" padding="md" customTopAccentColor="var(--sem)">
                @if (benefit(); as b) {
                  <div class="benefit-header">
                    <app-market-benefit [benefit]="b" layout="detail" [use3d]="true" />
                  </div>
                }
                <app-auction-rules [auction]="a" />
              </generic-card>

              <generic-card class="ranking-card" padding="md">
                <app-auction-ranking
                  [auction]="a"
                  [now]="now()"
                  [myBid]="ownBidSummary()"
                  [ranking]="ranking()"
                  [flash]="flash()"
                  [result]="result()"
                />
              </generic-card>
            </div>

            <div class="side-col">
              <generic-card class="clock-card" padding="md" customTopAccentColor="var(--sem)">
                <app-auction-time
                  variant="clock"
                  [auction]="a"
                  [now]="now()"
                  [attr.data-flash]="flash().has('status') ? 'true' : null"
                >
                  <p class="span">{{ spanText() }}</p>
                </app-auction-time>
              </generic-card>

              <generic-card class="bid-card" padding="md">
                <app-auction-bid-panel
                  [auction]="a"
                  [now]="now()"
                  [myBid]="myBidAmount()"
                  [balance]="balance()"
                  [isSubmitting]="submitting()"
                  [isExcluded]="isExcluded()"
                  [isRefundPending]="rebidBlockedUntilRefund()"
                  [flash]="flash()"
                  (bid)="placeBid($event)"
                  (withdraw)="requestWithdraw()"
                />
              </generic-card>
            </div>
          </div>

          @if (confirmWithdrawOpen()) {
            <generic-confirm-modal
              [open]="confirmWithdrawOpen()"
              [title]="'marketplace.studentAuctions.withdrawConfirm.title' | t"
              [message]="withdrawConfirmMessageKey() | t"
              [confirmLabel]="'marketplace.studentAuctions.withdrawConfirm.confirm' | t"
              [cancelLabel]="'common.actions.cancel' | t"
              [destructive]="true"
              [confirmDisabled]="submitting()"
              (confirmed)="confirmWithdraw()"
              (cancelled)="confirmWithdrawOpen.set(false)"
            />
          }
        } @else {
          <generic-empty-state
            [title]="'marketplace.studentAuctions.detail.notFoundTitle' | t"
            [description]="'marketplace.studentAuctions.detail.notFoundDescription' | t"
          />
        }
      </div>
    </app-page>
  `,
  styleUrl: './auction-detail-student-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionDetailStudentPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);
  private readonly headerData = inject(MarketHeaderDataService);
  private readonly auctionService = inject(CourseAuctionsStudentService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly marketLink = injectStudentMarketLink();
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  readonly courseId = input.required<string>();
  readonly auctionId = input.required<string>();

  readonly courseName = this.context.courseName(() => this.courseId());
  readonly showInventory = this.context.canSeeOwnInventory;

  protected readonly isValidAuctionId = computed(() =>
    AUCTION_ID_PATTERN.test(this.auctionId().trim()),
  );

  protected readonly auctionResource = this.auctionService.detail(
    () => (this.isValidAuctionId() ? this.courseId() : ''),
    () => (this.isValidAuctionId() ? this.auctionId() : ''),
  );
  private readonly rankingResource = this.auctionService.ranking(
    () => (this.isValidAuctionId() ? this.courseId() : ''),
    () => (this.isValidAuctionId() ? this.auctionId() : ''),
  );

  protected readonly listLink = computed(() => this.marketLink(this.courseId(), 'auctions'));

  protected readonly auction = computed<StudentAuctionDetail | undefined>(() =>
    valueOr(this.auctionResource, undefined),
  );

  /** The auction does not exist, has an invalid identifier, or the student has no access to it. */
  protected readonly notFound = computed(() => {
    if (!this.isValidAuctionId()) return true;
    const error = this.auctionResource.error();
    return error ? httpStatusOf(error) === 404 : false;
  });

  /** The ranking of the server; `undefined` while it loads and when it failed (no message). */
  protected readonly ranking = computed(() =>
    this.rankingResource.error() ? undefined : valueOr(this.rankingResource, undefined),
  );

  protected readonly benefit = computed(() => {
    this.i18n.lang();
    const lot = this.auction()?.lot;
    return lot ? resolveAuctionBenefit(this.i18n, lot) : null;
  });

  protected readonly lotName = computed(() => {
    const lot = this.auction()?.lot;
    return lot?.name ?? lot?.templateId ?? '';
  });

  protected readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.lotName() || this.i18n.t(KEY + 'title');
  });

  /** The single clock of the page: the countdown ticks from it, once a second. */
  protected readonly now = signal(Date.now());

  protected readonly stage = computed(() => {
    const a = this.auction();
    return a ? auctionStage(a, this.now()) : { stage: 'green' as const, pct: 0 };
  });

  /** Coins available in the course, or `null` while the wallet loads or is unavailable (never 0). */
  protected readonly balance = computed(
    () => this.headerData.walletOf(this.courseId())?.available ?? null,
  );

  /** The student's own bid: `undefined` while it loads, `null` when there is none. */
  protected readonly ownBid = signal<AuctionOwnBidResponse | null | undefined>(undefined);

  protected readonly myBidAmount = computed(() => {
    const bid = this.ownBid();
    return bid && PARTICIPATING_STATUSES.has(bid.status) ? bid.amount : undefined;
  });

  protected readonly ownBidSummary = computed(() => {
    const bid = this.ownBid();
    return bid && PARTICIPATING_STATUSES.has(bid.status)
      ? { amount: bid.amount, createdAt: bid.createdAt }
      : null;
  });

  /** How a closed auction went for the student: only a win or a released hold tell it. */
  protected readonly outcome = computed(() => {
    if (this.stage().stage !== 'closed') return null;
    const bid = this.ownBid();
    const amount = bid ? formatCoinAmount(this.i18n, bid.amount) : '';
    if (bid?.status === 'WINNING') return { tone: 'success' as const, key: 'WINNING', amount };
    if (bid?.status === 'RELEASED') return { tone: 'info' as const, key: 'RELEASED', amount };
    return null;
  });

  /** The result the ranking banner tells once closed, from the final status of the own bid. */
  protected readonly result = computed((): AuctionResult | null => {
    const key = this.outcome()?.key;
    if (key === 'WINNING') return 'WON';
    return key === 'RELEASED' ? 'LOST' : null;
  });

  /** "Abrió el … · cierra el …", with the dates in the regional pattern. */
  protected readonly spanText = computed(() => {
    this.i18n.lang();
    const a = this.auction();
    if (!a?.endsAt) return '';
    // tpi-market sends zoneless UTC: hand the formatter an instant, not the raw text.
    const end = this.regionalFormat.dateTime(parseMarketDateTime(a.endsAt));
    if (this.stage().stage === 'closed') {
      // tpi-market keeps the planned end on an auction the professor closed early, and sends no
      // actual close time: before that end, say it closed early instead of a date in the future.
      // Once the planned end passes this falls back to "Cerró el <planned end>", which is only
      // exact when the auction ran to its end; the real time needs a `closed_at` from tpi-market.
      // A cancelled auction did not close: it says so, with no date.
      if (a.status === 'CANCELLED') return this.i18n.t(KEY + 'detail.cancelled');
      const plannedEnd = parseMarketDateTime(a.endsAt)?.getTime() ?? 0;
      // Settling (EVALUATING_WINNER…), deserted and CLOSED all come from a close.
      const key = plannedEnd > this.now() ? 'detail.closedEarly' : 'detail.closedOn';
      return this.i18n.t(KEY + key, { end });
    }
    return a.startsAt
      ? this.i18n.t(KEY + 'detail.opensCloses', {
          start: this.regionalFormat.dateTime(parseMarketDateTime(a.startsAt)),
          end,
        })
      : this.i18n.t(KEY + 'detail.closesOn', { end });
  });

  /** The auction on screen lets a student who withdrew bid again (blind auctions only). */
  protected readonly allowsRebid = computed(
    () => this.auction()?.allowRebidAfterWithdrawal === true,
  );

  /** Warns that the withdrawal is final, or that the student can bid again once coins return. */
  protected readonly withdrawConfirmMessageKey = computed(
    () => KEY + (this.allowsRebid() ? 'withdrawConfirm.messageRebid' : 'withdrawConfirm.message'),
  );

  protected readonly submitting = signal(false);
  protected readonly isExcluded = signal(false);
  protected readonly confirmWithdrawOpen = signal(false);
  /**
   * The student withdrew in a re-bid auction and the coins are not back yet: tpi-market would
   * refuse a new bid (409 attempt in progress) until the hold is released, so the panel waits.
   */
  protected readonly rebidBlockedUntilRefund = signal(false);
  /** Coins of the withdrawn bid that must come back before the student can bid again. */
  private refundAmount = 0;
  /**
   * Coins the wallet must show available for the refund to be done: the available coins when the
   * hold started plus `refundAmount`. `null` until a wallet value is known.
   */
  private refundTarget: number | null = null;
  private idempotencyKey: string | null = null;
  private pollTimer: ReturnType<typeof setTimeout> | null = null;
  private pollSub: Subscription | null = null;
  private ownBidSub: Subscription | null = null;
  private isDestroyed = false;
  private readonly announcer = inject(LiveAnnouncer);
  /**
   * The reads in flight were started by the poll, not by the student: what they change is someone
   * else's doing and flashes. The student's own bid, withdrawal or retry clears it.
   */
  private backgroundRead = false;

  private readonly auctionScope = (): string => `${this.courseId()}/${this.auctionId()}`;

  private readonly detailFlash = createMarketChangeFlash<string>({
    scope: this.auctionScope,
    fromBackground: () => this.backgroundRead,
    snapshot: () => {
      const auction = this.auction();
      return auction
        ? new Map<string, FlashValue>([
            ['leader', auction.bestBid],
            ['status', auction.status],
          ])
        : null;
    },
  });

  /** A missing detail can recover; only a known private phase or ranking hides standings. */
  private readonly rankSource = computed(() => {
    const auction = this.auction();
    if (auction && auctionView(auction, this.now()) !== 'VISIBLE') return 'private';
    const ranking = this.ranking();
    if (!ranking) return 'fallback';
    return ranking.mode === 'VISIBLE' && ranking.totalBidders !== null ? 'ranking' : 'private';
  });

  /** Compare a reported position only with another position from the same source. */
  private readonly standing = computed(() => {
    const auction = this.auction();
    if (!auction || this.rankSource() === 'private') return null;
    const ranking = this.ranking();
    if (ranking) {
      const top = ranking.entries[0];
      return {
        place: ranking.myPosition,
        total: ranking.totalBidders,
        leader: top?.position === 1 ? top.amount : null,
        top: top ? `${top.displayName ?? ''}:${top.amount}` : null,
      };
    }
    const mine = this.myBidAmount();
    if (auction.bestBid == null || mine === undefined) return null;
    return {
      place: mine >= auction.bestBid ? 1 : ('outbid' as const),
      total: null,
      leader: auction.bestBid,
      top: null,
    };
  });

  private readonly rankFlash = createMarketChangeFlash<string>({
    scope: () => `${this.auctionScope()}/${this.rankSource()}`,
    fromBackground: () => this.backgroundRead,
    snapshot: () => {
      const standing = this.standing();
      if (!standing) return null;
      return new Map<string, FlashValue>([
        ['standing', `${standing.place}/${standing.total}`],
        ['top', standing.top],
        ['place', standing.place],
      ]);
    },
    changed: (keys, previous) => {
      if (keys.includes('place')) this.announcePlace(previous.get('place') === 1);
    },
  });

  protected readonly flash = computed(
    () => new Set([...this.detailFlash.active(), ...this.rankFlash.active()]),
  );

  private readonly pollIntervalMs = computed(() => {
    const a = this.auction();
    return auctionDetailPollInterval(a?.status, a?.endsAt, this.now());
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    this.destroyRef.onDestroy(() => {
      this.isDestroyed = true;
      clearInterval(timer);
      this.clearPollTimer();
      this.ownBidSub?.unsubscribe();
    });

    // Other students bid and the professor may close or cancel the auction while it is on screen:
    // the auction, its ranking and the own bid (outbid or not) are read again in the background.
    // While in a closing/settlement status it polls faster (1500 ms), otherwise 5000 ms.
    // A tick is skipped while a read runs or while the student's own bid or withdrawal is in flight,
    // which reads everything again on its own when it settles, and once the auction is in a state
    // that no longer changes.
    effect(onCleanup => {
      const intervalMs = this.pollIntervalMs();
      const stop = pollEvery(() => this.refreshInBackground(), {
        intervalMs,
        injector: this.injector,
        isBusy: () =>
          !this.isValidAuctionId() ||
          auctionIsSettled(this.auction()?.status) ||
          this.auctionResource.isLoading() ||
          this.rankingResource.isLoading() ||
          this.submitting() ||
          this.pollTimer !== null,
      });
      onCleanup(stop);
    });

    // When an auction the user is viewing reaches a terminal state, trigger an immediate balance refresh
    // instead of waiting up to 15 s for the silent header poll (audit 2026-11-18).
    let previousStatus: AuctionStatus | undefined;
    let lastSettledAuctionId: string | null = null;
    let lastTrackedId: string | null = null;
    effect(() => {
      const current = this.auction();
      const currentId = this.auctionId();
      const currentStatus = current?.status;
      if (lastTrackedId !== currentId) {
        lastTrackedId = currentId;
        previousStatus = currentStatus;
        return;
      }
      if (
        current &&
        currentStatus &&
        auctionIsSettled(currentStatus) &&
        previousStatus &&
        !auctionIsSettled(previousStatus) &&
        lastSettledAuctionId !== currentId
      ) {
        lastSettledAuctionId = currentId;
        untracked(() => this.headerData.reloadAccount());
      }
      previousStatus = currentStatus;
    });

    // The own bid of the auction on screen; another auction or course starts clean.
    effect(() => {
      const cid = this.courseId();
      this.auctionId();
      this.ownBid.set(undefined);
      this.isExcluded.set(false);
      this.confirmWithdrawOpen.set(false);
      untracked(() => {
        if (this.rebidBlockedUntilRefund()) this.releaseRefundHold();
      });
      if (!cid || !this.isValidAuctionId()) {
        this.ownBidSub?.unsubscribe();
        this.ownBid.set(null);
        return;
      }
      this.loadOwnBid(cid);
    });

    // The refund of a withdrawn bid is done once the wallet shows its coins available again.
    effect(() => {
      if (!this.rebidBlockedUntilRefund()) return;
      const available = this.balance();
      if (available === null) return;
      untracked(() => {
        if (this.refundTarget === null) {
          // The wallet was unknown at the withdrawal: its first value sets the target. If the
          // refund already landed in it, the target is too high and the backoff releases the
          // panel instead; it can never release it early.
          this.refundTarget = available + this.refundAmount;
        } else if (available >= this.refundTarget) {
          this.releaseRefundHold();
        }
      });
    });
  }

  /**
   * A rank change is told to screen readers too, politely and once per change (accessibility skill
   * §2.3): losing or taking back the first place, or moving to another place.
   */
  private announcePlace(wasLeading: boolean): void {
    const standing = this.standing();
    if (standing?.place == null) return;
    const { place, total, leader } = standing;
    let message = '';
    if (wasLeading && place !== 1) {
      message =
        leader == null
          ? this.i18n.t(KEY + 'ranking.banner.OUTBID')
          : this.i18n.t(KEY + 'ranking.announce.outbid', {
              n: formatCoinAmount(this.i18n, leader),
            });
    } else if (place === 1) {
      message = this.i18n.t(KEY + 'ranking.announce.leading');
    } else if (typeof place === 'number' && total !== null) {
      message = this.i18n.t(KEY + 'ranking.announce.position', { position: place, total });
    }
    if (message) void this.announcer.announce(message, 'polite');
  }

  protected retry(): void {
    if (!this.isValidAuctionId()) return;
    this.backgroundRead = false;
    this.auctionResource.reload();
    this.rankingResource.reload();
    this.headerData.reloadAccount();
    const cid = this.courseId();
    if (cid) {
      this.loadOwnBid(cid);
    }
  }

  private loadOwnBid(cid: string): void {
    this.ownBidSub?.unsubscribe();
    if (!this.isValidAuctionId()) return;
    this.ownBidSub = this.auctionService.getOwnBid(cid, this.auctionId()).subscribe({
      next: bid => this.ownBid.set(bid),
      error: (err: unknown) => {
        this.ownBid.set(null);
        if (isStudentExcludedError(err)) {
          this.isExcluded.set(true);
          return;
        }
        // When the auction detail itself failed or was not found, the screen already shows the
        // error/empty state; do not stack a second toast on top of it.
        if (this.auctionResource.error() || this.notFound()) return;
        this.toast.error(
          this.i18n.t(KEY + 'loadBidsFailedTitle'),
          this.i18n.t(KEY + 'loadBidsFailedDescription'),
        );
      },
    });
  }

  /** One background tick: the auction, its ranking and, without any toast, the own bid. */
  private refreshInBackground(): void {
    this.backgroundRead = true;
    this.auctionResource.reload();
    this.rankingResource.reload();
    const cid = this.courseId();
    if (!cid || this.isExcluded() || this.ownBidSub?.closed === false) return;
    // error-toast-exempt: a background read; the bid on screen stays and the next tick tries again.
    this.ownBidSub = this.auctionService.getOwnBid(cid, this.auctionId()).subscribe({
      next: bid => this.ownBid.set(bid),
      error: () => undefined,
    });
  }

  private clearPollTimer(): void {
    if (this.pollTimer !== null) {
      clearTimeout(this.pollTimer);
      this.pollTimer = null;
    }
    this.pollSub?.unsubscribe();
    this.pollSub = null;
  }

  /** The hold changed: the wallet, the auction (best bid) and the ranking are read again. */
  private refresh(): void {
    this.backgroundRead = false;
    this.headerData.reloadAccount();
    this.auctionResource.reload();
    this.rankingResource.reload();
  }

  /**
   * tpi-market refused the request because another operation of the student is still running
   * (an earlier bid, or the hold release of a withdrawal): tell it and read the bid state again.
   */
  private attemptInProgress(cid: string): void {
    this.toast.warning(
      this.i18n.t(KEY + 'bidInProgressTitle'),
      this.i18n.t(KEY + 'bidInProgressDetail'),
    );
    this.loadOwnBid(cid);
    this.refresh();
  }

  /**
   * Keeps the bid panel on hold until the withdrawn `amount` is available again, reading only the
   * course account with the bid backoff. When the backoff runs out the panel opens anyway: a bid
   * sent too early is answered with the in-progress warning.
   */
  private holdUntilRefund(amount: number): void {
    const available = this.balance();
    this.refundAmount = amount;
    this.refundTarget = available === null ? null : available + amount;
    this.rebidBlockedUntilRefund.set(true);

    let attempt = 0;
    const poll = (): void => {
      this.pollTimer = null;
      if (this.isDestroyed || !this.rebidBlockedUntilRefund()) return;
      this.headerData.refreshOpenAccount();
      if (attempt < BID_POLL_DELAYS.length) {
        const delay = BID_POLL_DELAYS[attempt];
        attempt++;
        this.pollTimer = setTimeout(poll, delay);
      } else {
        this.releaseRefundHold();
      }
    };
    this.pollTimer = setTimeout(poll, BID_INITIAL_POLL_DELAY_MS);
  }

  private releaseRefundHold(): void {
    this.rebidBlockedUntilRefund.set(false);
    this.refundTarget = null;
    this.clearPollTimer();
  }

  private bidFailed(): void {
    this.toast.error(this.i18n.t(KEY + 'bidErrorTitle'), this.i18n.t(KEY + 'bidErrorDetail'));
  }

  private bidConfirmed(amount: number): void {
    this.toast.success(
      this.i18n.t(KEY + 'bidSuccessTitle'),
      this.i18n.t(KEY + 'bidSuccessDetail', { amount }),
    );
    this.idempotencyKey = null;
    this.submitting.set(false);
    this.refresh();
  }

  protected placeBid(amount: number): void {
    const cid = this.courseId();
    const auctionId = this.auctionId();
    if (!cid || this.submitting() || this.isExcluded() || this.rebidBlockedUntilRefund()) return;

    this.backgroundRead = false;
    this.submitting.set(true);
    // Flush the disabled state onto the bid button synchronously on the first click (zoneless).
    this.cdr.detectChanges();
    const idempotencyKey = this.idempotencyKey ?? crypto.randomUUID();
    this.idempotencyKey = idempotencyKey;
    const request: AuctionBidRequest = { amount, idempotencyKey };

    this.auctionService.placeBid(cid, auctionId, request).subscribe({
      next: res => {
        if (this.isDestroyed) return;

        if (res.status === 'CONFIRMED') {
          this.bidConfirmed(amount);
          this.loadOwnBid(cid);
          return;
        }

        if (res.status === 'REJECTED') {
          this.bidFailed();
          this.idempotencyKey = null;
          this.submitting.set(false);
          this.refresh();
          return;
        }

        // PENDING: notify that the hold is processing and poll for its confirmation.
        this.toast.info(
          this.i18n.t(KEY + 'bidPendingTitle'),
          this.i18n.t(KEY + 'bidPendingDetail', { amount }),
        );
        this.followPendingBid(cid, auctionId, amount);
      },
      error: (err: unknown) => {
        if (this.isDestroyed) return;
        this.submitting.set(false);
        if (isStudentExcludedError(err)) {
          this.isExcluded.set(true);
          this.idempotencyKey = null;
          return;
        }
        if (isBidAttemptInProgressError(err)) {
          // Not a failure of the bid itself: an earlier operation is still running. tpi-market
          // refuses before storing the attempt, so the retry needs a fresh key.
          this.idempotencyKey = null;
          this.attemptInProgress(cid);
          return;
        }
        this.bidFailed();
      },
    });
  }

  private followPendingBid(cid: string, auctionId: string, amount: number): void {
    let attempt = 0;
    const giveUp = (): void => {
      this.toast.info(
        this.i18n.t(KEY + 'bidPendingHoldTitle'),
        this.i18n.t(KEY + 'bidPendingHoldDetail'),
      );
      this.submitting.set(false);
      this.refresh();
    };
    const poll = (): void => {
      this.pollTimer = null;
      if (this.isDestroyed) return;

      this.pollSub = this.auctionService.getOwnBid(cid, auctionId).subscribe({
        next: bid => {
          this.pollSub = null;
          if (this.isDestroyed) return;

          if (bid && bid.amount >= amount && CONFIRMED_STATUSES.has(bid.status)) {
            this.ownBid.set(bid);
            this.bidConfirmed(bid.amount);
          } else if (bid?.status === 'REJECTED') {
            this.bidFailed();
            this.idempotencyKey = null;
            this.submitting.set(false);
            this.refresh();
          } else if (attempt < BID_POLL_DELAYS.length) {
            const delay = BID_POLL_DELAYS[attempt];
            attempt++;
            this.pollTimer = setTimeout(poll, delay);
          } else {
            giveUp();
          }
        },
        error: (err: unknown) => {
          this.pollSub = null;
          if (this.isDestroyed) return;
          if (isStudentExcludedError(err)) {
            this.isExcluded.set(true);
            this.submitting.set(false);
            return;
          }
          giveUp();
        },
      });
    };

    this.pollTimer = setTimeout(poll, BID_INITIAL_POLL_DELAY_MS);
  }

  protected requestWithdraw(): void {
    if (this.submitting() || this.isExcluded()) return;
    this.confirmWithdrawOpen.set(true);
  }

  protected confirmWithdraw(): void {
    this.confirmWithdrawOpen.set(false);
    this.withdrawBid();
  }

  protected withdrawBid(): void {
    const cid = this.courseId();
    if (!cid || this.submitting()) return;

    this.backgroundRead = false;
    this.submitting.set(true);
    this.cdr.detectChanges();
    this.auctionService.withdrawBid(cid, this.auctionId()).subscribe({
      next: (res: AuctionBidWithdrawalResponse) => {
        if (this.isDestroyed) return;
        const rebid = this.allowsRebid();
        const refundPending = res?.refundPending === true;
        const detailKey =
          WITHDRAW_SUCCESS_DETAIL_KEYS[rebid ? 'rebid' : 'final'][
            refundPending ? 'refundPending' : 'done'
          ];

        this.toast.success(this.i18n.t(KEY + 'withdrawSuccessTitle'), this.i18n.t(KEY + detailKey));
        // A final withdrawal excludes the student; with re-bid allowed the panel opens again,
        // once the coins are back when the refund is still pending.
        if (rebid && refundPending) {
          this.holdUntilRefund(res.amount);
        }
        this.ownBid.set(null);
        this.isExcluded.set(!rebid);
        this.submitting.set(false);
        this.refresh();
      },
      error: (err: unknown) => {
        if (this.isDestroyed) return;
        this.submitting.set(false);
        if (isBidAttemptInProgressError(err)) {
          this.attemptInProgress(cid);
          return;
        }
        this.toast.error(
          this.i18n.t(KEY + 'withdrawErrorTitle'),
          this.i18n.t(KEY + 'withdrawErrorDetail'),
        );
      },
    });
  }
}
