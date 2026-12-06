import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  TemplateRef,
  DestroyRef,
  ElementRef,
  afterNextRender,
  viewChild,
  Signal,
  WritableSignal,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MARKET_FIXED_VIEWPORT_QUERY } from '../../../../core/layout/market-viewport.constants';
import { WalletFlightService } from '../../../../core/layout/wallet-flight/wallet-flight.service';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import { MechanicSound } from '../../../../core/services/mechanic-sound';

import {
  GenericButton,
  GenericButtonStyle,
  GenericEmptyState,
  GenericIcon,
  GenericItemIcon,
  GenericPagination,
  GenericSearchField,
  GenericRadioGroup,
  GenericCheckbox,
  GenericDropdown,
  GenericMenuItem,
  GenericRadioOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { pollEvery } from '../../../../core/utils/poll-every';
import { MARKET_LIST_POLL_MS, retainedResource } from '../../data-access/market-list-live-refresh';

const VIEW_KEY = 'tpi.view.marketplace';

import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { isLivesCapBlocked, livesCapOf } from '../../data-access/lives-cap';
import { isItemTint } from '../../data-access/item-icon';
import { parseEnrollmentError } from '../../data-access/enrollment-notice.models';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  MARKETPLACE_ITEM_TYPES,
  MarketplaceOffer,
  isMarketplaceOfferAvailable,
} from '../../data-access/marketplace.models';
import {
  MarketplaceService,
  StorefrontPage,
  StorefrontSort,
} from '../../data-access/marketplace.service';
import { clampToLastPage, debouncedTerm } from '../../data-access/catalog-paging';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import {
  cancelOrderErrorMessage,
  purchaseErrorMessage,
  purchaseFailureDetails,
  shouldReuseIdempotencyKey,
} from '../../data-access/orders.errors';
import { CreateOrderResponse } from '../../data-access/orders.models';
import { OrderTrackingService } from '../../data-access/order-tracking.service';
import {
  isAwaitingAiCredits,
  isCancellableOrderStatus,
  isFinalOrderStatus,
  OrderStatus,
} from '../../data-access/order-status.models';
import { OrderStatusComponent } from '../../ui/order-status/order-status.component';
import { PurchaseIntentRegistry } from '../../data-access/purchase-intent';
import { OrdersService } from '../../data-access/orders.service';
import { RobotSkinOwnershipService } from '../../data-access/robot-skin-ownership.service';
import { toOrderStatusEvent } from '../../data-access/student-orders.models';
import { toShopOffer } from '../../ui/catalog-offer/shop-offer-view';
import { ShopCardComponent } from '../../ui/shop-card/shop-card.component';
import { ShopOfferCardComponent } from '../../ui/shop-offer-card/shop-offer-card.component';
import { CourseEnrollmentNoticeComponent } from '../../ui/course-enrollment-notice';
import { PurchaseConfirmModalComponent } from '../../ui/purchase-confirm-modal/purchase-confirm-modal.component';
import { OfferPurchaseComponent } from '../../ui/offer-purchase/offer-purchase.component';
import { CancelOrderComponent } from '../../ui/cancel-order/cancel-order.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';

/**
 * Purchase flow of the storefront. Only one purchase runs at a time: from the
 * request (`processing`) until its order reaches a final status (`accepted` is
 * still running, see `purchase()`); then it goes back to `idle`.
 */
export type PurchaseState =
  | { readonly status: 'idle' }
  | { readonly status: 'processing'; readonly offerId: number }
  | {
      readonly status: 'failed';
      readonly offerId: number;
      readonly message: string;
    }
  | {
      readonly status: 'accepted';
      readonly offerId: number;
      /** The bought offer, which the success step of the confirmation shows. */
      readonly offer: MarketplaceOffer;
      readonly order: CreateOrderResponse;
    };

/** What the purchase confirmation of one offer shows. */
export interface PurchaseView {
  readonly processing: boolean;
  readonly disabled: boolean;
  readonly errorMessage: string | null;
}

/** Storefront resource surface shared when a parent page already reads the catalog (e.g. dashboard). */
export interface SharedCatalogResource {
  hasValue(): boolean;
  value(): StorefrontPage | undefined;
  isLoading(): boolean;
  error(): unknown;
  reload(): boolean | void;
}

const ALL_TYPES = 'ALL';
/** Most offers the showcase shows (no pager); the full store has its own fixed layout. */
const SHOWCASE_PAGE_SIZE = 6;
/**
 * Fallback for the success step of the purchase confirmation: it normally closes when its stamp
 * animation ends (~2.4s), but without motion (reduced motion, hidden tab) it closes after this.
 */
export const PURCHASE_SUCCESS_AUTO_CLOSE_MS = 3000;

/** Pixels in a rem when the root font size cannot be read. */
const DEFAULT_ROOT_FONT_SIZE = 16;
/**
 * Height of an offer card, in rem (14rem), that the showcase counts on to decide how many rows fit
 * its area (`showcaseLayout`). Compact cards clamp the name and the effect at two lines each, so
 * cards of a row share a short height.
 */
const CARD_MIN_HEIGHT_REM = 14;
/**
 * The same height in px, set as `--row-height` on the offers grid. Today the showcase and store
 * rules override that grid's `grid-template-rows`, so the variable has no effect on the layout.
 */
const CARD_MIN_HEIGHT = CARD_MIN_HEIGHT_REM * DEFAULT_ROOT_FONT_SIZE;
/** Cards page of the full store on a fixed screen; the stylesheet drops columns when they get too narrow. */
const STORE_CARDS_LAYOUT = { cols: 5, rows: 2 };
/** List page of the full store on a fixed screen. */
const STORE_LIST_LAYOUT = { cols: 1, rows: 5 };
// Compact list rows keep one-line identity and grouped states above the pager.
const ROW_MIN_HEIGHT = 94;
/** Space between showcase cards, in rem (0.75rem). */
const GAP_REM = 0.75;
/** Layout of the showcase before its area is measured, and on phones. */
const FIRST_PAGE_LAYOUT = { cols: 3, rows: SHOWCASE_PAGE_SIZE / 3 };
/**
 * Narrowest showcase card, in rem: above the 15rem under which a compact card drops its chip and
 * name under the icon (market-item-card.component.css), so the showcase always keeps them beside
 * it. Columns follow the width only (base 3); the footer of a card under 20rem stacks its price
 * over the buy button, which is why the rows are measured with the real card height. Every
 * measure is in rem, like the stylesheet's, so a larger root font fits fewer cards.
 */
const SHOWCASE_CARD_WIDTH_REM = 16;
/** Card width under which the compact footer stacks, and the card grows taller (20rem). */
const STACKED_CARD_WIDTH_REM = 20;
/**
 * Height a stacked card is given when deciding the rows (17rem), the row the showcase grants a card
 * (see `.is-showcase .offers`). A fuller card (a long name, a two-line effect, notes and the expiry)
 * can need a little more; its row then grows to fit it, so nothing is cut.
 */
const STACKED_CARD_MIN_HEIGHT_REM = 17;

/**
 * Showcase: as many offers as fit its measured area at full size (at least one
 * row, at most 3 x 2), so the text never shrinks. Rows stay 1 or 2 by height, never forced.
 * The offers that do not fit are left out: the Tienda tab lists them all. The area is measured in
 * px and compared in rem, with `rem` the px of the root font size.
 */
function showcaseLayout(
  width: number,
  height: number,
  rem: number,
): { cols: number; rows: number } {
  const widthRem = width / rem;
  const heightRem = height / rem;
  const fit = (size: number, min: number): number => Math.floor((size + GAP_REM) / (min + GAP_REM));
  const cols = Math.min(
    FIRST_PAGE_LAYOUT.cols,
    Math.max(1, fit(widthRem, SHOWCASE_CARD_WIDTH_REM)),
  );
  const cardWidth = (widthRem - GAP_REM * (cols - 1)) / cols;
  const cardHeight =
    cardWidth < STACKED_CARD_WIDTH_REM ? STACKED_CARD_MIN_HEIGHT_REM : CARD_MIN_HEIGHT_REM;
  return {
    cols,
    rows: Math.min(FIRST_PAGE_LAYOUT.rows, Math.max(1, fit(heightRem, cardHeight))),
  };
}

/** Type filter of the shop; the values are the item types, `ALL` shows everything. */
const TYPE_VALUES = [
  ALL_TYPES,
  'SHIELD',
  'BOOST_XP',
  'BOOST_COINS',
  'LIFE',
  'AI_CREDITS',
  'ROBOT_SKIN',
] as const;

/** The sorts of the menu, the same as the professor's catalog and in its order. */
const SORT_VALUES = ['recent', 'sold', 'priceAsc', 'priceDesc', 'name'] as const;

/**
 * The order the server applies for each sort of the menu. "Más vendidas" is sent as `featured`:
 * the server orders both the same (most purchased first), and every storefront accepts it.
 */
const SORT_PARAM: Record<string, StorefrontSort | undefined> = {
  recent: 'recent',
  sold: 'featured',
  priceAsc: 'price_asc',
  priceDesc: 'price_desc',
  name: 'name',
};

/**
 * Message for storefront failures that are not about enrollment (those are
 * rendered by `app-course-enrollment-notice`). Branches on `ApiError.slug`,
 * never on the HTTP status alone.
 * @param i18n translation port, read in the active language
 * @param error the failed request
 * @returns the message for the student
 */
export function catalogErrorMessage(i18n: I18nPort, error: unknown): string {
  const slug = error instanceof ApiError ? error.slug : null;

  if (slug === 'access-denied') {
    return i18n.t('marketplace.catalog.error.accessDenied');
  }
  if (slug === 'service-unavailable') {
    return i18n.t('marketplace.catalog.error.serviceUnavailable');
  }
  return i18n.t('marketplace.catalog.error.generic');
}

/** The item type a type filter value names; `undefined` for `ALL`. */
function itemTypeOf(value: string): MarketplaceOffer['itemType'] | undefined {
  return MARKETPLACE_ITEM_TYPES.find(type => type === value);
}

/** UI state scoped to one course: it goes back to `initial` whenever the course changes. */
function perCourseState<T>(courseId: Signal<string | undefined>, initial: T): WritableSignal<T> {
  return linkedSignal({ source: courseId, computation: () => initial });
}

/**
 * Student storefront of one course: the head with the wallet, a toolbar with
 * search, sidebar filters and the view toggle, and the offers as compact cards or rows,
 * as many per page as the viewport fits. The server filters, orders and pages (type, search,
 * "Me alcanza" as a price ceiling, sort, page); the result count and the pager read its totals,
 * and each type count is a page-of-one request. A buyable card opens the purchase
 * confirmation from its whole surface; a blocked one has no action. Buying opens the
 * purchase confirmation, which closes once the order is accepted: the tracking bar follows the
 * order and keeps any ending other than a success. A success reopens the confirmation on its
 * success step, which closes by itself when its stamp animation ends (with
 * `PURCHASE_SUCCESS_AUTO_CLOSE_MS` as fallback). As the `showcase`
 * widget it previews up to six compact cards; the course header's Tienda tab opens the full
 * catalog.
 */
@Component({
  selector: 'app-catalog-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    NgTemplateOutlet,
    ManageMarketFrameComponent,
    RouterLink,
    TPipe,
    GenericButton,
    GenericButtonStyle,
    GenericEmptyState,
    GenericIcon,
    GenericItemIcon,
    GenericPagination,
    GenericSearchField,
    GenericRadioGroup,
    GenericCheckbox,
    GenericDropdown,
    GenericSkeleton,
    GenericViewToggle,
    ShopCardComponent,
    ShopOfferCardComponent,
    CourseEnrollmentNoticeComponent,
    PurchaseConfirmModalComponent,
    OfferPurchaseComponent,
    OrderStatusComponent,
    CancelOrderComponent,
    MarketHeaderComponent,
    CourseClosedNoticeComponent,
  ],
  providers: [OrderTrackingService, RobotSkinOwnershipService],
  template: `
    <section class="shop" [class.is-showcase]="showcase()">
      @if (!showcase() && courseId()) {
        @let id = courseId()!;
        <app-market-header
          [courseId]="id"
          [courseName]="courseName()"
          [showInventory]="showInventory()"
        >
          <ng-container [ngTemplateOutlet]="purchaseTracking" />
        </app-market-header>
      }

      <ng-template #purchaseTracking>
        @if (courseId()) {
          <!-- Always mounted: the order status live region must exist before its text changes, so
               "Compra en proceso" and any ending other than a success are announced. With nothing to
               show, the bar leaves the layout but stays readable by assistive technology. -->
          <div
            class="order-tracking-bar"
            [class.tpi-sr-only]="!showsTrackedOrder()"
            [style.visibility]="isConfirmOpen() ? 'hidden' : null"
          >
            <app-order-status [event]="tracking.event()" />
            @if (tracking.event(); as ev) {
              <!-- Only inside a visible bar: a focusable cancel must never sit in the sr-only one. -->
              @if (showsTrackedOrder() && (isCancellableOrderStatus(ev.status) || cancelNotice())) {
                <app-cancel-order
                  [orderId]="ev.orderId"
                  [cancellable]="isCancellableOrderStatus(ev.status)"
                  [cancelling]="isCancellingOrder()"
                  [notice]="cancelNotice()"
                  (cancelConfirmed)="onCancelOrder($event)"
                />
              }
            }
          </div>
          @if (tracking.interrupted()) {
            <div
              class="tracking-interrupted"
              role="status"
              aria-live="polite"
              [style.visibility]="isConfirmOpen() ? 'hidden' : null"
            >
              <p>{{ 'marketplace.purchases.trackingInterrupted' | t }}</p>
              <generic-button variant="ghost" size="sm" (click)="tracking.retry()">
                {{ 'marketplace.purchases.checkStatus' | t }}
              </generic-button>
            </div>
          }
        }
      </ng-template>
      @if (courseClosed()) {
        <app-course-closed-notice audience="student" />
      }

      @if (!courseId()) {
        <!-- Unreachable through routing (the vitrina is always course/:courseId); kept as a safe fallback. -->
        <generic-empty-state
          [title]="'marketplace.catalog.chooseCourseTitle' | t"
          [description]="'marketplace.catalog.chooseCourseBody' | t"
        >
          <a genericButton action variant="gold" size="sm" routerLink="/marketplace">
            {{ 'marketplace.catalog.chooseCourse' | t }}
          </a>
        </generic-empty-state>
      } @else {
        @if (!showcase()) {
          <app-manage-market-frame
            [filtersLabel]="'marketplace.professor.nav.filters' | t"
            [resultsLabel]="'marketplace.professor.nav.results' | t"
            [activeFilters]="(typeFilter() !== 'ALL' ? 1 : 0) + (affordableOnly() ? 1 : 0)"
            (filtersCleared)="clearFilters()"
          >
            <generic-search-field
              search
              [label]="'marketplace.catalog.store.searchLabel' | t"
              [placeholder]="'marketplace.catalog.searchPlaceholder' | t"
              [clearLabel]="'marketplace.catalog.store.clearSearch' | t"
              [(value)]="searchQuery"
            />
            <ng-container filters>
              <generic-radio-group
                name="store-type"
                [label]="'marketplace.catalog.store.typeLabel' | t"
                [options]="typeOptions()"
                [value]="typeFilter()"
                (valueChange)="typeFilter.set($event ?? 'ALL')"
              />
              <generic-checkbox
                [label]="'marketplace.catalog.store.affordable' | t"
                [description]="affordableHint()"
                [checked]="affordableOnly()"
                (checkedChange)="affordableOnly.set($event)"
                [disabled]="balance() === null || balance() === undefined"
              />
            </ng-container>
            <ng-container toolbar>
              <p class="count" role="status">
                @if (!firstLoading() && !catalogError()) {
                  {{ 'marketplace.catalog.store.results' | t: { n: total() } }}
                }
              </p>
              <generic-dropdown
                [label]="sortTrigger()"
                [items]="sortOptions()"
                align="right"
                (itemSelect)="sort.set($event.id)"
              />
              <generic-view-toggle
                class="view-switch"
                size="control"
                [groupLabel]="'marketplace.catalog.viewLabel' | t"
                [cardsLabel]="'marketplace.catalog.store.viewCards' | t"
                [cardsTitle]="'marketplace.catalog.store.viewCardsTitle' | t"
                [listLabel]="'marketplace.catalog.store.viewList' | t"
                [listTitle]="'marketplace.catalog.store.viewListTitle' | t"
                [(mode)]="view"
              />
            </ng-container>
            <ng-container [ngTemplateOutlet]="offerResults" />
          </app-manage-market-frame>
        } @else {
          <div class="store-body widget-body">
            <section class="results">
              @if (showHeading()) {
                <header class="showcase-heading">
                  <h2>{{ 'marketplace.catalog.shopTitle' | t }}</h2>
                </header>
              }
              <ng-container [ngTemplateOutlet]="offerResults" />
            </section>
          </div>
        }
        <ng-template #offerResults>
          <div
            #offersArea
            class="offers-area"
            tabindex="-1"
            [attr.aria-label]="'marketplace.catalog.store.resultsLabel' | t"
          >
            @if (firstLoading()) {
              <div aria-busy="true">
                <div
                  class="offers"
                  aria-hidden="true"
                  [style.--cols]="layout().cols"
                  [style.--rows]="layout().rows"
                  [style.--row-height.px]="view() === 'cards' ? cardHeight : rowHeight"
                >
                  @for (placeholder of loadingPlaceholders(); track placeholder) {
                    <generic-skeleton variant="card" />
                  }
                </div>
                <p class="tpi-sr-only" role="status">{{ 'marketplace.catalog.opening' | t }}</p>
              </div>
            } @else if (catalogError()) {
              @if (catalogEnrollmentNotice(); as notice) {
                <app-course-enrollment-notice
                  [status]="notice.status"
                  [title]="notice.title"
                  [message]="notice.message"
                  [detail]="notice.detail"
                  (retry)="catalog.reload()"
                />
              } @else {
                <generic-empty-state
                  [title]="'marketplace.catalog.openFailedTitle' | t"
                  [description]="errorMessage()"
                >
                  <generic-button action variant="ghost" size="sm" (click)="catalog.reload()">
                    {{ 'marketplace.catalog.retry' | t }}
                  </generic-button>
                </generic-empty-state>
              }
            } @else if (catalogEmpty()) {
              <generic-empty-state
                [title]="
                  emptyTitle() ?? ('marketplace.catalog.emptyTitle' | t: { name: displayName() })
                "
                [description]="emptyDescription() ?? ('marketplace.catalog.emptyDescription' | t)"
              >
                <generic-item-icon icon kind="chest" [size]="56" />
              </generic-empty-state>
            } @else {
              @if (pageOffers().length === 0) {
                <generic-empty-state [description]="'marketplace.catalog.noMatch' | t">
                  <generic-icon icon name="search" [size]="28" />
                  <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                    {{ 'marketplace.catalog.clear' | t }}
                  </generic-button>
                </generic-empty-state>
              } @else {
                <div
                  class="offers"
                  role="list"
                  [class.shop-cards]="usesShopCards()"
                  [attr.data-view]="showcase() ? 'cards' : view()"
                  [style.--cols]="layout().cols"
                  [style.--rows]="layout().rows"
                  [style.--row-height.px]="view() === 'cards' ? cardHeight : rowHeight"
                >
                  @for (shopOffer of pageOffers(); track shopOffer.view.id) {
                    @if (usesShopCards()) {
                      <app-shop-card
                        role="listitem"
                        [attr.data-offer-id]="shopOffer.offer.id"
                        [shop]="shopOffer"
                        [courseClosed]="courseClosed()"
                        [maxLivesReached]="isMaxLivesOffer(shopOffer.offer)"
                        [livesRoom]="livesRoomOf(shopOffer.offer)"
                        (buy)="openPurchaseDialog(shopOffer.offer)"
                      />
                    } @else {
                      <app-shop-offer-card
                        role="listitem"
                        [attr.data-offer-id]="shopOffer.offer.id"
                        [offer]="shopOffer.view"
                        [view]="showcase() ? 'cards' : view()"
                        [soldOut]="shopOffer.soldOut"
                        [unavailable]="shopOffer.unavailable"
                        [owned]="shopOffer.owned"
                        [lack]="shopOffer.lack"
                        [courseClosed]="courseClosed()"
                        [maxLivesReached]="isMaxLivesOffer(shopOffer.offer)"
                        [livesRoom]="livesRoomOf(shopOffer.offer)"
                        (buy)="openPurchaseDialog(shopOffer.offer)"
                      />
                    }
                  }
                </div>

                @if (showcase()) {
                  <!-- A selection of the offers, no pager: the Tienda tab lists them all. -->
                } @else {
                  <generic-pagination
                    appAnnouncePagination
                    allowCustomPageSize
                    [noun]="'marketplace.catalog.noun' | t"
                    [total]="total()"
                    [pageSize]="pageSize()"
                    [pageSizeOptions]="pageSizeOptions()"
                    [page]="page()"
                    [showingLabel]="'common.pagination.showing' | t"
                    [ofLabel]="'common.pagination.of' | t"
                    [pageSizeLabel]="'common.pagination.pageSize' | t"
                    [navLabel]="'common.pagination.nav' | t"
                    [previousLabel]="'common.pagination.previous' | t"
                    [nextLabel]="'common.pagination.next' | t"
                    [pageLabel]="'common.pagination.page' | t"
                    (pageChange)="changePage($event)"
                    (pageSizeChange)="setPageSize($event)"
                  />
                }
              }
            }
          </div>
        </ng-template>
      }
    </section>

    <app-purchase-confirm-modal
      [offer]="selectedOffer()"
      [balance]="balance()"
      [failed]="!!selectedPurchase()?.view.errorMessage"
      [success]="purchaseSuccess()"
      [creditsPending]="creditsPending()"
      [processing]="!!selectedPurchase()?.view.processing"
      [(open)]="isConfirmOpen"
      (openChange)="onConfirmOpenChange($event)"
      (successAnimationDone)="closePurchaseSuccess()"
      (stampImpact)="playPurchaseSound()"
    >
      @if (selectedPurchase(); as selected) {
        <div footer>
          <app-offer-purchase
            [processing]="selected.view.processing"
            [disabled]="selected.view.disabled"
            [errorMessage]="selected.view.errorMessage"
            [price]="selected.offer.coinPrice"
            (cancelled)="isConfirmOpen.set(false)"
            (purchase)="purchase(selected.offer)"
          />
        </div>
      }
    </app-purchase-confirm-modal>
  `,
  styleUrl: './catalog-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogPageComponent {
  /** The owning page can place purchase feedback beside its market tabs. */
  readonly purchaseTracking = viewChild<TemplateRef<unknown>>('purchaseTracking');
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly marketplace = inject(MarketplaceService);
  private readonly orders = inject(OrdersService);
  readonly tracking = inject(OrderTrackingService);
  /** Robot skins the student already owns: one request per shop visit. */
  private readonly skins = inject(RobotSkinOwnershipService);
  /** The tracked order is a confirmed AI credits purchase whose credits LLM is still adding. */
  readonly creditsPending = computed(() => {
    const event = this.tracking.event();
    return !!event && isAwaitingAiCredits(event);
  });
  private readonly logger = inject(LoggerService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly header = inject(MarketHeaderDataService);
  private readonly walletFlight = inject(WalletFlightService);
  private readonly soundEngine = inject(NotificationSoundEngineService);
  private readonly sound = inject(MechanicSound);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly cdr = inject(ChangeDetectorRef);

  /**
   * Keys kept for a safe retry, one per course and offer: buying another offer, or
   * the same offer in another course, never overwrites nor reuses them.
   */
  private readonly intents = new PurchaseIntentRegistry();
  private activeRequest: symbol | null = null;

  readonly courseId = input<string>();

  /** Compact storefront widget; shares the complete purchase flow with the catalog. */
  readonly showcase = input(false);
  /** Maximum number of recommended offers shown when the catalog is embedded in the market hub. */
  readonly showcaseLimit = input<number | null>(null);
  /** Keeps the parent showcase heading as the only heading above recommended offers. */
  readonly showHeading = input(true);
  /** Custom empty copy for a recommendation slot that uses the catalog purchase flow. */
  readonly emptyTitle = input<string | null>(null);
  readonly emptyDescription = input<string | null>(null);
  /** The course shell already supplies its heading and navigation. */
  readonly embedded = input(false);
  /** Shared storefront read owned by the parent (e.g. dashboard) so the showcase avoids a duplicate poll. */
  readonly sharedCatalog = input<SharedCatalogResource | null>(null);
  /** Lets the showcase refresh its independent account and inventory queries. */
  readonly resourcesChanged = output<void>();

  private readonly context = inject(CourseMarketContextService);

  /** Display name of the course in the hub header, or `null` while unknown. */
  readonly courseName = this.context.courseName(() => this.courseId());

  readonly displayName = computed(() => {
    this.i18n.lang();
    return this.courseName() ?? this.i18n.t('marketplace.catalog.thisCourse');
  });

  /** Courses archived the course: the vitrina stays visible but nothing can be bought. */
  readonly courseClosed = this.context.courseClosed(() => this.courseId());

  readonly showInventory = this.context.canSeeOwnInventory;

  /** Coins of the student in this course: `undefined` while loading, `null` when unavailable. */
  readonly balance = computed(() => {
    const wallet = this.header.walletOf(this.courseId());
    return wallet ? wallet.available : wallet;
  });

  /**
   * Published offers of each type (all of them for `ALL`), whatever the other filters say: one
   * page-of-one request per option, whose `total_elements` is the count. The showcase has no
   * filters, so it asks for none.
   */
  private readonly typeTotals = TYPE_VALUES.map(value =>
    this.marketplace.catalogTotal(
      () => (this.showcase() ? undefined : this.courseId()),
      itemTypeOf(value),
    ),
  );
  private readonly typeTotalStates = this.typeTotals.map(total =>
    retainedResource(total, this.courseId),
  );

  /**
   * Each type with how many published offers it has, whatever the other filters say. AI credits
   * only show once the course sells some (or the filter is on): Mercado sells them behind a flag.
   */
  readonly typeOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    return TYPE_VALUES.flatMap((value, index) => {
      const total = this.typeTotalStates[index].value();
      const count = total ? total.page.totalElements : 0;
      // Skins and AI credits only show as a filter once the course sells them (or it is picked).
      const sellsOnDemand = value === 'AI_CREDITS' || value === 'ROBOT_SKIN';
      if (sellsOnDemand && count === 0 && this.typeFilter() !== value) return [];
      return [
        {
          value,
          label: `${this.i18n.t(`marketplace.catalog.types.${value}`)} (${count})`,
        },
      ];
    });
  });
  private readonly offersArea = viewChild<ElementRef<HTMLElement>>('offersArea');
  /** Size of the offers area in px, measured with the root font size; it decides how many offers the showcase fits. */
  private readonly area = signal({ width: 0, height: 0, rem: DEFAULT_ROOT_FONT_SIZE });
  /** Phones and short windows stack everything and scroll, so the page size stops following the height. */
  private readonly narrow = signal(false);
  protected readonly cardHeight = CARD_MIN_HEIGHT;
  protected readonly rowHeight = ROW_MIN_HEIGHT;

  protected readonly layout = computed(() => {
    if (!this.showcase()) {
      if (this.narrow()) return { cols: 1, rows: 8 };
      return this.view() === 'list' ? STORE_LIST_LAYOUT : STORE_CARDS_LAYOUT;
    }
    const { width, height, rem } = this.area();
    // Phones scroll, so the showcase keeps its six offers there.
    const fit =
      width <= 0 || height <= 0 || this.narrow()
        ? FIRST_PAGE_LAYOUT
        : showcaseLayout(width, height, rem);
    // A capped showcase reserves only the rows its offers fill, not an empty one below them.
    const limit = this.showcaseLimit();
    return limit === null
      ? fit
      : { cols: fit.cols, rows: Math.max(1, Math.ceil(limit / fit.cols)) };
  });
  /** Offers of the showcase: its limit, or the ones its measured area fits. */
  private readonly showcaseSize = computed(
    () => this.showcaseLimit() ?? this.layout().cols * this.layout().rows,
  );
  /** The shared options of the active view of the full store. */
  readonly pageSizeOptions = computed(() =>
    this.view() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  /** The size picked in the full store; it goes back to the view's default when the view changes. */
  private readonly pickedSize = persistedViewPageSize(() => this.view());
  protected readonly pageSize = computed(() =>
    this.showcase() ? this.showcaseSize() : this.pickedSize(),
  );

  readonly affordableOnly = perCourseState(this.courseId, false);
  readonly sort = perCourseState<string>(this.courseId, 'sold');
  readonly sortOptions = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    return SORT_VALUES.map(id => ({
      id,
      label: this.i18n.t(`marketplace.professor.store.sort.${id}`),
    }));
  });
  /** The trigger names the order in use, so the menu needs no label above it. */
  readonly sortTrigger = computed(() => {
    this.i18n.lang();
    return this.i18n.t('marketplace.catalog.store.sortTrigger', {
      sort: this.i18n.t(`marketplace.professor.store.sort.${this.sort()}`),
    });
  });
  /** What "Me alcanza" means in coins; empty while the balance is unknown. */
  readonly affordableHint = computed(() => {
    this.i18n.lang();
    const balance = this.balance();
    return typeof balance === 'number'
      ? this.i18n.t('marketplace.catalog.store.affordableHint', { n: balance })
      : '';
  });

  /** One card skeleton per offer the page will show: the fixed store layout or the showcase fit. */
  protected readonly loadingPlaceholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, index) => index),
  );

  /** `ALL` or an item type; a plain string because the radio group binds one. */
  readonly typeFilter = perCourseState<string>(this.courseId, ALL_TYPES);
  readonly searchQuery = perCourseState(this.courseId, '');
  readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'cards'));
  /** Cards view and the showcase widget draw `app-shop-card`; only the list view keeps `app-shop-offer-card`. */
  protected readonly usesShopCards = computed(() => this.showcase() || this.view() === 'cards');

  /** The search term the server was asked for: the typed one, once the person stops typing. */
  private readonly appliedSearch = debouncedTerm(() => this.searchQuery());

  /** Any search, type or balance filter is on: "Limpiar filtros" has something to clear. */
  readonly hasFilters = computed(
    () => this.searchQuery() !== '' || this.typeFilter() !== ALL_TYPES || this.affordableOnly(),
  );

  /** Page the user asked for; the first one again whenever the course, filters, order, view or page size change. */
  readonly requestedPage = linkedSignal({
    source: () =>
      `${this.courseId()}|${this.typeFilter()}|${this.appliedSearch()}|${this.affordableOnly()}|${this.sort()}|${this.view()}|${this.pageSize()}`,
    computation: () => 0,
  });

  /** The page shown; it is pulled back to the last one when the server reports fewer offers. */
  readonly page = computed(() => this.requestedPage());

  /** One server page: it filters, orders and pages; "Me alcanza" is a ceiling on the price. */
  private readonly ownCatalog = this.marketplace.catalog({
    courseId: () => (this.sharedCatalog() ? undefined : this.courseId()),
    itemType: () => itemTypeOf(this.typeFilter()),
    q: this.appliedSearch,
    sort: () => SORT_PARAM[this.sort()],
    affordableUpTo: () => {
      const balance = this.balance();
      return this.affordableOnly() && typeof balance === 'number' ? balance : undefined;
    },
    page: this.requestedPage,
    size: this.pageSize,
  });

  private activeCatalog(): SharedCatalogResource {
    return this.sharedCatalog() ?? this.ownCatalog;
  }

  /** Active storefront read: the parent's shared resource when embedded, or this page's own query. */
  readonly catalog: SharedCatalogResource = {
    hasValue: () => this.activeCatalog().hasValue(),
    value: () => this.activeCatalog().value(),
    isLoading: () => this.activeCatalog().isLoading(),
    error: () => this.activeCatalog().error(),
    reload: () => this.activeCatalog().reload(),
  };

  /** Retained catalog state: keeps the last good page across background reloads and transient failures. */
  /** Parameters of the page asked for: a failure of a new page or filter is shown, not hidden. */
  private readonly catalogRequest = computed(() =>
    this.sharedCatalog()
      ? 'shared'
      : `${this.typeFilter()}|${this.appliedSearch()}|${this.affordableOnly() ? this.balance() : ''}|${this.sort()}|${this.requestedPage()}|${this.pageSize()}`,
  );
  private readonly catalogState = retainedResource(
    this.catalog,
    this.courseId,
    this.catalogRequest,
  );
  private readonly loaded = this.catalogState.value;

  /** Offers of the page shown, empty while nothing arrived or the first request failed. */
  readonly offers = computed(() => this.loaded()?.content ?? []);

  /** Offers the filters leave across all pages, as the server counts them. */
  readonly total = computed(() => this.loaded()?.page.totalElements ?? 0);

  /** Skeletons only before the first answer: a new page or a reload keeps the list in place. */
  protected readonly firstLoading = this.catalogState.isFirstLoading;

  /** Error only when no previous good data exists for this course. */
  protected readonly catalogError = this.catalogState.initialError;

  /** The course sells nothing at all: no offers and no filter to blame. */
  protected readonly catalogEmpty = computed(() => this.total() === 0 && !this.hasFilters());

  readonly pageOffers = computed(() => {
    const balance = this.balance();
    this.i18n.lang();
    return this.offers().map(offer =>
      toShopOffer(this.i18n, offer, balance, this.format, this.skins.owns(offer.robotSkinId)),
    );
  });

  readonly errorMessage = computed(() => {
    this.i18n.lang();
    return catalogErrorMessage(this.i18n, this.catalogError());
  });

  /** Parsed enrollment notice when the catalog query fails due to enrollment checks. */
  readonly catalogEnrollmentNotice = computed(() => {
    this.i18n.lang();
    return parseEnrollmentError(this.i18n, this.catalogError());
  });

  /** Account state (lives and limits) of this course from Accounting. */
  readonly accountState = computed(() => this.header.accountOf(this.courseId()));

  /** Whether a LIFE offer is blocked because student has reached maximum lives. */
  isMaxLivesOffer(offer: MarketplaceOffer): boolean {
    return livesCapOf(offer, this.accountState()).maxReached;
  }

  /** Lives left to the maximum when this LIFE offer grants more, else `null`. */
  livesRoomOf(offer: MarketplaceOffer): number | null {
    return livesCapOf(offer, this.accountState()).room;
  }

  /** Whether the lives cap blocks buying `offer`: Mercado would reject it (422). */
  isLivesCapOffer(offer: MarketplaceOffer): boolean {
    return isLivesCapBlocked(livesCapOf(offer, this.accountState()));
  }

  readonly selectedOffer = perCourseState<MarketplaceOffer | null>(this.courseId, null);
  readonly isConfirmOpen = perCourseState(this.courseId, false);
  /** Item of the confirmed purchase while the confirmation shows its success step, or `null`. */
  readonly purchaseSuccess = perCourseState<{ readonly name: string } | null>(this.courseId, null);
  private successTimer: ReturnType<typeof setTimeout> | null = null;
  /**
   * Purchase flow, reset when the course changes. Its failures are shown inside the
   * offer modal, where the student confirmed: a page-level notice would sit behind the
   * modal and repeat the same alert.
   */
  readonly purchaseState = perCourseState<PurchaseState>(this.courseId, { status: 'idle' });
  /** True while a purchase is running: every other purchase stays blocked. */
  readonly isPurchaseRunning = computed(() => isRunning(this.purchaseState()));
  /**
   * Offer open in the modal with its purchase view, or `null`. Derived here so the
   * modal's `@if` keeps the `[footer]` wrapper as its only root node, which
   * content projection into the `[footer]` slot requires (NG8011). It is `null` while
   * the modal is closed, so the purchase actions (and their `Enter` shortcut, which
   * listens on the document) only exist while the dialog is open.
   */
  readonly selectedPurchase = computed(() => {
    const offer = this.selectedOffer();
    if (!offer || !this.isConfirmOpen() || this.purchaseSuccess()) {
      return null;
    }
    this.i18n.lang();
    return { offer, view: this.purchaseViewFor(offer) };
  });

  /**
   * The tracking bar has an order to show; a confirmed one says nothing there (its success step
   * does), unless it bought AI credits that LLM has not delivered yet, or never will.
   */
  protected readonly showsTrackedOrder = computed(() => {
    const event = this.tracking.event();
    return (
      !!event &&
      (event.status !== 'CONFIRMED' ||
        (!!event.awaitsAiCredits && event.aiCreditsDelivery !== 'DELIVERED'))
    );
  });

  readonly isCancellingOrder = signal(false);
  readonly cancelNotice = signal<string | null>(null);
  protected readonly isCancellableOrderStatus = isCancellableOrderStatus;
  private lastRefreshedOrderStatus: string | null = null;
  private wasTrackingInterrupted = false;

  constructor() {
    // The store's catalog and per-type totals reload silently in the background
    // so new items or changes made by professors appear without pressing F5.
    // When a parent shares its own storefront resource (e.g. dashboard), it owns the poll.
    pollEvery(
      () => {
        if (this.sharedCatalog()) return;
        this.catalog.reload();
        if (!this.showcase()) {
          for (const total of this.typeTotals) {
            total.reload();
          }
        }
      },
      {
        intervalMs: MARKET_LIST_POLL_MS,
        isBusy: () =>
          this.sharedCatalog() !== null ||
          this.catalog.isLoading() ||
          (!this.showcase() && this.typeTotals.some(t => t.isLoading())) ||
          this.isPurchaseRunning(),
      },
    );

    effect(() => {
      persistViewMode(VIEW_KEY, this.view());
    });
    clampToLastPage(
      this.requestedPage,
      () =>
        !this.catalog.error() && this.catalog.hasValue()
          ? this.catalog.value()?.page.totalElements
          : undefined,
      this.pageSize,
    );
    const canMeasure = (): boolean =>
      typeof ResizeObserver !== 'undefined' && typeof globalThis.matchMedia !== 'undefined';
    afterNextRender(() => {
      if (!canMeasure()) return;
      const query = globalThis.matchMedia(MARKET_FIXED_VIEWPORT_QUERY);
      this.narrow.set(!query.matches);
      const onMedia = (event: MediaQueryListEvent): void => this.narrow.set(!event.matches);
      query.addEventListener('change', onMedia);
      this.destroyRef.onDestroy(() => query.removeEventListener('change', onMedia));
    });
    // Follows the area, which may appear after the first render (the showcase's course arrives
    // from its page) or be rebuilt.
    effect(onCleanup => {
      const element = this.offersArea()?.nativeElement;
      if (!element || !canMeasure()) return;
      const observer = new ResizeObserver(([entry]) =>
        this.area.set({
          width: entry.contentRect.width,
          height: entry.contentRect.height,
          rem:
            Number.parseFloat(getComputedStyle(document.documentElement).fontSize) ||
            DEFAULT_ROOT_FONT_SIZE,
        }),
      );
      observer.observe(element);
      onCleanup(() => observer.disconnect());
    });
    this.destroyRef.onDestroy(() => this.clearSuccessTimer());
    // Skin ownership is asked only when a skin is on screen, once per visit.
    effect(() => {
      if (this.offers().some(offer => offer.itemType === 'ROBOT_SKIN')) {
        untracked(() => this.skins.request());
      }
    });
    effect(() => {
      this.courseId();
      this.clearSuccessTimer();
      this.activeRequest = null;
      this.tracking.reset();
      this.isCancellingOrder.set(false);
      this.cancelNotice.set(null);
      this.lastRefreshedOrderStatus = null;
      this.wasTrackingInterrupted = false;
    });
    effect(() => {
      const event = this.tracking.event();
      const state = this.purchaseState();
      const interrupted = this.tracking.interrupted();
      const currentCourseId = this.courseId();
      if (event && !isCancellableOrderStatus(event.status)) {
        this.cancelNotice.set(null);
      }
      let shouldRefresh = false;
      if (event && event.courseId === currentCourseId) {
        const key = `${event.orderId}:${event.status}`;
        if (this.lastRefreshedOrderStatus !== key) {
          this.lastRefreshedOrderStatus = key;
          shouldRefresh = true;
        }
      } else if (!event) {
        this.lastRefreshedOrderStatus = null;
      }
      if (interrupted) {
        if (!this.wasTrackingInterrupted) {
          this.wasTrackingInterrupted = true;
          shouldRefresh = true;
        }
      } else {
        this.wasTrackingInterrupted = false;
      }
      if (
        event &&
        state.status === 'accepted' &&
        event.orderId === String(state.order.orderId) &&
        event.courseId === currentCourseId &&
        isFinalOrderStatus(event.status)
      ) {
        // Processing stays in the confirmation; other endings use the tracking bar.
        this.purchaseState.set({ status: 'idle' });
        if (event.status === 'CONFIRMED') {
          untracked(() => this.showPurchaseSuccess(state.offer));
        } else if (this.selectedOffer()?.id === state.offerId) {
          this.isConfirmOpen.set(false);
        }
      }
      if (shouldRefresh) {
        untracked(() => {
          this.catalog.reload();
          this.skins.refresh();
          this.header.reloadAccount();
          this.resourcesChanged.emit();
        });
      }
    });
  }

  changePage(page: number): void {
    this.requestedPage.set(page);
    this.offersArea()?.nativeElement.focus({ preventScroll: true });
  }

  setPageSize(size: number): void {
    this.pickedSize.set(size);
  }

  clearFilters(): void {
    this.affordableOnly.set(false);
    this.typeFilter.set(ALL_TYPES);
    this.searchQuery.set('');
  }

  /** A skin the student already owns is not bought again (the backend rejects it too). */
  private isOwnedSkin(offer: MarketplaceOffer): boolean {
    return offer.itemType === 'ROBOT_SKIN' && this.skins.owns(offer.robotSkinId);
  }

  openPurchaseDialog(offer: MarketplaceOffer): void {
    if (this.isLivesCapOffer(offer) || this.isOwnedSkin(offer)) {
      return;
    }
    this.endPurchaseSuccess();
    this.dismissFailedPurchase(offer);
    this.selectedOffer.set(offer);
    this.isConfirmOpen.set(true);
  }

  /** Derives the purchase confirmation of `offer` from the single purchase state. */
  purchaseViewFor(offer: MarketplaceOffer): PurchaseView {
    const state = this.purchaseState();
    const isThisOffer = state.status !== 'idle' && state.offerId === offer.id;
    const running = isRunning(state);
    return {
      processing: running && isThisOffer,
      disabled:
        this.courseClosed() ||
        !isMarketplaceOfferAvailable(offer) ||
        this.isLivesCapOffer(offer) ||
        this.isOwnedSkin(offer) ||
        (running && !isThisOffer),
      errorMessage: state.status === 'failed' && isThisOffer ? state.message : null,
    };
  }

  /** Requests the order for `offer`, reusing the idempotency key only for a safe retry. */
  purchase(offer: MarketplaceOffer): void {
    if (
      this.isPurchaseRunning() ||
      this.courseClosed() ||
      !isMarketplaceOfferAvailable(offer) ||
      this.isLivesCapOffer(offer) ||
      this.isOwnedSkin(offer) ||
      offer.courseId !== this.courseId()
    ) {
      return;
    }
    const intentCourseId = this.courseId();
    const requestToken = Symbol('purchase-request');
    this.activeRequest = requestToken;
    const idempotencyKey = this.intents.acquire(offer.courseId, offer.id);
    this.purchaseState.set({ status: 'processing', offerId: offer.id });
    // Flush synchronously so the confirm button disables on the first click under zoneless CD.
    this.cdr.detectChanges();

    this.orders
      .createOrder({ offerId: offer.id, courseId: offer.courseId, idempotencyKey })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: order => {
          if (this.courseId() !== intentCourseId || this.activeRequest !== requestToken) return;
          this.intents.release(offer.courseId, offer.id, idempotencyKey);
          this.settlePurchase(offer.id, {
            status: 'accepted',
            offerId: offer.id,
            offer,
            order,
          });
          this.tracking.start({
            orderId: String(order.orderId),
            courseId: offer.courseId,
            offerId: offer.id,
            status: order.status as OrderStatus,
            createdAt: order.createdAt,
            awaitsAiCredits: offer.itemType === 'AI_CREDITS',
          });
        },
        error: (error: unknown) => {
          if (this.courseId() !== intentCourseId || this.activeRequest !== requestToken) return;
          // A warning, not an error: the screen already explains the refusal, and production
          // only emits errors, so the backend text and ids below stay out of the user's console.
          this.logger.warn('Marketplace purchase request failed', {
            offerId: offer.id,
            courseId: offer.courseId,
            idempotencyKey,
            ...purchaseFailureDetails(error),
            error,
          });
          if (!shouldReuseIdempotencyKey(error)) {
            this.intents.release(offer.courseId, offer.id, idempotencyKey);
          }
          this.settlePurchase(offer.id, {
            status: 'failed',
            offerId: offer.id,
            message: purchaseErrorMessage(this.i18n, error),
          });
        },
      });
  }

  onCancelOrder(orderId: string | number): void {
    if (this.isCancellingOrder()) return;
    const requestCourseId = this.courseId();
    const trackedOrderId = this.tracking.event()?.orderId;
    if (!requestCourseId || trackedOrderId !== String(orderId)) return;

    this.isCancellingOrder.set(true);
    this.cancelNotice.set(null);
    this.orders
      .cancelOrder(orderId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: cancelledOrder => {
          if (
            this.courseId() !== requestCourseId ||
            this.tracking.event()?.orderId !== String(orderId)
          ) {
            return;
          }
          this.isCancellingOrder.set(false);
          this.cancelNotice.set(null);
          this.tracking.start(toOrderStatusEvent(cancelledOrder, requestCourseId));
          this.catalog.reload();
          this.header.reloadAccount();
          this.resourcesChanged.emit();
        },
        error: (error: unknown) => {
          if (
            this.courseId() !== requestCourseId ||
            this.tracking.event()?.orderId !== String(orderId)
          ) {
            return;
          }
          this.isCancellingOrder.set(false);
          this.cancelNotice.set(cancelOrderErrorMessage(this.i18n, error));
        },
      });
  }

  /** Closing the confirmation (X, Esc or backdrop) also ends its success step. */
  onConfirmOpenChange(open: boolean): void {
    if (!open) {
      this.endPurchaseSuccess();
    }
  }

  /** The stamp's thud and the coins it knocks out, unless the student turned sound off. */
  playPurchaseSound(): void {
    if (!this.soundEngine.userSoundEnabled()) {
      return;
    }
    this.sound.stamp();
    this.sound.coinSpill();
  }

  /** The success step closes by itself once its stamp animation ends (or its fallback fires). */
  closePurchaseSuccess(): void {
    if (!this.purchaseSuccess()) {
      return;
    }
    this.isConfirmOpen.set(false);
    this.endPurchaseSuccess();
  }

  /**
   * Turns the confirmation into its success step for `offer`, which closes by itself when its stamp
   * animation ends or, as a fallback, after `PURCHASE_SUCCESS_AUTO_CLOSE_MS`; the student can close
   * it earlier with the X or Esc.
   */
  private showPurchaseSuccess(offer: MarketplaceOffer): void {
    this.clearSuccessTimer();
    this.selectedOffer.set(offer);
    this.purchaseSuccess.set({ name: offer.name });
    this.isConfirmOpen.set(true);
    this.successTimer = setTimeout(() => {
      this.successTimer = null;
      this.closePurchaseSuccess();
    }, PURCHASE_SUCCESS_AUTO_CLOSE_MS);
  }

  private endPurchaseSuccess(): void {
    this.clearSuccessTimer();
    // Once the success step is gone, so the credited item leaves from the card it was bought on.
    const offer = this.selectedOffer();
    if (this.purchaseSuccess() && offer) {
      const view = toShopOffer(this.i18n, offer, null).view;
      const card = this.host.nativeElement.querySelector(
        `[data-offer-id="${CSS.escape(String(offer.id))}"]`,
      );
      // The flight is drawn by the kit's icon, which knows only its own palettes.
      this.walletFlight.fly(
        { ...view, variant: isItemTint(view.variant) ? 'default' : view.variant },
        card?.querySelector('app-item-art, app-item-icon-3d') ?? card,
      );
    }
    this.purchaseSuccess.set(null);
  }

  private clearSuccessTimer(): void {
    if (this.successTimer !== null) {
      clearTimeout(this.successTimer);
      this.successTimer = null;
    }
  }

  /**
   * Side effect of opening an offer: a failed purchase of a DIFFERENT offer is
   * dismissed, so its message never follows the student around. Reopening the
   * same offer keeps the failure visible next to its retry.
   */
  private dismissFailedPurchase(offer: MarketplaceOffer): void {
    const state = this.purchaseState();
    if (state.status === 'failed' && state.offerId !== offer.id) {
      this.purchaseState.set({ status: 'idle' });
    }
  }

  /**
   * Applies the answer of a request only while it is still the running purchase:
   * after a course change the state went back to `idle`, and a late answer from the
   * previous course must neither block nor report on the new one.
   */
  private settlePurchase(offerId: number, next: PurchaseState): void {
    this.purchaseState.update(current =>
      current.status === 'processing' && current.offerId === offerId ? next : current,
    );
  }
}

function isRunning(state: PurchaseState): boolean {
  return state.status === 'processing' || state.status === 'accepted';
}
