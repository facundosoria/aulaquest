import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Place number of a ranking row with its mark: a place shared with a neighbour or the
 * criterion that settled an XP tie (never both: the row has one tiebreak). The mark has a slot
 * that stays reserved when it is empty, so the numbers and the rows line up whatever the row
 * carries. The tiebreak icon (swords: a duel between the tied) is the same for every criterion; its tooltip says which one.
 * Presentational only: the page decides what is shared or tied.
 */
@Component({
  selector: 'app-ranking-place',
  imports: [GenericIcon, GenericTooltip, TPipe],
  templateUrl: './ranking-place.component.html',
  styleUrl: './ranking-place.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingPlaceComponent {
  readonly position = input.required<number | string>();
  /** The place is shared with a neighbour. */
  readonly shared = input(false);
  /** The official place when the table displays a separate consecutive number. */
  readonly sharedPosition = input<number | null>(null);
  /** Dictionary key of the criterion that settled the XP tie; null when the row is not tied. */
  readonly tiebreakKey = input<string | null>(null);
}
