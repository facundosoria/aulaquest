import { SqlCell, SqlTable } from './sql-attempt.models';

/**
 * Scale (digits after the point) that a `DECIMAL(p,s)` or `NUMERIC(p,s)` type
 * declares.
 * @param type the type as the schema declares it
 * @returns the scale, or null when the type has none (INT, text…)
 */
export const scaleOfType = (type: string): number | null => {
  const match = /^\s*(?:DECIMAL|NUMERIC)\s*\(\s*\d+\s*(?:,\s*(\d+)\s*)?\)\s*$/i.exec(type);
  return match ? Number(match[1] ?? 0) : null;
};

/**
 * Scales of the columns of a table, in order.
 * @param table a table of the visible dataset
 * @returns one scale (or null) per column
 */
export const scalesOfTable = (table: SqlTable): (number | null)[] =>
  table.columns.map(column => scaleOfType(column.type));

/**
 * Scales of the columns of a result. The result carries no types, so a column
 * takes the scale of the columns of the same name in the visible tables, only
 * when they all agree; otherwise the number is shown as it came.
 * @param names the names of the columns of the result
 * @param tables the tables of the visible dataset, null when the back sends none
 * @returns one scale (or null) per column
 */
export const scalesOfResult = (
  names: readonly string[],
  tables: readonly SqlTable[] | null,
): (number | null)[] =>
  names.map(name => {
    const scales = new Set(
      (tables ?? []).flatMap(table =>
        table.columns
          .filter(column => column.name.toLowerCase() === name.toLowerCase())
          .map(column => scaleOfType(column.type)),
      ),
    );
    return scales.size === 1 ? ([...scales][0] ?? null) : null;
  });

/**
 * Formats a cell for the table: a number in a column with a scale gets exactly
 * that many decimals (`2300.5` in `DECIMAL(10,2)` is `2300.50`); anything else
 * is left as it came.
 * @param value the value of the cell
 * @param scale the scale of its column, null when it has none
 * @returns the value to show
 */
export const formatCell = (value: SqlCell, scale: number | null): SqlCell =>
  typeof value === 'number' && scale !== null ? value.toFixed(scale) : value;
