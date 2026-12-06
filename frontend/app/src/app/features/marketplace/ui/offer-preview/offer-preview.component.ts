import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericEmptyState,
  GenericIcon,
  GenericItemIcon,
  GenericOfferFact,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CatalogOfferView } from '../catalog-offer/catalog-offer-view';
import { MarketItemCardComponent } from '../market-item-card/market-item-card.component';

/**
 * What the student will see of an offer being edited: the same item card the
 * catalog draws, without the professor's facts (units sold, publication
 * status), a disabled "Comprar" action and the description under it.
 * Presentational: an undefined `offer` means no type has been chosen yet.
 */
@Component({
  selector: 'app-offer-preview',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericEmptyState,
    GenericIcon,
    GenericItemIcon,
    MarketItemCardComponent,
    TPipe,
  ],
  template: `
    <aside class="offer-preview" aria-labelledby="offer-preview-title">
      <header class="preview-heading">
        <h2 id="offer-preview-title">{{ 'marketplace.shop.previewTitle' | t }}</h2>
        <p class="sub">{{ 'marketplace.shop.previewSub' | t }}</p>
      </header>
      <div class="preview-content">
        @if (offer(); as view) {
          <app-market-item-card
            [name]="view.name"
            [typeLabel]="view.typeLabel"
            [tone]="view.tone"
            [kind]="view.kind"
            [tier]="view.tier"
            [variant]="view.variant"
            [effect]="view.effect"
            [paused]="paused()"
            [clampName]="true"
            [art3d]="true"
          >
            <span heading [class.name-pending]="namePending()">
              {{ namePending() ? ('marketplace.offerForm.namePending' | t) : view.name }}
            </span>
            <dl facts class="facts">
              <div>
                <dt class="tpi-sr-only">{{ 'marketplace.shop.priceTerm' | t }}</dt>
                <dd class="price" [class.price-pending]="view.price === null">
                  <generic-item-icon kind="coin" [size]="18" />
                  <span class="tpi-num">
                    {{
                      view.price === null ? ('marketplace.offerForm.pricePending' | t) : view.price
                    }}
                  </span>
                </dd>
              </div>
              @for (fact of facts(); track factText(fact)) {
                <div>
                  <dt class="tpi-sr-only">{{ 'marketplace.shop.stockTerm' | t }}</dt>
                  <dd [class.urgent]="factUrgent(fact)">{{ factText(fact) }}</dd>
                </div>
              }
            </dl>
            <div actions>
              <generic-button variant="primary" size="sm" [disabled]="true">
                {{ 'marketplace.shop.buy' | t }}
              </generic-button>
            </div>
          </app-market-item-card>

          @if (description()) {
            <p
              class="desc"
              [id]="descriptionId"
              [class.desc-collapsed]="isLongDescription() && !descriptionExpanded()"
            >
              {{ description() }}
            </p>
            @if (isLongDescription()) {
              <!-- GenericDisclosure hides closed content; the kit button keeps a three-line summary visible. -->
              <button
                genericButton
                variant="ghost"
                size="sm"
                type="button"
                [attr.aria-expanded]="descriptionExpanded()"
                [attr.aria-controls]="descriptionId"
                (click)="descriptionExpanded.set(!descriptionExpanded())"
              >
                {{
                  (descriptionExpanded()
                    ? 'marketplace.shop.showLess'
                    : 'marketplace.shop.showMore'
                  ) | t
                }}
              </button>
            }
          }
        } @else {
          <generic-empty-state [description]="'marketplace.shop.previewEmpty' | t">
            <generic-icon icon name="bag" [size]="28" />
          </generic-empty-state>
        }
        <ng-content />
      </div>
    </aside>
  `,
  styleUrl: './offer-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferPreviewComponent {
  private static nextDescriptionId = 0;
  protected readonly descriptionId = `offer-preview-description-${OfferPreviewComponent.nextDescriptionId++}`;
  readonly offer = input<CatalogOfferView<number | null> | undefined>(undefined);
  readonly description = input('');
  /** The professor has not named the offer yet: a muted placeholder stands in for the name. */
  readonly namePending = input(false);
  /** Whether the stock fact is drawn; the editor holds it back until pricing is reached. */
  readonly showStock = input(true);
  /** Deterministic fallback: 180 characters approximate three lines in the editor aside. */
  protected readonly isLongDescription = computed(() => this.description().trim().length > 180);
  protected readonly descriptionExpanded = linkedSignal({
    source: this.description,
    computation: () => false,
  });
  /** Not going live: the card is drawn dimmed, as a paused offer is. */
  readonly paused = input(false);

  protected factText(fact: GenericOfferFact): string {
    return typeof fact === 'string' ? fact : fact.text;
  }

  protected factUrgent(fact: GenericOfferFact): boolean {
    return typeof fact !== 'string' && !!fact.urgent;
  }

  /** Stock only: sales and publication status are the professor's business. */
  protected readonly facts = computed<GenericOfferFact[]>(() => {
    const view = this.offer();
    return view && this.showStock() ? [view.stock] : [];
  });
}
