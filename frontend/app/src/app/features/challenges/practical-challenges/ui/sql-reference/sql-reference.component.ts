import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericCodeBlock,
  GenericDisclosure,
  GenericSegmented,
  GenericTabs,
  GenericTitle,
  type GenericSegmentedOption,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { SqlTable } from '../../data-access/sql-attempt.models';
import { scalesOfTable } from '../../data-access/sql-number-format';
import { SqlResultTableComponent } from '../sql-result-table/sql-result-table.component';
import { SqlSchemaExplorerComponent } from '../sql-schema-explorer/sql-schema-explorer.component';

/** Rows of a table the reference shows before the student asks for the rest. */
const PREVIEW_ROWS = 6;

/** Ids of the two tabs. */
type ReferenceTab = 'data' | 'structure';

/**
 * Reference data of the exercise, in one card with two tabs: "Datos de prueba", the rows of each
 * table of the visible dataset (one pill per table when there are several), and "Tablas
 * disponibles", a diagram of the tables to drag and zoom with the schema as SQL under it. The
 * footer of the data says that "Probar consulta" runs on these rows. Everything is drawn from the
 * tables the service sends; when it sends none (an older back) the schema and the data are shown
 * as SQL text.
 */
@Component({
  selector: 'app-sql-reference',
  imports: [
    GenericBadge,
    GenericCard,
    GenericCodeBlock,
    GenericDisclosure,
    GenericSegmented,
    GenericTabs,
    GenericTitle,
    SqlResultTableComponent,
    SqlSchemaExplorerComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './sql-reference.component.html',
  styleUrl: './sql-reference.component.css',
})
export class SqlReferenceComponent {
  /** Tables of the visible dataset; null when the service does not send them. */
  readonly tables = input<readonly SqlTable[] | null>(null);

  /** Schema of the exercise, as SQL text. */
  readonly schema = input.required<string>();

  /** Data of the visible dataset, as SQL text. */
  readonly seed = input.required<string>();

  protected readonly previewRows = PREVIEW_ROWS;
  protected readonly activeTab = signal<ReferenceTab>('data');
  protected readonly sqlOpen = signal(false);

  private readonly i18n = inject(I18nPort);

  /** Name of the table whose rows are on the grid; the first one until another is picked. */
  protected readonly selectedName = linkedSignal<readonly SqlTable[] | null, string>({
    source: this.tables,
    computation: (tables, previous) =>
      tables?.some(table => table.name === previous?.value)
        ? (previous?.value ?? '')
        : (tables?.[0]?.name ?? ''),
  });

  protected readonly selected = computed(
    () => this.tables()?.find(table => table.name === this.selectedName()) ?? null,
  );

  /** The badge of the card: the table when there is one, how many when there are more. */
  protected readonly badge = computed(() => {
    this.i18n.lang();
    const tables = this.tables() ?? [];
    if (tables.length === 1) return tables[0].name;
    return tables.length
      ? this.i18n.t('sqlAttempt.reference.tableCount', { count: tables.length })
      : '';
  });

  protected readonly tabItems = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'data', label: this.i18n.t('sqlAttempt.reference.tabs.data') },
      { id: 'structure', label: this.i18n.t('sqlAttempt.reference.tabs.structure') },
    ];
  });

  protected readonly tableOptions = computed<GenericSegmentedOption[]>(() =>
    (this.tables() ?? []).map(table => ({ value: table.name, label: table.name })),
  );

  protected scalesOf(table: SqlTable): (number | null)[] {
    return scalesOfTable(table);
  }

  protected columnNames(table: SqlTable): string[] {
    return table.columns.map(column => column.name);
  }

  protected onTab(id: string): void {
    this.activeTab.set(id === 'structure' ? 'structure' : 'data');
  }
}
