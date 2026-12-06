import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  model,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericDropdown,
  GenericEmptyState,
  GenericInput,
  GenericMenuItem,
  GenericPagination,
  GenericSkeleton,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';

import { indicatorName, valueWithUnit } from '../../data-access/alert-labels';
import {
  ALERT_INDICATORS,
  ALERT_SORT_FIELDS,
  Alert,
  AlertIndicator,
  AlertPageQuery,
  AlertStatus,
  CARDS_DEFAULT_PAGE_SIZE,
  CARDS_PAGE_SIZE_OPTIONS,
  DEFAULT_PAGE_SIZE,
  DEFAULT_PAGE_SIZE_OPTIONS,
  NOT_NOTIFIED_SORT_VALUE,
  sortParam,
} from '../../data-access/alerts.models';
import { formatAlertDescription } from '../../data-access/alerts-formatter';
import { foldText } from '../../../../../../core/utils/fold-text';

/** i18n prefix of the list texts. */
const LIST_KEYS = 'admin.alerts.list';

/** Value of the course filter for the alerts that belong to no course (the whole platform). */
export const PLATFORM_ONLY = '__platform__';

/** Value of the status filter that shows every alert. */
export const ALL_STATUSES = 'ALL';

/** Status filter of the toolbar: every alert, or only the active or the inactive ones. */
export type AlertStatusFilter = typeof ALL_STATUSES | AlertStatus;

/** Where the chosen view of this screen is remembered (`list-views` §1). */
export const ALERTS_VIEW_KEY = 'tpi.view.admin.alerts';

/** The view this screen was left in; cards by default, as HU23 CA1 asks for a grid of cards. */
function savedView(): ViewMode {
  return readPersistedViewMode(ALERTS_VIEW_KEY, 'cards');
}

/** Value of the indicator filter that shows every indicator. */
export const ALL_INDICATORS = 'ALL';

/** Indicator filter of the toolbar: every indicator, or one alert indicator. */
export type IndicatorFilter = typeof ALL_INDICATORS | AlertIndicator;

/** What the toolbar narrows the list by; a change of any of them goes back to the first page. */
interface AlertFilters {
  readonly query: string;
  readonly course: string;
  readonly status: AlertStatusFilter;
  readonly indicator: IndicatorFilter;
}

/**
 * The alerts of the monitoring screen (S3-29 / HU23), as cards or as a table (`list-views`),
 * paged by the backend: only the visible window is downloaded.
 *
 * The search looks at what the admin reads (the indicator's name, the course's name and the
 * friendly description), never at codes or ids. An alert is Activa (green) while its threshold
 * is breached and Inactiva (red) once the backend closed it; there is no manual resolution. Only
 * an alert of a course can be notified: a global one has no students to notify.
 */
@Component({
  selector: 'app-active-alerts-list',
  standalone: true,
  imports: [
    CoursePickerComponent,
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericDropdown,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSkeleton,
    GenericSegmented,
    GenericSelect,
    GenericTable,
    GenericTableCell,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './active-alerts-list.component.html',
  styleUrl: './active-alerts-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { tabindex: '-1' },
})
export class ActiveAlertsListComponent {
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Internal alerts list. */
  readonly alerts = input<Alert[]>([]);
  readonly total = input(0);
  readonly loading = input(false);
  readonly queryChange = output<AlertPageQuery>();

  /** Names of the courses by id: a course is shown and searched by its name, never by its id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Emitted when a teacher or administrator clicks "Notificar Alumnos" on an alert (HU23 / S3-30). */
  readonly notify = output<Alert>();

  readonly delete = output<Alert>();
  readonly deleting = input(false);

  /** Search over the indicator, the course and the description. */
  readonly searchName = signal('');

  /** Course picked in the filter: empty for every course, {@link PLATFORM_ONLY}, or a course id. */
  readonly courseFilter = signal('');

  /** Status picked in the filter. */
  readonly statusFilter = signal<AlertStatusFilter>('ACTIVE');

  /**
   * Order picked on a header, as the backend names it (`triggered_at,desc`); none by default. It
   * starts over with the filters: those rebuild the table, which comes back
   * without its sorted header, so the query must not keep an order the screen does not show.
   */
  readonly sort = linkedSignal<unknown, string | undefined>({
    source: () => this.filters(),
    computation: () => undefined,
  });

  /** Cards or table, remembered for this screen. */
  readonly mode = signal<ViewMode>(savedView());

  /** Alerts per page chosen in each view: cards are taller than rows, so each view keeps its own. */
  readonly cardsPageSize = model<number>(CARDS_DEFAULT_PAGE_SIZE);
  readonly listPageSize = model<number>(DEFAULT_PAGE_SIZE);
  readonly pageSize = computed(() =>
    this.mode() === 'cards' ? this.cardsPageSize() : this.listPageSize(),
  );
  readonly pageSizeOptions = computed(() =>
    this.mode() === 'cards' ? [...CARDS_PAGE_SIZE_OPTIONS] : [...DEFAULT_PAGE_SIZE_OPTIONS],
  );

  /** Platform filtering stays available even when the current page has no global row. */
  readonly platformOption = computed(() => {
    this.i18n.lang();
    return [{ value: PLATFORM_ONLY, label: this.i18n.t('admin.courseCatalog.platformOnly') }];
  });

  /** Texts of the course filter, in the active language. */
  readonly filterTexts = computed(() => {
    this.i18n.lang();
    return {
      label: this.i18n.t('admin.courseCatalog.filterLabel'),
      all: this.i18n.t('admin.courseCatalog.allCourses'),
    };
  });

  /** Options of the status filter. */
  readonly statusOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL_STATUSES, label: this.i18n.t(`${LIST_KEYS}.status.all`) },
      { value: 'ACTIVE', label: this.i18n.t(`${LIST_KEYS}.status.activeMany`) },
      { value: 'RESOLVED', label: this.i18n.t(`${LIST_KEYS}.status.inactiveMany`) },
    ];
  });

  /** Indicator picked in the filter. */
  readonly indicatorFilter = signal<IndicatorFilter>(ALL_INDICATORS);

  /** Label and options of the indicator filter, in the active language. */
  readonly indicatorLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${LIST_KEYS}.indicatorFilter.label`);
  });
  readonly indicatorOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL_INDICATORS, label: this.i18n.t(`${LIST_KEYS}.indicatorFilter.all`) },
      ...ALERT_INDICATORS.map(value => ({ value, label: indicatorName(this.i18n, value) })),
    ];
  });

  private readonly filters = computed<AlertFilters>(() => ({
    query: foldText(this.searchName().trim()),
    course: this.courseFilter(),
    status: this.statusFilter(),
    indicator: this.indicatorFilter(),
  }));

  /** Whether any filter is narrowing the list. */
  readonly hasFilters = computed(() => {
    const { query, course, status, indicator } = this.filters();
    return query !== '' || course !== '' || status !== 'ACTIVE' || indicator !== ALL_INDICATORS;
  });

  /** Filters reset the window; refreshing data keeps the page being read. */
  readonly page = linkedSignal({
    source: () => ({ filters: this.filters(), size: this.pageSize(), sort: this.sort() }),
    computation: () => 0,
  });

  /** The server has already filtered, ordered and paginated these rows. */
  readonly visible = computed(() => this.alerts());

  constructor() {
    effect(() => {
      this.i18n.lang();
      const { query, course, status, indicator } = this.filters();
      this.queryChange.emit({
        page: this.page(),
        size: this.pageSize(),
        status: status === ALL_STATUSES ? undefined : status,
        courseId: course && course !== PLATFORM_ONLY ? course : undefined,
        platform: course === PLATFORM_ONLY,
        q: query,
        indicator: indicator === ALL_INDICATORS ? undefined : indicator,
        indicators: query
          ? ALERT_INDICATORS.filter(value =>
              foldText(indicatorName(this.i18n, value)).includes(query),
            )
          : [],
        courses: query
          ? [...this.courseNames()]
              .filter(([, name]) => foldText(name).includes(query))
              .map(([id]) => id)
          : [],
        globalMatch: !!query && foldText(this.i18n.t('admin.alerts.list.global')).includes(query),
        sort: this.sort(),
      });
    });
    effect(() => {
      if (!this.loading()) {
        const last = Math.max(0, Math.ceil(this.total() / this.pageSize()) - 1);
        if (this.page() > last) this.page.set(last);
        // No rows: the table goes away, and it comes back without the header that was sorted.
        if (this.total() === 0 && this.sort() !== undefined) this.sort.set(undefined);
      }
    });
  }

  /** "Mostrando 1–6 de 14 alertas", announced when the filters or the page change. */
  readonly rangeLabel = computed(() => {
    this.i18n.lang();
    const total = this.total();
    if (total === 0) {
      return this.i18n.t(`${LIST_KEYS}.filteredTitle`);
    }
    const from = this.page() * this.pageSize() + 1;
    const to = Math.min(total, from + this.pageSize() - 1);
    return this.i18n.t(`${LIST_KEYS}.range`, { from, to, total });
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`${LIST_KEYS}.columns.${column}`);
    return [
      // Only the columns the backend orders (ALERT_SORT_FIELDS) sort, so a header always orders the
      // whole history. The course is a name read from another service: sorting it would order only
      // the page on screen (AD-03). Nor is the indicator: it shows a translated name while the
      // server orders by its code.
      { key: 'indicator', header: header('indicator') },
      { key: 'course', header: header('course') },
      { key: 'status', header: header('status'), sortable: true },
      { key: 'value', header: header('value'), sortable: true },
      { key: 'triggeredAt', header: header('triggeredAt'), sortable: true },
      { key: 'notification', header: header('notification'), sortable: true },
    ];
  });

  /**
   * The only row action: deleting, in the kit's ⋮ menu like every table of the platform with a
   * destructive action (`ui-standardization` tables §4.2). The page asks for confirmation.
   */
  readonly rowActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [{ id: 'delete', label: this.i18n.t('common.actions.delete'), danger: true }];
  });

  /** The same action in each card's ⋮, off while a deletion is pending. */
  readonly cardActions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'delete',
        label: this.i18n.t('common.actions.delete'),
        danger: true,
        disabled: this.deleting(),
      },
    ];
  });

  /** Table rows of the page on screen: the same data the cards show. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.visible().map(alert => ({
      id: alert.id,
      // Not a column: it names the row's ⋮ menu, so two alerts of one indicator stay apart.
      name: this.alertName(alert),
      indicator: this.getIndicatorLabel(alert),
      // The table also sorts the rows of the page it shows, so each sortable cell holds what the
      // backend sorts by (a code, a number, an instant) and its template shows the words.
      course: this.courseLabel(alert),
      status: alert.status,
      statusText: this.statusLabel(alert),
      value: alert.currentValue,
      valueText: this.formatValue(alert),
      triggeredAt: alert.triggeredAt,
      triggeredAtText: this.dateTime(alert.triggeredAt),
      notification: alert.notifiedAt ?? NOT_NOTIFIED_SORT_VALUE,
      notificationText: alert.notifiedAt ? this.notifiedLabel(alert) : '',
    }));
  });

  /** Orders the whole history on the server by a header; the page goes back to the first one. */
  onSortChange(event: { key: string; direction: string }): void {
    const sort = sortParam(ALERT_SORT_FIELDS, event.key, event.direction);
    if (sort !== undefined) {
      this.sort.set(sort);
    }
  }

  /** The alert behind a table row, for its status badge and its notify action. */
  alertOf(row: GenericTableRow): Alert | undefined {
    return this.visible().find(alert => alert.id === row['id']);
  }

  /** A pick in a row's ⋮ menu: the page confirms before deleting. */
  onRowAction(row: GenericTableRow): void {
    const alert = this.alertOf(row);
    if (alert) {
      this.delete.emit(alert);
    }
  }

  /** "Días de inactividad — Programación IV": tells apart two alerts of one indicator. */
  alertName(alert: Alert): string {
    return `${this.getIndicatorLabel(alert)} — ${this.courseLabel(alert)}`;
  }

  /** Name of a card's ⋮, worded like the table's ("Acciones: …") so both views read the same. */
  actionsLabel(alert: Alert): string {
    return `${this.i18n.t(`${LIST_KEYS}.columns.actions`)}: ${this.alertName(alert)}`;
  }

  setMode(mode: ViewMode): void {
    if (mode !== this.mode()) {
      // The table is rebuilt when the view comes back, and the kit cannot draw a sort it was not
      // given: the order starts over so the header and the rows always agree.
      this.sort.set(undefined);
    }
    this.mode.set(mode);
    persistViewMode(ALERTS_VIEW_KEY, mode);
  }

  /** Applies the rows per page picked in the pager to the current view; the page starts over. */
  changePageSize(size: number): void {
    if (this.mode() === 'cards') this.cardsPageSize.set(size);
    else this.listPageSize.set(size);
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

  setStatusFilter(value: string): void {
    this.statusFilter.set(value === 'ACTIVE' || value === 'RESOLVED' ? value : ALL_STATUSES);
  }

  /** Narrows to one indicator; any other value (the empty pick included) shows them all. */
  setIndicatorFilter(value: string): void {
    this.indicatorFilter.set(
      ALERT_INDICATORS.find(indicator => indicator === value) ?? ALL_INDICATORS,
    );
  }

  clearFilters(): void {
    this.searchName.set('');
    this.indicatorFilter.set(ALL_INDICATORS);
    this.courseFilter.set('');
    this.statusFilter.set('ACTIVE');
  }

  /** Only an active alert of a course, not notified yet, offers "Notificar Alumnos". */
  canNotify(alert: Alert): boolean {
    return alert.status === 'ACTIVE' && !!alert.courseId && !alert.notifiedAt;
  }

  /** An active global alert: it has no students, so the card says why it offers no notice. */
  isGlobalActive(alert: Alert): boolean {
    return alert.status === 'ACTIVE' && !alert.courseId && !alert.notifiedAt;
  }

  /** What the card says about the course of an alert: its name, or "Global" with no course. */
  courseLabel(alert: Alert): string {
    if (!alert.courseId) {
      return this.i18n.t(`${LIST_KEYS}.global`);
    }
    return this.courseNames().get(alert.courseId) ?? this.i18n.t(`${LIST_KEYS}.unnamedCourse`);
  }

  /** Activa while the threshold is breached; Inactiva once the backend closed the alert. */
  statusLabel(alert: Alert): string {
    return this.i18n.t(`${LIST_KEYS}.status.${alert.status === 'ACTIVE' ? 'active' : 'inactive'}`);
  }

  /** Green for an active alert, red for an inactive one, always with its text. */
  statusTone(alert: Alert): 'success' | 'danger' {
    return alert.status === 'ACTIVE' ? 'success' : 'danger';
  }

  /** "Notificación enviada el 20/10/2026 a las 14:30", in the SYS-03 format. */
  notifiedLabel(alert: Alert): string {
    const at = alert.notifiedAt ?? '';
    return this.i18n.t(`${LIST_KEYS}.notified`, {
      date: this.format.date(at),
      time: this.format.time(at),
    });
  }

  dateTime(value: string | null | undefined): string {
    return this.format.dateTime(value ?? '');
  }

  /** Name of the breached indicator, in the user's language. */
  getIndicatorLabel(alert: Alert): string {
    return indicatorName(this.i18n, alert.indicator);
  }

  /** The current value of the breached indicator, with its unit. */
  formatValue(alert: Alert): string {
    return valueWithUnit(this.i18n, alert.indicator, alert.currentValue);
  }

  /** The technical details of the alert as a description in the user's language. */
  getAlertDescription(alert: Alert): string {
    return formatAlertDescription(alert, this.i18n);
  }
}
