import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { EvidenceGap } from '../../evidence-panel.models';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';

/**
 * Presents a gap as an explicit block (DSH-003). A reconciled gap is information,
 * not a problem, and it is told apart by text, never by colour alone (DSH-009).
 */
@Component({
  selector: 'app-evidence-gap-block',
  template: `
    <article class="gap" [class.gap--reconciled]="isReconciled()" [attr.aria-label]="text()">
      <span class="gap__icon" aria-hidden="true">{{ isReconciled() ? '↺' : '⚠' }}</span>
      <p class="gap__text">{{ text() }}</p>
    </article>
  `,
  styles: `
    .gap {
      display: flex;
      gap: 0.5rem;
      align-items: flex-start;
      padding: 0.5rem 0.75rem;
      border-left: 3px solid var(--tpi-border, #c3ccd8);
      background: var(--tpi-surface, #ffffff);
      color: var(--tpi-text-secondary, #475669);
    }
    .gap--reconciled {
      border-left-style: dashed;
    }
    .gap__text {
      margin: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceGapBlockComponent {
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  /** The gap to present. */
  readonly gap = input.required<EvidenceGap>();

  /** Whether the gap was reconciled by a later arrival. */
  readonly isReconciled = computed(() => this.gap().status === 'RECONCILED');

  /** Whether the gap is a silence (HEARTBEAT_GAP) rather than a missing sequence. */
  readonly isSilence = computed(() => this.gap().kind === 'HEARTBEAT_GAP');

  /**
   * The human text of the gap, distinct per status and per kind.
   *
   * A silence carries no sequence range: the backend reports `from`/`to` as 0 and
   * the two instants in `fromAt`/`toAt`, so naming "between 0 and 0" would be
   * wrong. A sequence gap is named by its missing sequence range.
   */
  readonly text = computed(() => {
    this.i18n.lang();
    const gap = this.gap();
    const reconciled = this.isReconciled();
    if (this.isSilence()) {
      return this.i18n.t(
        reconciled
          ? 'evidencePanel.gaps.silence.reconciled'
          : 'evidencePanel.gaps.silence.unexplained',
        { from: this.timestamp(gap.fromAt), to: this.timestamp(gap.toAt) },
      );
    }
    return this.i18n.t(
      reconciled
        ? 'evidencePanel.gaps.sequence.reconciled'
        : 'evidencePanel.gaps.sequence.unexplained',
      { from: gap.from, to: gap.to },
    );
  });

  /**
   * One backend instant, formatted for display with the active language locale.
   * @param value ISO-8601 instant, or null/blank when the wire carried none
   * @returns the formatted instant, or `?`
   */
  timestamp(value: string | null | undefined): string {
    return formatEvidenceTimestamp(value, this.regionalFormat);
  }
}
