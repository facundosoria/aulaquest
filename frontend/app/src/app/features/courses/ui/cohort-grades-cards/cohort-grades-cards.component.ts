import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericCard, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { GradebookRow } from '../../data-access/cohort-grades.models';
import { formatGradeScore } from '../../data-access/cohort-grades.view';

/**
 * Card view of the gradebook: one uniform card per student with the current/final grade and its
 * progress. "Ver desglose" asks the page to open the breakdown in a drawer, so no card grows taller
 * than its neighbours and the grid keeps its multi-column geometry.
 */
@Component({
  selector: 'app-cohort-grades-cards',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericCard, GenericIcon, TPipe],
  templateUrl: './cohort-grades-cards.component.html',
  styleUrl: './cohort-grades-cards.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGradesCardsComponent {
  private readonly i18n = inject(I18nPort);

  /** Rows of the current page. */
  readonly rows = input.required<GradebookRow[]>();
  /** Number of graded challenges, the total each student progresses against. */
  readonly challengeCount = input.required<number>();
  /** Minimum score required to pass the course, used to color the numeric grade. */
  readonly approvalThreshold = input<number>(60);
  readonly singleChallengeFiltered = input(false);

  /** The student whose breakdown the page must open in the drawer. */
  readonly selectionChange = output<string>();

  protected readonly isSingleChallenge = computed(
    () => this.singleChallengeFiltered() && this.challengeCount() === 1,
  );

  protected readonly cards = computed(() => {
    const locale = this.i18n.locale();
    const threshold = this.approvalThreshold();
    const isSingle = this.isSingleChallenge();
    return this.rows().map(row => {
      const isClosed = row.status === 'APPROVED' || row.status === 'FAILED';
      const scoreState =
        row.finalScore === null
          ? 'neutral'
          : row.status === 'APPROVED' || (row.status !== 'FAILED' && row.finalScore >= threshold)
            ? 'passed'
            : 'failed';

      let challengeScoreLabel: string | null = null;
      let challengeScoreState: 'passed' | 'failed' | 'neutral' = 'neutral';
      let challengeStatusLabel = '';
      let challengeStatusTone: 'success' | 'danger' | 'gold' | 'neutral' = 'neutral';
      let showChallengeBadge = false;

      if (isSingle) {
        const cell = row.cells[0];
        if (cell) {
          challengeScoreLabel = formatGradeScore(cell.score, locale);
          challengeScoreState =
            cell.state === 'passed' ? 'passed' : cell.state === 'failed' ? 'failed' : 'neutral';
          challengeStatusLabel = this.i18n.t('courses.grades.cell.' + cell.state);
          challengeStatusTone =
            cell.state === 'passed'
              ? 'success'
              : cell.state === 'failed'
                ? 'danger'
                : cell.state === 'pendingCorrection'
                  ? 'gold'
                  : 'neutral';
          showChallengeBadge = cell.state !== 'notStarted';
        } else {
          challengeStatusLabel = this.i18n.t('courses.grades.cell.notStarted');
        }
      }

      return {
        row,
        isClosed,
        scoreState,
        finalLabel: formatGradeScore(row.finalScore, locale),
        showStatusBadge: row.status === 'FAILED' && row.pendingCorrections === 0,
        challengeScoreLabel,
        challengeScoreState,
        challengeStatusLabel,
        challengeStatusTone,
        showChallengeBadge,
      };
    });
  });

  protected select(studentId: string): void {
    this.selectionChange.emit(studentId);
  }
}
