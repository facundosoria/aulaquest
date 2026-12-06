import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

import { GenericButton, GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Presentational cancel order control and confirmation dialog (US-9734).
 *
 * Appears next to the order status when an order is cancellable. Clicking the trigger
 * button opens the UI kit destructive confirmation modal before dispatching the mutation.
 * The dialog closes on confirm; the in-flight state is shown on the trigger, which cannot
 * reopen the dialog while `cancelling` is true.
 */
@Component({
  selector: 'app-cancel-order',
  host: { '[class.inline]': 'inline()' },
  standalone: true,
  imports: [GenericButton, GenericConfirmModal, TPipe],
  template: `
    @if (cancellable()) {
      <div class="cancel-trigger">
        <generic-button
          variant="secondary"
          size="sm"
          [disabled]="cancelling()"
          (click)="openConfirm()"
        >
          {{
            cancelling()
              ? ('marketplace.cancelOrder.cancelling' | t)
              : ('marketplace.cancelOrder.button' | t)
          }}
        </generic-button>
      </div>
    }

    @if (notice(); as message) {
      <div class="cancel-notice" role="status" aria-live="polite">
        <p [attr.title]="inline() ? message : null">{{ message }}</p>
      </div>
    }

    <generic-confirm-modal
      destructive
      [(open)]="isConfirmOpen"
      [title]="'marketplace.cancelOrder.confirmTitle' | t"
      [message]="'marketplace.cancelOrder.confirmBody' | t"
      [confirmLabel]="'marketplace.cancelOrder.confirmButton' | t"
      [cancelLabel]="'marketplace.cancelOrder.keepOrder' | t"
      (confirmed)="confirmCancel()"
    />
  `,
  styleUrl: './cancel-order.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CancelOrderComponent {
  /** Identifier of the order to cancel. */
  readonly orderId = input.required<string | number>();

  /** True while the order is in a cancellable status. */
  readonly cancellable = input(false);

  /** True while the cancellation request is in flight. */
  readonly cancelling = input(false);

  /** Error or informative notice to announce politely. */
  readonly notice = input<string | null>(null);

  /** Trigger and notice side by side on one line, for a heading row that must not grow. */
  readonly inline = input(false);

  /** Emitted when the student confirms cancellation in the modal. */
  readonly cancelConfirmed = output<string | number>();

  /** Modal visibility state. */
  readonly isConfirmOpen = signal(false);

  openConfirm(): void {
    if (!this.cancelling()) {
      this.isConfirmOpen.set(true);
    }
  }

  /** The dialog already closed itself; only emit when no cancellation is in flight. */
  confirmCancel(): void {
    if (this.cancelling()) {
      return;
    }
    this.cancelConfirmed.emit(this.orderId());
  }
}
