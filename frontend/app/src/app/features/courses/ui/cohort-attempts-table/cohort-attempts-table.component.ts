import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericIcon,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { ChallengeAttemptRow, challengeAttemptRows } from '../../data-access/cohort-attempts.view';
import { CourseGradeChallenge } from '../../data-access/cohort-grades.models';

/** Table rows hold primitives only, so pagination is done by the page, never by the table. */
const SINGLE_PAGE = 10_000;

/**
 * List view of the student's attempts: one dense row per challenge with its state, the score
 * Motor counts, the attempts used and the last submission. Both row actions ask the page for the
 * history drawer, so the table never grows taller than one page and the grid stays put.
 */
@Component({
  selector: 'app-cohort-attempts-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericTable,
    GenericTableCell,
    RouterLink,
    TPipe,
  ],
  templateUrl: './cohort-attempts-table.component.html',
  styleUrl: './cohort-attempts-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAttemptsTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Challenges of the current page, with their attempt history. */
  readonly challenges = input.required<CourseGradeChallenge[]>();
  readonly cohortId = input<string>();
  /** Course threshold, used when the challenge does not state its own. */
  readonly approvalThreshold = input<number>(60);
  /** Challenge whose history drawer is open, highlighted in the table. */
  readonly selectedChallengeId = input<string | null>(null);

  /** The challenge whose history the page must open in the drawer. */
  readonly viewAttempts = output<string>();

  protected readonly singlePage = SINGLE_PAGE;

  protected readonly rows = computed<ChallengeAttemptRow[]>(() => {
    this.i18n.lang();
    return challengeAttemptRows(
      this.challenges(),
      {
        t: (key, params) => this.i18n.t(key, params),
        locale: this.i18n.locale(),
        dateTime: value => this.regionalFormat.dateTime(value),
      },
      this.approvalThreshold(),
    );
  });

  private readonly rowsById = computed<Map<string, ChallengeAttemptRow>>(
    () => new Map(this.rows().map(row => [row.challengeId, row])),
  );

  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'challenge',
        header: this.i18n.t('courses.attempts.cohortTable.challenge'),
        width: '28%',
      },
      {
        key: 'status',
        header: this.i18n.t('courses.attempts.cohortTable.status'),
        width: '15%',
      },
      {
        key: 'score',
        header: this.i18n.t('courses.attempts.cohortTable.score'),
        width: '14%',
      },
      {
        key: 'attempts',
        header: this.i18n.t('courses.attempts.cohortTable.attempts'),
        width: '13%',
      },
      {
        key: 'lastSubmission',
        header: this.i18n.t('courses.attempts.cohortTable.lastSubmission'),
        width: '16%',
      },
      {
        key: 'actions',
        header: this.i18n.t('courses.attempts.cohortTable.actions'),
        align: 'right',
        width: '14%',
      },
    ];
  });

  /** Values the table needs for its keys; the templates render the rest from the row model. */
  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({
      id: row.challengeId,
      challenge: row.title,
      status: row.stateLabel,
      score: row.scoreLabel ?? '',
      attempts: row.attemptsLabel ?? '',
      lastSubmission: row.lastSubmissionLabel ?? '',
      actions: row.actionLabel ?? '',
    })),
  );

  /** The projected row behind a table row, so the cells read typed fields. */
  protected rowOf(row: GenericTableRow): ChallengeAttemptRow | null {
    return this.rowsById().get(String(row['id'])) ?? null;
  }

  /** A click anywhere on the row opens the history, like the history button of the row. */
  protected openRow(row: GenericTableRow): void {
    this.viewAttempts.emit(String(row['id']));
  }

  /** The history button opens the same drawer; the click stops there instead of the row. */
  protected openHistory(challengeId: string, event: Event): void {
    event.stopPropagation();
    this.viewAttempts.emit(challengeId);
  }

  /** Course the attempt belongs to travels with the link, as the review screens expect it. */
  protected actionQueryParams(row: ChallengeAttemptRow): Record<string, string> {
    const cohortId = this.cohortId();
    return {
      ...(row.action?.queryParams ?? {}),
      ...(cohortId ? { courseId: cohortId } : {}),
    };
  }
}
