/**
 * Standard metrics DTO returned by the CSV roster upload channel, using the
 * institutional metric names: the load reports how many rows it read, how
 * many it stored, how many it skipped as duplicates and how many it rejected.
 * The data-access service normalizes backend keys to camelCase.
 */
export interface CsvImportResult {
  /** Total number of rows evaluated, blank rows excluded. */
  processedCount: number;
  /** Number of rows accepted and added to the roster. */
  addedCount: number;
  /** Number of rows skipped because the email was already held or repeated. */
  duplicateCount: number;
  /** Number of rows rejected because of a malformed or non institutional email. */
  rejectedCount: number;
  /** Row-level detail of every row that was not added. */
  errors: CsvImportRowError[];
}

/**
 * Row-level error reported by the backend while processing the CSV file,
 * mirroring `StudentRosterCsvError`. `rowNumber` is the backend's only
 * identifier for the row, so it is not aliased.
 */
export interface CsvImportRowError {
  /** Number of the row in the source file, starting at 1. */
  rowNumber: number;
  /** Column the problem was found in. */
  field?: string;
  /**
   * Reason the row was skipped, as the backend wrote it (English): never shown. The screens show
   * the translated text of `csvRowErrorKey` instead.
   */
  message: string;
}

/**
 * Wire shape of `StudentRosterUploadSummaryDto`, the only body the CSV upload
 * endpoint answers with (200, never 204). The backend keys the metrics in
 * snake_case and the case-converter interceptor camel-cases them; every field
 * is optional because a truncated body must still normalize into zero counts
 * instead of crashing the summary.
 */
export interface RawStudentRosterUploadSummaryDto {
  processedCount?: number;
  addedCount?: number;
  duplicateCount?: number;
  rejectedCount?: number;
  errors?: {
    rowNumber?: number;
    field?: string;
    message?: string;
  }[];
}

/** Zeroed summary used when the backend answers with an empty body. */
export const EMPTY_CSV_IMPORT_RESULT: CsvImportResult = {
  processedCount: 0,
  addedCount: 0,
  duplicateCount: 0,
  rejectedCount: 0,
  errors: [],
};

/**
 * Normalizes the upload summary into the counters the UI consumes.
 *
 * Reads defensively on purpose: a missing or empty body (a proxy that strips
 * the payload, a 204 from an intermediary) yields a zeroed result rather than
 * a runtime error, and every counter falls back to 0 so a partial DTO never
 * renders `undefined`.
 */
export function normalizeCsvImportResult(
  raw?: RawStudentRosterUploadSummaryDto | null,
): CsvImportResult {
  if (!raw) {
    return { ...EMPTY_CSV_IMPORT_RESULT, errors: [] };
  }
  return {
    processedCount: raw.processedCount ?? 0,
    addedCount: raw.addedCount ?? 0,
    duplicateCount: raw.duplicateCount ?? 0,
    rejectedCount: raw.rejectedCount ?? 0,
    errors: (raw.errors ?? []).map(error => ({
      rowNumber: error.rowNumber ?? 0,
      field: error.field,
      message: error.message ?? '',
    })),
  };
}

/** Endpoint that ingests the completed CSV roster file. */
export const CSV_IMPORT_ENDPOINT = '/course/course-cohorts/{cohortId}/student-template';

/** Endpoint that adds a single email to the roster. */
export const ADD_ROSTER_ENTRY_ENDPOINT = '/course/course-cohorts/{cohortId}/student-roster/entries';

/** Body of the single-email addition; the interceptor sends `institutional_email`. */
export interface AddRosterEntryRequest {
  institutionalEmail: string;
}

/** Header of the one-column template the app offers; the backend also reads a header-only file. */
export const CSV_TEMPLATE_HEADER = 'institutional_email';

/**
 * Builds the roster template offered for download: a single header row.
 * The backend parser accepts it as-is and still reads the legacy four-column
 * template, so a previously downloaded file keeps working.
 */
export function buildRosterTemplateCsv(): Blob {
  return new Blob([`${CSV_TEMPLATE_HEADER}\n`], { type: 'text/csv;charset=utf-8' });
}

/** Accepted file extension for the roster template. */
export const CSV_FILE_EXTENSION = '.csv';

/** `accept` value for the roster picker: only CSV files can be selected. */
export const CSV_MIME_TYPES = '.csv,text/csv';

/** Maximum upload size for the CSV file (5 MB). */
export const CSV_MAX_SIZE_BYTES = 5 * 1024 * 1024;

/** Fallback file name used when the browser download is triggered. */
export const CSV_TEMPLATE_FILE_NAME = 'plantilla-padron.csv';
