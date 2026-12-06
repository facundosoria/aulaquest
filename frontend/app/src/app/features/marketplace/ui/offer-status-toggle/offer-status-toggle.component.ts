import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericConfirmModal } from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Status and activate/deactivate action for one offer in the professor catalog
 * management (US-96 · Task #966).
 *
 * - The status is shown as text ("Activa" / "Inactiva"), not only with color.
 * - Deactivating asks for confirmation with the UI kit destructive confirmation modal;
 *   activating does not (it is reversible). The dialog closes on confirm and the
 *   processing state is shown on the trigger, which cannot reopen it meanwhile.
 * - An expired publication (`expired = true`) shows "Vencida" and offers no action:
 *   tpi-market rejects reactivating it (`offer-update-not-allowed`, US-6518 T03).
 * - While the request runs (`processing = true`) the action is disabled and shows the
 *   institutional spinner. The state is announced once through a polite live region;
 *   the spinner is hidden from assistive technology so it is not announced twice.
 *
 * Presentational component: it only emits the requested status and does not know any
 * service. The container is expected to call
 * `CatalogManageService.update(courseId, offerId, { active })` (PR #14, pending merge)
 * and pass back `active`, `processing` and `error`:
 *
 * ```typescript
 * readonly processingOfferId = signal<number | null>(null);
 * readonly statusError = signal<string | null>(null);
 *
 * onStatusChange(offer: CourseCatalogManageOffer, active: boolean): void {
 *   this.processingOfferId.set(offer.id);
 *   this.statusError.set(null);
 *   this.catalogManage
 *     .update(offer.courseId, offer.id, { active })
 *     .pipe(finalize(() => this.processingOfferId.set(null)))
 *     .subscribe({
 *       next: () => this.reloadOffers(),
 *       error: () => this.statusError.set('No se pudo cambiar el estado. Probá de nuevo.'),
 *     });
 * }
 * ```
 *
 * The front only requests the change: the backend (task #965) is what guarantees that a
 * deactivated offer cannot be purchased, even with a stale storefront open.
 */
@Component({
  selector: 'app-offer-status-toggle',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericConfirmModal, TPipe],
  template: `
    <div class="offer-status">
      <generic-badge [tone]="statusTone()" appearance="outline" size="sm">
        {{ statusLabel() }}
      </generic-badge>

      @if (expired()) {
        <span class="expired-hint">{{ 'marketplace.misc.statusToggle.expiredHint' | t }}</span>
      } @else {
        <generic-button
          [variant]="active() ? 'ghost' : 'primary'"
          size="sm"
          [disabled]="isDisabled()"
          (click)="onActionClick()"
        >
          {{ processing() ? processingLabel() : actionLabel() }}
          <span class="visually-hidden">{{ offerName() }}</span>
        </generic-button>
      }
    </div>

    @if (error()) {
      <p class="error" role="alert">{{ error() }}</p>
    }

    <span class="visually-hidden" aria-live="polite">
      @if (processing()) {
        {{ processingLabel() }}
      }
    </span>

    <generic-confirm-modal
      destructive
      [(open)]="isConfirmOpen"
      [title]="'marketplace.misc.statusToggle.confirmTitle' | t"
      [message]="'marketplace.misc.statusToggle.confirmBody' | t: { name: offerName() }"
      [confirmLabel]="'marketplace.misc.statusToggle.confirm' | t"
      [cancelLabel]="'marketplace.misc.statusToggle.cancel' | t"
      (confirmed)="onConfirmed()"
    />
  `,
  styleUrl: './offer-status-toggle.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferStatusToggleComponent {
  private readonly i18n = inject(I18nPort);

  /** Current publication status of the offer. */
  readonly active = input.required<boolean>();

  /** Offer name, used in the confirmation and for screen readers. */
  readonly offerName = input.required<string>();

  /** True while the status change request is running. */
  readonly processing = input(false);

  /** Disables the action for other reasons (e.g. missing permissions). */
  readonly disabled = input(false);

  /** The publication deadline passed: the offer cannot be reactivated (see `publicationState`). */
  readonly expired = input(false);

  /** Error message from the last attempt, if any. */
  readonly error = input<string | null>(null);

  /** Emits the requested status: `false` to deactivate, `true` to activate. */
  readonly statusChange = output<boolean>();

  protected readonly isConfirmOpen = signal(false);

  protected readonly isDisabled = computed(
    () => this.processing() || this.disabled() || this.expired(),
  );
  protected readonly statusLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      `marketplace.misc.statusToggle.${this.expired() ? 'expired' : this.active() ? 'active' : 'inactive'}`,
    );
  });
  protected readonly statusTone = computed(() =>
    this.expired() ? 'neutral' : this.active() ? 'success' : 'neutral',
  );
  protected readonly actionLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      `marketplace.misc.statusToggle.${this.active() ? 'deactivate' : 'activate'}`,
    );
  });
  protected readonly processingLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      `marketplace.misc.statusToggle.${this.active() ? 'deactivating' : 'activating'}`,
    );
  });

  protected onActionClick(): void {
    // Defensive guard: ignore any click that still reaches the host while disabled.
    if (this.isDisabled()) {
      return;
    }
    if (this.active()) {
      this.isConfirmOpen.set(true);
      return;
    }
    this.statusChange.emit(true);
  }

  protected onConfirmed(): void {
    // A confirmation that lands once the change is already processing must not emit again.
    if (this.isDisabled()) {
      return;
    }
    this.statusChange.emit(false);
  }
}
