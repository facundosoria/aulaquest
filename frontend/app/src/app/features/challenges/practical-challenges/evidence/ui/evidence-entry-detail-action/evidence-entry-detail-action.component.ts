import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';

/**
 * The state of the detail affordance of a timeline row, derived from the item:
 * `available` (payload present), `erased` (CON-008 marker: the notice is
 * readable, the content is not) or `unavailable` (no payload at all).
 */
export type EvidenceDetailActionState = 'available' | 'erased' | 'unavailable';

/**
 * The "open the detail of a fact" affordance of a timeline row (DSH-004).
 *
 * #6437 is wired: the container opens the embedded detail and the payload is read
 * on demand (never on page load or paging). The control stays visible but
 * disabled only when the event has no payload at all; an erased event stays
 * enabled so the professor can open its erasure notice, and the accessible name
 * says which of the two the button will show.
 */
@Component({
  selector: 'app-evidence-entry-detail-action',
  imports: [GenericButton, TPipe],
  template: `
    <generic-button
      variant="ghost"
      size="sm"
      [disabled]="!enabled()"
      [ariaLabel]="ariaLabel()"
      [attr.title]="titleText()"
      (click)="onClick()"
    >
      {{ 'evidencePanel.detail.action' | t }}
    </generic-button>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceEntryDetailActionComponent {
  private readonly i18n = inject(I18nPort);

  /**
   * The detail state of the row. Defaults to `unavailable`: an item without
   * payload data must not look openable.
   */
  readonly state = input<EvidenceDetailActionState>('unavailable');

  /** Emitted when the professor asks for the detail of a fact. */
  readonly detailRequested = output<void>();

  /** Enabled for a readable payload and for an erased one (its notice is readable). */
  readonly enabled = computed(() => this.state() !== 'unavailable');

  /** The accessible name, per state (`erased` names the notice, not the content). */
  readonly ariaLabel = computed(() => {
    this.i18n.lang();
    switch (this.state()) {
      case 'available':
        return this.i18n.t('evidencePanel.detail.ariaAvailable');
      case 'erased':
        return this.i18n.t('evidencePanel.detail.ariaErased');
      default:
        return this.i18n.t('evidencePanel.detail.ariaUnavailable');
    }
  });

  /** The tooltip, per state. */
  readonly titleText = computed(() => {
    this.i18n.lang();
    switch (this.state()) {
      case 'available':
        return this.i18n.t('evidencePanel.detail.titleAvailable');
      case 'erased':
        return this.i18n.t('evidencePanel.detail.titleErased');
      default:
        return this.i18n.t('evidencePanel.detail.titleUnavailable');
    }
  });

  /** Emits the intent only when the detail can be opened. */
  onClick(): void {
    if (this.enabled()) {
      this.detailRequested.emit();
    }
  }
}
