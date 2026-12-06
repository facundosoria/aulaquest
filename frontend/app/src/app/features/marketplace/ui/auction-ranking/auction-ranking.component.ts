import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericCallout,
  GenericIcon,
  GenericItemIcon,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { auctionView, minBid, myBidState } from '../../data-access/auction-bid-rules';
import { RankingWindow, rankingWindow } from '../../data-access/auction-ranking-window';
import { auctionStage } from '../../data-access/auction-stage';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import {
  AuctionRanking,
  StudentAuctionItem,
} from '../../data-access/course-auctions-student.models';
import { parseMarketDateTime } from '../../data-access/offer-publication';

/** How a closed auction went for the student. */
export type AuctionResult = 'WON' | 'LOST';

/** The student's own bid in an auction. */
export interface OwnBidSummary {
  readonly amount: number;
  readonly createdAt: string;
}

/** One line of the list, whichever way it was known. */
interface RankingRow {
  readonly position: number | null;
  readonly name: string;
  readonly amount: number;
  readonly placedAt: string;
  readonly isMe: boolean;
}

/** What the card tells, by what is known of the ranking. */
type RankingModel =
  | { readonly kind: 'private'; readonly own: RankingRow | null }
  | {
      readonly kind: 'full';
      readonly total: number;
      readonly position: number | null;
      readonly missing: number | null;
      readonly window: RankingWindow<RankingRow>;
    }
  | { readonly kind: 'own-only' };

const TONE_BY_POSITION: Readonly<Record<number, string>> = { 1: 'gold', 2: 'silver', 3: 'bronze' };

/**
 * "Ranking de pujas" of an auction. With the ranking of the server a visible auction lists its
 * bidders (names as the server shortens them) with the student's position, and a long list is cut
 * to the top three, a gap and the window around the student's row. A blind auction, or a visible
 * one in its final phase, only has the student's own row beside a notice that the bids are private.
 * Without the ranking (the request failed) it falls back to what the student has: their own bid and
 * the leading amount of the auction.
 */
@Component({
  selector: 'app-auction-ranking',
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericCallout,
    GenericIcon,
    GenericItemIcon,
    NgTemplateOutlet,
    TPipe,
  ],
  template: `
    <section class="ranking" aria-labelledby="ranking-title">
      <h3 id="ranking-title" class="eyebrow">
        {{ 'marketplace.studentAuctions.ranking.title' | t }}
      </h3>

      @let m = model();
      @if (m.kind === 'private') {
        <generic-callout
          tone="info"
          [live]="false"
          [title]="
            (view() === 'BLIND'
              ? 'marketplace.studentAuctions.ranking.blindTitle'
              : 'marketplace.studentAuctions.ranking.finalTitle'
            ) | t
          "
        >
          {{
            (view() === 'BLIND'
              ? 'marketplace.studentAuctions.ranking.blindText'
              : 'marketplace.studentAuctions.finalRule'
            ) | t
          }}
        </generic-callout>
        @if (m.own; as own) {
          <ol class="list" [attr.aria-label]="'marketplace.studentAuctions.ranking.title' | t">
            <ng-container
              [ngTemplateOutlet]="rowTpl"
              [ngTemplateOutletContext]="{ $implicit: own }"
            />
          </ol>
        } @else {
          <ng-container [ngTemplateOutlet]="emptyTpl" />
        }
      } @else if (m.kind === 'full') {
        @if (m.position !== null) {
          <div
            class="banner"
            [attr.data-state]="m.position === 1 ? 'LEADING' : 'OUTBID'"
            [attr.data-flash]="flashOn('standing')"
          >
            <generic-icon [name]="m.position === 1 ? 'trophy' : 'user'" [size]="20" />
            @if (closed()) {
              <!-- The result comes from the final status of the bid, as in the Resultado card. -->
              @if (result(); as r) {
                <strong>{{ 'marketplace.studentAuctions.ranking.banner.' + r | t }}</strong>
                @if (r === 'WON') {
                  <span class="detail">
                    {{ 'marketplace.studentAuctions.ranking.wonDetail' | t }}
                  </span>
                }
              } @else {
                <strong>
                  {{
                    'marketplace.studentAuctions.ranking.banner.finalPosition'
                      | t: { position: m.position, total: m.total }
                  }}
                </strong>
              }
            } @else if (m.position === 1) {
              <strong>{{ 'marketplace.studentAuctions.ranking.banner.LEADING' | t }}</strong>
              <span class="detail">
                {{ 'marketplace.studentAuctions.ranking.leadingDetail' | t }}
              </span>
            } @else {
              <strong>
                {{
                  'marketplace.studentAuctions.ranking.banner.position'
                    | t: { position: m.position, total: m.total }
                }}
              </strong>
              @if (m.missing !== null) {
                <span class="detail">
                  {{ 'marketplace.studentAuctions.ranking.missing' | t: { n: format(m.missing) } }}
                </span>
              }
            }
          </div>
        }

        @if (m.window.top.length) {
          <ol class="list" [attr.aria-label]="'marketplace.studentAuctions.ranking.title' | t">
            @for (row of m.window.top; track $index) {
              <!-- The rows have no id: only the top place can say it changed hands. -->
              <ng-container
                [ngTemplateOutlet]="rowTpl"
                [ngTemplateOutletContext]="{ $implicit: row, flash: $first && !!flashOn('top') }"
              />
            }
            @if (m.window.gap) {
              <li class="gap" aria-hidden="true">…</li>
            }
            @for (row of m.window.tail; track $index) {
              <ng-container
                [ngTemplateOutlet]="rowTpl"
                [ngTemplateOutletContext]="{ $implicit: row }"
              />
            }
          </ol>
        }
        @if (m.position === null) {
          <ng-container [ngTemplateOutlet]="emptyTpl" />
        }
      } @else {
        @if (bannerKey(); as key) {
          <div class="banner" [attr.data-state]="state()" [attr.data-flash]="flashOn('standing')">
            <generic-icon [name]="state() === 'LEADING' ? 'trophy' : 'user'" [size]="20" />
            <strong>{{ 'marketplace.studentAuctions.ranking.banner.' + key | t }}</strong>
            @if (bannerDetail(); as detail) {
              <span class="detail">{{ detail }}</span>
            }
          </div>
        }

        @if (leaderAmount() !== null && state() !== 'LEADING') {
          <div class="row is-leader" [attr.data-flash]="flashOn('leader')">
            <generic-icon name="trophy" [size]="20" class="rank" />
            <span class="name">{{ 'marketplace.studentAuctions.ranking.leader' | t }}</span>
            <span class="amount tpi-num">
              <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
              {{ format(leaderAmount() ?? 0) }}
            </span>
          </div>
        }

        @if (ownRow(); as own) {
          <div class="row is-me">
            <ng-container
              [ngTemplateOutlet]="rowBody"
              [ngTemplateOutletContext]="{ $implicit: own }"
            />
          </div>
        } @else {
          <ng-container [ngTemplateOutlet]="emptyTpl" />
        }
      }
    </section>

    <ng-template #rowTpl let-row let-flash="flash">
      <li
        class="row"
        [class.is-me]="row.isMe"
        [attr.data-rank]="tone(row.position)"
        [attr.data-flash]="flash ? 'true' : null"
      >
        <ng-container [ngTemplateOutlet]="rowBody" [ngTemplateOutletContext]="{ $implicit: row }" />
      </li>
    </ng-template>

    <ng-template #rowBody let-row>
      <span class="place">
        @if (row.position === 1) {
          <generic-icon name="trophy" [size]="20" aria-hidden="true" />
        } @else if (row.position !== null) {
          <span aria-hidden="true">#{{ row.position }}</span>
        }
        @if (row.position !== null) {
          <span class="tpi-sr-only">
            {{ 'marketplace.studentAuctions.ranking.place' | t: { n: row.position } }}
          </span>
        }
      </span>
      <generic-avatar size="sm" [ring]="avatarRing(row)" [name]="row.name" />
      <span class="name">
        {{ row.name }}
        @if (row.isMe) {
          <generic-badge size="sm" tone="primary">
            {{ 'marketplace.studentAuctions.ranking.yourBid' | t }}
          </generic-badge>
        }
      </span>
      <span class="amount tpi-num">
        <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
        {{ format(row.amount) }}
      </span>
      <span class="when tpi-num">{{ dateText(row.placedAt) }}</span>
    </ng-template>

    <ng-template #emptyTpl>
      <p class="empty">
        <generic-icon name="lock" [size]="18" />
        {{ 'marketplace.studentAuctions.ranking.noBid' | t }}
      </p>
    </ng-template>
  `,
  styleUrl: './auction-ranking.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionRankingComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly auction = input.required<StudentAuctionItem>();
  /** Current instant in epoch milliseconds. */
  readonly now = input.required<number>();
  /** The student's own bid, or `null` when there is none: all there is without the ranking. */
  readonly myBid = input<OwnBidSummary | null>(null);
  /** The ranking of the server; `undefined` while it loads or when it could not be read. */
  readonly ranking = input<AuctionRanking | undefined>(undefined);
  /**
   * Values that just changed in a background read: `standing` tints the banner, `top` the first
   * row and `leader` the leading bid shown without the ranking.
   */
  readonly flash = input<ReadonlySet<string>>(new Set());
  /**
   * How a closed auction went for the student, from the final status of their bid (WINNING or
   * RELEASED). Without it the banner infers the result from the leading amount.
   */
  readonly result = input<AuctionResult | null>(null);

  protected readonly view = computed(() => auctionView(this.auction(), this.now()));
  protected readonly state = computed(() =>
    myBidState(this.auction(), this.myBid()?.amount, this.now()),
  );
  protected readonly leaderAmount = computed(() => this.auction().bestBid ?? null);
  /**
   * The auction no longer takes bids (closed, cancelled or past its end): the banner stops telling
   * the live standing. Who won comes only from `result`, never from the place or the amounts.
   */
  protected readonly closed = computed(
    () => auctionStage(this.auction(), this.now()).stage === 'closed',
  );
  /**
   * Banner title without the ranking: the standing while open; once closed, the result of the bid,
   * or no banner while it is unknown (a cancelled auction, or one still settling).
   */
  protected readonly bannerKey = computed((): string | null => {
    const state = this.state();
    if (!this.closed()) return state === 'NONE' ? null : state;
    return this.result();
  });

  private readonly youLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('marketplace.studentAuctions.leaderYou');
  });

  /** The own bid as a row, from the ranking when it has it and from the own bid query otherwise. */
  protected readonly ownRow = computed((): RankingRow | null => {
    const ranking = this.ranking();
    const mine = this.myBid();
    const amount = ranking?.myAmount ?? mine?.amount;
    const placedAt = ranking?.myPlacedAt ?? mine?.createdAt;
    if (amount == null || !placedAt) return null;
    return { position: null, name: this.youLabel(), amount, placedAt, isMe: true };
  });

  protected readonly model = computed((): RankingModel => {
    const ranking = this.ranking();
    if (this.view() !== 'VISIBLE') return { kind: 'private', own: this.ownRow() };
    if (!ranking) return { kind: 'own-only' };
    // The server hides the positions of a private ranking: `totalBidders` is null then.
    if (ranking.totalBidders === null) return { kind: 'private', own: this.ownRow() };

    const you = this.youLabel();
    const rows = ranking.entries.map((entry): RankingRow => ({
      position: entry.position,
      name: entry.isMe ? you : (entry.displayName ?? ''),
      amount: entry.amount,
      placedAt: entry.placedAt,
      isMe: entry.isMe,
    }));
    let meIndex = rows.findIndex(row => row.isMe);
    // Beyond the rows the server sends (it caps them), the own place still comes in its own fields.
    const own = this.ownRow();
    if (meIndex < 0 && ranking.myPosition !== null && own) {
      rows.push({ ...own, position: ranking.myPosition });
      meIndex = rows.length - 1;
    }
    return {
      kind: 'full',
      total: ranking.totalBidders,
      position: ranking.myPosition,
      missing: ranking.missingToLead,
      window: rankingWindow(rows, meIndex),
    };
  });

  /** What the student still needs to take the lead, once outbid (without the ranking). */
  protected readonly bannerDetail = computed(() => {
    this.i18n.lang();
    const own = this.myBid()?.amount;
    if (this.closed()) {
      // A closed auction can no longer be won: no "missing to lead".
      return this.bannerKey() === 'WON'
        ? this.i18n.t('marketplace.studentAuctions.ranking.wonDetail')
        : '';
    }
    if (this.state() === 'LEADING') {
      return this.i18n.t('marketplace.studentAuctions.ranking.leadingDetail');
    }
    const missing = minBid(this.auction(), own) - (own ?? 0);
    return this.i18n.t('marketplace.studentAuctions.ranking.missing', {
      n: this.format(missing),
    });
  });

  /** `data-flash` of the element that shows `key`: on while its flash lasts. */
  protected flashOn(key: string): 'true' | null {
    return this.flash().has(key) ? 'true' : null;
  }

  protected tone(position: number | null): string | null {
    return position === null ? null : (TONE_BY_POSITION[position] ?? null);
  }

  protected avatarRing(row: RankingRow): 'primary' | 'gold' | 'none' {
    if (row.isMe) return 'primary';
    return row.position === 1 ? 'gold' : 'none';
  }

  protected dateText(placedAt: string): string {
    return this.regionalFormat.dateTime(parseMarketDateTime(placedAt));
  }

  protected format(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }
}
