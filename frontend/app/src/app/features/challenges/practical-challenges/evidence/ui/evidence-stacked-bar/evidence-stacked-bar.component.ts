import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericTooltip, type Tone } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';

/** One segment of the bar; `valueText` is the amount as the tooltip words it (e.g. "30 lines"). */
export interface StackedBarSegment {
  readonly key: string;
  readonly label: string;
  readonly value: number;
  readonly valueText: string;
  readonly tone: Tone;
}

/** Colour swatch of a legend item: the same tone as its segment in the bar. */
@Component({
  selector: 'app-evidence-swatch',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class]': '"swatch tone-" + tone()', 'aria-hidden': 'true' },
  template: '',
  styles: `
    :host {
      display: inline-block;
      flex: none;
      width: 0.75rem;
      height: 0.75rem;
      border-radius: var(--radius-sm, 2px);
      background: var(--text-muted);
    }
    :host(.tone-primary) {
      background: var(--accent-primary-fill);
    }
    :host(.tone-secondary) {
      background: var(--accent-secondary-fill);
    }
    :host(.tone-success) {
      background: var(--accent-success-fill);
    }
    :host(.tone-danger) {
      background: var(--accent-danger-fill);
    }
    :host(.tone-gold) {
      background: var(--accent-gold-semantic-fill);
    }
  `,
})
export class EvidenceSwatchComponent {
  readonly tone = input.required<Tone>();
}

/**
 * Stacked horizontal bar whose segments are focusable: each one opens the kit tooltip on hover and
 * on focus with "label: value (percent %)", and carries the same text as its accessible name. The
 * kit's own progress bar cannot do this because its segments are not focusable.
 */
@Component({
  selector: 'app-evidence-stacked-bar',
  imports: [GenericTooltip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="bar" role="group" [attr.aria-label]="ariaLabel()">
      @for (part of parts(); track part.key) {
        <generic-tooltip class="cell" [text]="part.tip" [style.flex-grow]="part.value">
          <span
            class="segment tone-{{ part.tone }}"
            tabindex="0"
            role="img"
            [attr.data-segment]="part.key"
            [attr.aria-label]="part.tip"
          ></span>
        </generic-tooltip>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .bar {
      display: flex;
      gap: 2px;
      height: 0.625rem;
    }
    .cell {
      display: block;
      flex-basis: 0;
      min-width: 0.375rem;
    }
    .segment {
      display: block;
      height: 100%;
      background: var(--text-muted);
      border-radius: var(--radius-sm, 2px);
    }
    .segment:focus-visible {
      outline: 2px solid var(--focus-ring, currentColor);
      outline-offset: 2px;
    }
    .tone-primary {
      background: var(--accent-primary-fill);
    }
    .tone-secondary {
      background: var(--accent-secondary-fill);
    }
    .tone-success {
      background: var(--accent-success-fill);
    }
    .tone-danger {
      background: var(--accent-danger-fill);
    }
    .tone-gold {
      background: var(--accent-gold-semantic-fill);
    }
  `,
})
export class EvidenceStackedBarComponent {
  private readonly i18n = inject(I18nPort);

  /** Accessible name of the whole bar. */
  readonly ariaLabel = input.required<string>();
  /** The segments in bar order; those without an amount are not drawn. */
  readonly segments = input.required<readonly StackedBarSegment[]>();

  /** Segments with their share of the total and the text of their tooltip. */
  readonly parts = computed(() => {
    this.i18n.lang();
    const drawn = this.segments().filter(segment => segment.value > 0);
    const total = drawn.reduce((sum, segment) => sum + segment.value, 0);
    return drawn.map(segment => ({
      ...segment,
      tip: this.i18n.t('evidencePanel.aiUsage.bar.tip', {
        label: segment.label,
        value: segment.valueText,
        percent: total === 0 ? 0 : Math.round((segment.value * 100) / total),
      }),
    }));
  });
}
