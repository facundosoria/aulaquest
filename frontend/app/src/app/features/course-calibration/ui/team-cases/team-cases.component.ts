import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericBadge, GenericCallout } from '@2026-p4-fe/ui';

import { TOrPipe, TPipe } from '../../../../core/i18n';
import { TeamAttemptView, TeamCriterionView } from '../../data-access/calibration-team-view';
import { TeamReading } from '../../data-access/calibration.models';

/**
 * The team's reading of a run, case by case: the teacher's level against what A, B and the arbiter
 * chose, with the student's words that back each one. A case in doubt is shown as a doubt, never
 * as a hit.
 */
@Component({
  selector: 'app-team-cases',
  imports: [GenericBadge, GenericCallout, TOrPipe, TPipe],
  templateUrl: './team-cases.component.html',
  styleUrl: './team-cases.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeamCasesComponent {
  readonly team = input.required<TeamAttemptView>();

  /** @returns the badge tone of a criterion: hit, miss or doubt */
  tone(item: TeamCriterionView): 'success' | 'danger' | 'gold' | 'neutral' {
    if (item.doubt) return 'gold';
    if (item.matches === null) return 'neutral';
    return item.matches ? 'success' : 'danger';
  }

  /** @returns the reading of A or B with its quote, when the server sent it */
  readings(item: TeamCriterionView): { who: 'a' | 'b'; reading: TeamReading }[] {
    return [
      ...(item.a ? [{ who: 'a' as const, reading: item.a }] : []),
      ...(item.b ? [{ who: 'b' as const, reading: item.b }] : []),
    ];
  }
}
