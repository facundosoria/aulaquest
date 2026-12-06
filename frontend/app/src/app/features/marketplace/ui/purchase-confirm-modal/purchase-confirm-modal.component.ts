import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  untracked,
} from '@angular/core';

import { NgTemplateOutlet } from '@angular/common';
import {
  GenericBadge,
  GenericCard,
  GenericItemIcon,
  GenericModal,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { MascotVisibilityService } from '../../../../core/mascot/mascot-visibility.service';
import { MascotMood } from '../../../../core/mascot/mascot.models';
import { PlatformMascotComponent } from '../../../../core/ui/mascot/platform-mascot.component';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { StorefrontOffer } from '../../data-access/offer-detail.models';
import {
  OfferEffectLine,
  describeOfferEffect,
  describePrice,
  describeStock,
} from '../../data-access/offer-effect.text';
import { lackWords } from '../catalog-offer/catalog-offer-view';
import { ShopOffer, toShopOffer } from '../catalog-offer/shop-offer-view';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { ItemArtComponent } from '../item-art/item-art.component';
import { RobotSkinIconComponent } from '../robot-skin-icon/robot-skin-icon.component';
import { ItemIcon3dComponent, MARKET_ART_3D } from '../item-icon-3d/item-icon-3d.component';

function prefersReducedMotion(): boolean {
  return globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
}

/**
 * Purchase confirmation modal of the student shop: shows the full detail of the item being bought
 * (icon, type/badge, name, description, effect, duration or uses, availability, validity, price,
 * current balance, and balance after purchase), with the mascot peeking above the modal box.
 * It stays open while the order processes, then changes to its success step (`success`) when the
 * purchase is confirmed, which has no footer and is announced politely because the page closes it
 * by itself once its stamp has landed (`successAnimationDone`). Purely presentational: the
 * purchase itself lives in the projected `[footer]` content.
 */
@Component({
  selector: 'app-purchase-confirm-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericBadge,
    GenericCard,
    GenericItemIcon,
    GenericModal,
    PlatformMascotComponent,
    TPipe,
    ItemArtComponent,
    ItemIcon3dComponent,
    RobotSkinIconComponent,
    NgTemplateOutlet,
    GenericSpinner,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [(open)]="open"
      [title]="title()"
      size="lg"
    >
      @if (open() && shop(); as current) {
        <div class="detail" [class.busy]="processing()">
          <!-- The mascot is positioned relative to the dialog panel so it peeks over the modal's top edge. -->
          <div class="rig">
            @if (mascotKind() !== 'NONE') {
              <app-platform-mascot [kind]="mascotKind()" [mood]="mood()" />
            }
            <generic-card padding="md">
              @if (success(); as done) {
                <div class="result" role="status" aria-live="polite" aria-atomic="true">
                  <!-- The stamp slams onto the item, the art shakes and a wave of coins bursts out
                       of it; the end of the stamp's own animation tells the page to close. The
                       text carries the meaning, so the stamp is decorative. -->
                  <div class="stage" [class]="'tone-' + current.view.tone" aria-hidden="true">
                    <div class="art shake">
                      <ng-container
                        [ngTemplateOutlet]="itemArt"
                        [ngTemplateOutletContext]="{ $implicit: current.view, size: 96 }"
                      />
                    </div>
                    <!-- The wave starts the instant the stamp lands, after its delay. -->
                    <span class="wave" (animationstart)="stampImpact.emit()"></span>
                    @for (coin of coins; track $index) {
                      <span
                        class="coin"
                        [style.--coin-x]="coin.x"
                        [style.--coin-y]="coin.y"
                        [style.--coin-delay]="coin.delay"
                      >
                        <generic-item-icon kind="coin" [size]="coin.size" />
                      </span>
                    }
                    <span class="stamp" (animationend)="onStampAnimationEnd($event)">
                      {{ 'marketplace.shop.purchaseStamp' | t }}
                    </span>
                  </div>
                  <!-- A short receipt beside the item: what it is, where it went, what it cost. -->
                  <div class="win-text">
                    <generic-badge size="sm" appearance="soft" [tone]="current.view.tone">
                      {{ badgeLabel() }}
                    </generic-badge>
                    <h3 class="tpi-offer-name">{{ done.name }}</h3>
                    <p>{{ successDetailKey() | t: { name: done.name } }}</p>
                    <dl class="receipt">
                      <dt>{{ 'marketplace.shop.purchasePaid' | t }}</dt>
                      <dd class="neg">{{ paid() }}</dd>
                      @if (receiptEffect(); as effect) {
                        <dt>{{ effect.label }}</dt>
                        <dd>{{ effect.value }}</dd>
                      }
                    </dl>
                  </div>
                </div>
              } @else {
                <!-- Processing keeps the item and its details in place (only the description
                     turns into the status), so the dialog neither empties nor changes height. -->
                <div class="item" [class]="'tone-' + current.view.tone">
                  <div class="art-slot">
                    <div class="art">
                      <ng-container
                        [ngTemplateOutlet]="itemArt"
                        [ngTemplateOutletContext]="{ $implicit: current.view }"
                      />
                    </div>
                    <!-- While it processes, pixel sparkles twinkle around the tile; decorative. -->
                    @if (processing()) {
                      @for (twinkle of twinkles; track $index) {
                        <span
                          class="twinkle"
                          aria-hidden="true"
                          [style.--twinkle-x]="twinkle.x"
                          [style.--twinkle-y]="twinkle.y"
                          [style.--twinkle-delay]="twinkle.delay"
                        ></span>
                      }
                    }
                  </div>
                  <div class="item-text">
                    <generic-badge size="sm" appearance="soft" [tone]="current.view.tone">
                      {{ badgeLabel() }}
                    </generic-badge>
                    <h3 class="tpi-offer-name">{{ current.offer.name }}</h3>
                    @if (processing()) {
                      <p class="processing" role="status" aria-live="polite" aria-atomic="true">
                        <span aria-hidden="true"><generic-spinner size="sm" /></span>
                        {{ 'marketplace.shop.processing' | t }}
                      </p>
                    } @else {
                      <p>
                        {{ current.offer.description || ('marketplace.shop.noDescription' | t) }}
                      </p>
                    }
                  </div>
                </div>
              }
            </generic-card>
          </div>

          @if (!success()) {
            @if (facts().length > 0) {
              <dl class="facts">
                @for (row of facts(); track row.label) {
                  <div>
                    <dt>{{ row.label }}</dt>
                    <dd>{{ row.value }}</dd>
                  </div>
                }
              </dl>
            }

            @if (money(); as money) {
              <dl class="balance">
                <dt>{{ 'marketplace.shop.yourBalance' | t }}</dt>
                <dd>{{ money.balance }}</dd>
                <dt>{{ 'marketplace.shop.priceTerm' | t }}</dt>
                <dd class="neg">
                  <span class="visually-hidden">{{ 'marketplace.shop.minus' | t }}</span>
                  <span aria-hidden="true">−</span>
                  {{ money.price }}
                </dd>
                <dt>
                  {{ money.short ? money.words.verb : ('marketplace.shop.youHaveLeft' | t) }}
                </dt>
                <dd [class.neg]="money.short">{{ money.rest }}</dd>
                <!-- While the order processes a coin keeps hopping from the balance to the price,
                     as if it were being paid. Out of the grid flow; decorative. -->
                @if (processing()) {
                  <span class="pay-coin" aria-hidden="true">
                    <generic-item-icon kind="coin" [size]="18" />
                  </span>
                }
              </dl>
            }
          }
        </div>
      }

      <!-- The item turning in 3D as on its offer card, or the flat sprite when the market has 3D off. -->
      <ng-template #itemArt let-view let-size="size">
        @if (view.robotSkinId) {
          <app-robot-skin-icon [skin]="view.robotSkinId" [size]="size ?? 64" />
        } @else if (art3d) {
          <app-item-icon-3d
            [kind]="view.kind"
            [tier]="view.tier"
            [variant]="view.variant"
            [size]="size ?? 64"
          />
        } @else {
          <app-item-art
            [kind]="view.kind"
            [tier]="view.tier"
            [color]="view.variant"
            [size]="(size ?? 64) - 8"
          />
        }
      </ng-template>

      <!-- Re-project the host's [footer] content into GenericModal's own footer slot. -->
      <ng-content select="[footer]" ngProjectAs="[footer]" />
    </generic-modal>
  `,
  styleUrl: './purchase-confirm-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PurchaseConfirmModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  protected readonly mascotKind = inject(MascotVisibilityService).appMascot;

  /** Same switch as the offer cards: the item turns in 3D, or the flat sprite is drawn. */
  protected readonly art3d = MARKET_ART_3D;

  /**
   * The ring of coins the stamp knocks out of the item: evenly around a wide ellipse (the modal
   * is wider than tall), alternating near and far and slightly staggered so it reads as a wave.
   */
  protected readonly coins = Array.from({ length: 12 }, (_, index) => {
    const angle = (index / 12) * 2 * Math.PI;
    const reach = index % 2 === 0 ? 1 : 0.7;
    return {
      x: `${(Math.cos(angle) * 6 * reach).toFixed(2)}rem`,
      y: `${(Math.sin(angle) * 3.5 * reach).toFixed(2)}rem`,
      delay: `${(index % 3) * 40}ms`,
      size: index % 2 === 0 ? 24 : 18,
    };
  });

  /** Sparkles around the tile while the order processes: by its corners and edges, staggered. */
  protected readonly twinkles = [
    { x: '-6%', y: '8%', delay: '0ms' },
    { x: '92%', y: '-6%', delay: '300ms' },
    { x: '100%', y: '70%', delay: '600ms' },
    { x: '12%', y: '96%', delay: '900ms' },
    { x: '-8%', y: '55%', delay: '1200ms' },
    { x: '55%', y: '-8%', delay: '1500ms' },
  ];

  readonly offer = input<MarketplaceOffer | null>(null);

  /** Coins of the student in the course; `null` or `undefined` when unknown (the balance block hides). */
  readonly balance = input<number | null | undefined>(null);

  /** True while the last purchase request failed (the mascot reacts to it). */
  readonly failed = input(false);

  /** Waiting for the request or the final order confirmation. */
  readonly processing = input(false);

  /** Item of the confirmed purchase; turns the dialog into its success step (no footer). */
  readonly success = input<{ readonly name: string } | null>(null);

  /** AI credits only: the purchase is confirmed but LLM has not added the credits yet. */
  readonly creditsPending = input(false);

  readonly open = model(false);

  /** The stamp hit the item and the coins burst out; the page can play its sound. */
  readonly stampImpact = output<void>();

  /** The stamp landed and rested long enough to be read; the page closes the dialog then. */
  readonly successAnimationDone = output<void>();

  constructor() {
    // With reduced motion the wave is not drawn, so its animationstart never fires; the stamp is
    // already in place, so the impact (and its sound) happens as soon as the success step shows.
    effect(() => {
      if (this.success() && this.open() && prefersReducedMotion()) {
        untracked(() => this.stampImpact.emit());
      }
    });
  }

  /** Only the stamp's own animation counts, not one bubbling up from inside it. */
  protected onStampAnimationEnd(event: AnimationEvent): void {
    if (event.target === event.currentTarget) {
      this.successAnimationDone.emit();
    }
  }

  protected readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.success() ? 'marketplace.shop.purchaseSuccessTitle' : 'marketplace.shop.confirmPurchase',
    );
  });

  /** AI credits do not go to the inventory: LLM adds them to the student's AI credits afterwards. */
  protected readonly successDetailKey = computed(() =>
    this.offer()?.itemType === 'AI_CREDITS'
      ? this.creditsPending()
        ? 'marketplace.shop.purchaseSuccessAiCreditsPending'
        : 'marketplace.shop.purchaseSuccessAiCredits'
      : 'marketplace.shop.purchaseSuccessDetail',
  );

  protected readonly mood = computed<MascotMood>(() => {
    if (this.success()) {
      return 'happy';
    }
    if (this.processing()) return 'thinking';
    return this.failed() ? 'oops' : 'idle';
  });

  protected readonly shop = computed<ShopOffer | null>(() => {
    const offer = this.offer();
    this.i18n.lang();
    return offer ? toShopOffer(this.i18n, offer, null, this.format) : null;
  });

  protected readonly badgeLabel = computed(() => {
    const current = this.shop();
    if (!current) return '';
    const custom = current.offer.badgeLabel?.trim();
    if (custom && custom.length > 0) {
      return custom;
    }
    return current.view.typeLabel;
  });

  protected readonly facts = computed<readonly OfferEffectLine[]>(() => {
    const current = this.shop();
    this.i18n.lang();
    if (!current) {
      return [];
    }
    const { offer, view } = current;
    const config = offer.configuration ?? {};
    const storefront: StorefrontOffer = {
      ...offer,
      totalStock: offer.totalStock ?? null,
      availableStock: offer.availableStock ?? null,
      active: offer.active ?? true,
      configuration: config,
    };
    const effectLines = describeOfferEffect(this.i18n, storefront);
    const effectLabel = this.i18n.t('marketplace.effect.effect');
    const hasEffectLabel = effectLines.some(line => line.label === effectLabel);
    const summary = config.effectSummary?.trim();
    const rows: OfferEffectLine[] = [];

    if (summary && !hasEffectLabel) {
      rows.push({ label: effectLabel, value: summary });
    }
    rows.push(...effectLines);
    if (summary && hasEffectLabel && !effectLines.some(line => line.value === summary)) {
      rows.push({ label: this.i18n.t('marketplace.shop.rowSummary'), value: summary });
    }

    rows.push({
      label: this.i18n.t('marketplace.shop.rowAvailability'),
      value: describeStock(this.i18n, storefront),
    });

    if (view.publicationExpiry) {
      rows.push({
        label: this.i18n.t('marketplace.shop.validityTerm'),
        value: view.publicationExpiry,
      });
    }

    if (typeof this.balance() !== 'number') {
      rows.push({
        label: this.i18n.t('marketplace.shop.priceTerm'),
        value: describePrice(this.i18n, offer.coinPrice),
      });
    }

    return rows;
  });

  /**
   * The effect row of the success receipt: the first fact that describes the item (each type labels
   * its effect its own way: "Efecto", "Protecciones", "Vidas"...). Never availability, validity or
   * price: an item without an effect would show its stock from before it was bought.
   */
  protected readonly receiptEffect = computed<OfferEffectLine | null>(() => {
    this.i18n.lang();
    const notEffect = new Set(
      [
        'marketplace.shop.rowAvailability',
        'marketplace.shop.validityTerm',
        'marketplace.shop.priceTerm',
      ].map(key => this.i18n.t(key)),
    );
    return this.facts().find(row => !notEffect.has(row.label)) ?? null;
  });

  /** What the purchase cost, for the success receipt; it needs no balance, which may have moved. */
  protected readonly paid = computed(() => {
    this.i18n.lang();
    const offer = this.offer();
    return offer ? describePrice(this.i18n, offer.coinPrice) : '';
  });

  protected readonly money = computed(() => {
    const offer = this.offer();
    const balance = this.balance();
    if (!offer || typeof balance !== 'number') {
      return null;
    }
    const left = balance - offer.coinPrice;
    return {
      balance: describePrice(this.i18n, balance),
      price: describePrice(this.i18n, offer.coinPrice),
      rest: describePrice(this.i18n, Math.abs(left)),
      short: left < 0,
      words: lackWords(this.i18n, Math.abs(left)),
    };
  });
}
