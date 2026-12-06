import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout, GenericStatusTone } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../core/i18n';
import {
  AttemptResult,
  AttemptResultStatus,
  StudentContent,
  engineClosesAtTimeUp,
} from '../../data-access/student-attempt.models';

/** Tone of the notice of each state without a grade (CA3). `OPEN` and `GRADED` show none. */
const NOTICE_TONES: Readonly<Partial<Record<AttemptResultStatus, GenericStatusTone>>> = {
  DEADLINE_PASSED: 'warning',
  UNDER_REVIEW: 'info',
  NO_ANSWERS: 'info',
  CORRECTION_EXPIRED: 'warning',
  CLOSED_BY_ENGINE: 'warning',
  LATE_REJECTED: 'danger',
};

/**
 * The notice of an attempt without a grade (HU62 CA3): under review, delivered with no answers,
 * past the deadline, closed or rejected. A graded attempt shows no notice: its summary is
 * `app-attempt-summary`. Presentational: it receives the result already loaded.
 */
@Component({
  selector: 'app-attempt-result',
  imports: [GenericCallout],
  template: `
    @if (notice(); as current) {
      <generic-callout [tone]="current.tone" [title]="current.title">
        <p>{{ current.message }}</p>
        @if (reviewCounts(); as counts) {
          @if (counts.score) {
            <p class="review-counts">{{ counts.score }}</p>
          }
          @if (counts.pending) {
            <p class="review-counts">{{ counts.pending }}</p>
          }
        }
      </generic-callout>
    }
  `,
  styleUrls: ['./attempt-result.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptResultComponent {
  private readonly i18n = inject(I18nPort);

  /** The result of the attempt, as the backend resolved it. */
  readonly result = input.required<AttemptResult>();

  /**
   * HU102: what the engine does when the time is up. With SUBMIT or CLOSE a passed deadline does
   * not wait for the student: the notice says the engine hands in or closes the attempt.
   */
  readonly onTimeLimit = input<StudentContent['onTimeLimit']>(null);

  /**
   * For an attempt under review, the same count the arcade's finish sign gives (`arcadeWalkway`
   * keys): the closed answers graded right, and the open ones the professor still grades. A
   * question awaiting the professor has no points yet; the others count as closed.
   */
  readonly reviewCounts = computed(() => {
    this.i18n.lang();
    const result = this.result();
    if (result.status !== 'UNDER_REVIEW') return null;
    const closed = result.items.filter(item => item.pointsObtained !== null);
    const pending = result.items.length - closed.length;
    const correct = closed.filter(
      item => item.pointsPossible > 0 && (item.pointsObtained ?? 0) >= item.pointsPossible,
    ).length;
    return {
      score:
        closed.length > 0
          ? this.i18n.t('arcadeWalkway.finishScore', { correct, total: closed.length })
          : null,
      pending:
        pending > 0
          ? this.i18n.t(
              pending === 1 ? 'arcadeWalkway.finishReviewOne' : 'arcadeWalkway.finishReviewMany',
              { count: pending },
            )
          : null,
    };
  });

  /** The notice of a state without a grade, or null when there is none to show. */
  readonly notice = computed(() => {
    this.i18n.lang();
    const status = this.result().status;
    const tone = NOTICE_TONES[status];
    const action = this.onTimeLimit();
    const key =
      status === 'DEADLINE_PASSED' && engineClosesAtTimeUp(action) ? `${status}_${action}` : status;
    return tone
      ? {
          tone,
          title: this.i18n.t(`attemptResult.notice.${key}.title`),
          message: this.i18n.t(`attemptResult.notice.${key}.message`),
        }
      : null;
  });
}
