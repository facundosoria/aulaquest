import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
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
import { RouterLink } from '@angular/router';

import { switchMap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericIcon,
  GenericItemIcon,
  GenericPageLoading,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import { statusView } from '../../../../core/ui/status/status-tone';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { AuctionManageService } from '../../data-access/auction-manage.service';
import {
  auctionDetailPollInterval,
  auctionIsSettled,
} from '../../data-access/auction-live-refresh';
import { FlashValue, createMarketChangeFlash } from '../../data-access/market-change-flash';
import {
  formatAuctionDateTime,
  formatAuctionDuration,
  toAuctionCardView,
} from '../../data-access/auction-manage-view';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  extractMarketSlug,
  isMarketForbidden,
  marketErrorMessage,
  marketProblemOf,
} from '../../data-access/market-api-error';
import { AuctionBidsTableComponent } from '../../ui/auction-bids-table/auction-bids-table.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

import { ItemIcon3dComponent } from '../../ui/item-icon-3d/item-icon-3d.component';
import { AuctionCountdownComponent } from '../../ui/auction-countdown/auction-countdown.component';
import { describeOfferEffect } from '../../data-access/offer-effect.text';

/** Callout that tells how an auction ended (or that it has not yet). */
interface AuctionResult {
  readonly tone: 'info' | 'success' | 'warning' | 'danger';
  readonly title: string;
  readonly body: string;
}

/** Minutes before a local date-time, kept as a local date-time (`2026-10-22T17:30:00`). */
function minutesBefore(iso: string, minutes: number): string {
  const [date, time] = iso.split('T');
  const [year, month, day] = date.split('-').map(Number);
  const [hour, minute] = time.split(':').map(Number);
  const moment = new Date(year, month - 1, day, hour, minute - minutes);
  const pad = (value: number): string => String(value).padStart(2, '0');
  return `${moment.getFullYear()}-${pad(moment.getMonth() + 1)}-${pad(moment.getDate())}T${pad(
    moment.getHours(),
  )}:${pad(moment.getMinutes())}:00`;
}

/** How long a bid that just arrived keeps its row tone: under the 5 s of the next read. */
const NEW_BID_MARK_MS = 4_500;

/** Slug and code of the 409 tpi-market sends while some bid confirmations are still in flight. */
const PENDING_BIDS_SLUG = 'auction-close-pending-bids';
const PENDING_BIDS_CODE = 'MARKET_AUCTION_CLOSE_PENDING_BIDS';

function isPendingBidsConflict(error: unknown): boolean {
  if (extractMarketSlug(error) === PENDING_BIDS_SLUG) return true;
  if (error instanceof ApiError) return error.code === PENDING_BIDS_CODE;
  const body =
    error instanceof HttpErrorResponse ? (error.error as { code?: unknown } | null) : null;
  return body?.code === PENDING_BIDS_CODE;
}

/**
 * Detail of one auction for the professor: state and bidding badges with the time left, the lot,
 * best bid, base, raise and final phase, the timeline and the result. A draft or a scheduled
 * auction can be edited; a draft, scheduled or open one can be cancelled, and an open one can be
 * closed now, each after a confirmation.
 */
@Component({
  selector: 'app-auction-detail-manage-page',
  imports: [
    AuctionCountdownComponent,
    ItemIcon3dComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericIcon,
    GenericItemIcon,
    GenericPageLoading,
    GenericSkeleton,
    AuctionBidsTableComponent,
    BackLinkComponent,
    ManageForbiddenStateComponent,
    RouterLink,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="page" [class.is-embedded]="embedded()">
        <generic-page-loading
          [loading]="detail.isLoading() && !detail.hasValue()"
          [title]="'marketplace.professor.auctions.detail.loading' | t"
        />
        @if (!embedded() && (notFound() || errorMessage())) {
          <!-- The error state names no heading; the page still needs its h1. -->
          <h1 class="tpi-sr-only">
            {{ 'marketplace.professor.auctions.detail.titleFallback' | t }}
          </h1>
        }
        @if (notFound()) {
          <app-error-state
            [title]="'marketplace.professor.auctions.detail.notFoundTitle' | t"
            [description]="'marketplace.professor.auctions.detail.notFoundDescription' | t"
          >
            <a stateAction genericButton variant="primary" size="sm" [routerLink]="sectionLink()">
              {{ 'marketplace.professor.auctions.backToSection' | t }}
            </a>
          </app-error-state>
        } @else if (errorMessage(); as message) {
          <app-error-state
            [title]="'marketplace.professor.auctions.detail.loadFailedTitle' | t"
            [description]="message"
            [retryLabel]="'common.actions.retry' | t"
            (retry)="detail.reload()"
          />
        } @else if (view(); as auction) {
          @if (contextFailed()) {
            <!-- Without the course the page cannot tell what the user may do, so it offers no action. -->
            <generic-callout
              class="course-failed"
              tone="danger"
              [title]="'marketplace.manage.cohortFailedTitle' | t"
            >
              <p>{{ 'marketplace.professor.auctions.detail.cohortFailed' | t }}</p>
              <generic-button variant="ghost" size="sm" (click)="retryContext()">
                {{ 'marketplace.manage.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          <div class="head-block">
            <header class="page-head">
              <div class="head-text">
                <!-- In the side panel the panel's own close button leads back to the list. -->
                @if (!embedded()) {
                  <app-back-link
                    [to]="sectionLink()"
                    [label]="'marketplace.professor.auctions.backToSection' | t"
                  />
                }
                @if (embedded()) {
                  <h2 class="embedded-title">{{ auction.name }}</h2>
                } @else {
                  <h1>{{ auction.name }}</h1>
                  <p class="subtitle">{{ courseName() ?? '' }}</p>
                }
              </div>
              @if (!readOnly()) {
                <div class="head-tools">
                  @if (auction.canEdit) {
                    <a genericButton variant="secondary" [routerLink]="editLink()">
                      {{ 'marketplace.professor.auctions.actions.edit' | t }}
                    </a>
                  }
                  @if (auction.canClose) {
                    <generic-button variant="primary" [disabled]="locked()" (click)="askClose()">
                      {{
                        (closing()
                          ? 'marketplace.professor.auctions.actions.closing'
                          : 'marketplace.professor.auctions.actions.close'
                        ) | t
                      }}
                    </generic-button>
                  }
                  @if (auction.canDiscard) {
                    <generic-button variant="danger" [disabled]="locked()" (click)="askCancel()">
                      {{ 'marketplace.professor.auctions.actions.discard' | t }}
                    </generic-button>
                  } @else if (auction.canCancel) {
                    <generic-button variant="danger" [disabled]="locked()" (click)="askCancel()">
                      {{ 'marketplace.professor.auctions.actions.cancel' | t }}
                    </generic-button>
                  }
                </div>
                <span class="tpi-sr-only" role="status">
                  @if (closing()) {
                    {{ 'marketplace.professor.auctions.actions.closingStatus' | t }}
                  }
                </span>
              }
            </header>
          </div>

          <generic-card class="summary-card">
            <div class="summary">
              <div
                class="badges"
                [attr.data-flash]="changeFlash.active().has('status') ? 'true' : null"
              >
                <generic-badge size="md" [tone]="status().tone" [appearance]="status().appearance">
                  {{ auction.statusLabel }}
                </generic-badge>
                <generic-badge size="md" tone="neutral" appearance="outline">
                  <generic-icon [name]="auction.blind ? 'lock' : 'eye'" [size]="14" />
                  {{ auction.modeLabel }}
                </generic-badge>
                @if (auction.inFinalPhase) {
                  <generic-badge size="md" tone="gold">
                    {{ 'marketplace.professor.auctions.finalPhase' | t }}
                  </generic-badge>
                }
              </div>

              <div class="lot-and-time">
                <section class="lot" aria-labelledby="auction-lot-title">
                  <h2 id="auction-lot-title" class="section-title">
                    {{ 'marketplace.professor.auctions.detail.lot' | t }}
                  </h2>
                  <div class="lot-row">
                    <span class="lot-art" aria-hidden="true">
                      <app-item-icon-3d
                        [kind]="auction.itemKind"
                        [tier]="auction.itemIcon.shape"
                        [variant]="auction.itemIcon.variant"
                        [size]="88"
                      />
                    </span>
                    <div class="lot-info">
                      <span class="lot-name">{{ auction.name }}</span>
                      <span class="lot-meta">
                        {{ auction.typeLabel }}
                        @if (auction.lotSummary) {
                          · {{ auction.lotSummary }}
                        }
                      </span>
                      @if (description()) {
                        <span class="lot-meta">{{ description() }}</span>
                      }
                      @if (configLines().length > 0) {
                        <dl class="lot-config-dl">
                          @for (line of configLines(); track line.label) {
                            <div class="config-entry">
                              <dt class="config-label">{{ line.label }}</dt>
                              <dd class="config-value">{{ line.value }}</dd>
                            </div>
                          }
                        </dl>
                      }
                    </div>
                  </div>
                </section>
                @if (auction.endsAt; as endsAt) {
                  <app-auction-countdown
                    [endsAt]="endsAt"
                    [durationMinutes]="auction.durationMinutes ?? null"
                  />
                }
              </div>

              <dl class="stats">
                <div [attr.data-flash]="changeFlash.active().has('bid') ? 'true' : null">
                  <dt class="tpi-k">
                    <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
                    {{ auction.bidLabel }}
                  </dt>
                  <dd class="tpi-v tpi-num tpi-coin">{{ bidValue() }}</dd>
                </div>
                <div>
                  <dt class="tpi-k">{{ 'marketplace.professor.auctions.detail.base' | t }}</dt>
                  <dd class="tpi-v tpi-num">{{ baseValue() }}</dd>
                </div>
                <div>
                  <dt class="tpi-k">
                    {{ 'marketplace.professor.auctions.detail.increment' | t }}
                  </dt>
                  <dd class="tpi-v tpi-num">{{ incrementValue() }}</dd>
                </div>
                <div>
                  <dt class="tpi-k">
                    {{ 'marketplace.professor.auctions.detail.finalPhase' | t }}
                  </dt>
                  <dd class="tpi-v tpi-num">{{ finalPhaseValue() }}</dd>
                </div>
                @if (rebidValue(); as rebid) {
                  <div>
                    <dt class="tpi-k">
                      {{ 'marketplace.professor.auctions.detail.withdrawal' | t }}
                    </dt>
                    <dd class="tpi-v">{{ rebid }}</dd>
                  </div>
                }
              </dl>

              <dl class="timeline">
                @for (row of timeline(); track row.label) {
                  <div>
                    <dt>{{ row.label }}</dt>
                    <dd>{{ row.value }}</dd>
                  </div>
                }
              </dl>

              @if (result(); as outcome) {
                <generic-callout [tone]="outcome.tone" [title]="outcome.title" [live]="false">
                  <p>{{ outcome.body }}</p>
                </generic-callout>
              }
            </div>
          </generic-card>

          <!-- Who bid, how much and when, newest first. -->
          <generic-card class="bids-card">
            <section class="bids" aria-labelledby="auction-bids-title">
              <h2 id="auction-bids-title" class="section-title">
                {{ 'marketplace.professor.auctions.bids.title' | t }}
              </h2>
              @if (bids.error()) {
                <generic-callout
                  tone="danger"
                  [title]="'marketplace.professor.auctions.bids.error' | t"
                  [live]="false"
                >
                  <generic-button variant="ghost" size="sm" (click)="reloadBids()">
                    {{ 'marketplace.professor.auctions.bids.retry' | t }}
                  </generic-button>
                </generic-callout>
              } @else if (bids.isLoading() && !bids.hasValue()) {
                <generic-skeleton variant="text" [lines]="3" />
              } @else {
                <app-auction-bids-table
                  [bids]="bids.value()?.content ?? []"
                  [newBidIds]="newBids.active()"
                />
              }
            </section>
          </generic-card>
        }
      </section>

      <!-- Discarding a draft and cancelling a live auction are the same command, but only the
           live one has bids to refund, so each keeps its own wording (as in the list). -->
      <generic-confirm-modal
        destructive
        [(open)]="cancelOpen"
        [title]="cancelCopy().title | t"
        [message]="cancelCopy().body | t"
        [confirmLabel]="cancelCopy().confirm | t"
        [cancelLabel]="cancelCopy().keep | t"
        (confirmed)="confirmCancel()"
      />
      <!-- Closing is irreversible: it stops the bidding and charges the winner. -->
      <generic-confirm-modal
        destructive
        [(open)]="closeOpen"
        [title]="'marketplace.professor.auctions.modals.closeTitle' | t"
        [message]="'marketplace.professor.auctions.modals.closeBody' | t"
        [confirmLabel]="'marketplace.professor.auctions.modals.closeConfirm' | t"
        [cancelLabel]="'marketplace.professor.auctions.modals.back' | t"
        (confirmed)="confirmClose()"
      />
    }
  `,
  styleUrl: './auction-detail-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionDetailManagePageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(AuctionManageService);
  private readonly permissions = inject(PermissionsService);
  private readonly context = inject(CourseMarketContextService);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly auctionId = input.required<string>();
  /** Rendered inside the section's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section the detail returns to (`auctions`); leave out for the auctions list. */
  readonly returnTo = input<string | undefined>(undefined);

  protected readonly courseName = this.context.courseName(() => this.courseId());
  private readonly canMutate = this.context.canMutate(() => this.courseId());
  readonly readOnly = computed(() => !this.canMutate());

  /** The course lookup failed: the page cannot say what the user may do, so it says so. */
  protected readonly contextFailed = this.context.courseFailed(() => this.courseId());

  protected retryContext(): void {
    this.context.retryCourse(this.courseId());
  }
  private readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  readonly detail = this.service.detail(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => this.auctionId(),
  );

  readonly bids = this.service.bids(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => this.auctionId(),
  );

  private readonly auction = computed(() =>
    this.detail.error() ? undefined : this.detail.value(),
  );

  readonly view = computed(() => {
    this.i18n.lang();
    const auction = this.auction();
    return auction ? toAuctionCardView(this.i18n, this.format, auction) : undefined;
  });

  protected readonly status = computed(() => statusView(this.view()?.family ?? 'idle'));

  readonly forbidden = computed(() => !this.canEdit() || isMarketForbidden(this.detail.error()));

  /** The interceptor turns a problem+json 404 into an ApiError: read its status, not its type. */
  readonly notFound = computed(() => httpStatusOf(this.detail.error()) === 404);

  readonly errorMessage = computed(() => {
    const error = this.detail.error();
    if (!error || isMarketForbidden(error) || this.notFound()) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.professor.auctions.loadFallback'),
    );
  });

  protected readonly sectionLink = computed(() =>
    this.link(this.courseId(), this.returnTo() ?? 'auctions'),
  );
  protected readonly editLink = computed(() => [...this.sectionLink(), this.auctionId(), 'edit']);

  protected readonly description = computed(() => this.auction()?.lot?.description ?? '');
  protected readonly configLines = computed(() => {
    const lot = this.auction()?.lot;
    return describeOfferEffect(this.i18n, {
      itemType: lot?.itemType,
      configuration: lot?.configuration,
    });
  });

  protected readonly bidValue = computed(() => {
    const view = this.view();
    if (!view) return '—';
    if (view.bidAmount !== null) return this.format.number(view.bidAmount);
    return view.bidHidden ? this.i18n.t('marketplace.professor.auctions.bid.hiddenShort') : '—';
  });

  protected readonly baseValue = computed(() => {
    const base = this.auction()?.baseAmount;
    return base != null ? this.format.number(base) : '—';
  });

  protected readonly incrementValue = computed(() => {
    const increment = this.auction()?.minIncrement;
    return increment ? `+${this.format.number(increment)}` : '—';
  });

  protected readonly finalPhaseValue = computed(() => {
    this.i18n.lang();
    const minutes = this.auction()?.finalPhaseMinutes;
    return minutes
      ? this.i18n.t('marketplace.professor.auctions.detail.minutes', { n: minutes })
      : '—';
  });

  /** Whether a student who withdraws may bid again; only blind auctions have the rule. */
  protected readonly rebidValue = computed(() => {
    this.i18n.lang();
    const auction = this.auction();
    if (auction?.mode !== 'BLIND') return '';
    return this.i18n.t(
      'marketplace.professor.auctions.detail.' +
        (auction.allowRebidAfterWithdrawal === true ? 'rebidAllowed' : 'rebidFinal'),
    );
  });

  protected readonly timeline = computed(() => {
    this.i18n.lang();
    const auction = this.auction();
    if (!auction) return [];
    const label = (key: string): string =>
      this.i18n.t(`marketplace.professor.auctions.detail.${key}`);
    const opens = auction.startsAt ?? auction.scheduledStartAt;
    const rows = [
      {
        label: label('opens'),
        value: opens
          ? formatAuctionDateTime(opens, this.format)
          : this.i18n.t('marketplace.professor.auctions.notScheduled'),
      },
      {
        label: label('duration'),
        value: formatAuctionDuration(this.i18n, auction.durationMinutes) || '—',
      },
    ];
    if (auction.finalPhaseMinutes && auction.endsAt) {
      rows.push({
        label: label('finalFrom'),
        value: formatAuctionDateTime(
          minutesBefore(auction.endsAt, auction.finalPhaseMinutes),
          this.format,
        ),
      });
    }
    rows.push({
      label: label('closes'),
      value: formatAuctionDateTime(auction.endsAt, this.format) || '—',
    });
    return rows;
  });

  protected readonly result = computed((): AuctionResult | null => {
    this.i18n.lang();
    const view = this.view();
    if (!view) return null;
    const text = (key: string, tone: AuctionResult['tone']): AuctionResult => ({
      tone,
      title: this.i18n.t(`marketplace.professor.auctions.detail.result${key}Title`),
      body: this.i18n.t(`marketplace.professor.auctions.detail.result${key}Body`),
    });
    switch (view.status) {
      case 'CLOSED':
        return text('Closed', 'success');
      case 'MARKED_DESERTED':
        return text('Deserted', 'info');
      case 'CANCELLED':
        return text('Cancelled', 'danger');
      case 'FAILED_SETTLEMENT':
        return text('Failed', 'danger');
      case 'EVALUATING_WINNER':
      case 'CREDITING_ITEM':
      case 'CONFIRMING_LEDGER':
      case 'RELEASING_LOSERS':
        return text('Closing', 'warning');
      default:
        return text('Pending', 'info');
    }
  });

  readonly cancelOpen = signal(false);
  readonly cancelCopy = computed(() =>
    this.auction()?.status === 'DRAFT'
      ? {
          title: 'marketplace.professor.auctions.modals.discardTitle',
          body: 'marketplace.professor.auctions.modals.discardBody',
          confirm: 'marketplace.professor.auctions.modals.discardConfirm',
          keep: 'marketplace.professor.auctions.modals.keepDraft',
        }
      : {
          title: 'marketplace.professor.auctions.modals.cancelTitle',
          body: 'marketplace.professor.auctions.modals.cancelBody',
          confirm: 'marketplace.professor.auctions.modals.cancelConfirm',
          keep: 'marketplace.professor.auctions.modals.keep',
        },
  );
  readonly busy = signal(false);
  /** True while the close command is in flight (drives the label and the status message). */
  readonly closing = signal(false);
  /**
   * Mutations stay locked while a command runs and while the detail reloads after it: until the
   * reload lands the resource still holds the previous state and version.
   */
  readonly locked = computed(
    () => this.busy() || (this.detail.isLoading() && !this.backgroundRead()),
  );
  /**
   * True only while a background read of the detail runs: that read does not change what the
   * professor may do, so it does not lock the actions. Any other reload (a command, a retry) locks
   * them as before.
   */
  private readonly backgroundRead = signal(false);
  /**
   * The bids on screen came from a background read. Kept apart from `backgroundRead`, which ends as
   * soon as the detail lands: the two reads run in parallel and the bids may land later. It is only
   * cleared by a read the professor asked for (a command, the retry of the bids).
   */
  private readonly bidsBackgroundRead = signal(false);

  /** What a background read may change in the summary: the best bid and the status. */
  protected readonly changeFlash = createMarketChangeFlash<'bid' | 'status'>({
    scope: () => `${this.courseId()}/${this.auctionId()}`,
    fromBackground: () => this.backgroundRead(),
    snapshot: () => {
      const view = this.view();
      if (!view) return null;
      return new Map<'bid' | 'status', FlashValue>([
        ['bid', view.bidAmount ?? view.bidText],
        ['status', view.status],
      ]);
    },
  });

  /**
   * Bids that arrived in a background read: the table marks them with the kit's row tone (fixed,
   * the kit table cannot fade a row) for a few seconds.
   */
  protected readonly newBids = createMarketChangeFlash<string>({
    scope: () => `${this.courseId()}/${this.auctionId()}`,
    fromBackground: () => this.bidsBackgroundRead(),
    includeAdded: true,
    holdMs: NEW_BID_MARK_MS,
    snapshot: () => {
      if (!this.bids.hasValue()) return null;
      const page = this.bids.value();
      return new Map<string, FlashValue>(page.content.map(bid => [String(bid.bidId), true]));
    },
  });

  private readonly destroyRef = inject(DestroyRef);

  /** Clock of the page: ticks once a second so overdue detection and countdowns update. */
  protected readonly now = signal(Date.now());

  private readonly pollIntervalMs = computed(() => {
    const a = this.auction();
    return auctionDetailPollInterval(a?.status, a?.endsAt, this.now());
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    this.destroyRef.onDestroy(() => clearInterval(timer));

    // The background read landed (or failed): the next reload is someone else's and locks again.
    effect(() => {
      if (!this.detail.isLoading()) untracked(() => this.backgroundRead.set(false));
    });

    // Students keep bidding and the auction may end while the professor looks at it: the detail
    // and the bids are read again in the background. While in a closing/settlement status it polls
    // faster (1500 ms), otherwise 5000 ms. A tick is skipped while a command runs, while
    // a read is still in flight and once the auction is in a state that no longer changes.
    effect(onCleanup => {
      const intervalMs = this.pollIntervalMs();
      const stop = pollEvery(
        () => {
          this.backgroundRead.set(true);
          this.bidsBackgroundRead.set(true);
          this.detail.reload();
          this.bids.reload();
        },
        {
          intervalMs,
          injector: this.injector,
          isBusy: () =>
            auctionIsSettled(this.auction()?.status) ||
            this.busy() ||
            this.detail.isLoading() ||
            this.bids.isLoading(),
        },
      );
      onCleanup(stop);
    });
  }

  /** The retry of the bids table: a read the professor asked for, so nothing in it is marked. */
  reloadBids(): void {
    this.bidsBackgroundRead.set(false);
    this.bids.reload();
  }

  readonly closeOpen = signal(false);

  askClose(): void {
    if (this.readOnly() || this.locked() || this.auction()?.status !== 'OPEN') return;
    this.closeOpen.set(true);
  }

  confirmClose(): void {
    const auction = this.auction();
    if (auction?.status !== 'OPEN' || this.readOnly() || this.locked()) return;
    this.busy.set(true);
    this.backgroundRead.set(false);
    this.bidsBackgroundRead.set(false);
    this.closing.set(true);
    const course = this.courseId();
    this.service
      .versionOf(course, auction.id, auction.version)
      .pipe(switchMap(version => this.service.close(course, auction.id, { version })))
      .subscribe({
        next: closed => {
          this.busy.set(false);
          this.closing.set(false);
          this.toast.success(
            this.i18n.t(
              closed.status === 'MARKED_DESERTED'
                ? 'marketplace.professor.auctions.toasts.closedDeserted'
                : 'marketplace.professor.auctions.toasts.closed',
            ),
          );
          this.detail.reload();
          this.bids.reload();
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.closing.set(false);
          if (marketProblemOf(error)?.status === 409) {
            if (isPendingBidsConflict(error)) {
              // The auction did not change: nothing to reload, the professor just retries.
              this.toast.warning(
                this.i18n.t('marketplace.professor.auctions.toasts.closePendingBids'),
              );
              return;
            }
            this.toast.error(this.i18n.t('marketplace.professor.auctions.toasts.closeConflict'));
            this.detail.reload();
            this.bids.reload();
            return;
          }
          this.toast.error(
            marketErrorMessage(
              this.i18n,
              error,
              this.i18n.t('marketplace.professor.auctions.toasts.error'),
            ),
          );
        },
      });
  }

  askCancel(): void {
    if (this.readOnly() || this.locked()) return;
    this.cancelOpen.set(true);
  }

  confirmCancel(): void {
    const auction = this.auction();
    if (!auction || this.readOnly() || this.locked()) return;
    const draft = auction.status === 'DRAFT';
    this.busy.set(true);
    this.backgroundRead.set(false);
    this.bidsBackgroundRead.set(false);
    const course = this.courseId();
    // `/detail` may come without the version: it is read from `GET /{id}` first, never guessed.
    this.service
      .versionOf(course, auction.id, auction.version)
      .pipe(switchMap(version => this.service.cancel(course, auction.id, { version })))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.toast.success(
            this.i18n.t(
              draft
                ? 'marketplace.professor.auctions.toasts.discarded'
                : 'marketplace.professor.auctions.toasts.cancelled',
            ),
          );
          this.detail.reload();
          this.bids.reload();
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.toast.error(
            marketErrorMessage(
              this.i18n,
              error,
              this.i18n.t('marketplace.professor.auctions.toasts.error'),
            ),
          );
        },
      });
  }
}
