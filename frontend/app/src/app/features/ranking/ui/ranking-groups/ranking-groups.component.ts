import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericCard, GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { RankingOrder } from '../../data-access/ranking.models';
import type { RankedGroup } from '../../domain/ranking.rules';

/**
 * Ranking of the groups of a course (staff): one row per group with its place, its members and
 * the averages of XP and grade, by the order the page shows. The name opens the group detail.
 */
@Component({
  selector: 'app-ranking-groups',
  imports: [GenericBadge, GenericButtonStyle, GenericCard, GenericEmptyState, TPipe],
  templateUrl: './ranking-groups.component.html',
  styleUrl: './ranking-groups.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingGroupsComponent {
  /** Groups already ranked (`rankGroups`), and filtered by the search of the page. */
  readonly groups = input.required<readonly RankedGroup[]>();
  /** Order of the page: the average that ranks is shown first. */
  readonly order = input<RankingOrder>('XP');

  readonly opened = output<RankedGroup>();

  /** Medal of the first three places, as on the ranking of students. */
  protected tone(position: number): 'gold' | 'secondary' | 'neutral' {
    return position === 1 ? 'gold' : position === 2 ? 'secondary' : 'neutral';
  }
}
