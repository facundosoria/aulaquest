import { NgTemplateOutlet, isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  ElementRef,
  Injector,
  TemplateRef,
  DestroyRef,
  PLATFORM_ID,
  afterNextRender,
  booleanAttribute,
  computed,
  contentChild,
  contentChildren,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { uniqueId } from '../a11y/ids';
import { ToCsvOptions, toCsv } from '../csv/csv';
import { GenericDropdown, GenericMenuItem } from '../dropdown/dropdown';
import { GenericIcon } from '../icon/icon';
import { GenericPagination } from '../pagination/pagination';
import { GenericTooltip } from '../tooltip/tooltip';
import { GenericIconName } from '../icon/icon-names';
import { Tone } from '../types';

export interface GenericTableColumn {
  key: string;
  header: string;
  sortable?: boolean;
  filterable?: boolean;
  align?: 'left' | 'center' | 'right';
  width?: string;
  /**
   * `'secondary'` columns are hidden while the table is `compact` (a narrow list). Keep the columns that identify a row (name, status) primary.
   */
  priority?: 'primary' | 'secondary';
  /**
   * Pins the column to the `start` or `end` edge while the table scrolls horizontally. Pinned
   * columns need a `width` or `minWidth`. The toggle column pins to the start whenever a column
   * does, and the actions column to the end, so the pinned edge stays contiguous.
   */
  sticky?: 'start' | 'end';
  /**
   * `'text'` adds a text field under the header that keeps the rows whose value for this column
   * contains the typed text (case-insensitive). Filters of several columns combine with AND, and
   * with the search box and the `filterable` selects.
   */
  filter?: 'text';
  /** Opts the column out of the pin button when the table has `pinnableColumns`. */
  pinnable?: boolean;
  /** Opts the column out of resizing when the table has `resizableColumns`. */
  resizable?: boolean;
  /** Minimum width of the column (e.g. `'8rem'`); pinned columns usually need one. */
  minWidth?: string;
  /** Short explanatory help text displayed as a tooltip on an info button in the header. */
  help?: string;
  /** Function returning a CSS color token for a leading dot in this column's cell. */
  dot?: (row: GenericTableRow) => string | null | undefined;
}

/** Theme accent a table row can be highlighted with; resolves to `--accent-<name>-fill`. */
/** Texts of the pager built into `GenericTable`; mirrors the text inputs of `GenericPagination`. */
export interface GenericTablePaginationLabels {
  noun?: string;
  showingLabel?: string;
  ofLabel?: string;
  pageSizeLabel?: string;
  navLabel?: string;
  previousLabel?: string;
  nextLabel?: string;
  pageLabel?: string;
  /** Text of the "Other" entry of the page-size select (with `allowCustomPageSize`). */
  customPageSizeOptionLabel?: string;
}

export type GenericTableRowTone = Exclude<Tone, 'neutral'>;

export type GenericTableRow = Record<string, string | number | boolean | null>;

/** A per-row action button rendered in the table's actions column. */
export interface GenericTableAction {
  /** Unique identifier, used to tell actions apart in `actionClick`. */
  id: string;
  /** Visible label, also used as the button's accessible name. */
  label: string;
  /** Icon shown before the label in `'buttons'` mode; the ⋮ menu shows labels only. */
  icon?: GenericIconName;
  /** Renders the action with danger styling. */
  danger?: boolean;
  /** Hides the action without removing it from the list. */
  hidden?: boolean;
}

/**
 * Custom cell content for one column of `generic-table`. Put it on an `ng-template` inside the
 * table, named after the column key; the row is the implicit context (`let-row`).
 *
 * ```html
 * <ng-template genericTableCell="status" let-row><generic-badge>{{ row.status }}</generic-badge></ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericTableCell]' })
export class GenericTableCell {
  /** Key of the column this template renders. */
  readonly key = input.required<string>({ alias: 'genericTableCell' });
  readonly template = inject<TemplateRef<{ $implicit: GenericTableRow }>>(TemplateRef);
}

/**
 * Full-width detail content shown under an expanded row of `generic-table`. Put it on an
 * `ng-template` inside the table; the row is the implicit context (`let-row`). Expansion is only
 * available when the table also has a `rowKey`.
 *
 * ```html
 * <ng-template genericTableRowDetail let-row><p>{{ row.description }}</p></ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericTableRowDetail]' })
export class GenericTableRowDetail {
  readonly template = inject<TemplateRef<{ $implicit: GenericTableRow }>>(TemplateRef);
}

/**
 * Full-width separator content for `generic-table`. Put it on an `ng-template` inside the table;
 * the row is the implicit context (`let-row`). Rows that `separatorRow` accepts render this
 * template in a single cell spanning every column, instead of one cell per column.
 *
 * ```html
 * <ng-template genericTableSeparator let-row><strong>{{ row.label }}</strong></ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericTableSeparator]' })
export class GenericTableSeparator {
  readonly template = inject<TemplateRef<{ $implicit: GenericTableRow }>>(TemplateRef);
}

/** A transient highlight request for a row, matched against the table's `rowKey` value. */
export interface GenericTableRowHighlight {
  /** `rowKey` value of the row to highlight. Keys that are not on the rendered page are ignored. */
  readonly key: string | number;
  /** Identity of the event: a new `eventId` for the same key restarts the highlight. */
  readonly eventId: string | number;
  /** Semantic tone of the marker. Defaults to `primary`. */
  readonly tone?: GenericTableRowTone;
  /** Optional visually hidden text announced at the start of the row (localized by the consumer). */
  readonly label?: string;
}

/** Active state of a row highlight, as the template reads it. */
export interface GenericTableActiveHighlight {
  readonly eventId: string | number;
  readonly tone: GenericTableRowTone;
  readonly label: string | null;
  /** Alternates 0/1 per event so the CSS animation restarts for the same row. */
  readonly phase: 0 | 1;
}

const DEFAULT_ROW_TONE_LABELS: Record<GenericTableRowTone, string> = {
  primary: 'Destacada',
  secondary: 'Destacada',
  gold: 'Advertencia',
  success: 'Correcta',
  danger: 'Con error',
};

@Component({
  selector: 'generic-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericDropdown, GenericIcon, GenericPagination, GenericTooltip, NgTemplateOutlet],
  templateUrl: './table.html',
  styleUrl: './table.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericTable {
  readonly columns = input<GenericTableColumn[]>([]);
  readonly rows = input<GenericTableRow[]>([]);
  readonly searchable = input(true);
  readonly searchPlaceholder = input('Buscar...');
  /** Rows per page; 10 like `generic-pagination` (two-way, updated by the page-size select). */
  readonly pageSize = model(10);
  /**
   * Choices for the rows-per-page select of the built-in pager. Empty (default) hides it. Picking a
   * size emits `pageSizeChange` and returns to page `0`; in external pagination reload that page.
   */
  readonly pageSizeOptions = input<number[]>([]);
  /**
   * Adds an "Other" entry to the rows-per-page select that reveals a number field. On by default
   * whenever `pageSizeOptions` is set. A typed size behaves like a picked one: it emits
   * `pageSizeChange` and returns to page `0`.
   *
   * @deprecated Setting it to `false` keeps the old fixed-list picker, which will be removed.
   * Leave it unset.
   */
  readonly allowCustomPageSize = input(true, { transform: booleanAttribute });
  /** Lower bound of a typed page size. */
  readonly minPageSize = input(1);
  /** Upper bound of a typed page size; set it to the backend cap. */
  readonly maxPageSize = input(100);
  /** Accessible name of the typed page-size field. */
  readonly customPageSizeLabel = input('Cantidad por página');
  /** Message for a typed size that is not an integer within bounds; empty uses a neutral one. */
  readonly customPageSizeInvalidLabel = input('');
  readonly emptyMessage = input('Sin resultados');
  /** Zebra-stripes the even body rows. */
  readonly striped = input(false);
  /** Header text of the actions column. */
  readonly actionsHeader = input('Acciones');
  /** Actions rendered on every row. */
  readonly actions = input<GenericTableAction[]>([]);
  /** How row actions render: inline buttons (default) or a ⋮ menu per row. */
  readonly actionsMode = input<'buttons' | 'menu'>('buttons');
  /** Column whose value names each row's ⋮ menu ("Acciones: Ana Torres"). Defaults to the first column. */
  readonly actionsLabelKey = input<string>();

  /**
   * Shows only the primary columns and no actions column, so the table works as a narrow list. Search and filters still cover every column.
   */
  readonly compact = input(false, { transform: booleanAttribute });

  /** Accessible name of the table, rendered as a visually hidden `<caption>`. */
  /** Footer row rendered in `<tfoot>`, e.g. a 'Resultado total' summary row. */
  readonly footerRow = input<GenericTableRow | null>(null);
  /** Enables or disables the slide-in animation when expanding a detail row. Defaults to true. */
  readonly detailAnimation = input(true, { transform: booleanAttribute });
  readonly caption = input('');
  /**
   * Column key whose value identifies each row (e.g. `'id'`). Required for expandable rows; the
   * expanded state follows this key across sorting, filtering and paging.
   */
  readonly rowKey = input('');
  /**
   * Keys of the expanded rows. Two-way bindable (`[(expandedRowKeys)]`) to control expansion,
   * e.g. to open a row from a deep link; also works unbound.
   */
  readonly expandedRowKeys = model<string[]>([]);
  /** Decides which rows can expand. Rows it rejects render no toggle. All rows by default. */
  readonly rowExpandable = input<((row: GenericTableRow) => boolean) | null>(null);
  /** Accessible name of the toggle of a collapsed row. */
  readonly expandLabel = input('Mostrar detalle');
  /** Accessible name of the toggle of an expanded row. */
  readonly collapseLabel = input('Ocultar detalle');
  /** Visually hidden header text of the toggle column. */
  readonly expandHeader = input('Detalle');
  /**
   * `rowKey` value of the row whose detail is open. That row is
   * highlighted and marked `aria-current`. Needs a `rowKey`.
   */
  readonly selectedRowKey = input<string | null>(null);
  /**
   * Renders a leading checkbox column for row and bulk selection. Needs a `rowKey`: a position in
   * `rows` does not identify a row across pages or data changes, so without one the boxes are
   * disabled.
   */
  readonly selectable = input(false, { transform: booleanAttribute });
  /** Keys of the currently selected rows (two-way bindable via `[(selectedRowKeys)]`). */
  readonly selectedRowKeys = model<string[]>([]);
  /** Optional predicate that disables selection for specific rows. */
  readonly selectionDisabled = input<((row: GenericTableRow) => boolean) | null>(null);
  /** Accessible name of the header "select all" checkbox. */
  readonly selectAllLabel = input('Seleccionar todas las filas');
  /** Optional custom builder for each row checkbox's accessible name. */
  readonly selectRowLabel = input<((row: GenericTableRow) => string) | null>(null);
  /** Builds the polite live-region announcement when the selection count changes. */
  readonly selectionAnnouncementLabel = input<(count: number) => string>(count =>
    count === 1 ? '1 fila seleccionada' : `${count} filas seleccionadas`,
  );
  /** Emits the updated list of selected row keys whenever the user toggles row or bulk selection. */
  readonly selectionChange = output<string[]>();
  /** Keeps at most one row expanded: opening one collapses the others. */
  readonly singleExpand = input(false, { transform: booleanAttribute });
  /**
   * Expands and collapses a row by clicking anywhere on it (or Enter/Space while it has focus);
   * Escape collapses it. Clicks on buttons and links inside the row keep their own behavior.
   */
  readonly expandOnRowClick = input(false, { transform: booleanAttribute });
  /**
   * Draws the ▸ toggle column. With `false` rows only expand from outside (`expandedRowKeys`), e.g.
   * from a "Ver detalles" action in the ⋮ menu, and clicking a row does nothing.
   */
  readonly expandToggle = input(true, { transform: booleanAttribute });
  /** Text shown, muted, in cells with no value. */
  readonly emptyCell = input('—');
  /**
   * Caps the height of the table (any CSS length, e.g. `'60vh'`) and scrolls the body inside its
   * own box. The scroll box becomes keyboard-focusable and is named by `caption` or
   * `scrollLabel`, so keyboard users can scroll it.
   */
  readonly maxHeight = input('');
  /** Keeps the header row in place while the body scrolls. Needs `maxHeight`. */
  readonly stickyHeader = input(false, { transform: booleanAttribute });
  /** Accessible name of the scroll box when `maxHeight` is set and there is no `caption`. */
  readonly scrollLabel = input('Tabla desplazable');

  /**
   * Highlights a row: return a tone for the rows that need attention (e.g. rows that differ from
   * the expected result) and `null` or `'neutral'` for the rest (both render a plain row). The tint is never the only signal: the row also
   * gets a left bar and a visually hidden text marker (`rowToneLabels`) in its first cell.
   */
  readonly rowTone = input<
    ((row: GenericTableRow) => GenericTableRowTone | 'neutral' | null) | null
  >(null);
  /** Visually hidden marker announced at the start of a toned row; override it per tone. */
  readonly rowToneLabels = input<Partial<Record<GenericTableRowTone, string>>>({});

  /**
   * Opt-in transient highlight of rows, keyed by `rowKey` (needs one). A new `eventId` for the same
   * key restarts the highlight; keys not on the rendered page are ignored and pagination is never
   * touched. It is not color-only: the row gets a left marker bar plus the optional visually hidden
   * `label`. With `prefers-reduced-motion: reduce` the marker is static for its lifetime.
   * No live-region announcement is made. Remove an entry from the input to clear it early.
   */
  readonly rowHighlights = input<readonly GenericTableRowHighlight[]>([]);
  /** Lifetime of a row highlight in milliseconds. `0` keeps it until the entry is removed. Changing it does not reschedule already-active highlights. */
  readonly rowHighlightDuration = input(4500);

  /**
   * Marks data rows that render as a full-width separator (e.g. a cutoff line) using the
   * `genericTableSeparator` template instead of regular cells. Needs that template.
   *
   * Separators are pass-through rows, not data: they are not counted in `pageSize`, the page
   * count or the "Mostrando x de y" range, and they keep their position relative to the data rows
   * around them. They only show in the natural order: while a client-side sort, a search or a
   * filter is active they are hidden, because their position stops meaning anything. With
   * `manualSort` they stay, since the rows are rendered exactly as received. A separator is shown
   * on the page of the data row that follows it (trailing ones on the last page). In external
   * pagination the `rows` you pass are rendered as they come, separators included.
   */
  readonly separatorRow = input<((row: GenericTableRow) => boolean) | null>(null);
  /**
   * Renders each separator as a row group header: a `th scope="rowgroup"` that opens its own
   * `<tbody>`, followed by the data rows it groups, so assistive technology reads a cell together
   * with its group. Off by default, which keeps the single `<tbody>` with a `td` separator. Rows
   * before the first separator form a headerless group.
   */
  readonly separatorAsRowGroup = input(false, { transform: booleanAttribute });
  /**
   * Total number of data rows across all pages. Setting it switches on external pagination:
   * `rows` is already the current page, so the table does not slice it; the page count is
   * `ceil(total / pageSize)`. Leave it `undefined` (default) for client-side pagination.
   */
  readonly total = input<number | undefined>(undefined);
  /**
   * Zero-based current page, like `generic-pagination` (two-way, `[(page)]`). In external
   * pagination it is the source of truth: load that page's rows and pass them as `rows`. A search
   * or a filter change resets it to `0`, which is emitted so the consumer can reload.
   */
  readonly page = model(0);

  /** Cell templates projected by the consumer; columns without one show the plain value. */
  readonly cellTemplates = contentChildren(GenericTableCell);
  /** Separator template projected by the consumer, if any. */
  readonly separatorTemplate = contentChild(GenericTableSeparator);
  /** Detail template projected by the consumer, if any. */
  readonly rowDetail = contentChild(GenericTableRowDetail);

  readonly rowClick = output<GenericTableRow>();
  readonly sortChange = output<{ key: string; direction: 'asc' | 'desc' }>();
  /** Emits the row and the clicked action (button or ⋮ menu entry). Does not trigger `rowClick`. */
  readonly actionClick = output<{ row: GenericTableRow; action: GenericTableAction }>();

  readonly query = signal('');
  /**
   * Key of the column the header shows as sorted (two-way, `[(sortKey)]`). Internal clicks update
   * it; in `manualSort` mode the consumer can also set it to reflect an order applied elsewhere.
   * Reload from `sortChange`, not from `sortKeyChange`: the key and the direction emit separately.
   */
  readonly sortKey = model('');
  /** Direction of the sorted column (two-way, `[(sortDir)]`); see `sortKey`. Reload from `sortChange`. */
  readonly sortDir = model<'asc' | 'desc'>('asc');
  /**
   * Manual (server-side) sort. When `true` the table never reorders the rows it receives: header
   * clicks only update `sortKey`/`sortDir` and emit `sortChange`, and the consumer reloads sorted rows.
   */
  readonly manualSort = input(false, { transform: booleanAttribute });

  /**
   * Renders only the rows near the viewport of the scroll box, for pages of thousands of rows.
   * Needs `maxHeight` and rows of one fixed height (`rowHeight`); it is ignored (the table renders
   * every row) with expandable rows, `groupBy` or `separatorAsRowGroup`. Rows keep their position
   * for assistive technology through `aria-rowcount` and `aria-rowindex`. Set a large `pageSize`
   * (or no pager) to take advantage of it.
   */
  readonly virtualScroll = input(false, { transform: booleanAttribute });
  /** Height in px of every body row while `virtualScroll` is on. */
  readonly rowHeight = input(41);
  /** Extra rows rendered above and below the viewport. */
  readonly virtualOverscan = input(6);
  private readonly scrollTop = signal(0);
  private readonly viewportHeight = signal(0);
  private readonly wrapElement = viewChild<ElementRef<HTMLElement>>('wrapEl');

  /**
   * Key of the column whose value groups the rows of the page under collapsible group headers.
   * Rows with the same value gather under the first one's position, keeping their sorted order.
   * Empty (default) leaves the table flat. It takes precedence over `separatorAsRowGroup`, and
   * separators are not rendered while grouping.
   */
  readonly groupBy = input('');
  /** Keys of the collapsed groups (two-way, `[(collapsedGroups)]`); a group's key is its value. */
  readonly collapsedGroups = model<string[]>([]);
  /** Builds the text of a group header from the group value and its number of rows on the page. */
  readonly groupHeaderLabel = input<(value: string, count: number) => string>(
    (value, count) => `${value || '—'} (${count})`,
  );
  /** Accessible name of the toggle of a collapsed group, built from the header text. */
  readonly expandGroupLabel = input<(header: string) => string>(
    header => `Mostrar el grupo ${header}`,
  );
  /** Accessible name of the toggle of an expanded group, built from the header text. */
  readonly collapseGroupLabel = input<(header: string) => string>(
    header => `Ocultar el grupo ${header}`,
  );
  /**
   * Adds a pin button to every column header that cycles the column through pinned to the start,
   * pinned to the end and unpinned. Opt out per column with `pinnable: false`. The choice
   * overrides the column's own `sticky`. Pinned columns need a `width` or `minWidth`.
   */
  readonly pinnableColumns = input(false, { transform: booleanAttribute });
  /**
   * Pin choices by column key (two-way, `[(columnPins)]`): `'start'`, `'end'`, or `null` for a
   * column unpinned on purpose. A column missing here keeps its own `sticky`.
   */
  readonly columnPins = model<Record<string, 'start' | 'end' | null>>({});
  /** Builds the accessible name of a pin button from the header and the state it switches to. */
  readonly pinLabel = input<(header: string, next: 'start' | 'end' | null) => string>(
    (header, next) =>
      next === 'start'
        ? `Fijar la columna ${header} al inicio`
        : next === 'end'
          ? `Fijar la columna ${header} al final`
          : `Soltar la columna ${header}`,
  );
  /** Builds the polite announcement after a column is pinned or unpinned. */
  readonly pinAnnouncementLabel = input<(header: string, pin: 'start' | 'end' | null) => string>(
    (header, pin) =>
      pin === 'start'
        ? `Columna ${header} fijada al inicio`
        : pin === 'end'
          ? `Columna ${header} fijada al final`
          : `Columna ${header} suelta`,
  );
  /** Emits the column key and its new pin after the pin button is used. */
  readonly columnPinChange = output<{ key: string; pin: 'start' | 'end' | null }>();

  /**
   * Adds a drag handle to the right edge of every column header (opt out per column with
   * `resizable: false`). The handle is a focusable separator: Arrow Left/Right resize by
   * 10px (50px with Shift), Home and End jump to the minimum and maximum width.
   */
  readonly resizableColumns = input(false, { transform: booleanAttribute });
  /** Smallest width in px a column can be resized to. */
  readonly minColumnWidth = input(48);
  /** Largest width in px a column can be resized to. */
  readonly maxColumnWidth = input(1200);
  /**
   * Widths in px of the resized columns by key (two-way, `[(columnWidths)]`), e.g. to persist them.
   * A column missing here keeps its `width`.
   */
  readonly columnWidths = model<Record<string, number>>({});
  /** Builds the accessible name of a column's resize handle from its header. */
  readonly resizeHandleLabel = input<(header: string) => string>(
    header => `Cambiar el ancho de la columna ${header}`,
  );
  /** Emits the column key and its new width in px after every resize step. */
  readonly columnResize = output<{ key: string; width: number }>();
  private resizing: { key: string; startX: number; startWidth: number } | null = null;

  /**
   * Shows an "export CSV" button in the toolbar. It downloads every row left after search, filters
   * and sort (all pages, separators excluded) with all `columns`. Browser only; no request is made.
   */
  readonly exportable = input(false, { transform: booleanAttribute });
  /** File name of the download; `.csv` is appended when missing. */
  readonly exportFileName = input('tabla.csv');
  /** Visible text and accessible name of the export button. */
  readonly exportLabel = input('Exportar CSV');
  /** `toCsv` options of the export. Defaults to a UTF-8 BOM (Excel) and formula escaping. */
  readonly exportOptions = input<ToCsvOptions>({ bom: true, escapeFormulas: true });
  /** Builds the polite announcement after an export. */
  readonly exportAnnouncementLabel = input<(count: number) => string>(count =>
    count === 1 ? 'Se exportó 1 fila' : `Se exportaron ${count} filas`,
  );
  /** Emits the file name and the exported row count after the export button is used. */
  readonly exportCsv = output<{ fileName: string; rowCount: number }>();
  readonly filters = signal<Record<string, string>>({});
  /** Typed values of the per-column text filters by column key (two-way, `[(columnFilterValues)]`). */
  readonly columnFilterValues = model<Record<string, string>>({});
  /** Builds the accessible name of a column's text filter from its header. */
  readonly columnFilterLabel = input<(header: string) => string>(header => `Filtrar por ${header}`);
  /** Builds the polite announcement of the row count after a column filter changes. */
  readonly columnFilterAnnouncementLabel = input<(count: number) => string>(count =>
    count === 1 ? '1 fila' : `${count} filas`,
  );

  helpAriaLabel(col: GenericTableColumn): string {
    return col.header ? `Qué muestra la columna ${col.header}` : 'Ayuda de la columna';
  }

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly tableElement = viewChild<ElementRef<HTMLTableElement>>('tableEl');
  private readonly destroyRef = inject(DestroyRef);
  private readonly activeHighlights = signal<ReadonlyMap<string, GenericTableActiveHighlight>>(
    new Map(),
  );
  private readonly highlightTimers = new Map<string, ReturnType<typeof setTimeout>>();
  /** Last event already shown (and ended) per key, so an expired event is not replayed. */
  private readonly endedHighlights = new Map<string, string | number>();
  private readonly platformId = inject(PLATFORM_ID);
  private readonly announcer = inject(GenericLiveAnnouncer);
  /** Pixel offset of each pinned column from its edge (keys: column keys, `__toggle`, `__actions`). */
  private readonly stickyOffsets = signal<Record<string, number>>({});
  private resizeObserver: ResizeObserver | null = null;
  private readonly injector = inject(Injector);
  private readonly idBase = uniqueId('generic-table');
  /** Focused control, to recover focus if its row or detail goes away. */
  private focusedKey: string | null = null;
  private focusedElement: HTMLElement | null = null;
  /**
   * Expanded keys already seen. Toggles update it synchronously, so only keys added from outside
   * (e.g. a deep link) count as new and get revealed; a toggle never replaces a pending deep link.
   */
  private knownExpandedKeys = new Set<string>();
  /** Keys present in the last non-empty `rows`, to notice rows removed from the data. */
  private previousRowKeys = new Set<string>();
  /** Key of a row expanded from outside that still has to be brought into the current page. */
  private readonly revealKey = signal<string | null>(null);

  /** Whether pagination is controlled from outside (`total` is set). */
  readonly externalPagination = computed(() => this.total() !== undefined);

  /** Whether rows can expand: needs both a `rowKey` and a projected detail template. */
  readonly expansionEnabled = computed(() => !!this.rowKey() && !!this.rowDetail());

  /**
   * Whether the ▸ toggle column renders. With `expandOnRowClick` the whole row is the toggle (it
   * carries `aria-expanded`), so the column is left out.
   */
  readonly toggleColumn = computed(
    () => this.expansionEnabled() && this.expandToggle() && !this.expandOnRowClick(),
  );

  /**
   * Whether an open detail draws its own ✕ button: only when nothing else on screen closes it
   * (no ▸ toggle and no click on the row).
   */
  readonly detailClose = computed(
    () => this.expansionEnabled() && !this.toggleColumn() && !this.expandOnRowClick(),
  );

  /** Expanded keys in effect; with `singleExpand` only the last one, even when set from outside. */
  private readonly expandedSet = computed(() => {
    const keys = this.expandedRowKeys();
    return new Set(this.singleExpand() ? keys.slice(-1) : keys);
  });

  private readonly templateByKey = computed(
    () => new Map(this.cellTemplates().map(cell => [cell.key(), cell.template])),
  );

  /** Columns rendered right now: all of them, or only the primary ones while `compact`. */
  readonly visibleColumns = computed(() => {
    const columns = this.compact()
      ? this.columns().filter(col => col.priority !== 'secondary')
      : this.columns();
    const pins = this.columnPins();
    if (!Object.keys(pins).length) return columns;
    return columns.map(col =>
      col.key in pins ? { ...col, sticky: pins[col.key] ?? undefined } : col,
    );
  });

  readonly filterableColumns = computed(() => this.columns().filter(col => col.filterable));

  readonly visibleActions = computed(() => this.actions().filter(action => !action.hidden));

  /** Visible actions as entries of each row's ⋮ menu. */
  readonly menuItems = computed<GenericMenuItem[]>(() =>
    this.visibleActions().map(({ id, label, danger }) => ({ id, label, danger })),
  );

  /** Whether the actions column renders: at least one visible action and not `compact`. */
  readonly actionsColumnVisible = computed(
    () => !this.compact() && this.visibleActions().length > 0,
  );

  /** Whether the body scrolls inside its own box (`maxHeight` set). */
  readonly scrolls = computed(() => !!this.maxHeight());

  /** Whether the body renders only the rows near the viewport. */
  readonly virtualActive = computed(
    () =>
      this.virtualScroll() &&
      this.scrolls() &&
      this.rowHeight() > 0 &&
      !this.groupBy() &&
      !this.expansionEnabled() &&
      !this.separatorAsRowGroup(),
  );
  private readonly hasStartPins = computed(() =>
    this.visibleColumns().some(col => col.sticky === 'start'),
  );
  private readonly hasEndPins = computed(() =>
    this.visibleColumns().some(col => col.sticky === 'end'),
  );
  /** The selection column pins to the start when any data column does. */
  readonly selectSticky = computed(() => this.selectable() && this.hasStartPins());
  /** The toggle column pins to the start when any data column does. */
  readonly toggleSticky = computed(() => this.toggleColumn() && this.hasStartPins());
  /** The actions column pins to the end when any data column does. */
  readonly actionsSticky = computed(() => this.actionsColumnVisible() && this.hasEndPins());
  /** Whether the table needs the sticky-friendly border model. */
  readonly stickyActive = computed(
    () => (this.stickyHeader() && this.scrolls()) || this.hasStartPins() || this.hasEndPins(),
  );

  readonly colCount = computed(
    () =>
      this.visibleColumns().length +
      (this.actionsColumnVisible() ? 1 : 0) +
      (this.toggleColumn() ? 1 : 0) +
      (this.selectable() ? 1 : 0),
  );

  readonly detailColspan = computed(
    () => this.colCount() - (this.toggleColumn() ? 1 : 0) - (this.selectable() ? 1 : 0),
  );

  readonly filterOptions = computed(() => {
    const map: Record<string, string[]> = {};
    for (const col of this.filterableColumns()) {
      const values = new Set(
        this.rows()
          .filter(row => !this.isSeparator(row))
          .map(row => String(row[col.key] ?? '')),
      );
      map[col.key] = Array.from(values).sort();
    }
    return map;
  });

  readonly filtered = computed(() => {
    const q = this.query().trim().toLowerCase();
    const active = this.filters();
    const typed = Object.entries(this.columnFilterValues())
      .map(([key, value]) => [key, value.trim().toLowerCase()] as const)
      .filter(([, value]) => !!value);
    const narrowed = !!q || typed.length > 0 || Object.values(active).some(Boolean);
    return this.rows().filter(row => {
      if (this.isSeparator(row)) return !narrowed;
      for (const [key, value] of Object.entries(active)) {
        if (value && String(row[key] ?? '') !== value) return false;
      }
      for (const [key, value] of typed) {
        if (
          !String(row[key] ?? '')
            .toLowerCase()
            .includes(value)
        )
          return false;
      }
      if (!q) return true;
      return this.columns().some(col =>
        String(row[col.key] ?? '')
          .toLowerCase()
          .includes(q),
      );
    });
  });

  readonly sorted = computed(() => {
    const key = this.sortKey();
    const dir = this.sortDir() === 'asc' ? 1 : -1;
    if (!key || this.manualSort()) return [...this.filtered()];
    const rows = this.filtered().filter(row => !this.isSeparator(row));
    return rows.sort((a, b) => {
      const av = a[key];
      const bv = b[key];
      if (typeof av === 'number' && typeof bv === 'number') return (av - bv) * dir;
      return String(av ?? '').localeCompare(String(bv ?? ''), 'es') * dir;
    });
  });

  /** Data rows left after search, filters and sort: separators are not counted. */
  readonly dataCount = computed(() => this.sorted().filter(row => !this.isSeparator(row)).length);

  /** Rows the pager counts: `total` in external mode, else the data rows left after filtering. */
  readonly countedRows = computed(() => {
    const total = this.total();
    return total === undefined ? this.dataCount() : Math.max(0, Math.floor(total) || 0);
  });

  readonly pageCount = computed(() =>
    Math.max(1, Math.ceil(this.countedRows() / Math.max(1, this.pageSize()))),
  );

  /**
   * One-based current page kept inside the available pages (display only: the `page` model is
   * never rewritten, so an out-of-range value from the consumer is left alone).
   */
  readonly currentPage = computed(() => Math.min(Math.max(this.page(), 0) + 1, this.pageCount()));

  readonly pageRows = computed(() => {
    const all = this.sorted();
    if (this.dataCount() === 0) return [];
    // External rows are already the current page.
    if (this.externalPagination()) return all;
    const size = this.pageSize();
    const start = (this.currentPage() - 1) * size;
    const end = start + size;
    const out: GenericTableRow[] = [];
    let pending: GenericTableRow[] = [];
    let index = 0;
    for (const row of all) {
      if (this.isSeparator(row)) {
        pending.push(row);
        continue;
      }
      if (index >= start && index < end) out.push(...pending, row);
      pending = [];
      index++;
    }
    // Separators after the last data row belong to the last page.
    if (end >= index) out.push(...pending);
    return out;
  });

  /**
   * `pageRows` split at each separator, for `separatorAsRowGroup`. A group that continues from the
   * previous page takes that page's separator as its header, so its rows never sit in a group
   * with no name.
   */
  readonly pageGroups = computed(() => {
    const groups: { separator: GenericTableRow | null; rows: GenericTableRow[] }[] = [];
    for (const row of this.pageRows()) {
      if (this.isSeparator(row)) groups.push({ separator: row, rows: [] });
      else if (groups.length) groups[groups.length - 1].rows.push(row);
      else groups.push({ separator: null, rows: [row] });
    }
    const first = groups[0];
    if (first && !first.separator) {
      const all = this.sorted();
      for (let i = all.indexOf(first.rows[0]) - 1; i >= 0; i--) {
        if (this.isSeparator(all[i])) {
          first.separator = all[i];
          break;
        }
      }
    }
    return groups;
  });

  /** First and one-past-last indexes of the rows rendered while virtual scrolling. */
  private readonly virtualRange = computed(() => {
    const total = this.pageRows().length;
    const height = this.rowHeight();
    const overscan = Math.max(0, this.virtualOverscan());
    const viewport = this.viewportHeight() || 600;
    let start = Math.max(0, Math.floor(this.scrollTop() / height) - overscan);
    // The top spacer is the first child of the body, so an odd start keeps `nth-child` zebra
    // stripes on the same rows as without it.
    if (start > 0 && start % 2 === 0) start -= 1;
    start = Math.min(start, Math.max(0, total - 1));
    const end = Math.min(total, Math.ceil((this.scrollTop() + viewport) / height) + overscan);
    return { start, end: Math.max(end, start) };
  });

  /** Rows drawn in the body: the window around the viewport while virtual, else all of them. */
  readonly renderedRows = computed(() => {
    const rows = this.pageRows();
    if (!this.virtualActive()) return rows;
    const { start, end } = this.virtualRange();
    return rows.slice(start, end);
  });

  /** Height in px of the spacer standing in for the rows above the window. */
  readonly topSpacer = computed(() =>
    this.virtualActive() ? this.virtualRange().start * this.rowHeight() : 0,
  );

  /** Height in px of the spacer standing in for the rows below the window. */
  readonly bottomSpacer = computed(() =>
    this.virtualActive()
      ? (this.pageRows().length - this.virtualRange().end) * this.rowHeight()
      : 0,
  );

  /** Number of rows including the header (and footer), for `aria-rowcount` while virtual. */
  readonly ariaRowCount = computed(() =>
    this.virtualActive() ? this.pageRows().length + 1 + (this.footerRow() ? 1 : 0) : null,
  );

  /** One-based position of a row in the table (the header is row 1), while virtual. */
  ariaRowIndex(row: GenericTableRow): number | null {
    if (!this.virtualActive()) return null;
    const index = this.pageRowIndex().get(row);
    return index === undefined ? null : index + 2;
  }

  /** Position of every page row, built once per page so each rendered row looks it up in O(1). */
  private readonly pageRowIndex = computed(
    () => new Map(this.pageRows().map((row, index) => [row, index] as const)),
  );

  /** Tracks the scroll position of the scroll box while virtual scrolling. */
  onVirtualScroll(event: Event): void {
    if (!this.virtualActive()) return;
    const wrap = event.currentTarget as HTMLElement;
    this.scrollTop.set(wrap.scrollTop);
    this.viewportHeight.set(wrap.clientHeight);
  }

  /** `pageRows` gathered by the value of `groupBy`, in order of first appearance. */
  readonly rowGroups = computed(() => {
    const key = this.groupBy();
    if (!key) return [];
    const groups = new Map<string, GenericTableRow[]>();
    for (const row of this.pageRows()) {
      if (this.isSeparator(row)) continue;
      const value = String(row[key] ?? '');
      const bucket = groups.get(value);
      if (bucket) bucket.push(row);
      else groups.set(value, [row]);
    }
    return Array.from(groups, ([value, rows]) => ({ value, rows }));
  });

  /** Whether the group with this value is collapsed. */
  isGroupCollapsed(value: string): boolean {
    return this.collapsedGroups().includes(value);
  }

  /** Collapses or expands a group. */
  toggleGroup(value: string): void {
    this.collapsedGroups.update(keys =>
      keys.includes(value) ? keys.filter(k => k !== value) : [...keys, value],
    );
  }

  /** Track key of a group of `pageGroups`: its separator, or a fixed key for a headerless one. */
  trackGroup(group: { separator: GenericTableRow | null }, index: number): string | number {
    return group.separator ? this.trackRow(group.separator, index) : 'headerless';
  }

  /**
   * Builds the visually hidden range announcement from the one-based `from`/`to` rows and the
   * `total`. Override it to translate or reword the default "Mostrando 1–10 de 95 filas".
   */
  readonly rangeLabel = input<(range: { from: number; to: number; total: number }) => string>(
    ({ from, to, total }) => `Mostrando ${from}–${to} de ${total} filas`,
  );

  /**
   * Texts of the built-in pager, forwarded to `generic-pagination` (same keys as its inputs).
   * Any key you omit keeps the Spanish default (`noun` defaults to "filas").
   */
  readonly paginationLabels = input<GenericTablePaginationLabels>({});

  /** Visually hidden range announced (`aria-live`) when an external page changes. */
  readonly rangeText = computed(() => {
    const total = this.countedRows();
    const size = this.pageSize();
    const from = total ? (this.currentPage() - 1) * size + 1 : 0;
    const to = Math.min(total, this.currentPage() * size);
    return this.rangeLabel()({ from, to, total });
  });

  private readonly selectedSet = computed(() => new Set(this.selectedRowKeys()));

  /** Selectable data rows on the current page. */
  readonly selectablePageRows = computed(() => this.pageRows().filter(row => this.canSelect(row)));

  /** Whether all selectable rows on the current page are selected. */
  readonly allSelected = computed(() => {
    const rows = this.selectablePageRows();
    const selected = this.selectedSet();
    return rows.length > 0 && rows.every(row => selected.has(this.keyOf(row)));
  });

  /** Whether some, but not all, selectable rows on the current page are selected. */
  readonly someSelected = computed(() => {
    const rows = this.selectablePageRows();
    const selected = this.selectedSet();
    return !this.allSelected() && rows.some(row => selected.has(this.keyOf(row)));
  });

  /** Polite live-region text announcing the current selection count. */
  readonly selectionAnnouncement = computed(() =>
    this.selectionAnnouncementLabel()(
      // Keys of rows that left `rows` (e.g. after a bulk delete) no longer count.
      this.rows().filter(row => this.isRowChecked(row)).length,
    ),
  );

  constructor() {
    // Pinned columns sit at the sum of the widths of the pinned columns before them, so measure
    // them after every render that can change which columns exist or how wide they are.
    effect(() => {
      this.visibleColumns();
      this.pageRows();
      this.selectSticky();
      this.toggleSticky();
      this.actionsSticky();
      if (!this.hasStartPins() && !this.hasEndPins()) {
        untracked(() => this.stickyOffsets.set({}));
        return;
      }
      afterNextRender(() => this.measureSticky(), { injector: this.injector });
    });
    // Read the height of the viewport once virtual scrolling is on, and when the box is resized.
    effect(() => {
      if (!this.virtualActive()) return;
      this.maxHeight();
      afterNextRender(
        () => {
          const wrap = this.wrapElement()?.nativeElement;
          if (!wrap) return;
          this.viewportHeight.set(wrap.clientHeight);
          this.scrollTop.set(wrap.scrollTop);
        },
        { injector: this.injector },
      );
    });
    afterNextRender(() => {
      const table = this.tableElement()?.nativeElement;
      if (!table || typeof ResizeObserver === 'undefined') return;
      this.resizeObserver = new ResizeObserver(() => this.measureSticky());
      this.resizeObserver.observe(table);
      this.destroyRef.onDestroy(() => this.resizeObserver?.disconnect());
    });
    effect(() => {
      const requests = this.rowHighlights();
      // Tracked so an active highlight is re-validated when its row leaves the rendered page.
      this.pageRows();
      untracked(() => this.syncHighlights(requests));
    });
    this.destroyRef.onDestroy(() => {
      for (const timer of this.highlightTimers.values()) clearTimeout(timer);
      this.highlightTimers.clear();
    });
    // After any change to the visible rows or their expansion (filtering, paging, data changes,
    // collapsing a detail), focus that fell to the document body is put back on the row's toggle,
    // or on the table when the row itself is gone.
    effect(() => {
      if (!this.expansionEnabled()) return;
      this.pageRows();
      this.expandedSet();
      afterNextRender(() => this.recoverFocus(), { injector: this.injector });
    });

    // Rows removed from the data take their expanded keys with them, so a row that comes back
    // (undo, re-fetch) starts collapsed. An empty `rows` is treated as loading and prunes nothing,
    // and keys that never matched a row stay, so a deep link can wait for its data.
    effect(() => {
      if (!this.rowKey()) return;
      const present = new Set(
        this.rows()
          .map(row => this.keyOf(row))
          .filter(Boolean),
      );
      if (!present.size) return;
      untracked(() => {
        const removed = [...this.previousRowKeys].filter(key => !present.has(key));
        this.previousRowKeys = present;
        if (!removed.length) return;
        for (const key of removed) this.knownExpandedKeys.delete(key);
        const keys = this.expandedRowKeys();
        const kept = keys.filter(key => !removed.includes(key));
        if (kept.length !== keys.length) this.expandedRowKeys.set(kept);
      });
    });

    // A row expanded from outside (e.g. a deep link) may live on another page: remember it, and
    // forget it again if that key is removed before the row shows up...
    effect(() => {
      const keys = this.expandedRowKeys();
      untracked(() => {
        const added = keys.filter(key => !this.knownExpandedKeys.has(key));
        this.knownExpandedKeys = new Set(keys);
        const pending = this.revealKey();
        if (added.length) this.revealKey.set(added[added.length - 1]);
        else if (pending !== null && !keys.includes(pending)) this.revealKey.set(null);
      });
    });

    // ...and resolve it once the row is in the data, which may arrive after the keys: jump to its
    // page, unless the row cannot expand or the current search/filters hide it. Either way the
    // reveal is settled, so a later search or refresh never jumps on its own.
    effect(() => {
      const key = this.revealKey();
      if (key === null || !this.expansionEnabled()) return;
      const row = this.rows().find(candidate => this.keyOf(candidate) === key);
      if (!row) return;
      untracked(() => {
        this.revealKey.set(null);
        if (!this.isRowExpandable(row)) return;
        // Externally paged rows are not all here: the consumer owns navigation.
        if (this.externalPagination()) return;
        const index = this.sorted()
          .filter(candidate => !this.isSeparator(candidate))
          .indexOf(row);
        if (index >= 0) this.page.set(Math.floor(index / this.pageSize()));
      });
    });
  }

  /** Offset in px of a pinned column from its edge; 0 until measured. */
  stickyOffset(key: string): number {
    return this.stickyOffsets()[key] ?? 0;
  }

  /** Reads the header cell widths and stacks pinned columns against their edge. */
  private measureSticky(): void {
    // The resize observer fires for every table; without pinned columns there is nothing to stack.
    if (!this.hasStartPins() && !this.hasEndPins()) return;
    const table = this.tableElement()?.nativeElement;
    if (!table) return;
    const cells = Array.from(table.querySelectorAll<HTMLElement>('thead th[data-col]'));
    const next: Record<string, number> = {};
    const stack = (pinned: HTMLElement[]) => {
      let offset = 0;
      for (const cell of pinned) {
        next[cell.dataset['col']!] = offset;
        offset += cell.getBoundingClientRect().width;
      }
    };
    stack(cells.filter(cell => cell.dataset['sticky'] === 'start'));
    stack(cells.filter(cell => cell.dataset['sticky'] === 'end').reverse());
    const current = this.stickyOffsets();
    const keys = Object.keys(next);
    const same =
      keys.length === Object.keys(current).length && keys.every(key => current[key] === next[key]);
    if (!same) this.stickyOffsets.set(next);
  }

  /** Identity of a row: its `rowKey` value, or an empty string without a `rowKey`. */
  keyOf(row: GenericTableRow): string {
    const key = this.rowKey();
    return key ? String(row[key] ?? '') : '';
  }

  /** Whether a row can be selected via its checkbox. */
  canSelect(row: GenericTableRow): boolean {
    if (!this.selectable() || this.isSeparator(row)) return false;
    const key = this.keyOf(row);
    if (!key) return false;
    return !(this.selectionDisabled()?.(row) ?? false);
  }

  /** Whether a row is currently checked in `selectedRowKeys`. */
  isRowChecked(row: GenericTableRow): boolean {
    if (!this.selectable()) return false;
    const key = this.keyOf(row);
    return !!key && this.selectedSet().has(key);
  }

  /** Accessible name of a row's selection checkbox. */
  rowSelectionLabel(row: GenericTableRow): string {
    const custom = this.selectRowLabel();
    if (custom) return custom(row);
    const labelKey = this.actionsLabelKey() || this.rowKey() || this.columns()[0]?.key;
    const name = labelKey ? this.cell(row, labelKey) : '';
    return name
      ? `Seleccionar ${name}`
      : `Seleccionar fila ${
          this.pageRows()
            .filter(r => !this.isSeparator(r))
            .indexOf(row) + 1
        }`;
  }

  /** Toggles selection of a single row and emits `selectionChange`. */
  toggleRowSelection(event: Event, row: GenericTableRow): void {
    event.stopPropagation();
    if (!this.canSelect(row)) return;
    const key = this.keyOf(row);
    const current = this.selectedRowKeys();
    const next = current.includes(key) ? current.filter(k => k !== key) : [...current, key];
    this.selectedRowKeys.set(next);
    this.selectionChange.emit(next);
  }

  /** Toggles selection of all selectable rows on the current page and emits `selectionChange`. */
  toggleSelectAll(event: Event): void {
    event.stopPropagation();
    const rows = this.selectablePageRows();
    if (!rows.length) return;
    const pageKeys = rows.map(row => this.keyOf(row));
    const pageKeySet = new Set(pageKeys);
    const current = this.selectedRowKeys();
    const next = this.allSelected()
      ? current.filter(k => !pageKeySet.has(k))
      : [...current, ...pageKeys.filter(k => !current.includes(k))];
    this.selectedRowKeys.set(next);
    this.selectionChange.emit(next);
  }

  /**
   * Whether a row is drawn highlighted: the one named by `selectedRowKey`, a checked row in
   * `selectable` mode, or an open row when it is "the one being viewed" (`singleExpand`, or no ▸ toggle).
   * Several open rows in a classic multi-expand table with toggles stay plain.
   */
  isHighlighted(row: GenericTableRow): boolean {
    const viewing = this.singleExpand() || !this.toggleColumn();
    return this.isSelected(row) || this.isRowChecked(row) || (viewing && this.isExpanded(row));
  }

  /** Whether a row is the one named by `selectedRowKey`. */
  isSelected(row: GenericTableRow): boolean {
    const selected = this.selectedRowKey();
    return selected !== null && !!this.rowKey() && this.keyOf(row) === selected;
  }

  /** Tone of a row, or `null` when `rowTone` is unset or returns nothing for it. */
  toneOf(row: GenericTableRow): GenericTableRowTone | null {
    const tone = this.rowTone()?.(row) ?? null;
    return tone === 'neutral' ? null : tone;
  }

  /** Active transient highlight of a row, or `null`. */
  highlightOf(row: GenericTableRow): GenericTableActiveHighlight | null {
    if (!this.rowKey()) return null;
    return this.activeHighlights().get(this.keyOf(row)) ?? null;
  }

  private syncHighlights(requests: readonly GenericTableRowHighlight[]): void {
    const current = this.activeHighlights();
    const visibleKeys = new Set<string>();
    for (const row of this.pageRows()) {
      if (this.isSeparator(row)) continue;
      const k = this.keyOf(row);
      if (k) visibleKeys.add(k);
    }
    const requestedKeys = new Set<string>();
    const next = new Map<string, GenericTableActiveHighlight>();
    for (const request of requests) {
      const key = String(request.key);
      requestedKeys.add(key);
      const previous = current.get(key);
      if (previous && previous.eventId === request.eventId) {
        if (visibleKeys.has(key)) {
          next.set(key, previous);
        } else {
          // The row left the page while active: end it for good so paging back does not revive it.
          this.endedHighlights.set(key, request.eventId);
        }
        continue;
      }
      if (this.endedHighlights.get(key) === request.eventId) continue;
      if (!visibleKeys.has(key)) {
        // Ignore off-page keys and remember this eventId so later syncs on another page do not
        // activate a stale request retroactively.
        this.endedHighlights.set(key, request.eventId);
        continue;
      }
      this.endedHighlights.delete(key);
      next.set(key, {
        eventId: request.eventId,
        tone: request.tone ?? 'primary',
        label: request.label ?? null,
        phase: previous?.phase === 0 ? 1 : 0,
      });
      this.scheduleHighlightEnd(key, request.eventId);
    }
    for (const key of this.endedHighlights.keys()) {
      if (!requestedKeys.has(key)) this.endedHighlights.delete(key);
    }
    for (const [key, timer] of this.highlightTimers) {
      if (next.has(key)) continue;
      clearTimeout(timer);
      this.highlightTimers.delete(key);
    }
    this.activeHighlights.set(next);
  }

  private scheduleHighlightEnd(key: string, eventId: string | number): void {
    const existing = this.highlightTimers.get(key);
    if (existing) clearTimeout(existing);
    this.highlightTimers.delete(key);
    const duration = this.rowHighlightDuration();
    if (!(duration > 0)) return;
    this.highlightTimers.set(
      key,
      setTimeout(() => {
        this.highlightTimers.delete(key);
        const map = new Map(this.activeHighlights());
        if (map.get(key)?.eventId !== eventId) return;
        map.delete(key);
        this.endedHighlights.set(key, eventId);
        this.activeHighlights.set(map);
      }, duration),
    );
  }

  /** Text marker of a toned row: the `rowToneLabels` override, else the built-in label. */
  toneLabel(tone: GenericTableRowTone): string {
    return this.rowToneLabels()[tone] ?? DEFAULT_ROW_TONE_LABELS[tone];
  }

  /** Whether a row renders as a full-width separator (needs `separatorRow` and its template). */
  isSeparator(row: GenericTableRow): boolean {
    const predicate = this.separatorRow();
    return !!predicate && !!this.separatorTemplate() && predicate(row);
  }

  /** Whether a row renders a toggle. Rows without a key never expand. */
  canExpand(row: GenericTableRow): boolean {
    return this.isRowExpandable(row);
  }

  /** Whether a row is expandable and currently expanded. */
  isExpanded(row: GenericTableRow): boolean {
    return this.isRowExpandable(row) && this.expandedSet().has(this.keyOf(row));
  }

  /** Id of the toggle button of a row, used to give focus back to it. */
  toggleId(row: GenericTableRow): string {
    return `${this.detailId(row)}-toggle`;
  }

  /** Id of the detail region of a row, referenced by its toggle's `aria-controls`. */
  detailId(row: GenericTableRow): string {
    // Encoding keeps ids unique and free of whitespace, which would split an IDREF list.
    return `${this.idBase}-detail-${encodeURIComponent(this.keyOf(row))}`;
  }

  /** Track value of a body row: its key, or its index when it has none. */
  trackRow(row: GenericTableRow, index: number): string | number {
    return this.keyOf(row) || index;
  }

  /** Expands or collapses a row without triggering `rowClick`. */
  toggleRow(event: Event, row: GenericTableRow): void {
    event.stopPropagation();
    this.setExpanded(row, !this.expandedSet().has(this.keyOf(row)));
  }

  /** Whether clicking or pressing Enter/Space on the row itself toggles it. */
  rowToggles(row: GenericTableRow): boolean {
    return this.expandOnRowClick() && this.canExpand(row);
  }

  /** Enter/Space toggles a row that has focus itself; Escape collapses it. */
  onRowKeydown(event: KeyboardEvent, row: GenericTableRow): void {
    if (!this.rowToggles(row) || event.target !== event.currentTarget) return;
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.toggleFromUser(row);
    } else if (event.key === 'Escape' && this.isExpanded(row)) {
      this.setExpanded(row, false);
    }
  }

  /** Escape (or the detail's ✕) collapses an open detail and returns focus to its row. */
  onDetailEscape(event: Event, row: GenericTableRow): void {
    // An Escape meant for a control inside the detail (an open list, a select) stays with it.
    const target = event.target as Element | null;
    if (
      event.defaultPrevented ||
      target?.closest('select, [role="combobox"], [aria-expanded="true"]:not(.detail-close)')
    )
      return;
    event.stopPropagation();
    this.setExpanded(row, false);
    const doc = this.host.nativeElement.ownerDocument;
    afterNextRender(
      () => {
        // Back to whatever opened it: the row itself, its ▸ toggle, or its ⋮ menu.
        const rowElement = doc.getElementById(this.rowId(row));
        const target = this.rowToggles(row)
          ? rowElement
          : (doc.getElementById(this.toggleId(row)) ??
            rowElement?.querySelector<HTMLElement>('.tpi-row-actions button'));
        (target ?? this.host.nativeElement.querySelector<HTMLElement>('table'))?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Id of a body row, used to give focus back to it. */
  rowId(row: GenericTableRow): string {
    return `${this.detailId(row)}-row`;
  }

  private setExpanded(row: GenericTableRow, expanding: boolean): void {
    const key = this.keyOf(row);
    // Mark the change as the user's own before it reaches the effect, so it is not revealed and
    // does not replace a deep link that is still waiting for its row.
    if (this.singleExpand()) this.knownExpandedKeys.clear();
    if (expanding) this.knownExpandedKeys.add(key);
    else this.knownExpandedKeys.delete(key);
    // With `singleExpand` the model may still hold keys set from outside that were not in effect;
    // collapsing drops them all, so closing the open row never reveals another one.
    this.expandedRowKeys.update(keys => {
      if (this.singleExpand()) return expanding ? [key] : [];
      return expanding ? [...keys.filter(k => k !== key), key] : keys.filter(k => k !== key);
    });
  }

  /** Remembers the focused control and its row for structural focus recovery. */
  onRowFocus(row: GenericTableRow, event: FocusEvent): void {
    if (!this.expansionEnabled()) return;
    this.focusedKey = this.keyOf(row) || null;
    this.focusedElement = event.target as HTMLElement;
  }

  /** Clears the recovery candidate when focus intentionally leaves the table. */
  onFocusOut(event: FocusEvent): void {
    const target = event.target as HTMLElement | null;
    if (!target) return;
    queueMicrotask(() => {
      const active = this.host.nativeElement.ownerDocument.activeElement;
      // Leaving for the toolbar, pagination, or any external control is intentional. Keep the
      // candidate only for the structural-removal case where the browser leaves focus on body.
      if (target.isConnected && active === this.host.nativeElement.ownerDocument.body) {
        this.clearFocusRecovery();
      }
    });
  }

  private isRowExpandable(row: GenericTableRow): boolean {
    if (!this.expansionEnabled() || !this.keyOf(row)) return false;
    const predicate = this.rowExpandable();
    return predicate ? predicate(row) : true;
  }

  private recoverFocus(): void {
    const key = this.focusedKey;
    const focusedElement = this.focusedElement;
    if (key === null || !focusedElement) return;
    const doc = this.host.nativeElement.ownerDocument;
    const active = doc.activeElement;
    if (active && active !== doc.body) {
      this.clearFocusRecovery();
      return;
    }
    if (focusedElement.isConnected) return;
    this.clearFocusRecovery();
    const row = this.pageRows().find(candidate => this.keyOf(candidate) === key);
    // The row itself only takes focus when it is the toggle (`expandOnRowClick`).
    const toggle =
      row &&
      (doc.getElementById(this.toggleId(row)) ??
        (this.rowToggles(row) ? doc.getElementById(this.rowId(row)) : null));
    (toggle ?? this.host.nativeElement.querySelector<HTMLElement>('table'))?.focus();
  }

  private clearFocusRecovery(): void {
    this.focusedKey = null;
    this.focusedElement = null;
  }

  /** Whether a column shows a pin button. */
  isPinnable(col: GenericTableColumn): boolean {
    return this.pinnableColumns() && col.pinnable !== false;
  }

  /** What the pin button of a column switches to: start, then end, then unpinned. */
  nextPin(col: GenericTableColumn): 'start' | 'end' | null {
    return !col.sticky ? 'start' : col.sticky === 'start' ? 'end' : null;
  }

  /** Cycles a column's pin and announces the result. */
  cyclePin(col: GenericTableColumn): void {
    const pin = this.nextPin(col);
    this.columnPins.update(current => ({ ...current, [col.key]: pin }));
    this.announcer.announce(this.pinAnnouncementLabel()(col.header, pin));
    this.columnPinChange.emit({ key: col.key, pin });
  }

  /** Whether a column shows a resize handle. */
  isResizable(col: GenericTableColumn): boolean {
    return this.resizableColumns() && col.resizable !== false;
  }

  /** Width in px set by resizing, or `null` while the column keeps its own `width`. */
  resizedWidth(col: GenericTableColumn): number | null {
    return this.columnWidths()[col.key] ?? null;
  }

  /** CSS width of a header: the resized width, else the column's `width`. */
  headerWidth(col: GenericTableColumn): string | undefined {
    const resized = this.resizedWidth(col);
    return resized === null ? col.width : `${resized}px`;
  }

  /** Reads the rendered width of a column the first time its handle is used. */
  private ensureWidth(col: GenericTableColumn, handle: Element | null): number {
    const known = this.resizedWidth(col);
    if (known !== null) return known;
    const measured = Math.round(handle?.closest('th')?.getBoundingClientRect().width ?? 0);
    const width = this.clampWidth(measured || parseFloat(col.width ?? '') || 100);
    this.columnWidths.update(current => ({ ...current, [col.key]: width }));
    return width;
  }

  private clampWidth(width: number): number {
    const min = Math.max(1, this.minColumnWidth());
    return Math.round(Math.min(Math.max(width, min), Math.max(min, this.maxColumnWidth())));
  }

  private setColumnWidth(col: GenericTableColumn, width: number): void {
    const next = this.clampWidth(width);
    if (next === this.resizedWidth(col)) return;
    this.columnWidths.update(current => ({ ...current, [col.key]: next }));
    this.columnResize.emit({ key: col.key, width: next });
  }

  /** Makes the column's width explicit when its handle gets focus, so arrow keys have a base. */
  onResizeFocus(col: GenericTableColumn, event: FocusEvent): void {
    this.ensureWidth(col, event.target as Element);
  }

  /** Starts a pointer drag on a resize handle. */
  onResizePointerDown(col: GenericTableColumn, event: PointerEvent): void {
    if (event.button) return;
    event.preventDefault();
    event.stopPropagation();
    const handle = event.currentTarget as HTMLElement;
    handle.setPointerCapture?.(event.pointerId);
    this.resizing = {
      key: col.key,
      startX: event.clientX,
      startWidth: this.ensureWidth(col, handle),
    };
  }

  /** Follows the pointer while a drag is active. */
  onResizePointerMove(col: GenericTableColumn, event: PointerEvent): void {
    const drag = this.resizing;
    if (!drag || drag.key !== col.key) return;
    this.setColumnWidth(col, drag.startWidth + event.clientX - drag.startX);
  }

  /** Ends the pointer drag (also on `pointercancel` and `lostpointercapture`). */
  onResizePointerUp(): void {
    this.resizing = null;
  }

  /** Keyboard resizing of a column: arrows step, Home and End jump to the limits. */
  onResizeKeydown(col: GenericTableColumn, event: KeyboardEvent): void {
    const step = event.shiftKey ? 50 : 10;
    const current = this.ensureWidth(col, event.currentTarget as Element);
    let next: number;
    if (event.key === 'ArrowRight') next = current + step;
    else if (event.key === 'ArrowLeft') next = current - step;
    else if (event.key === 'Home') next = this.minColumnWidth();
    else if (event.key === 'End') next = this.maxColumnWidth();
    else return;
    event.preventDefault();
    event.stopPropagation();
    this.setColumnWidth(col, next);
  }

  /**
   * CSV text of the rows left after search, filters and sort. It exports every entry of
   * `columns`, including the secondary ones that `compact` hides on screen.
   */
  csvText(): string {
    const rows = this.sorted().filter(row => !this.isSeparator(row));
    const columns = this.columns().map(col => ({ key: col.key, header: col.header }));
    return toCsv(rows, columns, this.exportOptions());
  }

  /** Downloads the current rows as a CSV file (browser only) and announces the row count. */
  exportToCsv(): void {
    if (!isPlatformBrowser(this.platformId)) return;
    const name = this.exportFileName() || 'tabla.csv';
    const fileName = /\.csv$/i.test(name) ? name : `${name}.csv`;
    const rowCount = this.dataCount();
    const doc = this.host.nativeElement.ownerDocument;
    const url = URL.createObjectURL(new Blob([this.csvText()], { type: 'text/csv;charset=utf-8' }));
    const link = doc.createElement('a');
    link.href = url;
    link.download = fileName;
    link.style.display = 'none';
    doc.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
    this.announcer.announce(this.exportAnnouncementLabel()(rowCount));
    this.exportCsv.emit({ fileName, rowCount });
  }

  setQuery(value: string): void {
    this.query.set(value);
    this.page.set(0);
  }

  /** Value typed in a column's text filter. */
  columnFilterValue(key: string): string {
    return this.columnFilterValues()[key] ?? '';
  }

  /** Applies a column text filter, returns to the first page and announces the row count. */
  setColumnFilter(key: string, value: string): void {
    this.columnFilterValues.update(current => ({ ...current, [key]: value }));
    this.page.set(0);
    this.announcer.announce(this.columnFilterAnnouncementLabel()(this.dataCount()));
  }

  setFilter(key: string, value: string): void {
    this.filters.update(current => ({ ...current, [key]: value }));
    this.page.set(0);
  }

  /**
   * Sorts when the empty area of a sortable header cell is clicked, so the whole cell behaves as
   * its pointer cursor and hover promise. Clicks on the cell's controls (sort button, filter, pin,
   * help, resize handle) target those controls and are ignored here: the sort button already sorts
   * on its own, and the rest must never sort.
   */
  onHeaderCellClick(event: MouseEvent, col: GenericTableColumn): void {
    if (event.target !== event.currentTarget) return;
    this.sort(col);
  }

  sort(col: GenericTableColumn): void {
    if (!col.sortable) return;
    if (this.sortKey() === col.key) {
      this.sortDir.set(this.sortDir() === 'asc' ? 'desc' : 'asc');
    } else {
      this.sortKey.set(col.key);
      this.sortDir.set('asc');
    }
    this.sortChange.emit({ key: this.sortKey(), direction: this.sortDir() });
  }

  /** Goes to a one-based page. In external pagination, focus then moves to the table (tabindex -1), which its caption names. */
  go(page: number): void {
    const next = Math.min(Math.max(page, 1), this.pageCount()) - 1;
    const changed = next !== this.page();
    this.page.set(next);
    if (changed && this.externalPagination()) {
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('table')?.focus(), {
        injector: this.injector,
      });
    }
  }

  filterValue(key: string): string {
    return this.filters()[key] || '';
  }

  /** Custom template for a column, if the consumer projected one. */
  cellTemplate(key: string): TemplateRef<{ $implicit: GenericTableRow }> | undefined {
    return this.templateByKey().get(key);
  }

  /** Whether a cell has no value to show. */
  isEmpty(row: GenericTableRow, key: string): boolean {
    return this.cell(row, key) === '';
  }

  cell(row: GenericTableRow, key: string): string {
    const value = row[key];
    return value == null ? '' : String(value);
  }

  /** ↕ on a sortable column, ↑/↓ on the sorted one. */
  sortIcon(col: GenericTableColumn): GenericIconName {
    if (this.sortKey() !== col.key) return 'sort';
    return this.sortDir() === 'asc' ? 'arrow-up' : 'arrow-down';
  }

  /** Accessible name of a row's ⋮ menu, e.g. "Acciones: Ana Torres" (`actionsLabelKey`, else the row position). */
  actionsLabel(row: GenericTableRow): string {
    const header = this.actionsHeader() || 'Acciones';
    const key = this.actionsLabelKey();
    const name = key ? this.cell(row, key) : '';
    // Without a naming column, fall back to the row position: the first column is often an ID.
    return name
      ? `${header}: ${name}`
      : `${header} de la fila ${
          this.pageRows()
            .filter(r => !this.isSeparator(r))
            .indexOf(row) + 1
        }`;
  }

  /** Clicks inside the actions menu or selection column belong to those controls, not to the row. */
  onRowClick(event: MouseEvent, row: GenericTableRow): void {
    const target = event.target as Element | null;
    if (target?.closest('.tpi-row-actions, .select-col')) return;
    if (this.rowToggles(row) && this.clickToggles(event)) this.toggleFromUser(row);
    this.rowClick.emit(row);
  }

  /**
   * Whether a click on a row should toggle it: not on a control inside the row (a link, a custom
   * button), not with Ctrl/Cmd/Shift held, and not when it ends a text selection inside the row,
   * so copying a name or a date never opens or closes the detail.
   */
  private clickToggles(event: MouseEvent): boolean {
    const target = event.target as Element | null;
    if (target?.closest('a, button, input, select, textarea, label')) return false;
    if (event.ctrlKey || event.metaKey || event.shiftKey) return false;
    const row = event.currentTarget as Element | null;
    const selection = this.host.nativeElement.ownerDocument.defaultView?.getSelection();
    // Any selection that touches the row counts, wherever it started or ended.
    const selecting =
      !!selection &&
      !selection.isCollapsed &&
      !!row &&
      (row.contains(selection.anchorNode) ||
        row.contains(selection.focusNode) ||
        !!selection.containsNode?.(row, true));
    return !selecting;
  }

  /** Toggles a row the user clicked or pressed, and brings an opened detail into view. */
  private toggleFromUser(row: GenericTableRow): void {
    const expanding = !this.isExpanded(row);
    this.setExpanded(row, expanding);
    if (!expanding) return;
    const doc = this.host.nativeElement.ownerDocument;
    const reduce = doc.defaultView?.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    afterNextRender(
      () =>
        doc
          .getElementById(this.detailId(row))
          ?.scrollIntoView?.({ block: 'nearest', behavior: reduce ? 'auto' : 'smooth' }),
      { injector: this.injector },
    );
  }

  emitAction(row: GenericTableRow, item: Pick<GenericMenuItem, 'id'>, event?: Event): void {
    event?.stopPropagation();
    const action = this.visibleActions().find(candidate => candidate.id === item.id);
    if (action) this.actionClick.emit({ row, action });
  }
}
