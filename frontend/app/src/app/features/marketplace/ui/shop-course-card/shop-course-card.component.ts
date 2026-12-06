import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { ShopReach } from '../../data-access/shop-reach';

/**
 * Presentational card of the student's market course picker: one active
 * course with what the student's coins reach there, the balance of that
 * course and the call to action that enters its market. The `list` view lays
 * the same content out as a compact row. Framed with the kit's
 * `tpi-card tpi-studs` classes.
 */
@Component({
  selector: 'app-shop-course-card',
  standalone: true,
  imports: [RouterLink, GenericButtonStyle, GenericIcon, TPipe],
  template: `
    <article
      class="vit-card tpi-card tpi-studs"
      [class.is-list]="view() === 'list'"
      [attr.aria-labelledby]="titleId()"
    >
      <div class="vit-head">
        <!-- Plain text: the call to action is the card's only way in, one tab stop per course. -->
        <h2 class="vit-name" [id]="titleId()">{{ displayName() }}</h2>
      </div>

      @if (reach(); as r) {
        @if (r.kind !== 'pending') {
          <div class="vit-stock">
            <generic-icon class="vit-stock-icon" name="bag" [size]="16" />
            @if (r.kind === 'affordable') {
              <span>
                {{ 'marketplace.misc.vitrina.shop.affordable' | t }}
                <b>{{ r.affordable }}</b>
                {{ 'marketplace.misc.vitrina.shop.affordableOf' | t: { total: r.total } }}
              </span>
            } @else if (r.kind === 'cheapest') {
              <span>
                {{ 'marketplace.misc.vitrina.shop.cheapest' | t }}
                <b>{{ r.price }}</b>
              </span>
            } @else if (r.kind === 'offers') {
              <span>
                <b>{{ r.total }}</b>
                {{
                  (r.total === 1
                    ? 'marketplace.misc.vitrina.shop.publishedOne'
                    : 'marketplace.misc.vitrina.shop.publishedMany'
                  ) | t
                }}
              </span>
            } @else if (r.kind === 'empty') {
              <span class="muted">{{ 'marketplace.misc.vitrina.shop.empty' | t }}</span>
            } @else {
              <span aria-hidden="true">—</span>
              <span class="visually-hidden">
                {{ 'marketplace.misc.vitrina.shop.unavailable' | t }}
              </span>
            }
          </div>
        }
      }

      @if (balance() !== undefined) {
        <p class="wallet-line">
          <span class="wallet-part">
            <!-- ui-kit#104: coin sprite not exported as standalone component with color variants -->
            <!-- Kit coin sprite (ITEM_SPRITES.coin) with a 22-unit viewBox for pixel-art room. -->
            <svg
              class="vit-coin"
              viewBox="0 0 22 22"
              shape-rendering="crispEdges"
              width="20"
              height="20"
              aria-hidden="true"
            >
              <path
                d="M8 0h4v1H8zM6 1h2v1H6zM12 1h2v1H12zM5 2h1v1H5zM14 2h1v1H14zM4 3h1v1H4zM15 3h1v1H15zM3 4h1v2H3zM16 4h1v2H16zM2 6h1v8H2zM17 6h1v8H17zM3 14h1v2H3zM16 14h1v2H16zM4 16h1v1H4zM15 16h1v1H15zM5 17h1v1H5zM14 17h1v1H14zM6 18h2v1H6zM12 18h2v1H12zM8 19h4v1H8z"
                fill="#762000"
              />
              <path
                d="M8 1h4v1H8zM12 2h2v1H12zM14 3h1v1H14zM9 4h1v1H9zM15 4h1v2H15zM10 5h1v2H10zM6 6h2v3H6zM16 6h1v8H16zM11 7h1v2H11zM8 8h1v5H8zM7 9h1v2H7zM12 9h1v2H12zM9 10h1v5H9zM13 11h1v2H13zM10 12h1v4H10zM11 14h1v2H11zM15 14h1v2H15zM14 16h1v1H14zM13 17h1v1H13z"
                fill="#ffffff"
              />
              <path
                d="M6 2h2v1H6zM5 3h1v1H5zM8 3h4v1H8zM4 4h1v2H4zM7 4h1v1H7zM12 4h1v1H12zM6 5h1v1H6zM13 5h1v1H13zM3 6h1v8H3zM5 6h1v8H5zM14 6h1v8H14zM4 14h1v2H4zM6 14h1v1H6zM13 14h1v1H13zM7 15h1v1H7zM12 15h1v1H12zM5 16h1v1H5zM8 16h4v1H8zM6 17h2v1H6zM8 18h4v1H8z"
                fill="#da7b0b"
              />
              <path
                d="M8 2h4v1H8zM6 3h2v1H6zM12 3h2v1H12zM5 4h2v1H5zM8 4h1v4H8zM10 4h2v1H10zM13 4h2v1H13zM5 5h1v1H5zM7 5h1v1H7zM9 5h1v5H9zM11 5h2v2H11zM14 5h1v1H14zM4 6h1v8H4zM13 6h1v5H13zM15 6h1v8H15zM10 7h1v5H10zM12 7h1v2H12zM6 9h1v5H6zM11 9h1v5H11zM7 11h1v4H7zM12 11h1v4H12zM8 13h1v3H8zM13 13h1v1H13zM5 14h1v2H5zM14 14h1v2H14zM6 15h1v2H6zM9 15h1v1H9zM13 15h1v2H13zM7 16h1v1H7zM12 16h1v2H12zM8 17h4v1H8z"
                fill="#ffc11f"
              />
            </svg>

            @if (balanceLabel(); as label) {
              <span>
                <span class="num">{{ label.amount }}</span>
                {{ ' ' }}
                <span class="coin-unit">{{ label.unit }}</span>
              </span>
            } @else {
              <span aria-hidden="true">—</span>
              <span class="visually-hidden">
                {{ 'marketplace.misc.vitrina.shop.balanceUnavailable' | t }}
              </span>
            }
          </span>

          @if (reservedLabel(); as reserved) {
            <span class="wallet-part is-reserved">
              <generic-icon name="lock" [size]="16" />
              <span>
                <span class="num">{{ reserved.amount }}</span>
                {{ ' ' }}
                <span class="coin-unit">{{ reserved.unit }}</span>
              </span>
            </span>
          }
        </p>
      }

      <div class="vit-cta">
        <!-- A native link styled by the kit: one tab stop for the card's only way in. -->
        <a
          genericButton
          size="sm"
          [variant]="hasOffers() ? 'primary' : 'ghost'"
          [routerLink]="['/courses', cohort().id, 'market']"
        >
          {{ 'marketplace.misc.vitrina.shop.enter' | t }}
          <span class="visually-hidden">
            {{ 'marketplace.misc.vitrina.shop.ofCourse' | t: { name: displayName() } }}
          </span>
          <!-- ui-kit#103: no arrow-right icon -->
          <svg class="vit-icon" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M5 12h14" />
            <path d="m12 5 7 7-7 7" />
          </svg>
        </a>
      </div>
    </article>
  `,
  styleUrl: './shop-course-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ShopCourseCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly cohort = input.required<CourseCohortItem>();

  /** What the balance reaches in this course's market; the line is hidden while pending. */
  readonly reach = input.required<ShopReach>();

  /** Coins of the student in this course: hidden while `undefined`, a dash when `null`. */
  readonly balance = input<number | null | undefined>(undefined);

  /**
   * Coins held by purchases still in progress in this course: hidden unless it is a
   * positive number. TODO: feed it from the real per-course account once the picker
   * has that source; the zero default keeps the line out until then.
   */
  readonly reserved = input<number | null | undefined>(0);

  readonly view = input<'cards' | 'list'>('cards');

  readonly titleId = computed(() => `shop-course-title-${this.cohort().id}`);
  readonly displayName = computed(() => cohortDisplayName(this.cohort()));

  /** Unknown reach keeps the way in: only a market known to be empty is "view only". */
  readonly hasOffers = computed(() => this.reach().kind !== 'empty');

  readonly balanceLabel = computed(() => {
    this.i18n.lang();
    const coins = this.balance();
    return typeof coins === 'number'
      ? {
          amount: this.format.number(coins),
          unit: this.i18n.t(
            `marketplace.misc.vitrina.shop.${coins === 1 ? 'coinOne' : 'coinMany'}`,
          ),
        }
      : null;
  });

  /** Coins held by purchases in progress: hidden unless it is a positive number. */
  readonly reservedLabel = computed(() => {
    this.i18n.lang();
    const coins = this.reserved();
    return typeof coins === 'number' && coins > 0
      ? {
          amount: this.format.number(coins),
          unit: this.i18n.t('marketplace.misc.vitrina.shop.reserved'),
        }
      : null;
  });
}
