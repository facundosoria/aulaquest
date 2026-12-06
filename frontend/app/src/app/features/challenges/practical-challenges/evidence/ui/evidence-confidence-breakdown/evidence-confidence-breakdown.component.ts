import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { ConfidenceLabel } from '../../evidence-panel.models';
import { ALL_CONFIDENCE_LABELS, normalizeConfidenceCounts } from '../../evidence-panel.state';

/** Translation key suffix of each confidence category. */
const CONFIDENCE_LABEL_KEYS: Readonly<Record<ConfidenceLabel, string>> = {
  ATTESTED: 'attested',
  CORROBORATED: 'corroborated',
  CLIENT_REPORTED: 'clientReported',
};

/**
 * Confidence breakdown of the evidence summary (DSH-002, DSH-009): a bar split by label and one
 * card per label that toggles the timeline filter. The mark on each card repeats its bar segment,
 * so the bar is read without relying on colour alone.
 */
@Component({
  selector: 'app-evidence-confidence-breakdown',
  standalone: true,
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  template: `
    <div class="summary__confidence-bar" role="img" [attr.aria-label]="confidenceBarLabel()">
      @for (label of labels; track label) {
        <span
          class="summary__confidence-segment"
          [class.summary__confidence-segment--attested]="label === 'ATTESTED'"
          [class.summary__confidence-segment--corroborated]="label === 'CORROBORATED'"
          [class.summary__confidence-segment--reported]="label === 'CLIENT_REPORTED'"
          [style.width]="confidenceWidth(label)"
        ></span>
      }
    </div>
    @if (confidenceTotal() === 0) {
      <p class="summary__empty">{{ 'evidencePanel.summary.confidence.empty' | t }}</p>
    }
    <div
      class="summary__confidence-cards"
      role="group"
      [attr.aria-label]="'evidencePanel.summary.confidence.title' | t"
    >
      @for (label of labels; track label) {
        <button
          genericButton
          variant="quiet"
          type="button"
          class="summary__ckey"
          [class.summary__ckey--active]="confidenceFilter() === label"
          [attr.aria-pressed]="confidenceFilter() === label"
          (click)="onConfidenceSelection(label, confidenceFilter() !== label)"
        >
          <span class="summary__ckey-n">
            <i
              class="summary__ckey-mark"
              [class.summary__ckey-mark--attested]="label === 'ATTESTED'"
              [class.summary__ckey-mark--corroborated]="label === 'CORROBORATED'"
              aria-hidden="true"
            ></i>
            {{ counts()[label] }}
            @if (confidenceFilter() === label) {
              <span class="summary__ckey-check"><generic-icon name="check" [size]="14" /></span>
            }
          </span>
          <span class="summary__ckey-t">{{ confidenceName(label) }}</span>
          <span class="summary__ckey-d">{{ confidenceDescription(label) }}</span>
        </button>
      }
    </div>
    <p class="summary__hint">{{ 'evidencePanel.summary.confidence.hint' | t }}</p>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .summary__empty {
        margin: 0;
        color: var(--tpi-text-secondary);
      }

      .summary__confidence-bar {
        display: flex;
        gap: 0.1875rem;
        height: 1rem;
        margin-bottom: 1rem;
      }

      .summary__confidence-segment {
        min-width: 1.125rem;
        border: 2px solid var(--tpi-primary);
        border-radius: 0.25rem;
        transition: width 160ms ease;
      }

      .summary__confidence-segment--attested {
        background: var(--tpi-primary);
      }

      .summary__confidence-segment--corroborated {
        background: repeating-linear-gradient(
          135deg,
          var(--tpi-primary) 0 0.1875rem,
          transparent 0.1875rem 0.375rem
        );
      }

      .summary__confidence-segment--reported {
        background: transparent;
      }

      .summary__confidence-cards {
        display: grid;
        grid-template-columns: repeat(3, minmax(0, 1fr));
        align-items: stretch;
        gap: 0.625rem;
      }

      .summary__ckey {
        display: flex;
        flex-direction: column;
        gap: 0.375rem;
        min-width: 0;
        padding: 0.75rem 0.875rem;
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-card);
        background: var(--tpi-surface);
        color: inherit;
        font: inherit;
        text-align: left;
        cursor: pointer;
        align-items: stretch;
        justify-content: flex-start;
        height: auto;
        white-space: normal;
      }

      .summary__ckey:hover {
        background: var(--bg-surface-alt);
      }

      /* Thicker frame plus a check, so the active filter does not rely on its color. */
      .summary__ckey--active {
        border-color: var(--accent-primary-fill);
        background: color-mix(in srgb, var(--accent-primary-fill) 10%, transparent);
        box-shadow: inset 0 0 0 1px var(--accent-primary-fill);
      }

      .summary__ckey-check {
        display: flex;
        margin-left: auto;
        color: var(--accent-primary-fill);
      }

      .summary__ckey:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }

      .summary__ckey-n {
        display: flex;
        align-items: center;
        gap: 0.5rem;
        font-size: var(--fs-h1);
        font-weight: 700;
        line-height: 1;
        font-variant-numeric: tabular-nums;
      }

      .summary__ckey-mark {
        flex: none;
        width: 1.125rem;
        height: 1.125rem;
        border: 2.5px solid var(--tpi-primary);
        border-radius: 50%;
        background: transparent;
      }

      .summary__ckey-mark--attested {
        background: var(--tpi-primary);
      }

      .summary__ckey-mark--corroborated {
        background: linear-gradient(90deg, var(--tpi-primary) 50%, transparent 50%);
      }

      .summary__ckey-t {
        font-weight: 600;
        font-size: var(--fs-small);
      }

      .summary__ckey-d {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-micro);
        line-height: 1.45;
      }

      .summary__hint {
        margin: 0.75rem 0 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-micro);
      }

      @media (width <= 48rem) {
        .summary__confidence-cards {
          grid-template-columns: minmax(0, 1fr);
        }
      }

      @media (prefers-reduced-motion: reduce) {
        .summary__confidence-segment {
          transition: none;
        }
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceConfidenceBreakdownComponent {
  private readonly i18n = inject(I18nPort);

  /** Counts per label as the backend sent them; a missing label counts as zero. */
  readonly confidenceCounts = input.required<Readonly<Partial<Record<ConfidenceLabel, number>>>>();
  /** Active confidence filter of the timeline. */
  readonly confidenceFilter = input<ConfidenceLabel | null>(null);

  /** A card toggled the filter: its label, or `null` when it was active already. */
  readonly confidenceFilterChanged = output<ConfidenceLabel | null>();

  /** The three labels, always present. */
  readonly labels = ALL_CONFIDENCE_LABELS;

  /** The confidence counts, normalized to the three labels. */
  readonly counts = computed(() => normalizeConfidenceCounts(this.confidenceCounts()));

  /** Total events represented by the confidence summary. */
  readonly confidenceTotal = computed(() =>
    this.labels.reduce((total, label) => total + this.counts()[label], 0),
  );

  /** Accessible description of the confidence distribution. */
  readonly confidenceBarLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.summary.confidence.barLabel', {
      attested: this.counts().ATTESTED,
      corroborated: this.counts().CORROBORATED,
      clientReported: this.counts().CLIENT_REPORTED,
    });
  });

  /** Relative width of one confidence segment. */
  confidenceWidth(label: ConfidenceLabel): string {
    const total = this.confidenceTotal();
    return total === 0 ? '0%' : `${(this.counts()[label] / total) * 100}%`;
  }

  /** Localized confidence label. */
  confidenceName(label: ConfidenceLabel): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.confidence.labels.${CONFIDENCE_LABEL_KEYS[label]}`);
  }

  /** Localized confidence explanation. */
  confidenceDescription(label: ConfidenceLabel): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.confidence.explanations.${CONFIDENCE_LABEL_KEYS[label]}`);
  }

  /** Toggles the selected confidence filter off when activated again. */
  onConfidenceSelection(label: ConfidenceLabel, selected: boolean): void {
    this.confidenceFilterChanged.emit(selected ? label : null);
  }
}
