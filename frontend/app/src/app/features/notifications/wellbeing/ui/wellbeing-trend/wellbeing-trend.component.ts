import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericChart,
  GenericEmptyState,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import type { WellbeingEvolution } from '../../data-access/wellbeing.models';
import { chartPoints, formatSignedNumber, localeOf } from '../../data-access/wellbeing.view';

/** Seven-day trend card. The chart is rendered from the backend history. */
@Component({
  selector: 'app-wellbeing-trend',
  standalone: true,
  imports: [GenericBadge, GenericCard, GenericChart, GenericEmptyState, GenericTitle, TPipe],
  template: `
    <generic-card [padding]="compact() ? 'sm' : 'md'">
      <header class="card-head">
        <div class="card-title">
          <p class="eyebrow">{{ 'wellbeing.trend.title' | t }}</p>
          <generic-title [level]="3">{{ 'wellbeing.trend.heading' | t }}</generic-title>
        </div>
        @if (variationLabel(); as variation) {
          <generic-badge [tone]="variationTone()" appearance="soft" size="sm">
            {{ 'wellbeing.trend.variation' | t: { value: variation } }}
          </generic-badge>
        }
      </header>

      @if (hasData()) {
        <generic-chart
          type="line"
          [data]="points()"
          [height]="compact() ? 100 : 250"
          [caption]="'wellbeing.trend.caption' | t"
        />
      } @else {
        <generic-empty-state [description]="'wellbeing.trend.empty' | t" />
      }
    </generic-card>
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }

    generic-card {
      display: grid;
      grid-template: 1fr / 1fr;
      height: 100%;
    }

    .card-head {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 0.75rem;
      margin-bottom: 0.75rem;
    }

    .card-title {
      display: grid;
      gap: 0.2rem;
    }

    .eyebrow {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.68rem;
      font-weight: 700;
      letter-spacing: 0.12em;
      text-transform: uppercase;
    }

    generic-chart {
      display: block;
      width: 100%;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WellbeingTrendComponent {
  readonly compact = input(false);
  readonly evolution = input<WellbeingEvolution | null>(null);

  private readonly i18n = inject(I18nPort);

  readonly locale = computed(() => localeOf(this.i18n.lang()));
  readonly points = computed(() => chartPoints(this.evolution(), this.locale()));
  readonly hasData = computed(() => this.points().length > 0);
  readonly variationLabel = computed(() => {
    const variation = this.evolution()?.variationPercentage ?? null;
    return variation === null ? null : formatSignedNumber(variation, this.locale());
  });
  readonly variationTone = computed(() =>
    (this.evolution()?.variationPercentage ?? 0) >= 0 ? ('success' as const) : ('danger' as const),
  );
}
