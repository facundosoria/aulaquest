import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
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
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { indicatorName, valueWithUnit } from '../../data-access/alert-labels';
import { AlertThreshold, DEFAULT_PAGE_SIZE_OPTIONS } from '../../data-access/alerts.models';

/** i18n prefix of the table texts. */
const KEYS = 'admin.alerts.thresholdTable';

/**
 * Presentational component rendering the list/table of configurable alert thresholds.
 * Renders alert thresholds with configurable page sizes and resilient row tracking.
 */
@Component({
  selector: 'app-alert-threshold-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericDropdown,
    GenericEmptyState,
    GenericTable,
    GenericTableCell,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './alert-threshold-table.component.html',
  styleUrl: './alert-threshold-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AlertThresholdTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Standard page size choices for the built-in pager. */
  readonly pageSizeOptions = [...DEFAULT_PAGE_SIZE_OPTIONS];

  /** Configured alert thresholds list. */
  readonly thresholds = input<AlertThreshold[]>([]);

  /** Names of the courses by id: a course is shown by its name, never by its id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Emitted when the user requests creating a threshold from the empty state. */
  readonly create = output<void>();

  /** Emitted when the user requests editing a threshold. */
  readonly edit = output<AlertThreshold>();

  /** Emitted when the user requests deleting a threshold. */
  readonly delete = output<AlertThreshold>();

  readonly mode = signal<ViewMode>(readPersistedViewMode('tpi.view.admin.alertThresholds', 'list'));

  readonly cardActions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'edit', label: this.i18n.t('common.actions.edit') },
      { id: 'delete', label: this.i18n.t('common.actions.delete'), danger: true },
    ];
  });

  setMode(mode: ViewMode): void {
    this.mode.set(mode);
    persistViewMode('tpi.view.admin.alertThresholds', mode);
  }

  /** Pagination labels for the built-in pager in the active language. */
  readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`common.pagination.${key}`);
    return {
      noun: this.i18n.t(`${KEYS}.noun`),
      showingLabel: t('showing'),
      ofLabel: t('of'),
      pageSizeLabel: t('pageSize'),
      navLabel: t('nav'),
      previousLabel: t('previous'),
      nextLabel: t('next'),
      pageLabel: t('page'),
    };
  });

  /** Columns of the thresholds table, in the user's language. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'indicator', header: this.i18n.t(`${KEYS}.columns.indicator`), sortable: true },
      { key: 'scope', header: this.i18n.t(`${KEYS}.columns.scope`), sortable: true },
      { key: 'range', header: this.i18n.t(`${KEYS}.columns.range`) },
      { key: 'status', header: this.i18n.t(`${KEYS}.columns.status`), sortable: true },
    ];
  });

  /** Actions of every row, in the table's three-dots menu. */
  readonly rowActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [
      { id: 'edit', label: this.i18n.t('common.actions.edit') },
      { id: 'delete', label: this.i18n.t('common.actions.delete'), danger: true },
    ];
  });

  /**
   * Runs the action picked in a row's menu.
   *
   * @param row generic table row containing the threshold id.
   * @param item the picked menu action.
   */
  onAction(row: GenericTableRow, item: GenericTableAction): void {
    const id = row['id'] as string;
    const threshold =
      this.thresholds().find(t => t.id === id) ?? this.thresholds()[Number(row['index'])];

    if (!threshold) {
      return;
    }

    if (item.id === 'edit') {
      this.edit.emit(threshold);
    } else if (item.id === 'delete') {
      this.delete.emit(threshold);
    }
  }

  /** Rows of the table: simple values, plus the id and position of the threshold in the input. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const unnamed = this.i18n.t('admin.alerts.list.unnamedCourse');
    return this.thresholds().map((threshold, index) => {
      const course = threshold.courseId
        ? (this.courseNames().get(threshold.courseId) ?? unnamed)
        : '';
      return {
        index,
        id: threshold.id,
        indicator: this.getIndicatorLabel(threshold),
        name: this.getIndicatorLabel(threshold),
        scope: course || this.i18n.t(`${KEYS}.scopeGlobal`),
        course,
        range: this.formatRange(threshold),
        status: this.i18n.t(`${KEYS}.${threshold.enabled ? 'statusActive' : 'statusDisabled'}`),
        enabled: threshold.enabled,
      };
    });
  });

  /** Name of the indicator of a threshold, in the user's language. */
  getIndicatorLabel(threshold: AlertThreshold): string {
    return indicatorName(this.i18n, threshold.indicator);
  }

  /** The acceptable range of a threshold with its unit, e.g. "5 % — Sin máx.". */
  formatRange(threshold: AlertThreshold): string {
    const bound = (value: number | null | undefined, missing: string): string =>
      value != null ? valueWithUnit(this.i18n, threshold.indicator, value) : this.i18n.t(missing);
    return `${bound(threshold.minValue, `${KEYS}.noMin`)} — ${bound(threshold.maxValue, `${KEYS}.noMax`)}`;
  }
}
