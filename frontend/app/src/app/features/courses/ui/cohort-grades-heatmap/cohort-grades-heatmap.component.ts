import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButtonStyle,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { GradebookColumn, GradebookRow } from '../../data-access/cohort-grades.models';
import { formatGradeScore } from '../../data-access/cohort-grades.view';

/** Key of the column of challenge number `index`; challenge ids are not safe as object keys. */
const challengeKey = (index: number): string => `challenge${index}`;

/**
 * Compact student-by-challenge grades for the cohort summary: the first students of the roster and
 * one column per challenge. Each cell is text: the score followed by its state, or only the state
 * when there is no score, so color is never the only signal and a screen reader reads the same.
 * The whole list lives in the gradebook, which the page links to.
 *
 * TODO(ui-kit): this is a table of text, not yet a heatmap. `generic-table` only templates cells by
 * a fixed column key and the challenge columns are dynamic, so a grade badge per cell needs a
 * heatmap or a default cell template in the kit.
 */
@Component({
  selector: 'app-cohort-grades-heatmap',
  imports: [GenericButtonStyle, GenericTable, RouterLink, TPipe],
  templateUrl: './cohort-grades-heatmap.component.html',
  styleUrl: './cohort-grades-heatmap.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGradesHeatmapComponent {
  private readonly i18n = inject(I18nPort);

  /** Challenge columns, in roadmap order. */
  readonly columns = input.required<GradebookColumn[]>();
  /** The first page of the roster: the only students that are read and drawn. */
  readonly rows = input.required<GradebookRow[]>();
  /** Students of the whole roster, which the rows are the first ones of. */
  readonly total = input.required<number>();
  /** Where the whole gradebook is; without it no link is offered. */
  readonly gradesLink = input<readonly string[] | null>(null);

  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'student',
        header: this.i18n.t('courses.grades.table.student'),
        sticky: 'start',
        minWidth: '10rem',
      },
      ...this.columns().map((column, index) => ({
        key: challengeKey(index),
        header: column.title,
        minWidth: '8rem',
      })),
    ];
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const columns = this.columns();
    return this.rows().map(row => {
      const byChallenge = new Map(row.cells.map(cell => [cell.challengeId, cell]));
      const cells = columns.map((column, index) => {
        const cell = byChallenge.get(column.challengeId);
        const state = this.i18n.t(`courses.grades.cell.${cell?.state ?? 'notStarted'}`);
        const score = formatGradeScore(cell?.score ?? null, locale);
        return [challengeKey(index), score === null ? state : `${score} · ${state}`] as const;
      });
      return {
        id: row.student.userId,
        student: row.student.fullName,
        ...Object.fromEntries(cells),
      };
    });
  });

  protected readonly cut = computed<boolean>(() => this.total() > this.rows().length);
  protected readonly shown = computed<number>(() => this.rows().length);
  protected readonly pageSize = computed<number>(() => Math.max(this.rows().length, 1));
}
