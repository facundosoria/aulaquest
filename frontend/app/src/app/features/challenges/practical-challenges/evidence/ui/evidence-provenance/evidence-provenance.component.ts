import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout, GenericEmptyState, type Tone } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  CodeOriginBreakdown,
  CodeOriginKey,
  codeOriginShares,
} from '../../data-access/evidence-ai-usage';
import {
  CodeProvenance,
  ProvenanceKey,
  provenanceShares,
} from '../../data-access/evidence-integrity';
import {
  EvidenceStackedBarComponent,
  EvidenceSwatchComponent,
  type StackedBarSegment,
} from '../evidence-stacked-bar/evidence-stacked-bar.component';

/** Share of the code that did not appear as typing from which the panel warns, and from which it flags. */
const WARNING_SHARE = 50;
const DANGER_SHARE = 75;

/** Tone of each way the text appeared, matched with the tone of the same origin in the final lines. */
const PROVENANCE_TONES: Readonly<Record<ProvenanceKey, Tone>> = {
  typed: 'success',
  agentApplied: 'danger',
  aiSimilar: 'gold',
  pasted: 'secondary',
  unexplained: 'neutral',
};

/** Tone of each way a line of the final code appeared. */
const LINE_TONES: Readonly<Record<CodeOriginKey, Tone>> = {
  human: 'success',
  agentApplied: 'danger',
  agentAppliedThenEdited: 'gold',
  aiPasted: 'secondary',
  unknown: 'neutral',
};

/** One entry of a legend: what it is, how much, and its colour. */
interface LegendEntry {
  readonly key: string;
  readonly label: string;
  /** The amount drawn: characters or lines. */
  readonly value: number;
  readonly amount: string;
  readonly tone: Tone;
}

/**
 * Where the code of the attempt came from, as two compact bars: how the text appeared while it was
 * written (characters, estimated by timing) and how the lines of the final code appeared (lines). Only the
 * origins with something behind them are drawn. It warns when most of the code did not appear as typing,
 * and always says it is an estimate: how the text appeared, not who wrote it.
 */
@Component({
  selector: 'app-evidence-provenance',
  imports: [
    EvidenceStackedBarComponent,
    EvidenceSwatchComponent,
    GenericCallout,
    GenericEmptyState,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (!hasText() && !hasLines()) {
      <generic-empty-state
        [title]="'evidencePanel.integrity.provenance.empty.title' | t"
        [description]="'evidencePanel.integrity.provenance.empty.description' | t"
      />
    }
    @if (level(); as tone) {
      <generic-callout
        data-testid="provenance-level"
        [tone]="tone"
        [title]="'evidencePanel.integrity.provenance.level.' + tone + '.title' | t"
      >
        {{
          'evidencePanel.integrity.provenance.level.' + tone + '.description'
            | t: { percent: outside() }
        }}
      </generic-callout>
    }
    @if (hasText()) {
      <section class="origin__bar" data-testid="provenance-text">
        <h4>{{ 'evidencePanel.integrity.provenance.caption' | t }}</h4>
        <app-evidence-stacked-bar
          [segments]="segmentsOf(textLegend())"
          [ariaLabel]="'evidencePanel.integrity.provenance.caption' | t"
        />
        <ul class="origin__legend">
          @for (entry of textLegend(); track entry.key) {
            <li [attr.data-origin]="entry.key">
              <app-evidence-swatch [tone]="entry.tone" />
              <strong>{{ entry.label }}</strong>
              <span>{{ entry.amount }}</span>
            </li>
          }
        </ul>
        @if (provenance()?.estimated === false) {
          <generic-callout tone="warning">
            {{ 'evidencePanel.integrity.provenance.notEstimated' | t }}
          </generic-callout>
        }
      </section>
    }
    @if (hasLines()) {
      <section class="origin__bar" data-testid="provenance-lines">
        <h4>{{ 'evidencePanel.aiUsage.origin.title' | t }}</h4>
        <app-evidence-stacked-bar
          [segments]="segmentsOf(lineLegend())"
          [ariaLabel]="'evidencePanel.aiUsage.origin.title' | t"
        />
        <ul class="origin__legend">
          @for (entry of lineLegend(); track entry.key) {
            <li [attr.data-origin]="entry.key">
              <app-evidence-swatch [tone]="entry.tone" />
              <strong>{{ entry.label }}</strong>
              <span>{{ entry.amount }}</span>
            </li>
          }
        </ul>
      </section>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-4);
      min-width: 0;
    }
    .origin__bar {
      display: grid;
      gap: var(--space-2);
      min-width: 0;
    }
    h4 {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      font-weight: 600;
    }
    .origin__legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1) var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
      font-size: var(--fs-small);
    }
    .origin__legend li {
      display: flex;
      align-items: center;
      gap: var(--space-1);
    }
  `,
})
export class EvidenceProvenanceComponent {
  private readonly i18n = inject(I18nPort);

  /** How the text of the attempt appeared, by characters; null when it was not read. */
  readonly provenance = input<CodeProvenance | null>(null);
  /** How the lines of the final code appeared; null when the attempt has no AI usage read. */
  readonly lines = input<CodeOriginBreakdown | null | undefined>(null);

  readonly shares = computed(() => {
    const value = this.provenance();
    return value && value.totalChars > 0 ? provenanceShares(value) : [];
  });
  readonly hasText = computed(() => this.shares().some(share => share.chars > 0));

  readonly lineShares = computed(() =>
    codeOriginShares(this.lines()).filter(share => share.lines > 0),
  );
  readonly hasLines = computed(() => this.lineShares().length > 0);

  /**
   * The share of the code that did not appear as typing: pasted, similar to the tutor or unexplained. What an agent
   * applied under the attempt's policy is drawn in its own colour but does not raise the notice.
   */
  readonly outside = computed(() =>
    this.shares()
      .filter(share => share.key !== 'typed' && share.key !== 'agentApplied')
      .reduce((sum, share) => sum + share.percent, 0),
  );

  /** `danger` from 75 %, `warning` from 50 %, nothing below. */
  readonly level = computed<'warning' | 'danger' | null>(() => {
    const share = this.outside();
    return share >= DANGER_SHARE ? 'danger' : share >= WARNING_SHARE ? 'warning' : null;
  });

  readonly textLegend = computed<LegendEntry[]>(() => {
    this.i18n.lang();
    return this.shares()
      .filter(share => share.chars > 0)
      .map(share => ({
        key: share.key,
        label: this.i18n.t(`evidencePanel.integrity.provenance.origins.${share.key}.label`),
        value: share.chars,
        amount: this.i18n.t('evidencePanel.integrity.provenance.value', {
          chars: share.chars,
          percent: share.percent,
        }),
        tone: PROVENANCE_TONES[share.key],
      }));
  });

  readonly lineLegend = computed<LegendEntry[]>(() => {
    this.i18n.lang();
    return this.lineShares().map(share => ({
      key: share.key,
      label: this.i18n.t(`evidencePanel.aiUsage.origin.keys.${share.key}`),
      value: share.lines,
      amount: this.i18n.t('evidencePanel.aiUsage.origin.lines', {
        lines: share.lines,
        percent: share.percent,
      }),
      tone: LINE_TONES[share.key],
    }));
  });

  /** The segments of a bar, in the order of its legend. */
  segmentsOf(legend: readonly LegendEntry[]): StackedBarSegment[] {
    return legend.map(entry => ({
      key: entry.key,
      value: entry.value,
      valueText: entry.amount,
      tone: entry.tone,
      label: entry.label,
    }));
  }
}
