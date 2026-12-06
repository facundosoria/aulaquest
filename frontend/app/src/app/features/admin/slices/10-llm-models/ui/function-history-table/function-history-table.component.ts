import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericPagination,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { AppDateTimePipe } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import {
  SearchableSelectComponent,
  type SearchableSelectOption,
} from '../../../../../../shared/ui/searchable-select/searchable-select.component';
import type {
  FunctionHistoryRow,
  FunctionHistoryScope,
} from '../../data-access/function-history-rows';

const MAX_SKELETON_LINES = 10;

const SCOPE_LABEL_KEY: Record<FunctionHistoryScope, string> = {
  general: 'admin.llm.functionPage.sourceGeneral',
  course: 'admin.llm.functionPage.course',
};

/**
 * Presentational table of policy changes for an AI function, with course scope filtering,
 * client-side pagination, and loading, empty, and error states.
 */
@Component({
  selector: 'app-function-history-table',
  imports: [
    AnnouncePaginationDirective,
    AppDateTimePipe,
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    SearchableSelectComponent,
    TPipe,
  ],
  templateUrl: './function-history-table.component.html',
  styleUrl: './function-history-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FunctionHistoryTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly results = viewChild<ElementRef<HTMLElement>>('results');

  /** All history rows for the current scope selection; sliced per page internally. */
  readonly rows = input<readonly FunctionHistoryRow[]>([]);

  /** Course filter options; empty `courseId` (`''`) represents the organization scope. */
  readonly courseOptions = input<readonly SearchableSelectOption[]>([]);

  /** Active course filter (`''` for organization scope). */
  readonly courseId = input<string>('');

  /** Whether history data is currently loading. */
  readonly loading = input<boolean>(false);

  /** Whether loading failed. */
  readonly error = input<boolean>(false);

  /** Optional empty-state description; uses the default empty history message when blank. */
  readonly emptyDescription = input<string>('');

  /** Optional informational notice shown above the table when non-empty. */
  readonly notice = input<string>('');

  /** Initial number of rows shown per page; the user can change it with the page-size picker. */
  readonly pageSize = input<number>(PAGE_SIZE.list);

  /** Page-size choices offered by the pager. */
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** Active page size: follows the `pageSize` input and is overridden by the picker. */
  readonly size = linkedSignal<number>(() => this.pageSize());

  /** Emits the selected course identifier (`''` for organization) when the filter changes. */
  readonly courseIdChange = output<string>();

  /** Emits when the user activates a retry control. */
  readonly retry = output<void>();

  /** Zero-based active page; resets to `0` whenever the row count, course filter, or page size change. */
  readonly page = linkedSignal<unknown, number>({
    source: computed(
      () => ({
        rowCount: this.rows().length,
        courseId: this.courseId(),
        pageSize: this.size(),
      }),
      {
        equal: (a, b) =>
          a.rowCount === b.rowCount && a.courseId === b.courseId && a.pageSize === b.pageSize,
      },
    ),
    computation: () => 0,
  });

  protected readonly effectivePageSize = computed<number>(() => Math.max(1, this.size()));

  protected readonly noticeText = computed<string>(() => this.notice().trim());

  protected readonly skeletonLines = computed<number>(() =>
    Math.min(MAX_SKELETON_LINES, this.effectivePageSize()),
  );

  protected readonly selectOptions = computed<SearchableSelectOption[]>(() => [
    ...this.courseOptions(),
  ]);

  protected readonly tableTitle = computed<string>(() => {
    this.i18n.lang();
    const id = this.courseId();
    const course = id ? this.courseOptions().find(option => option.value === id)?.label : '';
    return course
      ? this.i18n.t('admin.llm.functionPage.historyTable.titleCourse', { course })
      : this.i18n.t('admin.llm.functionPage.historyAllCourses');
  });

  protected readonly pagedRows = computed<readonly FunctionHistoryRow[]>(() => {
    const size = this.effectivePageSize();
    const totalPages = Math.max(1, Math.ceil(this.rows().length / size));
    const current = Math.min(this.page(), totalPages - 1);
    const start = current * size;
    return this.rows().slice(start, start + size);
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'date',
        header: this.i18n.t('admin.llm.functionPage.historyTable.columns.date'),
        priority: 'primary',
      },
      {
        key: 'change',
        header: this.i18n.t('admin.llm.functionPage.historyTable.columns.change'),
        priority: 'primary',
      },
      {
        key: 'detail',
        header: this.i18n.t('admin.llm.functionPage.historyTable.columns.detail'),
        priority: 'primary',
      },
      {
        key: 'scope',
        header: this.i18n.t('admin.llm.functionPage.historyTable.columns.scope'),
        priority: 'secondary',
      },
      {
        key: 'author',
        header: this.i18n.t('admin.llm.functionPage.historyTable.columns.author'),
        priority: 'secondary',
      },
    ];
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.pagedRows().map(row => ({
      id: row.id,
      date: row.changedAt,
      effectiveAt: row.effectiveAt,
      change: row.change,
      detail: row.detail,
      reason: row.reason,
      scope: this.i18n.t(SCOPE_LABEL_KEY[row.scope]),
      author: row.author,
    }));
  });

  protected onCourseChange(value: string): void {
    this.courseIdChange.emit(value);
  }

  protected onPageSizeChange(size: number): void {
    this.size.set(size);
    this.page.set(0);
  }

  protected goToPage(nextPage: number): void {
    this.page.set(nextPage);
    this.results()?.nativeElement.focus();
  }

  protected asIso(value: unknown): string | null {
    return typeof value === 'string' && value.length > 0 ? value : null;
  }
}
