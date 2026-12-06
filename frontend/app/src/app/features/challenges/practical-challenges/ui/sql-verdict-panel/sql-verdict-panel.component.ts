import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericGradeBadge,
  GenericStatusIcon,
  GenericTitle,
  type GenericStatusTone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { InlineItemResult } from '../../data-access/inline-attempt.models';
import { SqlFeedbackTable, SqlVerdict } from '../../data-access/sql-attempt.models';
import { describeSqlFeedback } from '../../data-access/sql-feedback-text';
import { SqlRowMark, diffSqlResults } from '../../data-access/sql-result-diff';
import { SqlResultTableComponent } from '../sql-result-table/sql-result-table.component';

/** Id of the dataset the student can see; the other ones are hidden. */
const VISIBLE_DATASET = 'visible';

/** A dataset of the result, ready to show. */
interface DatasetVerdict {
  readonly id: string;
  readonly visible: boolean;
  /** Position among the hidden datasets, from 1; 0 for the visible one. */
  readonly hiddenNumber: number;
  readonly verdict: SqlVerdict;
  /** Server message of the verdict; only shown when the service gave no reason. */
  readonly message: string | null;
  readonly explanation: string;
  readonly hasReason: boolean;
  readonly expected: SqlFeedbackTable | null;
  readonly actual: SqlFeedbackTable | null;
  /** False when the two results cannot be compared row by row (one was cut). */
  readonly comparable: boolean;
  readonly expectedMarks: readonly SqlRowMark[] | null;
  readonly actualMarks: readonly SqlRowMark[] | null;
}

/** Marks of the rows of both results, none when there is nothing to compare or one is cut. */
const marksOf = (
  expected: SqlFeedbackTable | null,
  actual: SqlFeedbackTable | null,
): Pick<DatasetVerdict, 'comparable' | 'expectedMarks' | 'actualMarks'> => {
  if (!expected || !actual) return { comparable: true, expectedMarks: null, actualMarks: null };
  const diff = diffSqlResults(expected, actual);
  return diff.comparable
    ? { comparable: true, expectedMarks: diff.expected, actualMarks: diff.actual }
    : { comparable: false, expectedMarks: null, actualMarks: null };
};

const TONE_OF_VERDICT: Record<SqlVerdict, GenericStatusTone> = {
  MATCH: 'success',
  DIFFERS: 'danger',
  ERROR: 'warning',
};

/**
 * Grade and verdict of each dataset of a submitted SQL attempt. The visible
 * dataset shows the expected and the obtained result side by side, with the
 * rows that differ named in words; the hidden ones show only the verdict, with
 * no data, because the server sends none. The component only presents what the
 * result holds.
 */
@Component({
  selector: 'app-sql-verdict-panel',
  imports: [
    GenericBadge,
    GenericGradeBadge,
    GenericStatusIcon,
    GenericTitle,
    SqlResultTableComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="verdicts" aria-labelledby="sql-verdicts-title">
      <generic-title id="sql-verdicts-title" [level]="2" tabindex="-1">
        {{ 'sqlAttempt.result.title' | t }}
      </generic-title>
      @if (quality() !== null) {
        <p class="grade">
          <generic-grade-badge [score]="quality() ?? 0" />
          <span>{{ 'sqlAttempt.result.quality' | t: { quality: quality() ?? 0 } }}</span>
        </p>
      }
      <ul class="datasets">
        @for (dataset of datasets(); track dataset.id) {
          <li class="dataset">
            <div class="dataset-head">
              <generic-status-icon [tone]="toneOf(dataset.verdict)" [size]="20" />
              <generic-title [level]="3">
                {{
                  dataset.visible
                    ? ('sqlAttempt.result.visibleDataset' | t)
                    : ('sqlAttempt.result.hiddenDataset' | t: { n: dataset.hiddenNumber })
                }}
              </generic-title>
              <generic-badge [tone]="badgeToneOf(dataset.verdict)" size="sm">
                {{ 'sqlAttempt.result.verdict.' + dataset.verdict | t }}
              </generic-badge>
            </div>
            <p class="explanation">{{ dataset.explanation }}</p>
            @if (dataset.visible && dataset.message && !dataset.hasReason) {
              <p class="hint">
                {{ 'sqlAttempt.result.serverMessage' | t }}
                <q>{{ dataset.message }}</q>
              </p>
            }
            @if (dataset.expected && dataset.actual) {
              @if (!dataset.comparable) {
                <p class="hint">{{ 'sqlAttempt.result.notComparable' | t }}</p>
              }
              <div class="side-by-side">
                <section class="side" aria-labelledby="sql-expected-title">
                  <generic-title id="sql-expected-title" [level]="3">
                    {{ 'sqlAttempt.result.expected' | t }}
                  </generic-title>
                  <p class="hint">
                    {{ 'sqlAttempt.result.rowCount' | t: { count: dataset.expected.totalRows } }}
                  </p>
                  <app-sql-result-table
                    [columns]="dataset.expected.columns"
                    [rows]="dataset.expected.rows"
                    [marks]="dataset.expectedMarks"
                    [caption]="'sqlAttempt.result.expectedCaption' | t"
                    [emptyText]="'sqlAttempt.table.noRows' | t"
                  />
                </section>
                <section class="side" aria-labelledby="sql-actual-title">
                  <generic-title id="sql-actual-title" [level]="3">
                    {{ 'sqlAttempt.result.actual' | t }}
                  </generic-title>
                  <p class="hint">
                    {{ 'sqlAttempt.result.rowCount' | t: { count: dataset.actual.totalRows } }}
                  </p>
                  <app-sql-result-table
                    [columns]="dataset.actual.columns"
                    [rows]="dataset.actual.rows"
                    [marks]="dataset.actualMarks"
                    [caption]="'sqlAttempt.result.actualCaption' | t"
                    [emptyText]="'sqlAttempt.table.noRows' | t"
                  />
                </section>
              </div>
            }
          </li>
        }
      </ul>
    </section>
  `,
  styleUrl: './sql-verdict-panel.component.css',
})
export class SqlVerdictPanelComponent {
  /** One item per dataset, as the result holds them. */
  readonly items = input.required<readonly InlineItemResult[]>();

  /** Grade from 0 to 100, null while there is none. */
  readonly quality = input<number | null>(null);

  private readonly i18n = inject(I18nPort);

  protected readonly datasets = computed<DatasetVerdict[]>(() => {
    this.i18n.lang();
    let hidden = 0;
    return this.items().map(item => {
      const feedback = item.feedback;
      const visible = item.itemId === VISIBLE_DATASET || !!feedback?.expected;
      const expected = feedback?.expected ?? null;
      const actual = feedback?.actual ?? null;
      const verdict = feedback?.verdict ?? (item.correct ? 'MATCH' : 'DIFFERS');
      const reasoned = feedback
        ? describeSqlFeedback(feedback, visible, (key, params) => this.i18n.t(key, params))
        : null;
      return {
        id: item.itemId,
        visible,
        hiddenNumber: visible ? 0 : ++hidden,
        verdict,
        message: feedback?.message ?? null,
        hasReason: reasoned !== null,
        explanation:
          reasoned ??
          this.i18n.t(`sqlAttempt.result.explain.${visible ? 'visible' : 'hidden'}.${verdict}`),
        expected,
        actual,
        ...marksOf(expected, actual),
      };
    });
  });

  protected toneOf(verdict: SqlVerdict): GenericStatusTone {
    return TONE_OF_VERDICT[verdict];
  }

  protected badgeToneOf(verdict: SqlVerdict): 'success' | 'danger' | 'gold' {
    return verdict === 'MATCH' ? 'success' : verdict === 'DIFFERS' ? 'danger' : 'gold';
  }
}
