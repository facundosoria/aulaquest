import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

/** One figure of the summary, already formatted and translated. */
export interface TimeseriesSummaryItem {
  /** Stable key, used to track the item and to pick its icon. */
  readonly key: string;
  readonly label: string;
  readonly value: string;
  /** Line under the value: the comparison, the split or how it is computed. */
  readonly hint: string;
}

/** Icon of each figure, by its key: money, calls, money per call and tokens. */
const ICONS = {
  cost: 'trending-up',
  calls: 'chat',
  average: 'calculator',
  tokens: 'bot',
} as const;

/**
 * Totals of the range above the chart: the answer to "how much did we spend" without adding up the
 * periods by hand. A labelled list, so a screen reader announces how many figures there are and
 * reads each one as label, value and hint. The first one, the total cost, leads: it is the card in
 * the brand color, and the others follow it with their own icon.
 */
@Component({
  selector: 'app-timeseries-summary',
  standalone: true,
  imports: [GenericIcon],
  template: `
    <!-- role="list": Safari/VoiceOver drops the list semantics of a list without bullets. -->
    <ul class="summary" role="list" [attr.aria-label]="label()">
      @for (item of items(); track item.key; let first = $first) {
        <li class="card" [class.is-lead]="first" [attr.data-key]="item.key">
          <span class="icon" aria-hidden="true">
            <generic-icon [name]="iconOf(item.key)" [size]="22" />
          </span>
          <span class="text">
            <span class="label">{{ item.label }}</span>
            <span class="value">{{ item.value }}</span>
            <span class="hint">{{ item.hint }}</span>
          </span>
        </li>
      }
    </ul>
  `,
  styleUrl: './timeseries-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TimeseriesSummaryComponent {
  /** Figures in reading order; the first one is the total cost. */
  readonly items = input.required<TimeseriesSummaryItem[]>();

  /** Accessible name of the summary, e.g. "Totales del rango". */
  readonly label = input('');

  protected iconOf(key: string): (typeof ICONS)[keyof typeof ICONS] {
    return ICONS[key as keyof typeof ICONS] ?? 'numeric';
  }
}
