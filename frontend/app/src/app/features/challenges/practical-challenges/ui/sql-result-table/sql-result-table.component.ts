import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
} from '@angular/core';

import {
  GenericButton,
  GenericTable,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { SqlCell } from '../../data-access/sql-attempt.models';
import { formatCell } from '../../data-access/sql-number-format';
import { SqlRowMark } from '../../data-access/sql-result-diff';

// TODO(ui-kit#202): replace the marks column with the row tone of GenericTable when it exists.
/** Key of the column that says, in words, how a row compares to the other result. */
const MARK_KEY = '__mark';

/**
 * Read-only table of the result of a script. It is the kit table over data
 * the server returned: the columns are positional (`c0`, `c1`…) because a
 * result may repeat a column name, and a `NULL` is spelled out. With `marks`
 * a first column states in words whether each row matches the other result,
 * so a difference is never conveyed by color alone.
 *
 * The table takes its natural height. With `initialRows` it shows only that
 * many rows and a button grows it in place (all the rows at once, or `step`
 * more each time), so a long result never needs a scroll of its own; a
 * second button folds it back. Only the columns that do not fit scroll
 * sideways.
 */
@Component({
  selector: 'app-sql-result-table',
  imports: [GenericButton, GenericTable, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="sideways" role="region" tabindex="0" [attr.aria-label]="caption()">
      <generic-table
        [columns]="tableColumns()"
        [rows]="tableRows()"
        [caption]="caption()"
        [searchable]="false"
        [pageSize]="pageSize()"
        [emptyMessage]="emptyText()"
        emptyCell="NULL"
      />
    </div>
    @if (rows().length > initialCount()) {
      <div class="more">
        <span class="count">
          {{ 'sqlAttempt.table.showing' | t: { shown: shown(), total: rows().length } }}
        </span>
        @if (shown() < rows().length) {
          <generic-button variant="ghost" size="sm" (click)="showMore()">
            {{ moreLabel() }}
          </generic-button>
        }
        @if (shown() > initialCount()) {
          <generic-button variant="ghost" size="sm" (click)="showLess()">
            {{ 'sqlAttempt.table.showLess' | t }}
          </generic-button>
        }
      </div>
    }
  `,
  styleUrls: ['./sql-result-table.component.css'],
})
export class SqlResultTableComponent {
  /** Names of the columns, in order. */
  readonly columns = input.required<readonly string[]>();

  /** Rows of values, in the order of the columns. */
  readonly rows = input.required<readonly (readonly SqlCell[])[]>();

  /** Accessible name of the table. */
  readonly caption = input.required<string>();

  /** Text shown when there are no rows. */
  readonly emptyText = input('');

  /** How each row compares to the other result; none leaves the marks column out. */
  readonly marks = input<readonly SqlRowMark[] | null>(null);

  /** Right-aligns the columns that hold only numbers (and NULL), as a reference grid reads best. */
  readonly alignNumbers = input(false);

  /** Digits after the point of each column (from its DECIMAL type); null keeps the numbers as they came. */
  readonly scales = input<readonly (number | null)[] | null>(null);

  /** Rows shown at first; null shows them all and has nothing to expand. */
  readonly initialRows = input<number | null>(null);

  /** Rows each "show more" adds; null shows all the rest at once. */
  readonly step = input<number | null>(null);

  /** Rows on the table now; back to the initial ones when the data changes. */
  protected readonly shown = linkedSignal<{ rows: unknown; count: number }, number>({
    // A new set of rows is a new result: it starts folded again, even with the same count.
    source: () => ({ rows: this.rows(), count: this.initialCount() }),
    computation: source => source.count,
  });

  protected readonly initialCount = computed(() =>
    Math.min(this.initialRows() ?? this.rows().length, this.rows().length),
  );

  /** One page for everything shown: the table never pages, it grows. */
  protected readonly pageSize = computed(() => Math.max(this.shown(), 1));

  private readonly i18n = inject(I18nPort);

  protected readonly moreLabel = computed(() => {
    this.i18n.lang();
    const left = this.rows().length - this.shown();
    const step = this.step();
    return step === null
      ? this.i18n.t('sqlAttempt.table.showAll', { total: this.rows().length })
      : this.i18n.t('sqlAttempt.table.showMore', { count: Math.min(step, left) });
  });

  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const columns = this.columns().map((name, index): GenericTableColumn => ({
      key: `c${index}`,
      header: name,
      ...(this.alignNumbers() && this.isNumeric(index) ? { align: 'right' as const } : {}),
    }));
    return this.marks()
      ? [{ key: MARK_KEY, header: this.i18n.t('sqlAttempt.table.rowState') }, ...columns]
      : columns;
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const marks = this.marks();
    const scales = this.scales();
    return this.rows()
      .slice(0, this.shown())
      .map((row, rowIndex) => {
        const record: GenericTableRow = {};
        if (marks) {
          record[MARK_KEY] = this.i18n.t(`sqlAttempt.table.mark.${marks[rowIndex] ?? 'match'}`);
        }
        row.forEach(
          (cell, index) => (record[`c${index}`] = formatCell(cell, scales?.[index] ?? null)),
        );
        return record;
      });
  });

  /** Grows the table: all the rows, or the next `step` of them. */
  showMore(): void {
    const step = this.step();
    this.shown.update(current =>
      step === null ? this.rows().length : Math.min(current + step, this.rows().length),
    );
  }

  /** Folds the table back to its first rows. */
  showLess(): void {
    this.shown.set(this.initialCount());
  }

  private isNumeric(index: number): boolean {
    const values = this.rows()
      .map(row => row[index])
      .filter(value => value !== null && value !== undefined);
    return values.length > 0 && values.every(value => typeof value === 'number');
  }
}
