import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { I18nPort } from '../../../../core/i18n';
import { auctionLotSummary } from '../../data-access/auction-manage-view';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericItemIcon,
  GenericModal,
  ItemKind,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { STAGE_BADGES, auctionStage } from '../../data-access/auction-stage';
import { auctionView, isFinalPhase, myBidState } from '../../data-access/auction-bid-rules';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { ItemIcon, itemIconOf } from '../../data-access/item-icon';
import { ItemArtComponent } from '../item-art/item-art.component';
import { injectStudentMarketLink } from '../../data-access/student-market-link';
import { TYPE_KINDS } from '../catalog-offer/catalog-offer-view';
import { AuctionRulesComponent } from '../auction-rules/auction-rules.component';
import { AuctionTimeComponent } from '../auction-time/auction-time.component';

/**
 * Presentational card of an open auction in the student course market, as a card of the grid or a
 * horizontal row of the list: tinted art, mode and stage badges, name, closing time, the leading
 * offer and two actions. "Ver reglas" opens the rules in a modal; "Ver subasta" goes to the
 * detail, where the bidding is. It only tells what the list payload has: the leader's name is not
 * in it, so the leader row appears only when the student is the one leading, or to say it is hidden.
 */
@Component({
  selector: 'app-student-auction-card',
  imports: [
    AuctionRulesComponent,
    AuctionTimeComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    GenericModal,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
    ItemArtComponent,
  ],
  host: { '[attr.data-stage]': 'stage().stage', '(click)': 'openDetail($event)' },
  template: `
    <generic-card
      [class]="'auction-card' + (layout() === 'row' ? ' is-row' : '')"
      padding="none"
      customTopAccentColor="var(--sem)"
      fill
      stack
    >
      <article
        [class]="'auction' + (layout() === 'row' ? ' is-row' : '')"
        [attr.aria-label]="lotName()"
      >
        <div class="art">
          <app-item-art
            [kind]="itemKind()"
            [tier]="itemIcon().shape"
            [color]="itemIcon().variant"
            [size]="layout() === 'row' ? 48 : 64"
          />
        </div>

        <div class="body">
          <div class="badges" [attr.data-flash]="flashOn('status')">
            <generic-badge
              class="mode"
              size="sm"
              appearance="soft"
              [tone]="auction().mode === 'BLIND' ? 'secondary' : 'primary'"
            >
              <span class="mode-content">
                <generic-icon [name]="auction().mode === 'VISIBLE' ? 'eye' : 'lock'" [size]="12" />
                {{ 'marketplace.studentAuctions.modes.' + auction().mode | t }}
              </span>
            </generic-badge>
            <generic-badge
              size="sm"
              [tone]="stageBadge().tone"
              [appearance]="stageBadge().appearance"
            >
              {{ 'marketplace.studentAuctions.stages.' + stage().stage | t }}
            </generic-badge>
          </div>

          <h3 class="name" [title]="lotName()">{{ lotName() }}</h3>
          @if (lotSummary(); as summary) {
            <p class="lot-summary" [title]="summary">{{ summary }}</p>
          }
          @if (lotDescription(); as desc) {
            <p class="lot-desc" [title]="desc">{{ desc }}</p>
          }

          <app-auction-time class="time" [auction]="auction()" [now]="now()" />

          <dl class="facts">
            <div [attr.data-flash]="flashOn('leader')">
              <dt>{{ 'marketplace.studentAuctions.leadOffer' | t }}</dt>
              <dd>
                @if (view() === 'VISIBLE') {
                  @if (auction().bestBid !== null && auction().bestBid !== undefined) {
                    <span class="amount tpi-num">
                      <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                      {{ auction().bestBid }}
                    </span>
                  } @else {
                    <span class="hidden">{{ 'marketplace.studentAuctions.noBidsYet' | t }}</span>
                  }
                } @else {
                  <span class="hidden">{{ 'marketplace.studentAuctions.hiddenShort' | t }}</span>
                }
              </dd>
            </div>
            @if (view() !== 'VISIBLE') {
              <div>
                <dt>{{ 'marketplace.studentAuctions.leader' | t }}</dt>
                <dd>
                  <span class="hidden">{{ 'marketplace.studentAuctions.hiddenLeader' | t }}</span>
                </dd>
              </div>
            } @else if (state() === 'LEADING') {
              <div>
                <dt>{{ 'marketplace.studentAuctions.leader' | t }}</dt>
                <dd>{{ 'marketplace.studentAuctions.leaderYou' | t }}</dd>
              </div>
            }
            @if (myBid(); as bid) {
              <div>
                <dt>{{ 'marketplace.studentAuctions.myBid' | t }}</dt>
                <dd class="amount tpi-num">
                  <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                  {{ bid }}
                </dd>
              </div>
            }
          </dl>

          <div class="actions">
            <button
              genericButton
              type="button"
              variant="secondary"
              size="sm"
              [attr.aria-label]="
                'marketplace.studentAuctions.viewRulesFor' | t: { name: lotName() }
              "
              (click)="rulesOpen.set(true)"
            >
              {{ 'marketplace.studentAuctions.viewRules' | t }}
            </button>
            <a
              genericButton
              variant="primary"
              size="sm"
              [routerLink]="detailLink()"
              [attr.aria-label]="
                'marketplace.studentAuctions.viewAuctionFor' | t: { name: lotName() }
              "
            >
              {{ 'marketplace.studentAuctions.viewAuction' | t }}
            </a>
          </div>
        </div>
      </article>
    </generic-card>

    @if (rulesOpen()) {
      <generic-modal
        [open]="rulesOpen()"
        [title]="'marketplace.studentAuctions.rules.title' | t: { name: lotName() }"
        [closeLabel]="'common.actions.close' | t"
        size="md"
        (closed)="rulesOpen.set(false)"
      >
        <div class="rules-modal">
          @if (lotSummary(); as summary) {
            <p class="rules-summary">{{ summary }}</p>
          }
          @if (lotDescription()) {
            <p class="rules-desc">{{ lotDescription() }}</p>
          }
          <app-auction-rules [auction]="auction()" [columns]="1" />
          <generic-callout
            tone="info"
            density="compact"
            [live]="false"
            [title]="'marketplace.studentAuctions.modes.' + auction().mode | t"
          >
            {{
              (auction().mode === 'VISIBLE'
                ? 'marketplace.studentAuctions.explain.VISIBLE'
                : 'marketplace.studentAuctions.explain.BLIND'
              ) | t
            }}
          </generic-callout>
          @if (finalPhase()) {
            <generic-callout tone="warning" density="compact" [live]="false">
              {{ 'marketplace.studentAuctions.finalRule' | t }}
            </generic-callout>
          }
        </div>
        <div footer class="rules-footer">
          <generic-button variant="primary" size="sm" (click)="rulesOpen.set(false)">
            {{ 'common.actions.close' | t }}
          </generic-button>
        </div>
      </generic-modal>
    }
  `,
  styleUrl: './student-auction-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentAuctionCardComponent {
  private readonly marketLink = injectStudentMarketLink();
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  readonly auction = input.required<StudentAuctionItem>();
  readonly courseId = input.required<string>();
  /** Current instant in epoch milliseconds, from the page's single clock. */
  readonly now = input.required<number>();
  /** The student's own bid, when there is one. */
  readonly myBid = input<number | undefined>(undefined);
  readonly layout = input<'card' | 'row'>('card');
  /**
   * Values of the page that just changed in a background read, as `<auctionId>:leader` or
   * `<auctionId>:status`: this card tints its own.
   */
  readonly flash = input<ReadonlySet<string>>(new Set());

  protected readonly rulesOpen = signal(false);

  protected readonly lotName = computed(
    () => this.auction().lot?.name ?? this.auction().lot?.templateId ?? 'Item',
  );
  protected readonly lotDescription = computed(() => this.auction().lot?.description ?? '');
  protected readonly lotSummary = computed(() => auctionLotSummary(this.i18n, this.auction().lot));

  protected readonly itemKind = computed((): ItemKind => {
    const itemType = this.auction().lot?.itemType;
    return itemType ? TYPE_KINDS[itemType] : 'shield';
  });

  /** Icon frozen in the lot: its shape (the kit `tier`) and colour. */
  protected readonly itemIcon = computed((): ItemIcon => {
    const lot = this.auction().lot;
    return itemIconOf(lot?.itemType, lot, lot?.configuration);
  });

  /** How far along the auction is; it tints the card, its badge and the bar. */
  protected readonly stage = computed(() => auctionStage(this.auction(), this.now()));
  protected readonly stageBadge = computed(() => STAGE_BADGES[this.stage().stage]);

  protected readonly finalPhase = computed(() => isFinalPhase(this.auction(), this.now()));
  protected readonly view = computed(() => auctionView(this.auction(), this.now()));
  protected readonly state = computed(() => myBidState(this.auction(), this.myBid(), this.now()));

  protected readonly detailLink = computed(() =>
    this.marketLink(this.courseId(), 'auctions', this.auction().id),
  );

  /** `data-flash` of the element that shows `field` of this auction: on while its flash lasts. */
  protected flashOn(field: 'leader' | 'status'): 'true' | null {
    return this.flash().has(`${this.auction().id}:${field}`) ? 'true' : null;
  }

  /**
   * A click anywhere on the card opens its detail, except on its own buttons and links, which
   * keep their action. Pointer shortcut only: the "View auction" link stays the keyboard and
   * screen reader control, so the card adds no extra tab stop.
   */
  protected openDetail(event: MouseEvent): void {
    if ((event.target as Element | null)?.closest('a, button, generic-modal')) return;
    void this.router.navigate(this.detailLink());
  }
}
