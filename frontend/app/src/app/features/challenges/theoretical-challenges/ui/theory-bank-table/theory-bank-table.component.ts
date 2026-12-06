import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  Tone,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { statementText } from '../../data-access/statement-code';
import {
  BankSort,
  BankSortField,
  TheoryItemSummary,
  TheoryItemType,
  theoryItemTypeLabel,
} from '../../data-access/theory-bank.models';

/**
 * Rows the table lays out on a single screen: the largest page the backend
 * serves, so the table never paginates on its own (HU58 CA2).
 */
const ROWS_PER_SCREEN = 50;

/** The sortable columns, by the server field each one orders the bank by. */
const SORT_FIELD_BY_COLUMN: Readonly<Record<string, BankSortField>> = {
  statement: 'statement',
  type: 'type',
  version: 'version_number',
  createdAt: 'updated_at',
};

/**
 * The column that shows a server sort field, if the table has one.
 * @param field the server field the bank is ordered by
 * @returns the column key, or undefined when no column orders by it
 */
const columnOfSortField = (field: BankSortField): string | undefined =>
  Object.keys(SORT_FIELD_BY_COLUMN).find(key => SORT_FIELD_BY_COLUMN[key] === field);

/**
 * The version as a value the kit can order by text: zero-padded, so 10 comes after 9.
 * @param versionNumber the version of the question
 * @returns the padded number
 */
export const versionSortValue = (versionNumber: number): string =>
  String(versionNumber).padStart(8, '0');

/** Screens where every column does not fit beside the menu of the row. */
const NARROW_QUERY = '(max-width: 80rem)';

/**
 * Formats an ISO instant with the active system date-time settings.
 * @param iso the instant sent by the backend, always UTC
 * @param formatter regional formatter backed by SYS-02..04
 * @returns the formatted date, or the raw value when it cannot be parsed
 */
export const formatBankDate = (
  iso: string,
  formatter: Pick<RegionalFormatService, 'dateTime'>,
): string => {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return formatter.dateTime(iso);
};

/**
 * Describes in how many quizzes a question was copied (HU50).
 * @param i18n translation port, read in the active language
 * @param count the quizzes that hold a copy of the question
 * @returns the text of the usage column
 */
export const formatUsage = (i18n: I18nPort, count: number): string => {
  if (count <= 0) {
    return i18n.t('theoryBankUi.table.unused');
  }
  return i18n.t(count === 1 ? 'theoryBankUi.table.usedOne' : 'theoryBankUi.table.usedMany', {
    n: count,
  });
};

/**
 * HU110: the categories of a question as text, so they never depend on a color. The list shows
 * categories only: a subcategory is shown as the category it belongs to, once.
 * @param i18n translation port, read in the active language
 * @param item the question
 * @param parentNames the name of the parent of each subcategory, by the subcategory id
 * @returns its category names, or "Sin categoría"
 */
export const formatCategories = (
  i18n: I18nPort,
  item: TheoryItemSummary,
  parentNames: ReadonlyMap<number, string> = new Map(),
): string =>
  item.categories?.length
    ? [
        ...new Set(item.categories.map(category => parentNames.get(category.id) ?? category.name)),
      ].join(', ')
    : i18n.t('theoryBankUi.categories.none');

/**
 * The version of a question as the listing names it: only its number when it is the latest one,
 * which is what the bank lists, and "v2 de 3" otherwise.
 * @param i18n translation port, read in the active language
 * @param item the question
 * @returns the text of the version column
 */
export const formatVersion = (i18n: I18nPort, item: TheoryItemSummary): string =>
  item.versionNumber >= item.totalVersions
    ? i18n.t('theoryBankUi.table.versionLatest', { number: item.versionNumber })
    : i18n.t('theoryBankUi.table.version', {
        number: item.versionNumber,
        total: item.totalVersions,
      });

/**
 * Tone of the badge of a question type, by how the student answers it: choosing, relating or
 * ordering, writing, or calculating. The badge always carries the type's name too. Relating uses
 * `success` and not `secondary`: the arcade "electric" palette paints `secondary` the same blue
 * as `primary`, and the families must look apart in every theme.
 * @param type the question type
 * @returns the badge tone of its family
 */
export const typeTone = (type: TheoryItemType): Tone => {
  switch (type) {
    case 'MULTIPLE_CHOICE':
    case 'TRUE_FALSE':
    case 'CALCULATED_MULTIPLE_CHOICE':
      return 'primary';
    case 'MATCHING':
    case 'RANDOM_MATCHING':
    case 'ORDERING':
    case 'DRAG_AND_DROP_MARKERS':
    case 'DRAG_AND_DROP_IMAGE':
      return 'success';
    case 'CALCULATED':
    case 'CALCULATED_SIMPLE':
      return 'neutral';
    default:
      return 'gold';
  }
};

/**
 * Maps bank questions to table rows. The id travels in the row to tell the rows apart, but no
 * column shows it: the professor recognizes a question by its statement. The sortable columns
 * (`type`, `version`, `createdAt`) hold values the kit can order by, so the page does not
 * reorder what the server ordered; the text they show is in the `*Label` keys.
 * @param i18n translation port, read in the active language
 * @param items the questions to show
 * @param formatter the date format of the region
 * @param parentNames the name of the parent of each subcategory, by the subcategory id
 * @returns one row per question
 */
export const toBankRows = (
  i18n: I18nPort,
  items: readonly TheoryItemSummary[],
  formatter: Pick<RegionalFormatService, 'dateTime'>,
  parentNames: ReadonlyMap<number, string> = new Map(),
): GenericTableRow[] =>
  items.map(item => ({
    itemId: item.itemId,
    statement: statementText(item.statement),
    type: item.type,
    typeLabel: theoryItemTypeLabel(i18n, item.type),
    version: versionSortValue(item.versionNumber),
    versionLabel: formatVersion(i18n, item),
    categories: formatCategories(i18n, item, parentNames),
    usage: formatUsage(i18n, item.usedInContents),
    createdAt: item.createdAt,
    createdAtLabel: formatBankDate(item.createdAt, formatter),
  }));

/** One action chosen on the row of a question. */
export interface BankRowAction {
  /** The `id` of the action. */
  id: string;
  /** The question of the row. */
  item: TheoryItemSummary;
}

/** One column header the professor clicked, as the kit reports it. */
interface BankTableSortEvent {
  /** The key of the column. */
  key: string;
  /** The direction the header now sorts in. */
  direction: 'asc' | 'desc';
}

/**
 * Table of the professor's theory bank. Presentational: it receives one page of
 * questions already loaded and only lays them out. Paging, filtering and ordering
 * happen on the server: a click on a sortable header asks the page for that order
 * (`sortChange`), and the header shows the order the server applied (`sort`). The
 * kit would also reorder the rows it holds, so the sortable cells carry values that
 * match the server's order. A click on a row opens the question; the other actions
 * live in the menu of the row.
 */
@Component({
  selector: 'app-theory-bank-table',
  imports: [GenericBadge, GenericCard, GenericTable, GenericTableCell, TPipe],
  template: `
    <generic-card padding="none">
      <generic-table
        rowKey="itemId"
        actionsMode="menu"
        actionsLabelKey="statement"
        [caption]="caption()"
        [columns]="columns()"
        [rows]="rows()"
        [searchable]="false"
        [pageSize]="rowsPerScreen"
        [emptyMessage]="'theoryBankUi.table.empty' | t"
        [actions]="actions()"
        [actionsHeader]="'theoryBankUi.table.actions' | t"
        [selectedRowKey]="selectedKey()"
        [selectable]="selectable()"
        [selectedRowKeys]="checkedKeys()"
        [selectAllLabel]="'theoryBankUi.bulk.selectAllRows' | t"
        [selectRowLabel]="selectRowLabel"
        [selectionDisabled]="lockRow"
        [selectionAnnouncementLabel]="announce"
        (selectionChange)="onSelection($event)"
        (rowClick)="onRowClick($event)"
        (actionClick)="onAction($event.action, $event.row)"
        (sortChange)="onHeaderSort($event)"
      >
        <!-- One line per row, so the page knows how many fit; the full text shows on hover and in the preview. -->
        <ng-template genericTableCell="statement" let-row>
          <span class="one-line" [attr.title]="row['statement']">{{ row['statement'] }}</span>
        </ng-template>
        <ng-template genericTableCell="categories" let-row>
          <span class="one-line" [attr.title]="row['categories']">{{ row['categories'] }}</span>
        </ng-template>
        <!-- The type and whether a question is in use, readable at a glance; always with text. -->
        <ng-template genericTableCell="type" let-row>
          <generic-badge size="sm" [tone]="toneOf(row)">{{ row['typeLabel'] }}</generic-badge>
        </ng-template>
        <ng-template genericTableCell="version" let-row>{{ row['versionLabel'] }}</ng-template>
        <ng-template genericTableCell="usage" let-row>
          <!-- In use stands out filled; unused stays outlined (the kit paints outlines grey). -->
          <generic-badge
            size="sm"
            [tone]="isUsed(row) ? 'primary' : 'neutral'"
            [appearance]="isUsed(row) ? 'soft' : 'outline'"
          >
            <span class="nowrap-cell">{{ row['usage'] }}</span>
          </generic-badge>
        </ng-template>
        <ng-template genericTableCell="createdAt" let-row>
          <span class="nowrap-cell">{{ row['createdAtLabel'] }}</span>
        </ng-template>
      </generic-table>
    </generic-card>
  `,
  styleUrls: ['./theory-bank-table.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryBankTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Questions of the current page, in the order the backend sent them. */
  readonly items = input.required<readonly TheoryItemSummary[]>();
  /** The name of the parent of each subcategory, by its id: the column lists categories only. */
  readonly parentNames = input<ReadonlyMap<number, string>>(new Map());

  /** Accessible name of the table. */
  readonly caption = input('');

  /** Actions of the menu of each row. */
  readonly actions = input<GenericTableAction[]>([]);

  /** The question to mark as the current one (open, or just saved), or null. */
  readonly selectedId = input<number | null>(null);

  /** The order the bank is listed in, shown on its header; undefined is the default order. */
  readonly sort = input<BankSort | undefined>();

  /** Emitted with the question of a clicked row. */
  readonly rowClick = output<TheoryItemSummary>();

  /** Emitted with an action chosen in the menu of a row. */
  readonly action = output<BankRowAction>();

  /** Emitted with the order a sortable header asks the server for. */
  readonly sortChange = output<BankSort>();

  /** Shows a checkbox per row and a header one to take the whole page, for a bulk action. */
  readonly selectable = input(false);

  /** Locks the checkboxes while the page runs an action on the selection. */
  readonly selectionLocked = input(false);

  /** The ids of the questions of this page the page has selected. */
  readonly checkedIds = input<readonly number[]>([]);

  /** Emitted with the ids of the questions of this page that are ticked now. */
  readonly selectionChange = output<number[]>();

  /**
   * What a screen reader hears when the number of selected questions changes.
   * @param count how many are selected on this page
   * @returns the sentence
   */
  selectionAnnouncement(count: number): string {
    return this.i18n.t(count === 1 ? 'theoryBankUi.bulk.countOne' : 'theoryBankUi.bulk.countMany', {
      n: count,
    });
  }

  /** The ids as the kit keys its rows. */
  protected readonly checkedKeys = computed(() => this.checkedIds().map(String));

  /** The kit asks per row; while the page runs an action none of them can be ticked. */
  protected readonly lockRow = (): boolean => this.selectionLocked();

  /** Accessible name of the checkbox of a row: its question. */
  protected readonly selectRowLabel = (row: GenericTableRow): string =>
    this.i18n.t('theoryBankUi.bulk.selectRow', { statement: String(row['statement'] ?? '') });

  /** The kit asks for the sentence by count; it lives in {@link selectionAnnouncement}. */
  protected readonly announce = (count: number): string => this.selectionAnnouncement(count);

  /**
   * Forwards the ticked rows of this page, as ids.
   * @param keys the row keys the kit reports as selected
   */
  onSelection(keys: string[]): void {
    this.selectionChange.emit(keys.map(Number));
  }

  /** The kit table, to show on its headers the order the server applied. */
  private readonly grid = viewChild(GenericTable);

  /** Rows the table lays out before it would paginate on its own. */
  readonly rowsPerScreen = ROWS_PER_SCREEN;

  /**
   * On a narrow screen the table keeps the columns that identify a question and its menu in
   * sight; the version, the usage and the date are in the side panel of each question.
   */
  readonly compact = signal(false);

  constructor() {
    if (typeof matchMedia === 'function') {
      const narrow = matchMedia(NARROW_QUERY);
      this.compact.set(narrow.matches);
      const follow = (event: MediaQueryListEvent): void => this.compact.set(event.matches);
      narrow.addEventListener('change', follow);
      inject(DestroyRef).onDestroy(() => narrow.removeEventListener('change', follow));
    }
    // The kit keeps its own header state: it follows the order the server applied, also when
    // the page loads with one from the URL. An order by a field no column shows marks no header.
    effect(() => {
      const table = this.grid();
      const sort = this.sort();
      if (!table) return;
      table.sortKey.set(sort ? (columnOfSortField(sort.field) ?? '') : '');
      table.sortDir.set(sort?.direction ?? 'asc');
    });
  }

  /** `rowKey` value of the marked row. */
  readonly selectedKey = computed(() => {
    const id = this.selectedId();
    return id === null ? null : String(id);
  });

  /**
   * Columns of the bank table. Statement, type, version and last edit order the bank on the
   * server; categories and usage do not. The secondary ones are left out here instead of with
   * the kit's `compact`, which would also hide the menu of each row.
   */
  readonly columns = computed((): GenericTableColumn[] => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`theoryBankUi.table.${key}`);
    const all: GenericTableColumn[] = [
      { key: 'statement', header: header('statement'), sortable: true },
      { key: 'type', header: header('type'), width: '180px', sortable: true },
      { key: 'categories', header: header('categories'), width: '180px' },
      {
        key: 'version',
        header: header('versionHeader'),
        align: 'center',
        width: '96px',
        priority: 'secondary',
        sortable: true,
      },
      { key: 'usage', header: header('usage'), width: '190px', priority: 'secondary' },
      {
        key: 'createdAt',
        header: header('lastEdit'),
        width: '170px',
        priority: 'secondary',
        sortable: true,
      },
    ];
    return this.compact() ? all.filter(column => column.priority !== 'secondary') : all;
  });

  /** Questions flattened into table rows. */
  readonly rows = computed(() => {
    this.i18n.lang();
    return toBankRows(this.i18n, this.items(), this.regionalFormat, this.parentNames());
  });

  /**
   * Forwards the order a sortable header asks for, in the server's terms.
   * @param event the header the kit sorted by, with its direction
   */
  onHeaderSort(event: BankTableSortEvent): void {
    const field = SORT_FIELD_BY_COLUMN[event.key];
    if (field) {
      this.sortChange.emit({ field, direction: event.direction });
    }
  }

  /**
   * Forwards the question of a clicked row.
   * @param row the clicked row
   */
  onRowClick(row: GenericTableRow): void {
    const item = this.itemOf(row);
    if (item) {
      this.rowClick.emit(item);
    }
  }

  /**
   * Forwards an action chosen in the menu of a row, with its question.
   * @param action the chosen action
   * @param row the row it was chosen on
   */
  onAction(action: GenericTableAction, row: GenericTableRow): void {
    const item = this.itemOf(row);
    if (item) {
      this.action.emit({ id: action.id, item });
    }
  }

  /**
   * Tone of the type badge of a row.
   * @param row a row of the table
   * @returns the tone of its question type
   */
  toneOf(row: GenericTableRow): Tone {
    const item = this.itemOf(row);
    return item ? typeTone(item.type) : 'neutral';
  }

  /**
   * Whether the question of a row is in some quiz.
   * @param row a row of the table
   * @returns true when a quiz holds a copy of it
   */
  isUsed(row: GenericTableRow): boolean {
    return (this.itemOf(row)?.usedInContents ?? 0) > 0;
  }

  /**
   * The question a row stands for.
   * @param row a row of the table
   * @returns its question, or undefined when it is not on this page
   */
  private itemOf(row: GenericTableRow): TheoryItemSummary | undefined {
    return this.items().find(item => item.itemId === row['itemId']);
  }
}
