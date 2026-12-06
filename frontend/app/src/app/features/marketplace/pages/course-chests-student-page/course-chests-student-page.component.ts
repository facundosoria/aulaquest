import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Router } from '@angular/router';
import { map } from 'rxjs';
import {
  GenericEmptyState,
  GenericPagination,
  GenericSkeleton,
  ItemIconVariant,
  ItemKind,
  isItemIconVariant,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { WalletFlightService } from '../../../../core/layout/wallet-flight/wallet-flight.service';
import { scrollPageToTop } from '../../../../core/utils/scroll-to-top';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';
import { pollEvery } from '../../../../core/utils/poll-every';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { MARKET_LIST_POLL_MS, retainedResource } from '../../data-access/market-list-live-refresh';
import {
  ChestStudentPrize,
  ChestStudentView,
  OrderChestReward,
  isCoinsPrize,
  isXpPrize,
  toChestOrderStatusEvent,
} from '../../data-access/chest.models';
import { chestPrizeKind, chestPrizeLabel } from '../../data-access/chest-prize-display';
import { isFinalOrderStatus } from '../../data-access/order-status.models';
import { ChestStudentService } from '../../data-access/chest-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { chestErrorMessage, marketErrorMessage } from '../../data-access/market-api-error';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { injectStudentMarketLink } from '../../data-access/student-market-link';
import {
  ChestSpinRound,
  ROULETTE_WINNER_ART,
} from '../../ui/chest-roulette/chest-roulette.component';
import { ChestsViewComponent } from '../../ui/chests-view/chests-view.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  parsePageSize,
  persistedPageSize,
} from '../../../../core/pagination';

/** Query parameter naming the open chest, so the way back and the browser back close it. */
export const CHEST_QUERY_PARAM = 'chest';

function chestIdIn(params: ParamMap): number | null {
  const id = Number(params.get(CHEST_QUERY_PARAM));
  return Number.isInteger(id) && id > 0 ? id : null;
}

/**
 * When the account is read again after a coins prize, counted from the roulette stop: Accounting
 * credits the coins a few seconds after the order is confirmed (DEC-034), so the reload that
 * follows the stop may still show the balance without them.
 */
export const CHEST_COINS_CREDIT_RELOADS_MS: readonly number[] = [2000, 5000, 10000];

/**
 * When the banner stops saying the coins arrive in seconds, if the balance still lacks them: the
 * last reload of {@link CHEST_COINS_CREDIT_RELOADS_MS} plus the time its answer takes.
 */
export const CHEST_COINS_CREDIT_LATE_MS = 15000;

/**
 * Course chests student page (US-12003 & US-12004).
 * Allows students to browse published chests, inspect possible prizes and odds,
 * and purchase/open chests through an accessible, synchronized prize roulette.
 */
@Component({
  selector: 'app-course-chests-student-page',
  host: { 'data-market-viewport': '' },
  imports: [
    ChestsViewComponent,
    ErrorStateComponent,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    MarketHeaderComponent,
    HelpHintComponent,
    NgTemplateOutlet,
    PageComponent,
    TPipe,
  ],
  template: `
    <app-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
    />

    <section class="chests-page" [attr.aria-label]="'marketplace.chests.student.title' | t">
      @if (selected(); as chest) {
        <!-- An open chest is a detail screen: its name, with the way back to the chests above it. -->
        <app-page
          [title]="chest.name"
          [titleLevel]="2"
          titleHidden
          [backLink]="chestsLink()"
          [backLabel]="'marketplace.chests.student.back' | t"
          [backWaiting]="isBusy()"
        >
          <ng-container [ngTemplateOutlet]="body" />
        </app-page>
      } @else {
        <header class="page-head">
          <div class="head-text">
            <div class="title-with-hint">
              <h2 class="page-title">{{ 'marketplace.chests.student.title' | t }}</h2>
              <app-help-hint [topic]="helpTopics.chests" />
            </div>
          </div>
        </header>

        <ng-container [ngTemplateOutlet]="body" />
      }

      <ng-template #body>
        @if (loadingFirstTime()) {
          <div class="loading-grid">
            @for (_ of [1, 2, 3, 4, 5, 6]; track $index) {
              <generic-skeleton height="260px" />
            }
          </div>
        } @else if (loadError()) {
          <app-error-state
            [title]="'marketplace.chests.student.errorTitle' | t"
            [description]="loadErrorMessage()"
            (retry)="chestsResource.reload()"
          />
        } @else if (totalChests() === 0) {
          <div class="empty">
            <generic-empty-state
              [title]="'marketplace.chests.student.emptyTitle' | t"
              [description]="'marketplace.chests.student.emptyDescription' | t"
            />
          </div>
        } @else {
          <app-chests-view
            [chests]="pageChests()"
            [selected]="selected()"
            [balance]="balance()"
            [round]="round()"
            [waiting]="purchasing() || tracking()"
            [busy]="isBusy()"
            [canOpen]="canOpen()"
            [wonPrize]="wonPrize()"
            [lifeNotCredited]="lifeNotCredited()"
            [coinsCreditLate]="coinsCreditLate()"
            [confirmedPending]="confirmedPendingPrize() !== null"
            [announcement]="announcement()"
            (chestSelected)="selectChest($event)"
            (closed)="closeChest()"
            (opened)="openChest($event)"
            (prizeRetried)="retryLoadPrize()"
            (stopped)="onRouletteStopped($event)"
          >
            <div class="pagination-wrapper">
              <generic-pagination
                [page]="page()"
                [pageSize]="pageSize()"
                [pageSizeOptions]="pageSizeOptions"
                allowCustomPageSize
                [total]="totalChests()"
                [noun]="'marketplace.chests.student.noun' | t"
                [showingLabel]="'common.pagination.showing' | t"
                [ofLabel]="'common.pagination.of' | t"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
                [navLabel]="'common.pagination.nav' | t"
                [previousLabel]="'common.pagination.previous' | t"
                [nextLabel]="'common.pagination.next' | t"
                [pageLabel]="'common.pagination.page' | t"
                (pageChange)="onPageChange($event)"
                (pageSizeChange)="setPageSize($event)"
              />
            </div>
          </app-chests-view>
        }
      </ng-template>
    </section>
  `,
  styleUrl: './course-chests-student-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseChestsStudentPageComponent {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly chestsService = inject(ChestStudentService);
  private readonly headerData = inject(MarketHeaderDataService);
  private readonly context = inject(CourseMarketContextService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly walletFlight = inject(WalletFlightService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly marketLink = injectStudentMarketLink();

  readonly courseId = input.required<string>();

  protected readonly courseName = this.context.courseName(() => this.courseId());
  protected readonly showInventory = this.context.canSeeOwnInventory;

  protected readonly chestsResource = this.chestsService.chests(() => this.courseId());
  private readonly chestsState = retainedResource(this.chestsResource, () => this.courseId());
  protected readonly loadingFirstTime = this.chestsState.isFirstLoading;
  protected readonly loadError = this.chestsState.initialError;

  private readonly wallet = computed(() => this.headerData.walletOf(this.courseId()));
  protected readonly balance = computed(() => this.wallet()?.available ?? 0);

  /** The picker is a cards grid: the shared cards options. */
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.cards;
  /** Chests per page, as the student chose it. */
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.cards);
  protected readonly page = signal(0);

  protected readonly totalChests = computed(() => this.chestsState.value()?.length ?? 0);
  protected readonly pageChests = computed(() => {
    const list = this.chestsState.value() ?? [];
    const start = this.page() * this.pageSize();
    return list.slice(start, start + this.pageSize());
  });

  private readonly selectedChestId = signal<number | null>(null);
  /** The chest the address names; the back link and the browser back take it out. */
  private readonly chestInAddress = toSignal(this.route.queryParamMap.pipe(map(chestIdIn)), {
    initialValue: chestIdIn(this.route.snapshot.queryParamMap),
  });
  /** The chests list: where the back link of an open chest goes. */
  protected readonly chestsLink = computed(() => this.marketLink(this.courseId(), 'chests'));
  readonly selected = computed(() => {
    if (this.loadError()) return null;
    const id = this.selectedChestId();
    return this.chestsState.value()?.find(chest => chest.chestId === id) ?? null;
  });
  readonly purchasing = signal(false);
  readonly tracking = signal(false);
  readonly spinning = signal(false);
  readonly round = signal<ChestSpinRound | null>(null);
  readonly wonPrize = signal<OrderChestReward | null>(null);
  /** The student had every life when the chest was opened: a life prize cannot be credited. */
  private readonly livesFullAtOpen = signal(false);
  /** The drawn life was lost to the lives cap (`LIFE_PRIZE_AT_CAP`), so it is not a win. */
  readonly lifeNotCredited = computed(
    () => this.wonPrize()?.itemType === 'LIFE' && this.livesFullAtOpen(),
  );
  readonly confirmedPendingPrize = signal<string | null>(null);
  readonly announcement = signal('');
  /** The drawn prize is coins: they reach the balance a few seconds later. */
  readonly wonCoins = computed(() => {
    const prize = this.wonPrize();
    return prize != null && isCoinsPrize(prize);
  });
  /**
   * The drawn prize is XP: Roadmap adds it to the student's progress a few seconds later (DEC-033).
   * The header shows no XP, so nothing is read again for it.
   */
  readonly wonXp = computed(() => {
    const prize = this.wonPrize();
    return prize != null && isXpPrize(prize);
  });

  /** Balance the drawn coins should leave: the one before the opening, minus the price, plus them. */
  private readonly coinsCreditTarget = signal<number | null>(null);
  /** {@link CHEST_COINS_CREDIT_LATE_MS} went by since the roulette stopped on coins. */
  private readonly coinsCreditDeadlinePassed = signal(false);
  /**
   * The coins did not show up in the balance by {@link CHEST_COINS_CREDIT_LATE_MS}: the banner
   * stops promising seconds and tells the student to check later. It clears if they arrive.
   */
  readonly coinsCreditLate = computed(() => {
    const target = this.coinsCreditTarget();
    return (
      this.wonCoins() &&
      this.coinsCreditDeadlinePassed() &&
      target != null &&
      this.balance() < target
    );
  });

  /** Balance before the last opening was charged, to know when the coins of its prize arrived. */
  private balanceAtOpen = 0;
  private creditReloads: ReturnType<typeof setTimeout>[] = [];

  private readonly purchaseKeys = new Map<number, string>();
  private currentNonce = 0;

  constructor() {
    this.destroyRef.onDestroy(() => this.cancelCreditReloads());
    effect(() => {
      const id = this.chestInAddress();
      untracked(() => this.followAddress(id));
    });

    // Chests reload silently in the background so newly created chests or state changes
    // appear without pressing F5. Polling is paused while a purchase, roulette or order
    // is in progress.
    pollEvery(
      () => {
        this.chestsResource.reload();
      },
      {
        intervalMs: MARKET_LIST_POLL_MS,
        isBusy: () => this.chestsResource.isLoading() || this.isBusy(),
      },
    );
  }

  protected readonly isBusy = computed(
    () => this.purchasing() || this.tracking() || this.spinning(),
  );

  protected readonly hasEnoughBalance = computed(() => {
    const c = this.selected();
    return c ? this.balance() >= c.coinPrice : false;
  });

  protected readonly isLimitReached = computed(() => {
    const c = this.selected();
    const lim = c?.purchaseLimit;
    return lim != null && lim.remainingInPeriod <= 0;
  });

  protected readonly canOpen = computed(
    () =>
      !this.isBusy() &&
      !this.chestsResource.isLoading() &&
      this.hasEnoughBalance() &&
      !this.isLimitReached(),
  );

  protected readonly loadErrorMessage = computed(() => {
    const err = this.loadError();
    return marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.chests.student.errorTitle'));
  });

  selectChest(chest: ChestStudentView): void {
    this.showChest(chest.chestId);
    this.writeAddress(chest.chestId);
  }

  closeChest(): void {
    if (this.isBusy()) return;
    this.showChest(null);
    this.writeAddress(null);
  }

  /**
   * Opens the chest the address names, or closes the open one when the address drops it (the back
   * link, the browser back). An opening in progress keeps its chest: if the address dropped it (e.g.
   * browser back pressed while busy), the query parameter is restored so the URL stays in sync.
   */
  private followAddress(id: number | null): void {
    if (id === this.selectedChestId()) return;
    if (this.isBusy()) {
      const selected = this.selectedChestId();
      if (selected !== null) {
        void this.router.navigate([], {
          relativeTo: this.route,
          queryParams: { [CHEST_QUERY_PARAM]: selected },
          queryParamsHandling: 'merge',
          replaceUrl: true,
        });
      }
      return;
    }
    this.showChest(id);
  }

  private showChest(id: number | null): void {
    // The chest opens at the top, not where the picker was scrolled to.
    if (id !== null) scrollPageToTop(this.host.nativeElement);
    this.selectedChestId.set(id);
    this.wonPrize.set(null);
    this.confirmedPendingPrize.set(null);
    this.round.set(null);
  }

  private writeAddress(id: number | null): void {
    if (this.chestInAddress() === id) return;
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { [CHEST_QUERY_PARAM]: id },
      queryParamsHandling: 'merge',
    });
  }

  openChest(chest: ChestStudentView): void {
    if (!this.canOpen()) return;

    if (this.wonPrize() != null || this.confirmedPendingPrize() != null) {
      this.purchaseKeys.delete(chest.chestId);
    }

    this.resetCoinsCredit();
    this.balanceAtOpen = this.balance();
    this.purchasing.set(true);
    this.wonPrize.set(null);
    this.confirmedPendingPrize.set(null);
    this.announcement.set(this.i18n.t('marketplace.chests.student.spinning'));
    const account = this.headerData.accountOf(this.courseId());
    this.livesFullAtOpen.set(!!account && account.currentLives >= account.maxLives);
    // Flush the disabled state onto the DOM button synchronously on the first click (zoneless).
    this.cdr.detectChanges();

    const idempotencyKey = this.purchaseKeys.get(chest.chestId) ?? generateUuidV4();
    this.purchaseKeys.set(chest.chestId, idempotencyKey);

    this.chestsService.purchase(this.courseId(), chest.chestId, { idempotencyKey }).subscribe({
      next: res => {
        this.purchasing.set(false);
        this.tracking.set(true);
        this.spinning.set(true);

        this.chestsService
          .trackOrder(res.orderId)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe({
            next: event => {
              if (event.status === 'CONFIRMED' && event.drawnPrize) {
                this.purchaseKeys.delete(chest.chestId);
                this.tracking.set(false);
                this.currentNonce++;
                this.round.set({ winner: event.drawnPrize, nonce: this.currentNonce });
              } else if (event.status === 'CONFIRMED') {
                this.purchaseKeys.delete(chest.chestId);
                this.tracking.set(false);
                this.spinning.set(false);
                this.confirmedPendingPrize.set(res.orderId);
                this.toast.success(
                  this.i18n.t('marketplace.chests.student.confirmedTitle'),
                  this.i18n.t('marketplace.chests.student.confirmedPrizePending'),
                );
                this.announcement.set(
                  this.i18n.t('marketplace.chests.student.confirmedPrizePending'),
                );
                this.headerData.reloadAccount();
                this.chestsResource.reload();
              } else if (isFinalOrderStatus(event.status)) {
                this.purchaseKeys.delete(chest.chestId);
                this.tracking.set(false);
                this.spinning.set(false);
                const msg = chestErrorMessage(
                  this.i18n,
                  event,
                  this.i18n.t('marketplace.chests.student.orderFailed'),
                );
                this.toast.error(this.i18n.t('marketplace.chests.student.openFailedTitle'), msg);
                this.headerData.reloadAccount();
                this.chestsResource.reload();
              }
            },
            error: err => {
              this.tracking.set(false);
              this.spinning.set(false);
              const msg = chestErrorMessage(
                this.i18n,
                err,
                this.i18n.t('marketplace.chests.student.orderFailed'),
              );
              this.toast.error(this.i18n.t('marketplace.chests.student.openFailedTitle'), msg);
              this.headerData.reloadAccount();
              this.chestsResource.reload();
            },
          });
      },
      error: err => {
        this.purchasing.set(false);
        const msg = chestErrorMessage(
          this.i18n,
          err,
          this.i18n.t('marketplace.chests.student.orderFailed'),
        );
        this.toast.error(this.i18n.t('marketplace.chests.student.openFailedTitle'), msg);
        this.headerData.reloadAccount();
        this.chestsResource.reload();
      },
    });
  }

  retryLoadPrize(): void {
    const orderId = this.confirmedPendingPrize();
    const chest = this.selected();
    if (!orderId || !chest || this.isBusy()) return;

    this.tracking.set(true);
    this.cdr.detectChanges();
    this.chestsService.getOrder(orderId).subscribe({
      next: detail => {
        this.tracking.set(false);
        const event = toChestOrderStatusEvent(detail);
        if (event.drawnPrize) {
          this.confirmedPendingPrize.set(null);
          this.spinning.set(true);
          this.currentNonce++;
          this.round.set({ winner: event.drawnPrize, nonce: this.currentNonce });
        } else {
          this.toast.info(
            this.i18n.t('marketplace.chests.student.confirmedTitle'),
            this.i18n.t('marketplace.chests.student.confirmedPrizePending'),
          );
        }
      },
      error: () => {
        this.tracking.set(false);
        this.toast.info(
          this.i18n.t('marketplace.chests.student.confirmedTitle'),
          this.i18n.t('marketplace.chests.student.confirmedPrizePending'),
        );
      },
    });
  }

  onRouletteStopped(winner: OrderChestReward | ChestStudentPrize): void {
    // Clearing the round keeps a re-created roulette from spinning the same winner again.
    this.round.set(null);
    this.spinning.set(false);
    const prize = winner as OrderChestReward;
    this.wonPrize.set(prize);

    const prizeName = this.wonPrizeLabel(prize);
    const rarityLabel = this.i18n.t(`marketplace.chests.rarity.${prize.rarity}`);
    const won = this.lifeNotCredited()
      ? this.i18n.t('marketplace.chests.student.lifeNotCredited', { name: prizeName })
      : this.i18n.t('marketplace.chests.student.announcementWon', {
          name: prizeName,
          rarity: rarityLabel,
        });
    this.announcement.set(
      this.wonCoins()
        ? `${won} ${this.i18n.t('marketplace.chests.student.coinsCreditedSoon')}`
        : this.wonXp()
          ? `${won} ${this.i18n.t('marketplace.chests.student.xpCreditedSoon')}`
          : won,
    );
    // XP does not go to the wallet of the header, so it does not fly there. The prize takes off
    // from the tile the roulette stopped on, read now, before the result re-renders the view.
    if (!this.lifeNotCredited() && !this.wonXp()) {
      this.walletFlight.fly(
        {
          kind: this.prizeKind(prize),
          tier: prize.iconShape ?? 1,
          variant: this.prizeIconVariant(prize.iconVariant),
        },
        this.host.nativeElement.querySelector(ROULETTE_WINNER_ART),
      );
    }

    this.headerData.reloadAccount();
    this.chestsResource.reload();
    if (this.wonCoins()) {
      this.reloadUntilCoinsCredited(prize.coinAmount ?? 0);
    }
  }

  /**
   * Reads the account again at {@link CHEST_COINS_CREDIT_RELOADS_MS} until the balance shows the
   * coins: the chest price charged and `coinAmount` credited on the balance before the opening.
   */
  private reloadUntilCoinsCredited(coinAmount: number): void {
    this.cancelCreditReloads();
    const price = this.selected()?.coinPrice ?? 0;
    const credited = this.balanceAtOpen - price + coinAmount;
    this.coinsCreditTarget.set(credited);
    const reloads = CHEST_COINS_CREDIT_RELOADS_MS.map(delay =>
      setTimeout(() => {
        if (this.balance() >= credited) {
          this.cancelCreditReloads();
          return;
        }
        this.headerData.reloadAccount();
      }, delay),
    );
    // After the last read has had time to answer: if the coins are still missing, say so.
    const deadline = setTimeout(() => {
      this.coinsCreditDeadlinePassed.set(true);
      if (this.coinsCreditLate()) {
        this.announcement.set(this.i18n.t('marketplace.chests.student.coinsCreditLate'));
      }
    }, CHEST_COINS_CREDIT_LATE_MS);
    this.creditReloads = [...reloads, deadline];
  }

  private cancelCreditReloads(): void {
    this.creditReloads.forEach(timer => clearTimeout(timer));
    this.creditReloads = [];
  }

  /** Forgets the coins awaited from the previous opening. */
  private resetCoinsCredit(): void {
    this.cancelCreditReloads();
    this.coinsCreditTarget.set(null);
    this.coinsCreditDeadlinePassed.set(false);
  }

  onPageChange(p: number): void {
    this.page.set(p);
  }

  setPageSize(size: number): void {
    const valid = parsePageSize(size, this.pageSize());
    if (valid === this.pageSize()) return;
    this.pageSize.set(valid);
    this.page.set(0);
  }

  /** Sprite of a drawn prize: a coin for a coins prize, its item type's otherwise. */
  protected prizeKind(prize: OrderChestReward): ItemKind {
    return chestPrizeKind(prize);
  }

  /** Name of a drawn prize in the active language; coins are named by their amount. */
  protected wonPrizeLabel(prize: OrderChestReward): string {
    return chestPrizeLabel(prize, prize.rewardName ?? '', this.i18n);
  }

  /** The kit's icon (and the wallet flight) knows only its palettes: a free tint flies as default. */
  protected prizeIconVariant(v?: string | null): ItemIconVariant {
    return isItemIconVariant(v) ? v : 'default';
  }
}
