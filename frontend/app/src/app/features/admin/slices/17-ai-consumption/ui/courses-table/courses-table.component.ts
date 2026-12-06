import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { PAGE_SIZE } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { courseLabelOf, moneyOf } from '../../data-access/ai-consumption-format';
import { CourseConsumption } from '../../data-access/courses-consumption';
import { DecimalUsd } from '../../data-access/decimal-usd';
import { UsersSort, toUsersSort } from '../../data-access/users-sort';

/** Prefix of the translation keys of every visible column. */
const COLUMN_KEYS = 'admin.aiConsumption.users.columns';

/** What an amount that could not be read shows: a made-up zero would read as exact. */
const UNREADABLE_AMOUNT = '—';

/**
 * Presentational table of the "Cursos" tab: one row per course with what its students consumed
 * together, never a row per student. Every column has a sort arrow; the table reports the column
 * and direction and the page sorts every course (not only the page) before handing it the page to
 * draw. Each row carries its raw value for that sort and prints the formatted one in its cell.
 * Amounts print from exact strings, so no decimal is lost. Courses show the name the caller
 * resolved, or an "unnamed" text: a UUID is never shown.
 */
@Component({
  selector: 'app-courses-table',
  standalone: true,
  imports: [GenericTable, GenericTableCell, RouterLink, TPipe],
  template: `
    <generic-table
      class="courses-table"
      [columns]="columns()"
      [rows]="rows()"
      [searchable]="false"
      [manualSort]="true"
      [sortKey]="sortKey()"
      [sortDir]="sort()?.direction ?? 'asc'"
      [pageSize]="pageSize()"
      [caption]="'admin.aiConsumption.users.coursesCaption' | t"
      rowKey="key"
      (sortChange)="onSortChange($event.key, $event.direction)"
      (rowClick)="open($event)"
    >
      <ng-template genericTableCell="course" let-row>
        <a
          class="course-name"
          [class.unnamed]="row.unnamed"
          [routerLink]="['/admin/ai-consumption/users/course', row.key]"
        >
          {{ row.course }}
        </a>
      </ng-template>

      <ng-template genericTableCell="allocated" let-row>
        <span class="amount">{{ row.allocatedLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="consumed" let-row>
        <span class="amount">{{ row.consumedLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="remaining" let-row>
        <span class="amount">{{ row.remainingLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="calls" let-row>
        <span class="amount">{{ row.callsLabel }}</span>
      </ng-template>

      <ng-template genericTableCell="tokens" let-row>
        <span class="amount">{{ row.tokensLabel }}</span>
      </ng-template>
    </generic-table>
    <!-- The remaining column subtracts physical cost from allocations: say it is not a balance. -->
    <p class="note">{{ 'admin.aiConsumption.users.coursesNote' | t }}</p>
  `,
  styleUrl: './courses-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CoursesTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Courses of the page, already in the order the page sorted them. */
  readonly courses = input.required<CourseConsumption[]>();

  readonly sort = input<UsersSort | null>(null);
  protected readonly sortKey = computed(() => {
    const key = this.sort()?.key;
    return key ?? '';
  });

  /** Rows per page; the page passes exactly one page, so the table never pages on its own. */
  readonly pageSize = input<number>(PAGE_SIZE.dense);

  /** Resolved course names by id, when the caller has them. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** The admin clicked a column header: the page sorts every course by it. */
  readonly sortChange = output<UsersSort>();

  /** Rows the generic table renders: sort values plus the labels already translated. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const numbers = { format: (n: number): string => this.regionalFormat.number(n) };
    const courseNames = this.courseNames();
    const unnamedCourse = this.i18n.t('admin.aiConsumption.users.courseUnnamed');
    return this.courses().map(course => ({
      key: course.courseCohortId,
      course: courseLabelOf(course.courseCohortId, courseNames, unnamedCourse),
      unnamed: !courseNames.has(course.courseCohortId),
      // The exact order is decided by the page with the decimal strings; the number only lets the
      // table keep that order when it re-sorts the page it was given.
      allocated:
        course.allocatedUsd === null ? Number.POSITIVE_INFINITY : Number(course.allocatedUsd) || 0,
      allocatedLabel: moneyCell(course.allocatedUsd, locale),
      consumed:
        course.consumedUsd === null ? Number.POSITIVE_INFINITY : Number(course.consumedUsd) || 0,
      consumedLabel: moneyCell(course.consumedUsd, locale),
      remaining:
        course.remainingUsd === null ? Number.POSITIVE_INFINITY : Number(course.remainingUsd) || 0,
      remainingLabel: moneyCell(course.remainingUsd, locale),
      calls: course.calls,
      callsLabel: numbers.format(course.calls),
      tokens: course.tokens,
      tokensLabel: numbers.format(course.tokens),
    }));
  });

  /** Each column with its translated header and a sort arrow; amount columns align right. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'course', header: this.t('course'), sortable: true },
      { key: 'allocated', header: this.t('allocated'), align: 'right', sortable: true },
      { key: 'consumed', header: this.t('consumed'), align: 'right', sortable: true },
      { key: 'remaining', header: this.t('remaining'), align: 'right', sortable: true },
      { key: 'calls', header: this.t('calls'), align: 'right', sortable: true },
      { key: 'tokens', header: this.t('tokens'), align: 'right', sortable: true },
    ];
  });

  /** The whole row opens the course; the link stays for keyboard and screen readers. */
  protected open(row: GenericTableRow): void {
    void this.router.navigate(['/admin/ai-consumption/users/course', row['key']]);
  }

  /** Reports the column and direction the admin picked on a header. */
  protected onSortChange(key: string, direction: string): void {
    const sort = toUsersSort(key, direction);
    if (sort) {
      this.sortChange.emit(sort);
    }
  }

  /** Header of a column of the courses table. */
  private t(
    column: 'course' | 'allocated' | 'consumed' | 'remaining' | 'calls' | 'tokens',
  ): string {
    return this.i18n.t(`${COLUMN_KEYS}.${column}`);
  }
}

/** Amount to print; a sum that could not be read shows a dash, never a made-up zero. */
function moneyCell(amount: DecimalUsd | null, locale: string): string {
  return amount === null ? UNREADABLE_AMOUNT : moneyOf(amount, locale);
}
