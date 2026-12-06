/** Options of {@link parseCsv}. */
export interface ParseCsvOptions {
  /** Field delimiter, one character. Defaults to `,`. */
  readonly delimiter?: string;
  /** Skips lines that contain no characters. Defaults to `true`. */
  readonly skipEmptyLines?: boolean;
  /** Throws a {@link CsvParseError} on an unterminated quoted field instead of tolerating it. */
  readonly strict?: boolean;
}

/** Options of {@link parseCsv} when the first row holds the column names. */
export interface ParseCsvHeaderOptions extends ParseCsvOptions {
  /** Uses the first row as column names and returns one object per remaining row. */
  readonly header: true;
}

/** Thrown by {@link parseCsv} in `strict` mode when the input is malformed. */
export class CsvParseError extends Error {
  /** 1-based line where the unterminated quoted field started. */
  readonly line: number;

  constructor(message: string, line: number) {
    super(message);
    this.name = 'CsvParseError';
    this.line = line;
  }
}

/** One exported column. */
export interface CsvColumn<T = Record<string, unknown>> {
  /** Property read from each row. */
  readonly key: keyof T & string;
  /** Header cell. Defaults to `key`. */
  readonly header?: string;
  /** Converts the raw value to the exported text. Defaults to {@link csvCellText}. */
  readonly format?: (value: T[keyof T & string], row: T) => string;
}

/** Options of {@link toCsv}. */
export interface ToCsvOptions {
  /** Field delimiter, one character. Defaults to `,`. */
  readonly delimiter?: string;
  /** Prefixes the output with a UTF-8 byte order mark so Excel detects UTF-8. Defaults to `false`. */
  readonly bom?: boolean;
  /** Line terminator. Defaults to `'\r\n'` (RFC 4180). */
  readonly eol?: '\r\n' | '\n';
  /** Writes the header row. Defaults to `true`. */
  readonly header?: boolean;
  /** Ends the output with a line terminator. Defaults to `false`. */
  readonly trailingEol?: boolean;
  /**
   * Prefixes text cells starting with `=`, `+`, `-`, `@`, tab or carriage return with `'` so
   * spreadsheets do not run them as formulas (CSV injection). Numbers are never altered.
   * Defaults to `false`.
   */
  readonly escapeFormulas?: boolean;
}

const BOM = String.fromCharCode(0xfeff);

function checkDelimiter(delimiter: string): string {
  if (delimiter.length !== 1 || delimiter === '"' || delimiter === '\n' || delimiter === '\r') {
    throw new RangeError('CSV delimiter must be a single character other than quote or newline');
  }
  return delimiter;
}

/**
 * Parses RFC 4180 CSV text.
 *
 * Handles quoted fields (with embedded delimiters, line breaks and `""` escapes), `\r\n`, `\n` and
 * `\r` terminators, a leading UTF-8 BOM, and a missing final newline. A quote inside an unquoted
 * field is kept literally. By default empty lines are skipped. An unterminated quoted field runs
 * to the end of the input unless `strict` is set. Returns `[]` for empty input.
 *
 * With `header: true` the first row names the columns and each following row becomes an object;
 * missing cells are `''`, extra cells are dropped and a repeated column name keeps its last value.
 *
 * @throws RangeError when `delimiter` is not a single non-quote, non-newline character.
 * @throws CsvParseError in `strict` mode on an unterminated quoted field.
 */
export function parseCsv(text: string | null | undefined, options?: ParseCsvOptions): string[][];
export function parseCsv(
  text: string | null | undefined,
  options: ParseCsvHeaderOptions,
): Record<string, string>[];
export function parseCsv(
  text: string | null | undefined,
  options: ParseCsvOptions | ParseCsvHeaderOptions = {},
): string[][] | Record<string, string>[] {
  const delimiter = checkDelimiter(options.delimiter ?? ',');
  const skipEmpty = options.skipEmptyLines ?? true;
  const input = (text ?? '').startsWith(BOM) ? (text ?? '').slice(1) : (text ?? '');

  const rows: string[][] = [];
  let row: string[] = [];
  let field = '';
  let inQuotes = false;
  let quoteLine = 1;
  let line = 1;
  let rowHasContent = false;

  const endField = () => {
    row.push(field);
    field = '';
  };
  const endRow = () => {
    endField();
    if (rowHasContent || !skipEmpty) rows.push(row);
    row = [];
    rowHasContent = false;
  };

  for (let i = 0; i < input.length; i++) {
    const char = input[i];
    if (inQuotes) {
      if (char === '"') {
        if (input[i + 1] === '"') {
          field += '"';
          i++;
        } else {
          inQuotes = false;
        }
      } else {
        if (char === '\n') line++;
        field += char;
      }
      continue;
    }
    if (char === '"' && field === '') {
      inQuotes = true;
      quoteLine = line;
      rowHasContent = true;
    } else if (char === delimiter) {
      rowHasContent = true;
      endField();
    } else if (char === '\n' || char === '\r') {
      if (char === '\r' && input[i + 1] === '\n') i++;
      line++;
      endRow();
    } else {
      rowHasContent = true;
      field += char;
    }
  }

  if (inQuotes && options.strict) {
    throw new CsvParseError(`Unterminated quoted field starting at line ${quoteLine}`, quoteLine);
  }
  if (rowHasContent || field !== '' || row.length > 0) endRow();

  if (!('header' in options) || options.header !== true) return rows;
  const [names, ...body] = rows;
  if (!names) return [];
  return body.map(cells => {
    const record: Record<string, string> = {};
    names.forEach((name, index) => {
      record[name] = cells[index] ?? '';
    });
    return record;
  });
}

/**
 * Default text of a cell: `null` and `undefined` become `''`, `Date` becomes its ISO string
 * (`''` when invalid), objects become JSON and everything else uses `String`.
 */
export function csvCellText(value: unknown): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'string') return value;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? '' : value.toISOString();
  if (typeof value === 'object') {
    try {
      return JSON.stringify(value) ?? '';
    } catch {
      return String(value);
    }
  }
  return String(value);
}

function quoteCell(text: string, delimiter: string): string {
  return text.includes('"') ||
    text.includes(delimiter) ||
    text.includes('\n') ||
    text.includes('\r')
    ? `"${text.replaceAll('"', '""')}"`
    : text;
}

/**
 * Serialises rows to RFC 4180 CSV.
 *
 * `columns` selects and orders the exported properties; a plain string is a key used as its own
 * header. Cells containing the delimiter, a quote or a line break are quoted, and quotes are
 * doubled. Missing properties export as `''`. Returns `''` for no rows and no header.
 *
 * @throws RangeError when `delimiter` is not a single non-quote, non-newline character.
 */
export function toCsv<T extends object>(
  rows: readonly T[] | null | undefined,
  columns: readonly (CsvColumn<T> | (keyof T & string))[],
  options: ToCsvOptions = {},
): string {
  const delimiter = checkDelimiter(options.delimiter ?? ',');
  const eol = options.eol ?? '\r\n';
  const defs: CsvColumn<T>[] = columns.map(column =>
    typeof column === 'string' ? { key: column } : column,
  );

  const protect = (text: string, textual: boolean): string =>
    options.escapeFormulas && textual && /^[=+\-@\t\r]/.test(text) ? `'${text}` : text;

  const lines: string[] = [];
  if (options.header ?? true) {
    lines.push(
      defs.map(def => quoteCell(protect(def.header ?? def.key, true), delimiter)).join(delimiter),
    );
  }
  for (const row of rows ?? []) {
    lines.push(
      defs
        .map(def => {
          const raw = (row as Record<string, unknown> | null)?.[def.key];
          const text = def.format ? def.format(raw as T[keyof T & string], row) : csvCellText(raw);
          return quoteCell(
            protect(text, typeof raw === 'string' || def.format !== undefined),
            delimiter,
          );
        })
        .join(delimiter),
    );
  }

  const body = lines.join(eol) + (options.trailingEol && lines.length > 0 ? eol : '');
  return (options.bom ? BOM : '') + body;
}
