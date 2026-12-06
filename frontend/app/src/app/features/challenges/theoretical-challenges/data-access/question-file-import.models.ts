import { httpStatusOf, ProblemFieldError } from '../../../../core/models/problem-details.model';
import { errorBody } from '../../../../core/http';

/**
 * HU108: importing questions into the bank of a course from a file. HU109 adds the Moodle exports
 * (Moodle XML and GIFT) to the same import: same endpoint, same response.
 *
 * The backend (`POST /items/imports?cohortId=`) imports row by row: a row with an error is
 * reported with its row, column and rule, and the other rows are still imported. A question
 * that was already imported is reported as existing instead of created again. Only what stops
 * the whole file from being read answers 400 (`file: item_import.<rule>; ...`).
 */

/**
 * Extensions of a Moodle export (HU109, #8218): Moodle XML, and GIFT, which Moodle saves as `.txt`.
 * Their errors name the question in the file instead of a row and a column.
 */
export const MOODLE_IMPORT_EXTENSIONS: readonly string[] = ['.xml', '.gift', '.txt'];

/** Extensions the import accepts: the spreadsheets of HU108 (#8207, #8208) and the Moodle exports. */
export const QUESTION_IMPORT_EXTENSIONS: readonly string[] = [
  '.xlsx',
  '.csv',
  '.json',
  ...MOODLE_IMPORT_EXTENSIONS,
];

/** `accept` of the file picker: the extensions plus the MIME types browsers report for them. */
export const QUESTION_IMPORT_ACCEPT = [
  ...QUESTION_IMPORT_EXTENSIONS,
  'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  'text/csv',
  'application/json',
  'application/xml',
  'text/xml',
  'text/plain',
].join(',');

/** What the professor imported: a spreadsheet talks of rows and columns, a Moodle export of questions. */
export type QuestionImportSource = 'sheet' | 'moodle';

const hasExtension = (fileName: string, extensions: readonly string[]): boolean => {
  const name = fileName.trim().toLowerCase();
  return extensions.some(extension => name.endsWith(extension));
};

/**
 * Tells a spreadsheet from a Moodle export by the name of the file, as the backend picks its reader.
 * @param fileName the name of the imported file
 * @returns where the questions come from
 */
export const questionImportSource = (fileName: string): QuestionImportSource =>
  hasExtension(fileName, MOODLE_IMPORT_EXTENSIONS) ? 'moodle' : 'sheet';

/**
 * Largest file the backend takes (`app.import.max-bytes`, 1 MiB). Checked before sending so
 * the professor gets the reason at once instead of the 413 of the edge nginx (2 MiB).
 */
export const QUESTION_IMPORT_MAX_BYTES = 1024 * 1024;

/** Most questions per file (`app.import.max-questions`), shown in the hint. */
export const QUESTION_IMPORT_MAX_QUESTIONS = 200;

/**
 * Formats the backend serves the template in (`GET /items/imports/template?format=`, #8206): every
 * format the import reads, all from the same rows, with one example per type the format supports.
 * XLSX goes first because Excel in Spanish opens a comma-separated CSV in a single column.
 */
export const QUESTION_IMPORT_TEMPLATE_FORMATS = ['xlsx', 'csv', 'json', 'xml', 'gift'] as const;

/** A format of the template. */
export type QuestionImportTemplateFormat = (typeof QUESTION_IMPORT_TEMPLATE_FORMATS)[number];

/**
 * Name a template is saved with: the one of the backend `Content-Disposition`.
 * @param format the format of the template
 * @returns the file name, with its extension
 */
export const questionImportTemplateName = (format: QuestionImportTemplateFormat): string =>
  `plantilla-importacion-preguntas.${format}`;

/** The `field` the backend uses for a rejection that is not tied to one column. */
export const WHOLE_ROW_FIELD = 'row';

/** A row that ended in a question of the bank: created, or the one that was already there. */
export interface ImportedQuestionRow {
  /** Row in the professor's spreadsheet, counting the header as 1. */
  rowNumber: number;
  /** The question of the bank. */
  itemId: number;
}

/** A problem of one row. */
export interface QuestionImportRowError {
  /**
   * Row in the professor's spreadsheet, counting the header as 1. In a Moodle export, the position of the
   * question in the file, categories excluded.
   */
  rowNumber: number;
  /**
   * Column of the file (`correct_option`), or {@link WHOLE_ROW_FIELD}. In a Moodle export, the field of the
   * question (`criterion.correct_index`), since the file has no columns.
   */
  field: string;
  /** Shared error code (`VALIDATION_REQUIRED`). */
  code: string;
  /** Dotted rule (`item.criterion.multiple_choice.correct_index_required`), the i18n key. */
  rule: string;
  /**
   * HU109 (CA7): the name of the question in Moodle, so the professor finds it in the file. In GIFT
   * without a title, the start of the statement. Absent in a spreadsheet, where the row is enough.
   */
  questionName?: string;
}

/** What happened with every row of an imported file. */
export interface QuestionImportResult {
  /** Rows read, blank rows excluded. */
  processedCount: number;
  /** Rows that created a question. */
  addedCount: number;
  /** Rows whose question was already in the bank. */
  duplicateCount: number;
  /** Rows not imported; a row with two problems counts once. */
  rejectedCount: number;
  /** The rows that created a question. */
  added: ImportedQuestionRow[];
  /** The rows whose question was already in the bank, with that question. */
  duplicates: ImportedQuestionRow[];
  /** One entry per problem of a rejected row. */
  errors: QuestionImportRowError[];
}

/**
 * The response after the case-converter interceptor (`ItemFileImportResponse`): camelCase, and
 * every field optional so a truncated body still normalizes to zero counts.
 */
export interface RawQuestionImportResult {
  processedCount?: number;
  addedCount?: number;
  duplicateCount?: number;
  rejectedCount?: number;
  added?: { rowNumber?: number; itemId?: number }[];
  duplicates?: { rowNumber?: number; itemId?: number }[];
  errors?: {
    rowNumber?: number;
    field?: string;
    code?: string;
    params?: { rule?: unknown };
    questionName?: string | null;
  }[];
}

/**
 * The rows of the result tables. The backend always sends both numbers (`ItemFileImportResponse.ImportedRow`);
 * a row without them could not be linked to the file nor to the bank, so it is left out of the table and the
 * counts stay as the backend sent them.
 * @param rows the rows as the interceptor leaves them
 * @returns the rows that carry their row number and item id
 */
const rowsOf = (rows: RawQuestionImportResult['added']): ImportedQuestionRow[] =>
  (rows ?? [])
    .filter(
      (row): row is ImportedQuestionRow =>
        typeof row.rowNumber === 'number' && typeof row.itemId === 'number',
    )
    .map(row => ({ rowNumber: row.rowNumber, itemId: row.itemId }));

/**
 * Normalizes the import response.
 * @param raw the body as the interceptor leaves it
 * @returns the result with every list present and the counts at zero when missing
 */
export function normalizeImportResult(raw: RawQuestionImportResult | null): QuestionImportResult {
  const body = raw ?? {};
  return {
    processedCount: body.processedCount ?? 0,
    addedCount: body.addedCount ?? 0,
    duplicateCount: body.duplicateCount ?? 0,
    rejectedCount: body.rejectedCount ?? 0,
    added: rowsOf(body.added),
    duplicates: rowsOf(body.duplicates),
    errors: (body.errors ?? []).map(error => ({
      rowNumber: error.rowNumber ?? 0,
      field: error.field ?? WHOLE_ROW_FIELD,
      code: error.code ?? '',
      rule: typeof error.params?.rule === 'string' ? error.params.rule : '',
      ...(typeof error.questionName === 'string' && error.questionName.trim()
        ? { questionName: error.questionName }
        : {}),
    })),
  };
}

/** Why a picked file is not sent. */
export type ImportFileProblem = 'empty' | 'extension' | 'size';

/**
 * Checks a picked file before sending it. A file picked from the dialog already passed the
 * `accept`, but the name is checked again because the dialog lets "All files" through.
 * @param file the picked file
 * @returns the problem, or undefined when it can be sent
 */
export function importFileProblem(file: File): ImportFileProblem | undefined {
  if (!hasExtension(file.name, QUESTION_IMPORT_EXTENSIONS)) {
    return 'extension';
  }
  if (file.size === 0) {
    return 'empty';
  }
  return file.size > QUESTION_IMPORT_MAX_BYTES ? 'size' : undefined;
}

/** Why the whole file was rejected: an i18n key and its parameters. */
export interface ImportFailure {
  /** Key under `theoryBankUi.import.failure`. */
  key: string;
  /** Values the text interpolates. */
  params: Record<string, string>;
  /** Key of the callout title; the import one (`theoryBankUi.import.failure.title`) when absent. */
  title?: string;
}

/** Each rule of a whole-file rejection and the text that explains it. */
const FAILURE_KEY_OF_RULE: Readonly<Record<string, string>> = {
  'item_import.file.empty': 'empty',
  'item_import.format.unsupported': 'format',
  'item_import.file.too_large': 'tooLarge',
  'item_import.file.encoding': 'encoding',
  'item_import.file.malformed': 'malformed',
  'item_import.header.missing': 'headerMissing',
  'item_import.header.unknown': 'headerUnknown',
  'item_import.too_many_rows': 'tooManyRows',
  'item.course.not_teacher': 'notTeacher',
  'item_import.rows.empty': 'rowsEmpty',
  'item_import.rows.unknown': 'rowsUnknown',
};

const failure = (key: string, params: Record<string, string> = {}): ImportFailure => ({
  key: `theoryBankUi.import.failure.${key}`,
  params,
});

/**
 * Bytes as the professor reads them, never below `1 MB`.
 * @param bytes the size in bytes
 * @returns the size in whole megabytes, such as `1 MB`
 */
export const formatMegabytes = (bytes: number): string =>
  `${Math.max(1, Math.round(bytes / (1024 * 1024)))} MB`;

/**
 * The size limit the backend reports, as the professor reads it. A value that is not a number falls back to the
 * limit the front checks before sending, so the text never says `NaN MB`.
 * @param maxBytes the `max_bytes` of the rejection
 * @returns the limit, such as `1 MB`
 */
const maxSizeOf = (maxBytes: string): string => {
  const bytes = Number(maxBytes);
  return bytes % (1024 * 1024) === 0 ? formatMegabytes(bytes) : `${bytes} B`;
};

/**
 * Splits `field: rule; name: value; name: value` into the rule and its details.
 * @param message the backend message
 * @returns the rule and the details, or undefined when the message has another shape
 */
function parseRuleMessage(
  message: string,
): { rule: string; details: Record<string, string> } | undefined {
  const [head, ...rest] = message.split(';').map(part => part.trim());
  const separator = head.indexOf(': ');
  if (separator < 0) {
    return undefined;
  }
  const details: Record<string, string> = {};
  for (const part of rest) {
    const colon = part.indexOf(': ');
    if (colon > 0) {
      details[part.slice(0, colon)] = part.slice(colon + 2);
    }
  }
  return { rule: head.slice(separator + 2).trim(), details };
}

/**
 * Explains why the backend rejected the whole file.
 *
 * The 413 comes from the edge nginx, not from the service: its body is HTML, so it never
 * becomes an ApiError. Structured rules and parameters take precedence; the legacy
 * `file: item_import.<rule>; max: 200` notation remains a compatibility fallback.
 * @param error what the upload failed with
 * @returns the text key and its parameters
 */
function failureOf(error: unknown): ImportFailure {
  const status = httpStatusOf(error);
  if (status === 413) {
    return failure('tooLargeUnknown');
  }
  if (status === 0) {
    return failure('network');
  }
  if (status === 503) {
    const params = errorBody(error)?.['params'];
    return failure(
      params &&
        typeof params === 'object' &&
        (params as Record<string, unknown>)['dependency'] === 'courses'
        ? 'coursesUnavailable'
        : 'unexpected',
    );
  }
  const errors = errorBody(error)?.['errors'];
  if (Array.isArray(errors) && errors.length) {
    const entry = (errors as readonly Partial<ProblemFieldError>[]).find(
      value =>
        (value?.field === 'file' || value?.field === 'rows') &&
        typeof value?.params?.['rule'] === 'string',
    );
    const params: Record<string, unknown> = entry?.params ?? {};
    const rule = typeof params['rule'] === 'string' ? params['rule'] : '';
    const key = FAILURE_KEY_OF_RULE[rule];
    if (!key) return failure(status === 403 ? 'notTeacher' : 'unexpected');
    const maxBytes = params['maxBytes'];
    const validMaxBytes =
      typeof maxBytes === 'number' && Number.isSafeInteger(maxBytes) && maxBytes > 0;
    if (key === 'tooLarge' && !validMaxBytes) return failure('tooLargeUnknown');
    const textOf = (value: unknown): string =>
      typeof value === 'string' || typeof value === 'number'
        ? String(value)
        : Array.isArray(value)
          ? value.filter(item => typeof item === 'string').join(', ')
          : '';
    return failure(key, {
      max: validMaxBytes ? maxSizeOf(String(maxBytes)) : textOf(params['max']),
      columns: textOf(params['columns']),
      allowed: textOf(params['allowed']),
      row: textOf(params['row']),
    });
  }
  const body = errorBody(error);
  const detail = body?.['detail'] ?? body?.['message'];
  const parsed = typeof detail === 'string' ? parseRuleMessage(detail) : undefined;
  const key = parsed ? FAILURE_KEY_OF_RULE[parsed.rule] : undefined;
  if (!parsed || !key) {
    return failure(status === 403 ? 'notTeacher' : 'unexpected');
  }
  const { details } = parsed;
  if (
    key === 'tooLarge' &&
    !(Number.isFinite(Number(details['max_bytes'])) && Number(details['max_bytes']) > 0)
  ) {
    return failure('tooLargeUnknown');
  }
  return failure(key, {
    max: details['max_bytes'] ? maxSizeOf(details['max_bytes']) : (details['max'] ?? ''),
    columns: details['columns'] ?? '',
    allowed: details['allowed'] ?? '',
    row: details['row'] ?? '',
  });
}

/** The text of an unreadable file for each extension, so the hint speaks only of the chosen format. */
const MALFORMED_KEY_OF_EXTENSION: Readonly<Record<string, string>> = {
  csv: 'malformedSheet',
  xlsx: 'malformedSheet',
  json: 'malformedJson',
  xml: 'malformedMoodle',
  gift: 'malformedMoodle',
  txt: 'malformedMoodle',
};

/**
 * Explains why the backend rejected the whole file, in the words of the chosen file's format.
 * @param error what the upload failed with
 * @param fileName the name of the uploaded file; without it, an unreadable file gets the text of every format
 * @returns the text key and its parameters
 */
export function importFailureOf(error: unknown, fileName = ''): ImportFailure {
  const found = failureOf(error);
  if (found.key !== failure('malformed').key) return found;
  const extension = fileName.slice(fileName.lastIndexOf('.') + 1).toLowerCase();
  if (extension === 'csv' && found.params['row']) return failure('malformedCsvRow', found.params);
  const key = fileName.includes('.') ? MALFORMED_KEY_OF_EXTENSION[extension] : undefined;
  return key ? failure(key, found.params) : found;
}

/** The reason of a row whose rule has no text. */
export const UNKNOWN_ROW_REASON = 'theoryBankUi.import.result.unknownReason';

/**
 * The i18n key that explains a rejected row. The rules of the manual creation share the texts
 * of the question editor (`theoryBank.errors`), so a row says the same as the form would.
 * @param rule the dotted rule of the row
 * @param has whether the dictionary has a key
 * @returns the key of the reason, or the generic one for a rule without text
 */
export function rowReasonKey(rule: string, has: (key: string) => boolean): string {
  const key = `theoryBank.errors.${rule}`;
  return rule && has(key) ? key : UNKNOWN_ROW_REASON;
}

/** Category placement after the response case converter. */
export interface QuestionImportPreviewCategory {
  category: string | null;
  subcategory: string | null;
  categoryStatus: 'EXISTING' | 'NEW' | null;
  subcategoryStatus: 'EXISTING' | 'NEW' | null;
}

/** A question inspected without creating bank data. */
export interface QuestionImportPreviewRow {
  rowNumber: number;
  questionName: string | null;
  status: 'VALID' | 'DUPLICATE' | 'INVALID';
  type: string | null;
  statement: string | null;
  payload: unknown;
  criterion: unknown;
  categories: QuestionImportPreviewCategory[];
  errors: QuestionImportRowError[];
  warnings: QuestionImportRowError[];
}

/** Preview counters and file positions, reused in the selected import. */
export interface QuestionImportPreview {
  processedCount: number;
  validCount: number;
  duplicateCount: number;
  invalidCount: number;
  rows: QuestionImportPreviewRow[];
}

/** Row errors arrive with the rule inside params, just as in the final result. */
export interface RawQuestionImportPreview extends Omit<QuestionImportPreview, 'rows'> {
  rows: (Omit<QuestionImportPreviewRow, 'errors' | 'warnings'> & {
    errors: RawQuestionImportResult['errors'];
    warnings: RawQuestionImportResult['errors'];
  })[];
}

/** Types accepted by one reader; extensions have no leading dot on the wire. */
export interface QuestionImportFormat {
  format: string;
  extensions: string[];
  types: string[];
}

/** Normalizes preview errors using the same rules as the final import result. */
export function normalizeImportPreview(raw: RawQuestionImportPreview): QuestionImportPreview {
  return {
    ...raw,
    rows: raw.rows.map(row => ({
      ...row,
      errors: normalizeImportResult({ errors: row.errors }).errors,
      warnings: normalizeImportResult({ errors: row.warnings }).errors,
    })),
  };
}

/** Widest range the professor can type, so `1-999999` never builds a huge list. */
const MAX_RANGE_ROWS = 1000;

/**
 * Reads the rows the professor types to mark several at once: numbers and ranges separated by commas,
 * such as `12-16` or `2, 5, 8-10`.
 * @param text what the professor typed
 * @returns the row numbers, or undefined when the text has another shape
 */
export function parseRowRanges(text: string): number[] | undefined {
  const parts = text
    .split(',')
    .map(part => part.trim())
    .filter(Boolean);
  if (parts.length === 0) return undefined;
  const rows = new Set<number>();
  for (const part of parts) {
    const match = /^(\d+)\s*(?:-\s*(\d+))?$/.exec(part);
    if (!match) return undefined;
    const from = Number(match[1]);
    const to = match[2] === undefined ? from : Number(match[2]);
    // Past the safe integers `row++` stops moving, so the loop below would never end.
    if (!Number.isSafeInteger(from) || !Number.isSafeInteger(to) || from < 1) return undefined;
    if (to < from || to - from >= MAX_RANGE_ROWS) return undefined;
    for (let row = from; row <= to; row++) rows.add(row);
  }
  return [...rows];
}
