/**
 * Audiences a help-chatbot manual exists for.
 * A manual is global: it belongs to no organization.
 */
export type HelpManualAudience = 'STUDENT' | 'PROFESSOR' | 'GESTOR' | 'ADMIN';

/** Possible states of a manual, as the backend returns them. */
export type HelpManualStatus = 'INDEXING' | 'ACTIVE' | 'RETIRED' | 'FAILED';

/** Format a manual was written in: a PDF, or a Markdown package built from a Google Docs export. */
export type HelpManualSourceFormat = 'PDF' | 'MARKDOWN';

/** Whether a feature of a Markdown manual was published or left out. */
export type HelpManualReportSeverity = 'SKIPPED' | 'WARNING';

/** One line of the publish report: a feature left out, or published with a warning. */
export interface HelpManualReportEntry {
  readonly severity: HelpManualReportSeverity;
  /** Closed code of the backend (`FEATURE_WITHOUT_BLOCKS`, `IMAGE_MISSING`, ...). */
  readonly code: string;
  /** `N.M` number of the feature, when the backend knows it. */
  readonly featureNumber: string | null;
  readonly featureTitle: string | null;
  /** Reason, in the language of the manual, shown as the backend sends it. */
  readonly message: string;
  /** Line of `manual.md`, when known. */
  readonly line: number | null;
}

/** Publish report of a Markdown manual (`HelpManualResponse.report`). */
export interface HelpManualReport {
  readonly publishedFeatures: number;
  readonly skippedFeatures: number;
  readonly imageCount: number;
  readonly warningCount: number;
  readonly entries: readonly HelpManualReportEntry[];
}

/** Report as the backend returns it, with the optional fields omitted when unknown. */
export interface HelpManualReportDto {
  readonly publishedFeatures: number;
  readonly skippedFeatures: number;
  readonly imageCount: number;
  readonly warningCount: number;
  readonly entries?: readonly {
    readonly severity: HelpManualReportSeverity;
    readonly code: string;
    readonly featureNumber?: string | null;
    readonly featureTitle?: string | null;
    readonly message: string;
    readonly line?: number | null;
  }[];
}

/** Adapts the backend report to the screen model (absent optionals become `null`). */
export function toHelpManualReport(dto: HelpManualReportDto): HelpManualReport {
  return {
    publishedFeatures: dto.publishedFeatures,
    skippedFeatures: dto.skippedFeatures,
    imageCount: dto.imageCount,
    warningCount: dto.warningCount,
    entries: (dto.entries ?? []).map(entry => ({
      severity: entry.severity,
      code: entry.code,
      featureNumber: entry.featureNumber ?? null,
      featureTitle: entry.featureTitle ?? null,
      message: entry.message,
      line: entry.line ?? null,
    })),
  };
}

/** Data of the indexed file of a manual. */
export interface HelpManualFile {
  /** Original file name (PDF or ZIP), without version number. */
  readonly name: string;
  /** Size in bytes. */
  readonly size: number;
}

/** A manual of the global help catalog. */
export interface HelpManual {
  readonly id: string;
  readonly audience: HelpManualAudience;
  /** Version number assigned by the system (v1, v2, ...). */
  readonly version: string;
  readonly status: HelpManualStatus;
  readonly file: HelpManualFile | null;
  /** Reason of the last indexing failure, when there is one. */
  readonly failureReason: string | null;
  readonly sourceFormat: HelpManualSourceFormat;
  /** Publish report; only Markdown manuals have one. */
  readonly report: HelpManualReport | null;
  /** ISO date the version became the active one (or was uploaded, when the backend omits it). */
  readonly activatedAt: string | null;
}

/**
 * Shape the backend returns (`HelpManualResponse`), already in camelCase through the interceptor.
 * `version` is an integer and the file arrives in flat fields.
 */
export interface HelpManualDto {
  readonly id: string;
  readonly audience: HelpManualAudience;
  readonly version: number;
  readonly status: HelpManualStatus;
  readonly fileName: string;
  readonly fileSizeBytes: number;
  readonly failureReason?: string | null;
  /** Absent in answers of a backend that predates Markdown manuals: it means PDF. */
  readonly sourceFormat?: HelpManualSourceFormat;
  readonly report?: HelpManualReportDto | null;
  readonly activatedAt?: string | null;
  readonly createdAt?: string | null;
}

/** Adapts the backend answer to the screen model (`v1`, nested file). */
export function toHelpManual(dto: HelpManualDto): HelpManual {
  return {
    id: dto.id,
    audience: dto.audience,
    version: `v${dto.version}`,
    status: dto.status,
    file: dto.fileName ? { name: dto.fileName, size: dto.fileSizeBytes } : null,
    failureReason: dto.failureReason ?? null,
    sourceFormat: dto.sourceFormat ?? 'PDF',
    report: dto.report ? toHelpManualReport(dto.report) : null,
    activatedAt: dto.activatedAt ?? dto.createdAt ?? null,
  };
}

/**
 * Body of `POST /help/manuals`: the file to send and the audience it belongs to. The file is the
 * PDF as chosen, or the ZIP package the importer built from a Google Docs export.
 */
export interface UploadHelpManualRequest {
  readonly file: File;
  readonly audience: HelpManualAudience;
}

/** Display order of the table rows: one per audience, always the four. */
export const HELP_MANUAL_AUDIENCES: readonly HelpManualAudience[] = [
  'STUDENT',
  'PROFESSOR',
  'GESTOR',
  'ADMIN',
];

/** Maximum size of what is sent (PDF or package): 25 MB (same as the backend). */
export const HELP_MANUAL_MAX_FILE_SIZE_MB = 25;
export const HELP_MANUAL_MAX_FILE_SIZE_BYTES = HELP_MANUAL_MAX_FILE_SIZE_MB * 1024 * 1024;

/** Extensions and media types accepted: a PDF, or the ZIP exported from Google Docs. */
export const HELP_MANUAL_ACCEPT = '.pdf,.zip';
export const HELP_MANUAL_FILE_TYPES = ['application/pdf', 'application/zip'];

/** Kind of file the operator chose, decided by its name (the media type is only a guess). */
export type HelpManualFileKind = 'pdf' | 'zip';

/** Kind of a chosen file by extension, or `null` when it is neither a PDF nor a ZIP. */
export function helpManualFileKind(file: Pick<File, 'name'>): HelpManualFileKind | null {
  const name = file.name.toLowerCase();
  if (name.endsWith('.pdf')) return 'pdf';
  if (name.endsWith('.zip')) return 'zip';
  return null;
}

/** Formats a byte count for the screen (B, KB or MB). */
export function formatFileSize(bytes: number | null | undefined): string {
  if (bytes == null || isNaN(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** Why a file is refused before it is sent. */
export type HelpManualFileRejection = 'type' | 'size' | 'empty';

/**
 * Validates on the client before sending: a `.pdf` or `.zip` name (the media type alone is not
 * enough: the browser guesses it), a non-empty file and, for a PDF, the maximum size. A ZIP is
 * converted first, so its size limit applies to the package it becomes, not to the export.
 */
export function validateHelpManualFile(
  file: File,
): { ok: true } | { ok: false; reason: HelpManualFileRejection } {
  const kind = helpManualFileKind(file);
  if (!kind) return { ok: false, reason: 'type' };
  if (file.size === 0) return { ok: false, reason: 'empty' };
  if (kind === 'pdf' && file.size > HELP_MANUAL_MAX_FILE_SIZE_BYTES)
    return { ok: false, reason: 'size' };
  return { ok: true };
}
