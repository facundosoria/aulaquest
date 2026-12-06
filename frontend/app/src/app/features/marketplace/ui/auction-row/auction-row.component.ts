import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericCountdownTimer, GenericIcon, GenericItemIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { statusView } from '../../../../core/ui/status/status-tone';
import {
  AuctionAction,
  AuctionCardView,
  auctionActionsFor,
  auctionEditLink,
  auctionIsOver,
} from '../../data-access/auction-manage-view';
import { AuctionActionsComponent } from '../auction-actions/auction-actions.component';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';

/**
 * One auction in the list view of the professor auctions page, drawn like the offer and goal
 * rows: lot art, state and bidding chips with the lot name, the best bid, base and raise and
 * when it opens or closes, and the same actions as its card (`app-auction-actions`, each named
 * after the lot). Presentational: the page decides what each action does.
 *
 * The four tracks belong to the list that holds the rows (`.auctions-list` of the page): each
 * row is a subgrid of it, so the facts and the actions take the width of the widest row of
 * the page and every row lines up.
 */
@Component({
  selector: 'app-auction-row',
  imports: [
    AuctionActionsComponent,
    GenericBadge,
    GenericCountdownTimer,
    GenericIcon,
    GenericItemIcon,
    RouterLink,
    TPipe,
    ItemIcon3dComponent,
  ],
  template: `
    <article class="row tpi-card tpi-studs" [class.is-inactive]="over()">
      <div class="art">
        <!-- The lot turns on the arcade stage, as on the auction cards; still once it is over. -->
        <app-item-icon-3d
          [kind]="auction().itemKind"
          [tier]="auction().itemIcon.shape"
          [variant]="auction().itemIcon.variant"
          [size]="36"
          [animated]="!over()"
        />
      </div>

      <div class="main">
        <div class="meta" [attr.data-flash]="flashOn('status')">
          <generic-badge size="sm" appearance="solid" [tone]="status().tone">
            {{ auction().statusLabel }}
          </generic-badge>
          <generic-badge size="sm" tone="neutral" appearance="outline">
            @if (auction().blind) {
              <generic-icon name="lock" [size]="14" />
            } @else {
              <generic-icon name="eye" [size]="14" />
            }
            {{ auction().modeLabel }}
          </generic-badge>
          @if (auction().inFinalPhase) {
            <generic-badge size="sm" tone="gold">
              {{ 'marketplace.professor.auctions.finalPhase' | t }}
            </generic-badge>
          }
        </div>
        <!-- ui-review: a long name is cut to one line; the hover shows it whole and the heading keeps it for screen readers -->
        <h2 class="name tpi-offer-name" [attr.title]="auction().name">
          <a class="name-link" [routerLink]="openLink()">{{ auction().name }}</a>
        </h2>
        @if (auction().description; as desc) {
          <p class="lot-desc" [attr.title]="desc">{{ desc }}</p>
        }
        @if (metaLine()) {
          <p class="lot-meta">{{ metaLine() }}</p>
        }
      </div>

      <div class="facts">
        <div class="bid" [attr.data-flash]="flashOn('bid')">
          <span class="bid-label">{{ auction().bidLabel }}</span>
          @if (auction().bidAmount !== null) {
            <span class="bid-value">
              <generic-item-icon kind="coin" [size]="18" />
              <b class="tpi-num">{{ coins(auction().bidAmount!) }}</b>
            </span>
          } @else {
            <span class="bid-value muted">
              @if (auction().bidHidden) {
                <generic-icon name="lock" [size]="14" />
              }
              {{ auction().bidText }}
            </span>
          }
        </div>
        <div class="rules">
          {{ auction().baseText }}
          @if (auction().incrementText) {
            · {{ auction().incrementText }}
          }
          @if (auction().rebidText) {
            · {{ auction().rebidText }}
          }
        </div>
        @if (auction().endsAt; as endsAt) {
          <div class="when">
            <generic-countdown-timer
              [pauseLabel]="'kit.countdown.pause' | t"
              [resumeLabel]="'kit.countdown.resume' | t"
              format="compact"
              [endsAt]="endsAt"
              [label]="'marketplace.professor.auctions.countdown' | t"
              [expiredLabel]="'marketplace.professor.auctions.countdownEnded' | t"
              [dayUnit]="'marketplace.professor.time.dayUnit' | t"
              [hourUnit]="'marketplace.professor.time.hourUnit' | t"
              [minuteUnit]="'marketplace.professor.time.minuteUnit' | t"
            />
          </div>
        } @else if (auction().timeText) {
          <div class="when">
            <generic-icon
              [name]="auction().group === 'SCHEDULED' ? 'calendar' : 'clock'"
              [size]="14"
            />
            {{ auction().timeText }}
          </div>
        }
      </div>

      <div class="actions">
        <app-auction-actions
          labelled
          [auction]="auction()"
          [detailLink]="detailLink()"
          [readOnly]="readOnly()"
          [busy]="busy()"
          (action)="action.emit($event)"
        />
      </div>
    </article>
  `,
  styleUrl: './auction-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionRowComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly auction = input.required<AuctionCardView>();
  /** Route of the auction detail. */
  readonly detailLink = input<readonly unknown[] | string>([]);
  readonly readOnly = input(false);
  /** The row opens the editor in the side panel while the auction is an editable draft, its detail otherwise. */
  protected readonly openLink = computed(() =>
    auctionActionsFor(this.auction(), this.readOnly()).menu.includes('edit')
      ? auctionEditLink(this.detailLink())
      : this.detailLink(),
  );
  /** An action on this auction is running: its buttons wait. */
  readonly busy = input(false);
  /**
   * Values of the list that just changed in a background read, as `<auctionId>:bid` or
   * `<auctionId>:status`: this row tints its own.
   */
  readonly flash = input<ReadonlySet<string>>(new Set());

  readonly action = output<AuctionAction>();

  protected readonly status = computed(() => statusView(this.auction().family));
  protected readonly over = computed(() => auctionIsOver(this.auction().group));

  /** Type of the lot and its mechanics, e.g. "Escudo · Cargas: 2". */
  protected readonly metaLine = computed(() =>
    [this.auction().typeLabel, this.auction().lotSummary].filter(Boolean).join(' · '),
  );

  /** `data-flash` of the element that shows `field` of this auction: on while its flash lasts. */
  protected flashOn(field: 'bid' | 'status'): 'true' | null {
    return this.flash().has(`${this.auction().id}:${field}`) ? 'true' : null;
  }

  protected coins(amount: number): string {
    return this.regionalFormat.number(amount);
  }
}
