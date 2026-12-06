import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericSelect } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { RankingOrder } from '../../data-access/ranking.models';

/**
 * Staff-only control to look at the ranking by XP or by grade (T-45.11, HU-45 CA5). It is a view of
 * whoever uses it: it emits the pick and the page keeps it in this browser, so it changes nothing
 * for the course or its students.
 */
@Component({
  selector: 'app-ranking-order-selector',
  imports: [GenericSelect, TPipe],
  templateUrl: './ranking-order-selector.component.html',
  styleUrl: './ranking-order-selector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingOrderSelectorComponent {
  readonly currentOrder = input<RankingOrder>('XP');

  readonly orderSelected = output<RankingOrder>();

  protected onOrderSelect(value: string): void {
    if (value !== 'XP' && value !== 'SCORE') return;
    if (value === this.currentOrder()) return;
    this.orderSelected.emit(value);
  }
}
