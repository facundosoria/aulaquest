import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericCallout,
  GenericItemIcon,
  ItemKind,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { StorefrontOffer, formatPublicationExpiry } from '../../data-access/offer-detail.models';
import {
  describeItemType,
  describeOfferEffect,
  describePrice,
  describeStock,
} from '../../data-access/offer-effect.text';
import { ItemIcon, itemIconOf } from '../../data-access/item-icon';
import { TYPE_KINDS, TYPE_TONES, robotSkinOf } from '../catalog-offer/catalog-offer-view';
import { ItemArtComponent } from '../item-art/item-art.component';
import { RobotSkinIconComponent } from '../robot-skin-icon/robot-skin-icon.component';

/** One term and its definition in the offer data list. */
interface OfferDetailRow {
  readonly monetary?: boolean;
  readonly label: string;
  readonly value: string;
}

/**
 * Detail of a Marketplace offer with its effect explained in plain language (US-98 · Task #972).
 *
 * Presentational component: it knows nothing about routing or services, so it can be
 * reused by a future storefront or a modal. It owns the page heading (`<h1>`) and lists
 * the data in a definition list so screen readers read every term with its value.
 */
@Component({
  selector: 'app-offer-detail',
  standalone: true,
  imports: [
    GenericBadge,
    GenericCard,
    GenericCallout,
    GenericItemIcon,
    TPipe,
    ItemArtComponent,
    RobotSkinIconComponent,
  ],
  template: `
    <generic-card>
      <article class="offer-detail">
        <header class="header">
          @if (robotSkin(); as skin) {
            <app-robot-skin-icon [skin]="skin" [size]="52" />
          } @else {
            <app-item-art
              [kind]="itemKind()"
              [tier]="itemIcon().shape"
              [color]="itemIcon().variant"
              [size]="44"
            />
          }
          <div class="header-titles">
            <h1>{{ offer().name }}</h1>
            <generic-badge [tone]="itemTone()">{{ badgeText() }}</generic-badge>
          </div>
        </header>

        @if (maxLivesReached()) {
          <generic-callout tone="warning" [title]="'marketplace.shop.maxLivesReached' | t" />
        } @else if (livesRoom(); as count) {
          <generic-callout
            tone="warning"
            [title]="
              (count === 1
                ? 'marketplace.shop.livesExceedDetailOne'
                : 'marketplace.shop.livesExceedDetailMany'
              ) | t: { count }
            "
          />
        }

        @if (description(); as text) {
          <p class="description">{{ text }}</p>
        }

        @if (robotSkin()) {
          <p class="equip-note">{{ 'marketplace.shop.robotSkinEquipNote' | t }}</p>
        }

        <dl class="rows">
          @for (row of rows(); track row.label) {
            <dt>{{ row.label }}</dt>
            <dd>
              @if (row.monetary) {
                <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
              }
              {{ row.value }}
            </dd>
          }
        </dl>
      </article>
    </generic-card>
  `,
  styleUrl: './offer-detail.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferDetailComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Offer to show. */
  readonly offer = input.required<StorefrontOffer>();

  /** Student already reached maximum lives in this course (for LIFE offers). */
  readonly maxLivesReached = input(false);

  /** Lives left to the maximum when this LIFE offer grants more, so it cannot be bought. */
  readonly livesRoom = input<number | null>(null);

  protected readonly itemTypeLabel = computed(() => {
    this.i18n.lang();
    return describeItemType(this.i18n, this.offer().itemType);
  });

  /** The skin the offer sells, only for a ROBOT_SKIN offer. */
  protected readonly robotSkin = computed(() =>
    robotSkinOf(this.offer().itemType, this.offer().robotSkinId),
  );

  protected readonly itemKind = computed<ItemKind>(
    () => TYPE_KINDS[this.offer().itemType] ?? 'shield',
  );

  protected readonly itemTone = computed<Tone>(() => {
    return TYPE_TONES[this.offer().itemType] ?? 'primary';
  });

  /** The icon the professor picked, stored with the offer. */
  protected readonly itemIcon = computed<ItemIcon>(() =>
    itemIconOf(this.offer().itemType, this.offer(), this.offer().configuration),
  );

  protected readonly badgeText = computed(() => {
    const label = this.offer().badgeLabel;
    if (label && label.trim().length > 0) {
      return label.trim();
    }
    return this.itemTypeLabel();
  });

  /** Description without surrounding spaces, or undefined when there is nothing to show. */
  protected readonly description = computed(() => {
    const text = this.offer().description?.trim();
    return text === '' ? undefined : text;
  });

  protected readonly rows = computed<readonly OfferDetailRow[]>(() => {
    this.i18n.lang();
    const i18n = this.i18n;
    const offer = this.offer();
    const rows: OfferDetailRow[] = [
      {
        label: i18n.t('marketplace.shop.rowPrice'),
        value: describePrice(i18n, offer.coinPrice),
        monetary: true,
      },
      {
        label: i18n.t('marketplace.shop.rowAvailability'),
        value: describeStock(i18n, offer),
      },
      ...describeOfferEffect(i18n, offer),
    ];
    const expiry = formatPublicationExpiry(i18n, this.format, offer.publicationExpiresAt);
    if (expiry) {
      rows.push({ label: i18n.t('marketplace.shop.rowValidity'), value: expiry });
    }
    // The backend summary complements the explained parameters, it never replaces them.
    const summary = offer.configuration.effectSummary?.trim();
    if (summary) {
      rows.push({ label: i18n.t('marketplace.shop.rowSummary'), value: summary });
    }
    return rows;
  });
}
