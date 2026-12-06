import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericStat, type Tone } from '@2026-p4-fe/ui';

/**
 * Presentational stat card of the KPI dashboard, wrapping the institutional
 * {@link GenericStat} of the UI kit. Pure visual, no business logic.
 */
@Component({
  selector: 'app-kpi-stat-card',
  standalone: true,
  imports: [GenericStat],
  template: `
    <generic-stat [label]="label()" [value]="value()" [hint]="hint()" [tone]="tone()" />
  `,
  styleUrl: './kpi-stat-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KpiStatCardComponent {
  /** Label of the metric. */
  readonly label = input.required<string>();

  /** Formatted value of the metric. */
  readonly value = input.required<string>();

  /** Optional clarification shown under the value. */
  readonly hint = input('');

  /** Semantic color tone applied to the metric value. */
  readonly tone = input<Tone>('neutral');
}
