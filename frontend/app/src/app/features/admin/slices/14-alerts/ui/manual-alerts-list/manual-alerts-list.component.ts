import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericDropdown,
  GenericEmptyState,
  GenericMenuItem,
  GenericPagination,
  GenericSkeleton,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';

import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { MANUAL_ALERT_SORT_FIELDS, ManualAlert, sortParam } from '../../data-access/alerts.models';

/** i18n prefix of the list texts. */
const KEYS = 'admin.alerts.manual.list';

/**
 * Manual alerts already sent (#11865), newest first. A table only: the alerts are compared by
 * course, date and reach, not browsed as cards (ui-standardization §13, decision 8). Each row says
 * who wrote it and how many students it reached, by name and never by id.
 */
@Component({
  selector: 'app-manual-alerts-list',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericDropdown,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './manual-alerts-list.component.html',
  styleUrl: './manual-alerts-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { tabindex: '-1' },
})
export class ManualAlertsListComponent {
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Manual alerts, newest first as the backend sends them. */
  readonly alerts = input<ManualAlert[]>([]);
  readonly total = input(0);

  /** Whether the page is being read: with nothing to show, a skeleton, not the empty state. */
  readonly loading = input(false);

  /** Course names by id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Author names by user id. */
  readonly authorNames = input<ReadonlyMap<string, string>>(new Map());

  /** "Nueva alerta" from the empty state. */
  readonly create = output<void>();

  /** "Eliminar" in a row's ⋮ menu: the page confirms before deleting. */
  readonly delete = output<ManualAlert>();

  /**
   * The backend order the admin picked with a column arrow, as `field,asc|desc`. The page asks for
   * the whole history in that order, so the arrow never reorders only the rows on screen.
   */
  readonly sortChange = output<string>();

  /** Rows per page; the container owns it because it asks the backend for that many. */
  readonly pageSize = model<number>(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** The container requests this zero-based window from the backend. */
  readonly page = model(0);
  readonly visible = computed(() => this.alerts());

  readonly mode = signal<ViewMode>(readPersistedViewMode('tpi.view.admin.manualAlerts', 'list'));

  readonly cardActions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [{ id: 'delete', label: this.i18n.t('common.actions.delete'), danger: true }];
  });

  setMode(mode: ViewMode): void {
    this.mode.set(mode);
    persistViewMode('tpi.view.admin.manualAlerts', mode);
    if (mode === 'cards') {
      this.sortChange.emit('');
    }
  }

  /** Passes the sort of a header on, once it is one the backend can order by. */
  protected onSortChange(event: { key: string; direction: string }): void {
    const sort = sortParam(MANUAL_ALERT_SORT_FIELDS, event.key, event.direction);
    if (sort !== undefined) {
      this.sortChange.emit(sort);
    }
  }

  /** Applies the rows per page picked in the pager; the page starts over. */
  protected changePageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
    this.focusResults();
  }

  changePage(page: number): void {
    this.page.set(page);
    this.focusResults();
  }

  /** Keeps keyboard focus in the results when the action's row is removed. */
  focusResults(): void {
    this.element.nativeElement.focus();
  }

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`${KEYS}.columns.${column}`);
    return [
      // Only the columns the backend orders (MANUAL_ALERT_SORT_FIELDS) sort, so a header always
      // orders the whole history. The course and the author are names read from other services,
      // and the recipients are a label: sorting them would order only the page on screen (AD-03).
      { key: 'title', header: header('title'), sortable: true },
      { key: 'course', header: header('course') },
      { key: 'recipients', header: header('recipients'), priority: 'secondary' },
      { key: 'notices', header: header('notices'), align: 'right', sortable: true },
      { key: 'sentAt', header: header('sentAt'), sortable: true },
      { key: 'author', header: header('author'), priority: 'secondary' },
    ];
  });

  /**
   * The only row action: deleting, in the kit's ⋮ menu like the threshold alerts and every table of
   * the platform with a destructive action (`ui-standardization` tables §4.2).
   */
  readonly rowActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [{ id: 'delete', label: this.i18n.t('common.actions.delete'), danger: true }];
  });

  // Each sortable cell holds what the backend sorts by (the text, the count, the instant), and its
  // template the words, so the arrow and the server agree on the order of the page on screen.
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.visible().map(alert => ({
      id: alert.id,
      title: alert.title,
      message: alert.message,
      course: this.courseNames().get(alert.courseId) ?? this.i18n.t(`${KEYS}.unnamedCourse`),
      recipients: this.i18n.t(
        `${KEYS}.recipients.${alert.recipients === 'SELECTED' ? 'selected' : 'allCourse'}`,
      ),
      // The table also sorts the rows of the page it shows, so each sortable cell holds what the
      // backend sorts by (a number, an instant) and its template shows the words (`*Text`).
      notices: alert.noticesCount,
      noticesText: this.i18n.t(
        `${KEYS}.${alert.noticesCount === 1 ? 'noticesCountOne' : 'noticesCount'}`,
        {
          count: alert.noticesCount,
        },
      ),
      sentAt: alert.createdAt,
      sentAtText: this.format.dateTime(alert.createdAt),
      author: this.authorNames().get(alert.createdBy) ?? this.i18n.t(`${KEYS}.unnamedAuthor`),
    }));
  });

  /** A pick in a row's ⋮ menu: the page confirms before deleting. */
  onRowAction(row: GenericTableRow): void {
    const alert = this.visible().find(candidate => candidate.id === row['id']);
    if (alert) {
      this.delete.emit(alert);
    }
  }
}
