import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge, GenericCard, GenericDisclosure } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  doubtfulDimensions,
  isDoubtful,
  ReviewCase,
  scoreSourceKey,
} from '../../data-access/bundle-review';

/** A dimension of the rubric as the card lists it. */
export interface ReviewDimension {
  key: string;
  name: string;
  levels?: readonly { level: string; score: number | null }[];
}

/** One row of the card: a dimension with its reference score, where it comes from and the rehearsal. */
interface ScoreRow {
  key: string;
  name: string;
  reference: number | null;
  level: string | null;
  sourceKey: string;
  rehearsal: number | null;
  doubtful: boolean;
  justification: string;
  teamOutcome: string | null;
  teamFinal: number | null;
  teamChosen: string | null;
  teamRule: string | null;
}

/**
 * A test case of the draft, to review before calibrating: the conversation, the reference score of
 * each dimension with where it comes from, and the model's rehearsal beside it only as a
 * comparison. What looks doubtful (a big gap with the rehearsal, an unstable case) is highlighted.
 * Fixing a score is not here yet: it arrives with the corrections.
 */
@Component({
  selector: 'app-review-case-card',
  imports: [GenericBadge, GenericCard, GenericDisclosure, TPipe],
  templateUrl: './review-case-card.component.html',
  styleUrl: './review-case-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewCaseCardComponent {
  readonly item = input.required<ReviewCase>();
  /** Position of the case in the draft, from 1. */
  readonly number = input.required<number>();
  readonly dimensions = input.required<readonly ReviewDimension[]>();

  protected readonly keys = computed(() => this.dimensions().map(dimension => dimension.key));
  readonly doubtful = computed(() => isDoubtful(this.item(), this.keys()));
  readonly unstable = computed(() => this.item().unstable === true);
  readonly hasRehearsal = computed(() => !!this.item().rehearsal_scores);

  readonly rows = computed<ScoreRow[]>(() => {
    const item = this.item();
    const doubtful = doubtfulDimensions(item, this.keys());
    return this.dimensions().map(dimension => ({
      key: dimension.key,
      name: dimension.name,
      reference: item.reference_scores[dimension.key] ?? null,
      level:
        dimension.levels?.find(
          level => level.score !== null && level.score === item.reference_scores[dimension.key],
        )?.level ?? null,
      sourceKey: scoreSourceKey(item.score_sources?.[dimension.key]),
      rehearsal: item.rehearsal_scores?.[dimension.key] ?? null,
      doubtful: doubtful.includes(dimension.key),
      justification: item.score_justifications?.[dimension.key] ?? '',
      teamOutcome:
        item.rehearsal_team?.dimensions.find(row => row.key === dimension.key)?.outcome ?? null,
      teamFinal:
        item.rehearsal_team?.dimensions.find(row => row.key === dimension.key)?.final ?? null,
      teamChosen:
        item.rehearsal_team?.dimensions.find(row => row.key === dimension.key)?.chosen ?? null,
      teamRule:
        item.rehearsal_team?.dimensions.find(row => row.key === dimension.key)?.rule ?? null,
    }));
  });

  protected readonly transcript = computed(() =>
    [...this.item().transcript].sort((a, b) => a.position - b.position),
  );
}
