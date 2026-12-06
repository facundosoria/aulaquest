import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { RetestCandidate } from '../../data-access/challenge-retest.models';
import { RetestAttempt, RetestStudent } from '../../data-access/challenge-retest.view';

/**
 * The submitted attempts of a challenge and whether each can be graded again.
 *
 * Presentational: it shows the attempts with the name and legajo of their student and which attempt of that
 * student it is, and reports which ones the professor chooses. The name of the student is the label of its
 * checkbox, so every control has an accessible name without repeating text in the row. An attempt that cannot
 * run says why in its own row, in words that tell the professor what to do.
 */
@Component({
  selector: 'tpi-retest-candidates',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericTable, GenericTableCell, GenericBadge, TPipe],
  styleUrl: './retest-candidates.component.css',
  template: `
    <generic-table
      [columns]="columns()"
      [rows]="rows()"
      rowKey="id"
      [(pageSize)]="pageSize"
      [pageSizeOptions]="pageSizeOptions"
      allowCustomPageSize
      [caption]="'challengeRetest.candidates.caption' | t"
      [emptyMessage]="'challengeRetest.candidates.empty' | t"
      [selectable]="true"
      [selectedRowKeys]="selectedKeys()"
      [selectionDisabled]="selectionDisabled"
      [selectAllLabel]="'challengeRetest.candidates.selectAll' | t"
      [selectRowLabel]="rowSelectionLabel"
      [selectionAnnouncementLabel]="selectionAnnouncement"
      (selectionChange)="onSelectionChange($event)"
    >
      <ng-template genericTableCell="student" let-row>
        <span>{{ row['student'] }}</span>
        @if (row['studentNumber']) {
          <span class="retest-candidates-meta">
            {{ 'challengeRetest.candidates.studentNumber' | t: { number: row['studentNumber'] } }}
          </span>
        }
      </ng-template>
      <ng-template genericTableCell="attempt" let-row>
        @if (row['attempt']) {
          <span>{{ row['attempt'] }}</span>
        }
        @if (row['submitted']) {
          <span class="retest-candidates-meta">{{ row['submitted'] }}</span>
        }
        @if (row['countsForGrade']) {
          <generic-badge tone="primary">
            {{ 'challengeRetest.attempt.countsForGrade' | t }}
          </generic-badge>
        }
      </ng-template>
      <ng-template genericTableCell="tests" let-row>
        <generic-badge [tone]="row['outdated'] ? 'gold' : 'success'">
          {{
            (row['outdated']
              ? 'challengeRetest.candidates.outdated'
              : 'challengeRetest.candidates.current'
            ) | t
          }}
        </generic-badge>
      </ng-template>
      <ng-template genericTableCell="rubric" let-row>
        <generic-badge [tone]="row['rubricOutdated'] ? 'gold' : 'success'">
          {{
            (row['rubricOutdated']
              ? 'challengeRetest.candidates.outdated'
              : 'challengeRetest.candidates.current'
            ) | t
          }}
        </generic-badge>
      </ng-template>
      <ng-template genericTableCell="status" let-row>
        @if (row['eligible']) {
          {{ 'challengeRetest.candidates.eligible' | t }}
        } @else {
          {{ 'challengeRetest.skipReason.' + row['skip'] | t }}
        }
      </ng-template>
    </generic-table>
  `,
})
export class RetestCandidatesComponent {
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The submitted attempts of the challenge. */
  readonly candidates = input.required<readonly RetestCandidate[]>();

  /** Name and legajo of each attempt, by attempt identifier. */
  readonly students = input<ReadonlyMap<string, RetestStudent>>(new Map());

  /** Which attempt of its student each row is, by attempt identifier. */
  readonly attempts = input<ReadonlyMap<string, RetestAttempt>>(new Map());

  /** The attempts the professor chose. */
  readonly selectedIds = input.required<ReadonlySet<string>>();

  /** Reports the choice every time the professor changes it. */
  readonly selectionChange = output<ReadonlySet<string>>();

  /** The columns of the table, with their translated headers. */
  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'student',
      header: this.i18n.t('challengeRetest.candidates.column.student'),
      sortable: true,
    },
    { key: 'attempt', header: this.i18n.t('challengeRetest.candidates.column.attempt') },
    {
      key: 'grade',
      header: this.i18n.t('challengeRetest.candidates.column.grade'),
      align: 'right',
    },
    { key: 'tests', header: this.i18n.t('challengeRetest.candidates.column.tests') },
    {
      key: 'rubric',
      header: this.i18n.t('challengeRetest.candidates.column.rubric'),
      priority: 'secondary',
    },
    { key: 'status', header: this.i18n.t('challengeRetest.candidates.column.status') },
  ]);

  /** One row per attempt: plain values only, the cells that need markup are templates. */
  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.candidates().map(candidate => {
      const student = this.students().get(candidate.attemptId);
      const attempt = this.attempts().get(candidate.attemptId);
      return {
        id: candidate.attemptId,
        student: student?.name ?? this.i18n.t('challengeRetest.candidates.unknownStudent'),
        studentNumber: student?.studentNumber ?? null,
        attempt: this.attemptText(attempt),
        submitted: attempt?.submittedAt
          ? this.i18n.t('challengeRetest.attempt.submitted', {
              date: this.format.date(attempt.submittedAt),
            })
          : null,
        countsForGrade: attempt?.countsForGrade === true,
        grade:
          candidate.currentQuality == null
            ? this.i18n.t('challengeRetest.candidates.noGrade')
            : candidate.currentQuality.toFixed(2),
        outdated: candidate.outdated,
        rubricOutdated: candidate.rubricOutdated,
        eligible: candidate.eligible,
        skip: candidate.skipReason,
      };
    }),
  );

  /** Keys of the chosen attempts, in the shape the table's selection model expects. */
  protected readonly selectedKeys = computed<string[]>(() => [...this.selectedIds()]);

  /** Rejects an attempt the backend cannot grade again, which has no selection checkbox available. */
  protected readonly selectionDisabled = (row: GenericTableRow): boolean =>
    row['eligible'] !== true;

  /**
   * Accessible name of each row's selection checkbox: the student and, when known, the attempt, so two attempts
   * of the same student never share a name.
   * @param row the table row
   * @returns the translated name of the checkbox
   */
  protected readonly rowSelectionLabel = (row: GenericTableRow): string => {
    const student = row['student'] + '';
    const attempt = row['attempt'] + '';
    this.i18n.lang();
    return attempt
      ? this.i18n.t('challengeRetest.candidates.selectRowAttempt', { student, attempt })
      : this.i18n.t('challengeRetest.candidates.selectRow', { student });
  };

  /**
   * Polite announcement of the selection count the table renders in its own live region.
   * @param count how many visible rows are chosen
   * @returns the translated count
   */
  protected readonly selectionAnnouncement = (count: number): string => {
    this.i18n.lang();
    return count === 1
      ? this.i18n.t('challengeRetest.candidates.selectedCountOne')
      : this.i18n.t('challengeRetest.candidates.selectedCount', { count });
  };

  /**
   * Reports the table's selection upward.
   * @param keys the attempt identifiers that are chosen now
   */
  protected onSelectionChange(keys: readonly string[]): void {
    this.selectionChange.emit(new Set(keys));
  }

  /**
   * Names the attempt inside its student's submissions, or nothing when the backend did not send its ordinal.
   * @param attempt the attempt label, when the directory knows it
   * @returns "Intento 2 de 2", "Intento 2" or an empty text
   */
  private attemptText(attempt: RetestAttempt | undefined): string {
    const ordinal = attempt?.ordinal ?? null;
    if (ordinal === null) {
      return '';
    }
    const total = attempt?.total ?? null;
    return total === null
      ? this.i18n.t('challengeRetest.attempt.ordinal', { ordinal })
      : this.i18n.t('challengeRetest.attempt.ordinalOf', { ordinal, total });
  }
}
