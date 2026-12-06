import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import { GenericBadge, GenericButton, GenericIcon, GenericPagination } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ChestStudentPrize,
  ChestStudentView,
  OrderChestReward,
  compareRarity,
  isCoinsPrize,
  isXpPrize,
} from '../../data-access/chest.models';
import { itemIconColorOf } from '../../data-access/item-icon';
import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  parsePageSize,
  persistedPageSize,
} from '../../../../core/pagination';
import { chestIconOf } from '../../data-access/chest-icon';
import { chestPrizeKind, chestPrizeLabel } from '../../data-access/chest-prize-display';
import { ChestCardComponent } from '../chest-card/chest-card.component';
import { ChestPrizeCardComponent } from '../chest-prize-card/chest-prize-card.component';
import {
  bestPrizeRarity,
  chestRarityBadgeStyle,
  chestRarityClass,
  chestRarityTone,
} from '../chest-rarity/chest-rarity';
import { ChestRouletteComponent, ChestSpinRound } from '../chest-roulette/chest-roulette.component';

import { ItemArtComponent } from '../item-art/item-art.component';

/**
 * Student chest market: a picker of the published chests and, once one is chosen, its opening
 * view (chest, roulette, status and buttons beside the prizes it can drop, best rarity first).
 * Presentational: the page owns the purchase, the draw and the balance, and tells this view what
 * to show. The live region announces whatever `announcement` says; the page puts the picker's
 * pagination in the content slot.
 */
@Component({
  selector: 'app-chests-view',
  imports: [
    ItemArtComponent,
    ChestCardComponent,
    ChestPrizeCardComponent,
    ChestRouletteComponent,
    GenericBadge,
    GenericButton,
    GenericIcon,
    GenericPagination,
    TPipe,
  ],
  template: `
    <div class="sr-only" role="status" aria-live="polite">{{ announcement() }}</div>

    @if (selected(); as chest) {
      <!-- The way back is the page's own back link above the view, so the open chest has none. -->
      <section class="open-view" [attr.aria-label]="chest.name">
        <div class="open-layout">
          <div class="open-panel tpi-card tpi-studs">
            <generic-badge
              class="open-rarity"
              size="md"
              appearance="soft"
              [tone]="bestTone()"
              [style]="bestBadgeStyle()"
            >
              {{ 'marketplace.chests.rarity.' + bestRarity() | t }}
            </generic-badge>

            <div [class]="'chest-stage ' + bestRarityClass()">
              <app-item-art [kind]="chestIcon().kind" [color]="chestIcon().variant" [size]="104" />
            </div>

            <h3 class="open-title">{{ chest.name }}</h3>
            @if (chest.description) {
              <p class="open-desc">{{ chest.description }}</p>
            }

            <app-chest-roulette
              [prizes]="chest.prizes"
              [round]="round()"
              [waiting]="waiting()"
              (stopped)="stopped.emit($event)"
            />

            <div class="open-actions">
              <div class="action-status status-box" role="status">
                @if (won(); as prize) {
                  <div [class]="'won-banner ' + prize.rarityClass">
                    <app-item-art
                      [kind]="prize.kind"
                      [tier]="prize.tier"
                      [color]="prize.variant"
                      [size]="32"
                    />
                    <span class="won-texts">
                      <span class="won-text">
                        @if (lifeNotCredited()) {
                          {{
                            'marketplace.chests.student.lifeNotCredited' | t: { name: prize.label }
                          }}
                        } @else {
                          {{ 'marketplace.chests.student.youWon' | t: { name: prize.label } }}
                        }
                      </span>
                      @if (prize.coins) {
                        <!-- Accounting credits the coins after the order is confirmed (DEC-034). -->
                        <span class="won-note">
                          {{
                            (coinsCreditLate()
                              ? 'marketplace.chests.student.coinsCreditLate'
                              : 'marketplace.chests.student.coinsCreditedSoon'
                            ) | t
                          }}
                        </span>
                      } @else if (prize.xp) {
                        <!-- Roadmap credits the XP after the order is confirmed (DEC-033). -->
                        <span class="won-note">
                          {{ 'marketplace.chests.student.xpCreditedSoon' | t }}
                        </span>
                      }
                    </span>
                  </div>
                } @else if (confirmedPending()) {
                  <div class="won-banner won-banner-pending">
                    <generic-icon name="check" [size]="20" />
                    <span class="won-text">
                      {{ 'marketplace.chests.student.confirmedPrizePending' | t }}
                    </span>
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="busy()"
                      (click)="prizeRetried.emit()"
                    >
                      {{ 'marketplace.chests.student.retryLoadPrize' | t }}
                    </generic-button>
                  </div>
                } @else if (busy()) {
                  <!-- The roulette is the feedback; without motion this text stands in for it. -->
                  <span class="muted busy-text" aria-hidden="true">
                    {{ 'marketplace.chests.student.spinning' | t }}
                  </span>
                } @else if (balance() < chest.coinPrice) {
                  <span class="muted error-text">
                    {{
                      'marketplace.chests.student.insufficientBalance'
                        | t: { price: chest.coinPrice, balance: balance() }
                    }}
                  </span>
                } @else if (isLimitReached()) {
                  <span class="muted error-text">
                    {{ 'marketplace.chests.student.limitReached' | t }}
                  </span>
                } @else {
                  <span class="muted">{{ 'marketplace.chests.student.openHint' | t }}</span>
                }
              </div>

              <div class="buttons-row">
                @if (won() || confirmedPending()) {
                  <generic-button
                    variant="primary"
                    size="md"
                    [disabled]="!canOpen()"
                    (click)="opened.emit(chest)"
                  >
                    {{
                      (chest.coinPrice === 1
                        ? 'marketplace.chests.student.openAnotherOne'
                        : 'marketplace.chests.student.openAnother'
                      ) | t: { price: chest.coinPrice }
                    }}
                  </generic-button>
                  <generic-button variant="secondary" size="md" (click)="closed.emit()">
                    {{ 'marketplace.chests.student.back' | t }}
                  </generic-button>
                } @else {
                  <generic-button
                    variant="primary"
                    size="md"
                    [disabled]="!canOpen()"
                    (click)="opened.emit(chest)"
                  >
                    {{
                      (chest.coinPrice === 1
                        ? 'marketplace.chests.student.openForOne'
                        : 'marketplace.chests.student.openFor'
                      ) | t: { price: chest.coinPrice }
                    }}
                  </generic-button>
                }
              </div>

              <span class="muted balance-line">
                {{ 'marketplace.chests.student.balanceLine' | t: { balance: balanceText() } }}
              </span>
            </div>
          </div>

          <aside
            class="prizes-panel tpi-card tpi-studs"
            [attr.aria-label]="'marketplace.chests.student.prizesTitle' | t"
          >
            <h4 class="prizes-title">{{ 'marketplace.chests.student.prizesTitle' | t }}</h4>
            @if (chest.showProbabilities) {
              <p class="muted">{{ 'marketplace.chests.student.prizesHint' | t }}</p>
            }
            @if (chest.purchaseLimit; as limit) {
              <p class="muted">
                {{
                  'marketplace.chests.student.remainingInPeriod'
                    | t: { remaining: limit.remainingInPeriod, max: limit.maxPerStudent }
                }}
              </p>
            }

            <ul class="prize-list">
              @for (prize of pagePrizes(); track prize.prizeId) {
                <li>
                  <app-chest-prize-card
                    [prize]="prize"
                    [showProbability]="chest.showProbabilities"
                  />
                </li>
              }
            </ul>

            @if (sortedPrizes().length > prizePageSizeOptions[0]) {
              <generic-pagination
                [page]="prizePageIndex()"
                [pageSize]="prizesPerPage()"
                [pageSizeOptions]="prizePageSizeOptions"
                allowCustomPageSize
                [total]="sortedPrizes().length"
                [noun]="'marketplace.chests.student.prizesNoun' | t"
                [showingLabel]="'common.pagination.showing' | t"
                [ofLabel]="'common.pagination.of' | t"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
                [navLabel]="'common.pagination.nav' | t"
                [previousLabel]="'common.pagination.previous' | t"
                [nextLabel]="'common.pagination.next' | t"
                [pageLabel]="'common.pagination.page' | t"
                (pageChange)="prizePage.set($event)"
                (pageSizeChange)="setPrizesPerPage($event)"
              />
            }
          </aside>
        </div>
      </section>
    } @else {
      <section class="picker-view" [attr.aria-label]="'marketplace.chests.student.title' | t">
        <div class="grid">
          @for (chest of chests(); track chest.chestId) {
            <app-chest-card
              [chest]="chest"
              [balance]="balance()"
              (selected)="chestSelected.emit($event)"
            />
          }
        </div>
        <ng-content />
      </section>
    }
  `,
  styleUrl: './chests-view.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestsViewComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Chests of the picker: the page's slice, already paginated. */
  readonly chests = input.required<readonly ChestStudentView[]>();
  /** The chest being opened; `null` shows the picker. */
  readonly selected = input<ChestStudentView | null>(null);
  readonly balance = input.required<number>();
  readonly round = input<ChestSpinRound | null>(null);
  /** The draw is pending: the roulette keeps looping until the `round` arrives. */
  readonly waiting = input(false);
  /** Purchase, tracking or the roulette is running: nothing else can be done. */
  readonly busy = input(false);
  /** The page lets the student open the chest (balance, limit, no opening in progress). */
  readonly canOpen = input(false);
  /** Prize the roulette stopped on. */
  readonly wonPrize = input<OrderChestReward | null>(null);
  /** The drawn life was lost to the lives cap, so it is not a win. */
  readonly lifeNotCredited = input(false);
  /** The drawn coins are late in reaching the balance. */
  readonly coinsCreditLate = input(false);
  /** The order is confirmed but its prize could not be read yet. */
  readonly confirmedPending = input(false);
  /** Text the polite live region reads out. */
  readonly announcement = input('');

  readonly chestSelected = output<ChestStudentView>();
  readonly closed = output<void>();
  readonly opened = output<ChestStudentView>();
  readonly prizeRetried = output<void>();
  readonly stopped = output<OrderChestReward | ChestStudentPrize>();

  /** The prizes are stacked rows: the shared list options. */
  protected readonly prizePageSizeOptions = PAGE_SIZE_OPTIONS.list;
  /** Prizes per page, as the student chose it; it stays while other chests are opened. */
  protected readonly prizesPerPage = persistedPageSize(PAGE_SIZE.list);

  /** Page of the prize list; back to the first one whenever another chest is opened or the size changes. */
  protected readonly prizePage = linkedSignal<string, number>({
    source: () => `${this.selected()?.chestId}|${this.prizesPerPage()}`,
    computation: () => 0,
  });

  protected readonly bestRarity = computed(() => bestPrizeRarity(this.selected()?.prizes));
  protected readonly bestTone = computed(() => chestRarityTone(this.bestRarity()));
  protected readonly bestBadgeStyle = computed(() => chestRarityBadgeStyle(this.bestRarity()));
  protected readonly bestRarityClass = computed(() => chestRarityClass(this.bestRarity()));
  protected readonly chestIcon = computed(() => chestIconOf(this.selected()));

  /** Prizes of the chest, the rarest first. */
  protected readonly sortedPrizes = computed(() =>
    [...(this.selected()?.prizes ?? [])].sort((a, b) => compareRarity(b.rarity, a.rarity)),
  );
  protected readonly prizePageIndex = computed(() =>
    Math.min(
      this.prizePage(),
      Math.max(0, Math.ceil(this.sortedPrizes().length / this.prizesPerPage()) - 1),
    ),
  );
  protected readonly pagePrizes = computed(() => {
    const size = this.prizesPerPage();
    const start = this.prizePageIndex() * size;
    return this.sortedPrizes().slice(start, start + size);
  });

  protected setPrizesPerPage(size: number): void {
    this.prizesPerPage.set(parsePageSize(size, this.prizesPerPage()));
  }

  protected readonly isLimitReached = computed(() => {
    const limit = this.selected()?.purchaseLimit;
    return limit != null && limit.remainingInPeriod <= 0;
  });
  protected readonly balanceText = computed(() => this.regionalFormat.number(this.balance()));

  /** The drawn prize as the banner draws it. */
  protected readonly won = computed(() => {
    this.i18n.lang();
    const prize = this.wonPrize();
    if (!prize) return null;
    const variant = prize.iconVariant;
    return {
      kind: chestPrizeKind(prize),
      tier: prize.iconShape ?? 1,
      variant: itemIconColorOf(variant),
      label: chestPrizeLabel(prize, prize.rewardName ?? '', this.i18n),
      rarityClass: chestRarityClass(prize.rarity),
      coins: isCoinsPrize(prize),
      xp: isXpPrize(prize),
    };
  });
}
