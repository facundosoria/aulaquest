import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { ConfidenceLabel } from '../../evidence-panel.models';

/** Translation key suffixes for confidence labels (DSH-006). */
const CONFIDENCE_LABEL_KEYS: Readonly<Record<ConfidenceLabel, string>> = {
  ATTESTED: 'attested',
  CORROBORATED: 'corroborated',
  CLIENT_REPORTED: 'clientReported',
};

/** Translation key suffixes for confidence explanations (DSH-006). */
const CONFIDENCE_EXPLANATION_KEYS: Readonly<Record<ConfidenceLabel, string>> = {
  ATTESTED: 'attested',
  CORROBORATED: 'corroborated',
  CLIENT_REPORTED: 'clientReported',
};

/** Institutional tone of a label. It is only a reinforcement, never the message (DSH-009). */
const CONFIDENCE_TONES: Readonly<Record<ConfidenceLabel, 'success' | 'gold' | 'neutral'>> = {
  ATTESTED: 'success',
  CORROBORATED: 'gold',
  CLIENT_REPORTED: 'neutral',
};

/**
 * Presents a confidence label with its text, an icon and an explanation, never by
 * colour alone (DSH-006, DSH-009).
 */
@Component({
  selector: 'app-confidence-label',
  imports: [GenericBadge],
  template: `
    <span
      class="confidence"
      [class.confidence--inline]="compact()"
      [attr.title]="explanationText()"
    >
      <generic-badge [tone]="tone()" appearance="outline" size="sm">
        {{ compact() ? compactText() : labelText() }}
      </generic-badge>
      @if (!compact()) {
        <span class="confidence__hint" aria-hidden="true">ℹ</span>
      }
      <span class="confidence__explanation" [class.tpi-sr-only]="compact()">
        {{ explanationText() }}
      </span>
    </span>
  `,
  styles: `
    :host {
      min-width: 0;
    }
    .confidence {
      display: inline-flex;
      flex-direction: column;
      gap: 0.125rem;
      min-width: 0;
    }
    .confidence--inline {
      flex-direction: row;
      align-items: center;
      gap: 0.375rem;
      max-width: 100%;
    }
    .confidence__hint {
      color: var(--tpi-text-secondary, #475669);
    }
    .confidence__explanation {
      color: var(--tpi-text-secondary, #475669);
      font-size: 0.75rem;
    }
    .confidence--inline .confidence__explanation {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfidenceLabelComponent {
  private readonly i18n = inject(I18nPort);

  /** The label to present. */
  readonly label = input.required<ConfidenceLabel | null>();

  /**
   * Whether the explanation rides next to the badge on one line (timeline rows)
   * instead of under it (summary blocks).
   */
  readonly compact = input(false);

  /**
   * The backend's own explanation of the label (CON-500), authoritative when
   * present: a CORROBORATED item names the rule that matched it, which the
   * static text cannot know. Falls back to the local text when absent.
   */
  readonly explanation = input<string | null>(null);

  /** Human-readable text of the label. */
  readonly labelText = computed(() => {
    this.i18n.lang();
    const label = this.label();
    return this.i18n.t(
      label
        ? `evidencePanel.confidence.labels.${CONFIDENCE_LABEL_KEYS[label]}`
        : 'evidencePanel.dashboard.notSigned',
    );
  });
  readonly compactText = computed(() => {
    this.i18n.lang();
    const label = this.label();
    return this.i18n.t(
      label
        ? `evidencePanel.confidence.shortLabels.${CONFIDENCE_LABEL_KEYS[label]}`
        : 'evidencePanel.dashboard.notSigned',
    );
  });

  /** What the label means and what it cannot prove. */
  readonly explanationText = computed(() => {
    const explanation = this.explanation();
    if (explanation !== null) {
      return explanation;
    }
    this.i18n.lang();
    const label = this.label();
    return this.i18n.t(
      label
        ? `evidencePanel.confidence.explanations.${CONFIDENCE_EXPLANATION_KEYS[label]}`
        : 'evidencePanel.dashboard.notSignedHelp',
    );
  });

  /** Institutional tone of the label. */
  readonly tone = computed(() => {
    const label = this.label();
    return label ? CONFIDENCE_TONES[label] : 'neutral';
  });
}
