import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { PAGE_SIZE } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { courseLabelOf, moneyOf } from '../../data-access/ai-consumption-format';
import { UserConsumption } from '../../data-access/ai-consumption.models';
import { UsersSort, toUsersSort } from '../../data-access/users-sort';

/** Prefix of the translation keys of the professors table. */
const KEYS = 'admin.aiConsumption.users.professors';

/**
 * Presentational table of the "Profesores" tab: one row per professor and course. It drops the
 * allocated and remaining columns of the students table on purpose: a professor never has an
 * allocation, so those columns only repeated "No aplica". Every data column has a sort arrow: the
 * table reports the column and direction, and the page sorts every professor row (not only the
 * page on screen) before handing it the page to draw, so the cheapest professors come first when
 * the admin asks for it. Each row carries its raw sort value and prints the formatted one. Each
 * row offers "Ver detalle",
 * named after the professor for screen readers, which the page answers with the detail drawer.
 * Professors and courses show their names, or an "unnamed" text: a UUID is never shown.
 */
@Component({
  selector: 'app-professors-table',
  standalone: true,
  imports: [GenericButton, GenericTable, GenericTableCell, TPipe],
  template: `
    <generic-table
      [columns]="columns()"
      [rows]="rows()"
      [searchable]="false"
      [manualSort]="true"
      [sortKey]="sortKey()"
      [sortDir]="sort()?.direction ?? 'asc'"
      [pageSize]="pageSize()"
      [caption]="'admin.aiConsumption.users.professors.caption' | t"
      rowKey="key"
      (sortChange)="onSortChange($event.key, $event.direction)"
    >
      <ng-template genericTableCell="professor" let-row>
        <span class="name" [class.unnamed]="row.unnamed">{{ row.professor }}</span>
      </ng-template>

      <ng-template genericTableCell="cost" let-row>
        <span class="amount">{{ row.costLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="calls" let-row>
        <span class="amount">{{ row.callsLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="tokens" let-row>
        <span class="amount">{{ row.tokensLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="detail" let-row>
        <generic-button
          variant="quiet"
          size="sm"
          [ariaLabel]="
            'admin.aiConsumption.users.professors.detailFor' | t: { name: row.professor }
          "
          (click)="onDetailClick(row.userId)"
        >
          {{ 'admin.aiConsumption.users.professors.detail' | t }}
        </generic-button>
      </ng-template>
    </generic-table>
  `,
  styleUrl: './professors-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessorsTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Rows of the page, already in the order the page sorted them. */
  readonly professors = input.required<UserConsumption[]>();

  readonly sort = input<UsersSort | null>(null);
  protected readonly sortKey = computed(() => {
    const key = this.sort()?.key;
    if (key === 'user') return 'professor';
    if (key === 'consumed') return 'cost';
    return key ?? '';
  });

  /** Rows per page; mirrors the query size, so the table never paginates on its own. */
  readonly pageSize = input<number>(PAGE_SIZE.dense);

  /** Resolved course names by id, when the caller has them. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Resolved user names by id, when the caller has them. */
  readonly userNames = input<ReadonlyMap<string, string>>(new Map());

  /** Emits the id of the professor whose detail the admin asked for. */
  readonly detailRequested = output<string>();

  /** The admin clicked a column header: the page sorts every professor row by it. */
  readonly sortChange = output<UsersSort>();

  /**
   * Asks for the detail of the professor of a row. The table hands the cell value with the loose
   * type of every cell, so it is checked here instead of silencing the template type check.
   *
   * @param userId id the row carries.
   */
  protected onDetailClick(userId: GenericTableRow[string]): void {
    if (typeof userId === 'string' && userId !== '') {
      this.detailRequested.emit(userId);
    }
  }

  /** Rows the generic table renders, with the labels already translated. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const numbers = { format: (n: number): string => this.regionalFormat.number(n) };
    const courseNames = this.courseNames();
    const userNames = this.userNames();
    const unnamedProfessor = this.t('unnamed');
    const unnamedCourse = this.i18n.t('admin.aiConsumption.users.courseUnnamed');
    return this.professors().map(row => ({
      key: `${row.userId}:${row.courseCohortId}`,
      userId: row.userId,
      professor: userNames.get(row.userId) ?? unnamedProfessor,
      unnamed: !userNames.has(row.userId),
      course: courseLabelOf(row.courseCohortId, courseNames, unnamedCourse),
      // The exact order is decided by the page with the decimal string; the number only lets the
      // table keep that order when it re-sorts the page it was given.
      cost: Number(row.consumedUsd) || 0,
      costLabel: moneyOf(row.consumedUsd, locale),
      calls: row.calls,
      callsLabel: numbers.format(row.calls),
      tokens: row.tokens,
      tokensLabel: numbers.format(row.tokens),
      detail: '',
    }));
  });

  /** Columns with their translated headers and a sort arrow (not on the action); numbers align right. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'professor', header: this.t('columns.professor'), sortable: true },
      { key: 'course', header: this.t('columns.course'), sortable: true },
      { key: 'cost', header: this.t('columns.cost'), align: 'right', sortable: true },
      { key: 'calls', header: this.t('columns.calls'), align: 'right', sortable: true },
      { key: 'tokens', header: this.t('columns.tokens'), align: 'right', sortable: true },
      { key: 'detail', header: this.t('columns.detail'), align: 'right' },
    ];
  });

  /** Reports the column and direction the admin picked on a header. */
  protected onSortChange(key: string, direction: string): void {
    const sort = toUsersSort(key, direction);
    if (sort) {
      this.sortChange.emit(sort);
    }
  }

  private t(key: string): string {
    return this.i18n.t(`${KEYS}.${key}`);
  }
}
