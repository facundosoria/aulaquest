import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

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
import {
  GradeCellState,
  GradeContentType,
  GradebookColumn,
  GradebookRow,
} from '../../data-access/cohort-grades.models';
import { formatGradeScore } from '../../data-access/cohort-grades.view';

/** Table rows hold primitives only, so pagination is done by the page, never by the table. */
const SINGLE_PAGE = 10_000;

/** Aggregated summary of one challenge modality (practical or theoretical) for a student row. */
interface ModalitySummary {
  total: number;
  passed: number;
  pending: number;
  state: GradeCellState;
  shortText: string;
  pendingText: string | null;
  showPendingBadge: boolean;
  spoken: string[];
}

/**
 * Fixed-column students gradebook table without horizontal scroll.
 * Summarizes each student's current/final grade alongside their practical and theoretical challenge
 * progress. The row or its detail action asks the page to open the breakdown in a drawer, so the
 * table never grows taller than one page.
 */
@Component({
  selector: 'app-cohort-grades-table',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericIcon, GenericTable, GenericTableCell, TPipe],
  templateUrl: './cohort-grades-table.component.html',
  styleUrl: './cohort-grades-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGradesTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Challenge columns, in roadmap order. */
  readonly columns = input.required<GradebookColumn[]>();
  /** Rows of the current page, with one cell per shown column. */
  readonly rows = input.required<GradebookRow[]>();
  /** Minimum score required to pass the course, used to color the numeric grade. */
  readonly approvalThreshold = input<number>(60);

  /** Student whose breakdown is open in the drawer, or null. */
  readonly selectedStudentId = input<string | null>(null);

  /** The student whose breakdown the page must open in the drawer. */
  readonly selectionChange = output<string>();

  protected readonly singlePage = SINGLE_PAGE;

  readonly singleChallengeFiltered = input(false);

  protected readonly isSingleChallenge = computed(
    () => this.singleChallengeFiltered() && this.columns().length === 1,
  );
  protected readonly singleColumn = computed<GradebookColumn | null>(() =>
    this.isSingleChallenge() ? this.columns()[0] : null,
  );

  /**
   * Fixed 4-column layout (`Alumno`, `Nota actual`, `Prácticos`, `Teóricos`) so the table never
   * overflows horizontally. When filtered to a single challenge, the two modality columns are
   * replaced by that challenge's score and status.
   */
  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const single = this.singleColumn();
    if (single) {
      return [
        {
          key: 'student',
          header: this.i18n.t('courses.grades.table.student'),
          sortable: true,
          width: '28%',
        },
        {
          key: 'final',
          header: this.i18n.t('courses.grades.table.final'),
          sortable: true,
          width: '18%',
        },
        {
          key: 'challengeScore',
          header: single.title,
          align: 'center',
          sortable: true,
          width: '24%',
        },
        {
          key: 'challengeStatus',
          header: this.i18n.t('courses.grades.table.status'),
          align: 'center',
          width: '30%',
        },
      ];
    }
    return [
      {
        key: 'student',
        header: this.i18n.t('courses.grades.table.student'),
        sortable: true,
        width: '26%',
      },
      {
        key: 'final',
        header: this.i18n.t('courses.grades.table.final'),
        sortable: true,
        width: '16%',
      },
      {
        key: 'practical',
        header: this.i18n.t('courses.grades.table.practical'),
        align: 'center',
        width: '26%',
      },
      {
        key: 'theoretical',
        header: this.i18n.t('courses.grades.table.theoretical'),
        align: 'center',
        width: '32%',
      },
    ];
  });

  /** Summaries indexed by student id and modality so templates read precomputed values. */
  private readonly summariesByStudent = computed<
    Map<string, Record<GradeContentType, ModalitySummary>>
  >(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const columns = this.columns();
    const map = new Map<string, Record<GradeContentType, ModalitySummary>>();
    for (const row of this.rows()) {
      const practical = this.summarizeModality(row, columns, 'PRACTICAL', locale, true);
      const theoretical = this.summarizeModality(
        row,
        columns,
        'THEORETICAL',
        locale,
        practical.pending === 0,
      );
      map.set(row.student.userId, {
        PRACTICAL: practical,
        THEORETICAL: theoretical,
      });
    }
    return map;
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    const locale = this.i18n.locale();
    const threshold = this.approvalThreshold();
    const summaries = this.summariesByStudent();
    const single = this.singleColumn();
    return this.rows().map(row => {
      const studentSummaries = summaries.get(row.student.userId);
      const hasPending =
        (studentSummaries?.PRACTICAL.pending ?? 0) + (studentSummaries?.THEORETICAL.pending ?? 0) >
        0;
      const scoreState =
        row.finalScore === null
          ? 'neutral'
          : row.status === 'APPROVED' || (row.status !== 'FAILED' && row.finalScore >= threshold)
            ? 'passed'
            : 'failed';

      let challengeScore: number | null = null;
      let challengeScoreLabel: string | null = null;
      let challengeScoreState: 'passed' | 'failed' | 'neutral' = 'neutral';
      let challengeStatusLabel = '';
      let challengeStatusTone: 'success' | 'danger' | 'gold' | 'neutral' = 'neutral';
      let showChallengeBadge = false;

      if (single) {
        const cell = row.cells.find(c => c.challengeId === single.challengeId) ?? row.cells[0];
        if (cell) {
          challengeScore = cell.score;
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
        id: row.student.userId,
        student: row.student.fullName,
        studentNumber: row.student.studentNumber,
        final: row.finalScore,
        finalLabel: formatGradeScore(row.finalScore, locale),
        scoreState,
        status: row.status,
        showStatusBadge: row.status === 'FAILED' && !hasPending,
        challengeScore,
        challengeScoreLabel,
        challengeScoreState,
        challengeStatusLabel,
        challengeStatusTone,
        showChallengeBadge,
      };
    });
  });

  protected modality(row: GenericTableRow, type: GradeContentType): ModalitySummary {
    const id = String(row['id']);
    return (
      this.summariesByStudent().get(id)?.[type] ?? {
        total: 0,
        passed: 0,
        pending: 0,
        state: 'notStarted',
        shortText: this.i18n.t('courses.grades.cellShort.notStarted'),
        pendingText: null,
        showPendingBadge: false,
        spoken: [this.i18n.t('courses.grades.table.noChallengesOfType')],
      }
    );
  }

  /** A row click or its detail action asks the page for the drawer; the table stays compact. */
  protected select(row: GenericTableRow): void {
    this.selectionChange.emit(String(row['id']));
  }

  private summarizeModality(
    row: GradebookRow,
    columns: GradebookColumn[],
    type: GradeContentType,
    locale: string,
    allowBadge: boolean,
  ): ModalitySummary {
    const matching = columns
      .map((column, index) => ({
        column,
        cell: row.cells[index],
        resolvedType: column.contentType ?? 'PRACTICAL',
      }))
      .filter(entry => entry.resolvedType === type && entry.cell !== undefined);

    const total = matching.length;
    if (total === 0) {
      return {
        total: 0,
        passed: 0,
        pending: 0,
        state: 'notStarted',
        shortText: this.i18n.t('courses.grades.cellShort.notStarted'),
        pendingText: null,
        showPendingBadge: false,
        spoken: [this.i18n.t('courses.grades.table.noChallengesOfType')],
      };
    }

    const passed = matching.filter(entry => entry.cell.state === 'passed').length;
    const pending = matching.filter(entry => entry.cell.state === 'pendingCorrection').length;
    const failed = matching.filter(entry => entry.cell.state === 'failed').length;
    const inProgress = matching.filter(entry => entry.cell.state === 'inProgress').length;

    let state: GradeCellState = 'notStarted';
    if (pending > 0) {
      state = 'pendingCorrection';
    } else if (passed === total) {
      state = 'passed';
    } else if (failed > 0 && passed === 0 && inProgress === 0) {
      state = 'failed';
    } else if (passed > 0 || inProgress > 0 || failed > 0) {
      state = 'inProgress';
    }

    const shortText =
      state === 'notStarted'
        ? this.i18n.t('courses.grades.cell.notStarted')
        : this.i18n.t('courses.grades.table.modalityCount', { passed, total });

    const pendingText =
      pending > 0 ? this.i18n.t('courses.grades.table.modalityPending', { count: pending }) : null;

    const spoken = matching.map(({ column, cell }) => {
      const challenge = column.title;
      const stateLabel = this.i18n.t('courses.grades.cell.' + cell.state);
      const score = formatGradeScore(cell.score, locale);
      return score !== null
        ? this.i18n.t('courses.grades.table.cellScoreLabel', {
            challenge,
            score,
            state: stateLabel,
          })
        : this.i18n.t('courses.grades.table.cellLabel', { challenge, state: stateLabel });
    });

    return {
      total,
      passed,
      pending,
      state,
      shortText,
      pendingText,
      showPendingBadge: allowBadge && pending > 0,
      spoken,
    };
  }
}
