import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButtonStyle, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { describePrice } from '../../data-access/offer-effect.text';
import { KeyHintComponent } from '../key-hint/key-hint.component';
import { PurchaseButtonComponent } from '../purchase-button/purchase-button.component';

/** Elements that handle `Enter` on their own: the shortcut never overrides them. */
const SELF_ACTIVATING =
  'button, a[href], input, select, textarea, [contenteditable=""], [contenteditable="true"], [role="button"], [role="link"]';

/**
 * Footer of the purchase confirmation modal: the buy and cancel actions (US-138).
 *
 * Keyboard: `Enter` confirms the purchase and `Esc` cancels,
 * which the modal already handles. Both shortcuts are shown on the buttons and exposed
 * with `aria-keyshortcuts`. `Enter` on another control (e.g. "Cancelar") keeps that
 * control's own action, so it never buys by surprise.
 *
 * Presentational component: the container owns the order request, decides when
 * the purchase is processing or blocked. Failure details stay in the dialog
 * so the student can read the reason before retrying; how the order ends is
 * announced by the page, never here.
 */
@Component({
  selector: 'app-offer-purchase',
  standalone: true,
  imports: [GenericButtonStyle, GenericCallout, KeyHintComponent, PurchaseButtonComponent, TPipe],
  host: { '(document:keydown.enter)': 'onEnter($event)' },
  template: `
    @if (errorMessage()) {
      <generic-callout tone="danger" [title]="'marketplace.shop.purchaseFailedTitle' | t">
        {{ errorMessage() }}
      </generic-callout>
    }
    <div class="actions">
      <button
        genericButton
        variant="ghost"
        size="md"
        type="button"
        aria-keyshortcuts="Escape"
        (click)="cancelled.emit()"
      >
        {{ 'marketplace.shop.cancel' | t }}
        <app-key-hint [key]="'marketplace.shop.keyEscape' | t" />
      </button>
      <app-purchase-button
        [label]="label()"
        [showCoin]="price() !== null"
        [processing]="processing()"
        [disabled]="disabled()"
        keyShortcut="Enter"
        [keyHint]="'marketplace.shop.keyEnter' | t"
        [initialFocus]="true"
        (purchase)="purchase.emit()"
      />
    </div>
  `,
  styleUrl: './offer-purchase.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferPurchaseComponent {
  private readonly i18n = inject(I18nPort);

  /** True while the order request is in flight or the order is PROCESSING. */
  readonly processing = input(false);

  /** Blocks the purchase for other reasons (e.g. unavailable offer, another purchase running). */
  readonly disabled = input(false);

  /** Price in coins, shown on the confirm action. */
  readonly price = input<number | null>(null);

  /** Reason a purchase request failed, shown in the confirmation dialog for retry. */
  readonly errorMessage = input<string | null>(null);

  /** Emitted when the student confirms the purchase. */
  readonly purchase = output<void>();

  /** Emitted when the student backs out from the modal. */
  readonly cancelled = output<void>();

  protected readonly label = computed(() => {
    this.i18n.lang();
    const price = this.price();
    return price === null
      ? this.i18n.t('marketplace.shop.confirmPurchase')
      : this.i18n.t('marketplace.shop.buyFor', { price: describePrice(this.i18n, price) });
  });

  private readonly canPurchase = computed(() => !this.processing() && !this.disabled());

  protected onEnter(event: Event): void {
    const key = event as KeyboardEvent;
    if (key.defaultPrevented || key.repeat || key.isComposing) {
      return;
    }
    if (key.target instanceof Element && key.target.closest(SELF_ACTIVATING)) {
      return;
    }
    if (this.canPurchase()) {
      key.preventDefault();
      this.purchase.emit();
    }
  }
}
