import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericCard, GenericIcon, GenericItemIcon } from '@2026-p4-fe/ui';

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

import { AuctionCountdownComponent } from '../auction-countdown/auction-countdown.component';

/**
 * One auction of the professor market: the lot, state and bidding badges, the best bid (or why it
 * is not shown), base and raise, the time left or the opening/closing date, and at most two visible
 * actions per state, the rest in a "more" menu (the same as its list row, see `app-auction-actions`).
 * Presentational: the page decides what each action does. `preview` hides every action (the form
 * preview).
 */
@Component({
  selector: 'app-auction-card',
  imports: [
    AuctionCountdownComponent,
    AuctionActionsComponent,
    ItemIcon3dComponent,
    GenericBadge,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    RouterLink,
    TPipe,
  ],
  template: `
    <generic-card [attr.data-status]="auction().status" [topAccent]="cardAccent()">
      <article class="auction-card" [class.is-inactive]="over()">
        <div class="lot">
          <span class="lot-art" aria-hidden="true">
            <!-- The lot turns on the arcade stage, as the store items do (MARKET_ART_3D). -->
            <app-item-icon-3d
              [kind]="auction().itemKind"
              [tier]="auction().itemIcon.shape"
              [variant]="auction().itemIcon.variant"
              [size]="44"
              [animated]="!over()"
            />
          </span>
          <div class="lot-text">
            @if (preview()) {
              <!-- The preview sits under its own "Vista previa" heading. -->
              <h3 class="lot-name is-preview">{{ auction().name }}</h3>
            } @else {
              <a class="lot-link" [routerLink]="openLink()">
                <h2 class="lot-name">{{ auction().name }}</h2>
              </a>
            }
            @if (auction().description; as desc) {
              <p class="lot-desc" [attr.title]="desc">{{ desc }}</p>
            }
            @if (auction().typeLabel || auction().lotSummary) {
              <p class="lot-meta" [attr.title]="lotMetaTitle()">
                {{ auction().typeLabel }}
                @if (auction().typeLabel && auction().lotSummary) {
                  ·
                }
                {{ auction().lotSummary }}
              </p>
            } @else if (preview()) {
              <p class="lot-meta">
                {{ 'marketplace.professor.auctions.form.previewEmptyMeta' | t }}
              </p>
            }
          </div>
          @if (!preview()) {
            <!-- The "more" menu in the top right corner, as on every card of the market. -->
            <div class="card-menu">
              <app-auction-actions
                part="menu"
                [auction]="auction()"
                [detailLink]="detailLink()"
                [readOnly]="readOnly()"
                [busy]="busy()"
                (action)="action.emit($event)"
              />
            </div>
          }
        </div>

        <div class="badges" [attr.data-flash]="flashOn('status')">
          <generic-badge size="sm" [tone]="status().tone" [appearance]="status().appearance">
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

        <!-- Best bid and rules side by side: the two figures the professor compares at a glance. -->
        <dl class="figures">
          <div class="figure" [attr.data-flash]="flashOn('bid')">
            <dt>{{ auction().bidLabel }}</dt>
            @if (auction().bidAmount !== null) {
              <dd class="bid-value">
                <generic-item-icon kind="coin" [size]="18" />
                <b class="tpi-num">{{ coins(auction().bidAmount!) }}</b>
              </dd>
            } @else {
              <dd class="muted">
                @if (auction().bidHidden) {
                  <generic-icon name="lock" [size]="14" />
                }
                {{ auction().bidText }}
              </dd>
            }
          </div>
          <div class="figure">
            <dt>{{ 'marketplace.professor.auctions.rules' | t }}</dt>
            @if (auction().baseAmount !== null) {
              <dd class="bid-value rules-value">
                <span class="tpi-sr-only">
                  {{ 'marketplace.professor.auctions.baseLabel' | t }}:
                </span>
                <generic-item-icon kind="coin" [size]="18" />
                <b class="tpi-num">{{ coins(auction().baseAmount!) }}</b>
              </dd>
            } @else {
              <dd class="muted">{{ auction().baseText }}</dd>
            }
            @if (auction().incrementText) {
              <dd class="rules-increment">
                {{ auction().incrementText }}
              </dd>
            }
            @if (auction().rebidText) {
              <dd class="rules-rebid">
                {{ auction().rebidText }}
              </dd>
            }
          </div>
        </dl>

        <div class="when-row">
          @if (auction().endsAt; as endsAt) {
            <app-auction-countdown
              compact
              [endsAt]="endsAt"
              [durationMinutes]="auction().durationMinutes ?? null"
            />
          } @else if (previewLeft()) {
            <span class="when">
              <generic-icon name="clock" [size]="14" />
              {{ previewLeft() }}
            </span>
          } @else if (auction().timeText) {
            <span class="when">
              <generic-icon
                [name]="auction().group === 'SCHEDULED' ? 'calendar' : 'clock'"
                [size]="14"
              />
              {{ auction().timeText }}
            </span>
          }
        </div>

        @if (!preview()) {
          <div class="card-actions">
            <app-auction-actions
              part="buttons"
              [auction]="auction()"
              [detailLink]="detailLink()"
              [readOnly]="readOnly()"
              [busy]="busy()"
              (action)="action.emit($event)"
            />
          </div>
        }
      </article>
    </generic-card>
  `,
  styleUrl: './auction-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly auction = input.required<AuctionCardView>();
  /** Route of the auction detail. */
  readonly detailLink = input<readonly unknown[] | string>([]);
  readonly readOnly = input(false);
  /** The card opens the editor in the side panel while the auction is an editable draft, its detail otherwise. */
  protected readonly openLink = computed(() =>
    auctionActionsFor(this.auction(), this.readOnly()).menu.includes('edit')
      ? auctionEditLink(this.detailLink())
      : this.detailLink(),
  );
  /** An action on this auction is running: its buttons wait. */
  readonly busy = input(false);
  /** Form preview: no links and no actions. */
  readonly preview = input(false);
  /** Preview only: the time left the auction would open with ("Faltan 3 días"). */
  readonly previewLeft = input('');
  /**
   * Values of the list that just changed in a background read, as `<auctionId>:bid` or
   * `<auctionId>:status`: this card tints its own.
   */
  readonly flash = input<ReadonlySet<string>>(new Set());

  readonly action = output<AuctionAction>();

  protected readonly status = computed(() => statusView(this.auction().family));
  protected readonly over = computed(() => auctionIsOver(this.auction().group));
  /**
   * Strip of colour on top of the card: green while it runs, red in its final phase, blue while
   * it waits to open. Decorative: the status badges say the same in words.
   */
  protected readonly cardAccent = computed((): 'success' | 'danger' | 'primary' | null => {
    const auction = this.auction();
    if (auction.status === 'OPEN') return auction.inFinalPhase ? 'danger' : 'success';
    return auction.status === 'SCHEDULED' ? 'primary' : null;
  });
  /** The kind line is cut to one line in the card: its title carries it whole. */
  protected readonly lotMetaTitle = computed(() => {
    const { typeLabel, lotSummary } = this.auction();
    return lotSummary ? `${typeLabel} · ${lotSummary}` : typeLabel;
  });

  /** `data-flash` of the element that shows `field` of this auction: on while its flash lasts. */
  protected flashOn(field: 'bid' | 'status'): 'true' | null {
    return this.flash().has(`${this.auction().id}:${field}`) ? 'true' : null;
  }

  protected coins(amount: number): string {
    return this.regionalFormat.number(amount);
  }
}
