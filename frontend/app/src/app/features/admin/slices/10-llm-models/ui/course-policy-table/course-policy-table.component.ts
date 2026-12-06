import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericDropdown,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericTable,
  GenericTableCell,
  type GenericMenuItem,
  type GenericSelectOption,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';

import {
  COURSE_POLICY_FILTERS,
  type CoursePolicyBulkAction,
  type CoursePolicyFilter,
  type CoursePolicyRow,
  type CoursePolicyRowActionEvent,
} from './course-policy-table.models';

/**
 * Presentational table for course-level LLM policy overrides: search and filter toolbar,
 * bulk selection actions, course policy table with per-row action menus, empty state, and
 * pagination. Emits all user interactions upward and holds no domain services or HTTP state.
 */
@Component({
  selector: 'app-course-policy-table',
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericButton,
    GenericDropdown,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './course-policy-table.component.html',
  styleUrl: './course-policy-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CoursePolicyTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Rows for the current page, already filtered and sliced by the host. */
  readonly rows = input.required<readonly CoursePolicyRow[]>();
  /** Total matching rows across all pages after filter and search. */
  readonly total = input.required<number>();
  /** Zero-based current page index. */
  readonly page = input(0);
  /** Number of rows shown per page. */
  readonly pageSize = input<number>(PAGE_SIZE.list);
  /** Choices offered in the pagination page-size selector. */
  readonly pageSizeOptions = input<readonly number[]>(PAGE_SIZE_OPTIONS.list);
  /** Currently selected course IDs across pages. */
  readonly selected = input<readonly string[]>([]);
  /** Current search query string. */
  readonly query = input('');
  /** Active course filter value. */
  readonly filter = input<CoursePolicyFilter>('all');
  /** Total course counts per filter option. */
  readonly counts = input<Record<CoursePolicyFilter, number>>({ all: 0, own: 0, general: 0 });
  /** Number of currently selected courses that already have a custom policy. */
  readonly customizedSelectedCount = input(0);
  /** Translated empty-state heading shown when `total` is zero. */
  readonly emptyTitle = input('');
  /** Translated empty-state supporting text shown when `total` is zero. */
  readonly emptyDescription = input('');
  /** Translated label for the empty-state ghost action button. */
  readonly emptyActionLabel = input('');
  /** Disables interactive controls while a mutation is in flight. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Emits the updated list of selected course IDs across pages when row selection changes. */
  readonly selectedChange = output<string[]>();
  /** Emits the zero-based page index when the user moves to another page. */
  readonly pageChange = output<number>();
  /** Emits the chosen rows-per-page value when the user changes the page size. */
  readonly pageSizeChange = output<number>();
  /** Emits the search text when the course search input changes. */
  readonly queryChange = output<string>();
  /** Emits the selected credential configuration filter (`'all'`, `'own'`, or `'general'`). */
  readonly filterChange = output<CoursePolicyFilter>();
  /** Emits the course ID and chosen action (`'edit'`, `'remove'`, or `'customize'`) from a row menu. */
  readonly rowAction = output<CoursePolicyRowActionEvent>();
  /** Emits the bulk action (`'clear'`, `'remove'`, or `'customize'`) triggered from the selection bar. */
  readonly bulkAction = output<CoursePolicyBulkAction>();
  /** Emits when the user activates the empty-state action button. */
  readonly emptyAction = output<void>();

  protected readonly filterLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.llm.functionPage.filterMenu.label');
  });

  protected readonly filterOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const counts = this.counts();
    const labels: Record<CoursePolicyFilter, string> = {
      all: this.i18n.t('admin.llm.functionPage.filterMenu.all'),
      own: this.i18n.t('admin.llm.functionPage.filterMenu.own'),
      general: this.i18n.t('admin.llm.functionPage.sourceGeneral'),
    };
    return COURSE_POLICY_FILTERS.map(value => ({
      value,
      label: this.i18n.t('admin.llm.functionPage.filterMenu.trigger', {
        label: labels[value],
        count: counts[value],
      }),
    }));
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'course', header: this.i18n.t('admin.llm.functionPage.course') },
      {
        key: 'subject',
        header: this.i18n.t('admin.llm.functionPage.columns.subject'),
        priority: 'secondary',
      },
      {
        key: 'period',
        header: this.i18n.t('admin.llm.functionPage.columns.period'),
        priority: 'secondary',
      },
      { key: 'credential', header: this.i18n.t('admin.llm.functionPage.columns.credential') },
      {
        key: 'actions',
        header: this.i18n.t('admin.llm.functionPage.actions'),
        align: 'right',
        width: '4rem',
      },
    ];
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({
      id: row.id,
      course: row.course,
      subject: row.subject,
      period: row.period,
      modeLabel: row.modeLabel,
      customized: row.customized,
    })),
  );

  protected readonly selectedKeys = computed<string[]>(() => [...this.selected()]);

  /** Keeps `GenericTable` from slicing the externally paginated page rows. */
  protected readonly tablePageSize = computed(() => Math.max(1, this.rows().length));

  protected readonly mutablePageSizeOptions = computed<number[]>(() => [...this.pageSizeOptions()]);

  protected readonly showPagination = computed(() => {
    const options = this.pageSizeOptions();
    const minSize = options.length > 0 ? Math.min(...options) : this.pageSize();
    return this.total() > minSize;
  });

  protected readonly customizedMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'edit', label: this.i18n.t('admin.llm.functionPage.rowMenu.edit') },
      {
        id: 'remove',
        label: this.i18n.t('admin.llm.functionPage.rowMenu.remove'),
        danger: true,
      },
    ];
  });

  protected readonly generalMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [{ id: 'customize', label: this.i18n.t('admin.llm.functionPage.customizeOne') }];
  });

  /** Builds the accessible name for a row checkbox from its course name and period. */
  protected readonly selectRowLabel = (row: GenericTableRow): string => {
    const period = typeof row['period'] === 'string' ? row['period'] : '';
    const course = String(row['course'] ?? '');
    return this.i18n.t('admin.llm.functionPage.selectCourse', {
      course: period ? `${course} (${period})` : course,
    });
  };

  protected readonly selectionAnnouncementLabel = (count: number): string =>
    this.i18n.t('admin.llm.functionPage.bulk.count', { count });

  protected readonly disableAllSelection = (): boolean => true;

  protected onFilterChange(value: string): void {
    if (value === 'all' || value === 'own' || value === 'general') {
      this.filterChange.emit(value);
    }
  }

  protected onRowMenuSelect(id: unknown, item: GenericMenuItem): void {
    const action = item.id;
    if (action === 'edit' || action === 'remove' || action === 'customize') {
      this.rowAction.emit({ id: String(id), action });
    }
  }
}
