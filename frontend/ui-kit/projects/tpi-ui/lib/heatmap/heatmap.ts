import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
  output,
} from '@angular/core';

/** Emitted when an interactive heatmap cell is activated. */
export interface GenericHeatmapCellSelection {
  /** Zero-based row index. */
  row: number;
  /** Zero-based column index. */
  column: number;
  /** Row label. */
  rowLabel: string;
  /** Column label. */
  columnLabel: string;
  /** Cell value, or `null` for a cell without data. */
  value: number | null;
}

interface HeatmapCell {
  column: number;
  value: number | null;
  text: string;
  /** Share (0..1) of the accent colour mixed into the cell background. */
  intensity: number;
  /** Whether the cell is dark enough to need the on-accent text colour. */
  inverse: boolean;
  name: string;
}

/**
 * Matrix heatmap: cells coloured by value on a single-hue token scale. It renders a real
 * `<table>`, so every value is also text (colour is never the only signal) and the grid is its
 * own tabular alternative for assistive technology.
 *
 * @example
 * ```html
 * <generic-heatmap
 *   caption="Submissions per day and hour"
 *   [rows]="['Mon', 'Tue']"
 *   [columns]="['09h', '10h', '11h']"
 *   [values]="[[1, 4, 2], [0, 7, null]]"
 * />
 * ```
 */
@Component({
  selector: 'generic-heatmap',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './heatmap.html',
  styleUrl: './heatmap.css',
})
export class GenericHeatmap {
  /** Row labels, top to bottom. */
  readonly rows = input<string[]>([]);
  /** Column labels, left to right. */
  readonly columns = input<string[]>([]);
  /** Matrix of values indexed `[row][column]`. Missing or `null` entries render as empty cells. */
  readonly values = input<(number | null | undefined)[][]>([]);
  /** Visible caption; also the accessible name of the table. */
  readonly caption = input('');
  /** Value mapped to the lightest colour. Defaults to the smallest value (at most 0). */
  readonly min = input<number | undefined>(undefined);
  /** Value mapped to the strongest colour. Defaults to the largest value. */
  readonly max = input<number | undefined>(undefined);
  /** Formats a value for the cell text and its accessible name. */
  readonly valueFormat = input<((value: number) => string) | null>(null);
  /** Prints the value inside each cell, so colour is not the only signal. */
  readonly showValues = input(true, { transform: booleanAttribute });
  /** Makes each cell a button that emits `cellSelect`. */
  readonly interactive = input(false, { transform: booleanAttribute });
  /** Text shown in cells without data. */
  readonly emptyText = input('–');
  /** Builds the accessible name of an interactive cell. */
  readonly cellLabel = input<(row: string, column: string, value: string) => string>(
    (row, column, value) => `${row}, ${column}: ${value}`,
  );

  /** Emits the activated cell of an interactive heatmap. */
  readonly cellSelect = output<GenericHeatmapCellSelection>();

  private readonly range = computed(() => {
    const numbers = this.values()
      .flat()
      .filter((v): v is number => typeof v === 'number' && Number.isFinite(v));
    const min = this.min() ?? Math.min(0, ...numbers);
    const max = this.max() ?? (numbers.length ? Math.max(...numbers) : min);
    return { min, max };
  });

  /** Rows with their resolved cells. */
  protected readonly grid = computed(() => {
    const { min, max } = this.range();
    const span = max - min;
    const format = this.valueFormat();
    const empty = this.emptyText();
    const matrix = this.values();
    const columns = this.columns();
    return this.rows().map((label, r) => ({
      label,
      cells: columns.map((columnLabel, c): HeatmapCell => {
        const raw = matrix[r]?.[c];
        const value = typeof raw === 'number' && Number.isFinite(raw) ? raw : null;
        const intensity =
          value === null ? 0 : span > 0 ? Math.min(1, Math.max(0, (value - min) / span)) : 1;
        const text = value === null ? empty : format ? format(value) : String(value);
        return {
          column: c,
          value,
          text,
          intensity,
          inverse: value !== null && intensity > 0.5,
          name: this.cellLabel()(label, columnLabel, text),
        };
      }),
    }));
  });

  protected select(row: number, cell: HeatmapCell): void {
    this.cellSelect.emit({
      row,
      column: cell.column,
      rowLabel: this.rows()[row],
      columnLabel: this.columns()[cell.column],
      value: cell.value,
    });
  }
}
