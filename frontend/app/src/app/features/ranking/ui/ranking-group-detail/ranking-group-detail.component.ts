import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericStat, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { RankingOrder } from '../../data-access/ranking.models';
import type { RankedGroup } from '../../domain/ranking.rules';

/**
 * Detail of a group of the ranking (staff): its place, its averages and who is in it, each member
 * with their place in the course, XP and grade. Only what a group has: lives, streak, badges or
 * the promotion are of each student, and stay in the detail of the student.
 */
@Component({
  selector: 'app-ranking-group-detail',
  imports: [GenericStat, GenericTitle, TPipe],
  templateUrl: './ranking-group-detail.component.html',
  styleUrl: './ranking-group-detail.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingGroupDetailComponent {
  readonly group = input.required<RankedGroup>();
  /** Groups in the ranking of groups, for "place 2 of 8". */
  readonly total = input(0);
  readonly order = input<RankingOrder>('XP');
}
