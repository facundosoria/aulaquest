import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericProgress,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { GroupComparisonRow } from '../../data-access/group-progress/group-progress-summary';

/**
 * Presentational component displaying a comparison table across all groups/commissions
 * of a course cohort (HU-45, T-45.10).
 */
@Component({
  selector: 'app-group-comparison-table',
  imports: [GenericButton, GenericProgress, GenericTable, GenericTableCell, TPipe],
  template: `
    <section class="group-comparison" aria-labelledby="comparison-title">
      <div class="comparison-head">
        <h2 id="comparison-title" class="title">{{ 'groupProgress.comparison.title' | t }}</h2>
        <p class="xp-note">{{ 'groupProgress.comparison.xpNote' | t }}</p>
      </div>

      <div class="table-region">
        <generic-table
          [caption]="'groupProgress.comparison.tableLabel' | t"
          [columns]="columns()"
          [rows]="rows()"
          [searchable]="false"
          [pageSize]="rows().length"
        >
          <ng-template genericTableCell="group" let-row>
            @let item = summaryOf(row);
            <span class="group-name">{{ item.group.name }}</span>
          </ng-template>

          <ng-template genericTableCell="students" let-row>
            @let item = summaryOf(row);
            @if (item.error) {
              <span class="muted">—</span>
            } @else {
              <span class="number">{{ item.totalStudents ?? 0 }}</span>
            }
          </ng-template>

          <ng-template genericTableCell="progress" let-row>
            @let item = summaryOf(row);
            @if (item.error) {
              <span role="status" class="error-msg">
                {{ 'groupProgress.comparison.rowError' | t }}
              </span>
              <generic-button
                variant="ghost"
                size="sm"
                [disabled]="retrying()"
                (click)="retryRequested.emit()"
                [ariaLabel]="'groupProgress.comparison.retryGroup' | t: { group: item.group.name }"
              >
                {{ 'groupProgress.retry' | t }}
              </generic-button>
            } @else {
              <generic-progress
                size="sm"
                [value]="item.averageProgress ?? 0"
                [max]="100"
                [label]="
                  'groupProgress.comparison.progressLabel'
                    | t: { percent: item.averageProgress ?? 0 }
                "
              />
            }
          </ng-template>

          <ng-template genericTableCell="averageXp" let-row>
            @let item = summaryOf(row);
            @if (item.error) {
              <span class="muted">—</span>
            } @else {
              <span class="number">{{ item.averageXp ?? 0 }}</span>
            }
          </ng-template>

          <ng-template genericTableCell="withoutProgress" let-row>
            @let item = summaryOf(row);
            @if (item.error) {
              <span class="muted">—</span>
            } @else {
              <span class="number">{{ item.studentsWithoutProgress ?? 0 }}</span>
            }
          </ng-template>

          <!-- ui-review: a visible button per row keeps the only action one tab stop away; a ⋮ menu would hide it. -->
          <ng-template genericTableCell="actions" let-row>
            @let item = summaryOf(row);
            <generic-button
              variant="secondary"
              size="sm"
              [attr.aria-label]="
                'groupProgress.comparison.selectGroup' | t: { group: item.group.name }
              "
              (click)="groupSelected.emit(item.group.id)"
            >
              {{ 'groupProgress.comparison.viewDetail' | t }}
            </generic-button>
          </ng-template>
        </generic-table>
      </div>
    </section>
  `,
  styleUrl: './group-comparison-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GroupComparisonTableComponent {
  readonly retrying = input(false);
  readonly retryRequested = output<void>();
  private readonly i18n = inject(I18nPort);

  /** Summaries to display in the comparison table. */
  readonly summaries = input.required<readonly GroupComparisonRow[]>();

  /** Emitted when the user selects a group row for detailed inspection. */
  readonly groupSelected = output<string>();

  private readonly summaryById = computed(
    () => new Map(this.summaries().map(s => [s.group.id, s])),
  );

  protected summaryOf(row: GenericTableRow): GroupComparisonRow {
    return this.summaryById().get(String(row['id']))!;
  }

  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.summaries().map(s => ({
      id: s.group.id,
      group: s.group.name,
      totalStudents: s.totalStudents ?? null,
      averageProgress: s.averageProgress ?? null,
      averageXp: s.averageXp ?? null,
      studentsWithoutProgress: s.studentsWithoutProgress ?? null,
      error: s.error ?? false,
    })),
  );

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'group', header: this.i18n.t('groupProgress.comparison.columns.group') },
      {
        key: 'students',
        header: this.i18n.t('groupProgress.comparison.columns.students'),
        align: 'right',
      },
      { key: 'progress', header: this.i18n.t('groupProgress.comparison.columns.averageProgress') },
      {
        key: 'averageXp',
        header: this.i18n.t('groupProgress.comparison.columns.averageXp'),
        align: 'right',
      },
      {
        key: 'withoutProgress',
        header: this.i18n.t('groupProgress.comparison.columns.withoutProgress'),
        align: 'right',
      },
      {
        key: 'actions',
        header: this.i18n.t('groupProgress.comparison.columns.actions'),
        align: 'center',
      },
    ];
  });
}
