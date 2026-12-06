import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericProgress } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { TPipe } from '../../../../../core/i18n';

import { DimensionRow } from '../../data-access/attempt-feedback.rules';

interface DimensionView {
  row: DimensionRow;
  /** Null when the engine did not grade the dimension. */
  score: number | null;
  scoreText: string | null;
  weightText: string | null;
  contributionText: string | null;
  stateKey: string | null;
}

/**
 * Breakdown of the technical quality by dimension: partial score, the weight it was graded
 * with and what it adds to the quality. Every figure comes from the engine as is.
 */
@Component({
  selector: 'app-dimension-breakdown',
  imports: [GenericProgress, TPipe],
  templateUrl: './dimension-breakdown.component.html',
  styleUrl: './dimension-breakdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DimensionBreakdownComponent {
  private readonly regional = inject(RegionalFormatService);

  readonly rows = input.required<readonly DimensionRow[]>();
  readonly showWeightDetails = input(true);

  readonly views = computed<DimensionView[]>(() => {
    return this.rows().map(row => ({
      row,
      score: row.state === 'COMPLETED' ? row.subScore : null,
      scoreText:
        row.state === 'COMPLETED' && row.subScore !== null
          ? this.regional.number(row.subScore, '1.0-1')
          : null,
      weightText: row.weight === null ? null : `${this.regional.number(row.weight, '1.0-1')} %`,
      contributionText:
        row.contribution === null ? null : this.regional.number(row.contribution, '1.0-1'),
      stateKey: row.state === 'COMPLETED' ? null : `practicalReview.dimensionState.${row.state}`,
    }));
  });
}
