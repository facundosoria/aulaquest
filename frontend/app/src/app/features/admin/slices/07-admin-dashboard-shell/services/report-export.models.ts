import { ReportConfig } from '../../../data-access/reports.models';

/**
 * Report the backend exports asynchronously (HU09, ExportType). AI_CONSUMPTION_METRICS is left
 * out on purpose: the backend answers 501 until the T07 consumption data is integrated.
 */
export const REPORT_EXPORT_TYPES = [
  'COHORT_SUMMARY',
  'TEACHER_PANEL',
  'DYNAMIC_METRICS',
  'PARAMETERS_AUDIT',
  'STUDENTS_AT_RISK',
  'ORGANIZATION_SUMMARY',
] as const;

/** Report type derived from the shared runtime catalogue, including non-picker reports. */
export type ReportExportType = (typeof REPORT_EXPORT_TYPES)[number];

/**
 * Lifecycle of an export job (HU09, ExportStatus).
 */
export type ReportExportStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'EXPIRED';

/** Trusted, client-generated notes that can be announced next to a tracked export. */
export type ReportExportNotice =
  'expired' | 'stillRunning' | 'forbiddenCourse' | 'forbiddenReport' | 'notFound' | 'generic';

/**
 * File format of an export (HU09, ExportFormat).
 */
export type ReportExportFormat = 'CSV' | 'PDF' | 'XLSX';

/**
 * A format offered in the panel; one the backend does not generate yet is omitted from the picker.
 */
export interface ReportExportFormatOption {
  format: ReportExportFormat;
  label: string;
  available: boolean;
}

/** Formats of the panel, the available ones first. */
export const REPORT_EXPORT_FORMATS: readonly ReportExportFormatOption[] = [
  { format: 'CSV', label: 'CSV', available: true },
  { format: 'PDF', label: 'PDF', available: true },
  { format: 'XLSX', label: 'Excel (XLSX)', available: true },
];

/**
 * Export job as the Backoffice returns it (ExportJobResponseDto).
 */
export interface ReportExportJob {
  jobId: string;
  status: ReportExportStatus;
  exportType: ReportExportType;
  format: ReportExportFormat;
  courseId: string | null;
  downloadUrl: string | null;
  expiresAt: string | null;
  createdAt: string | null;
  completedAt: string | null;
  errorMessage: string | null;
}

/**
 * Filters of a PARAMETERS_AUDIT export: the ones of GET /backoffice/audit, so the file holds the
 * rows of the audit screen. Instants are ISO-8601 in UTC; a missing field is no filter.
 */
export interface ReportExportAuditFilters {
  entity_type?: string[];
  course_id?: string;
  q?: string;
  sort?: string;
  resource?: string;
  actorId?: string;
  eventType?: string[];
  from?: string;
  to?: string;
}

/**
 * One course of an ORGANIZATION_SUMMARY export, as the session read it from the courses service.
 * The Backoffice checks that they belong to the organization of the session.
 */
export interface OrganizationSummaryCourse {
  id: string;
  name: string;
  cohort?: string;
  status?: 'DRAFT' | 'ACTIVE' | 'ARCHIVED';
  /** Planned start, YYYY-MM-DD. */
  startDate?: string;
  /** Planned end, YYYY-MM-DD. */
  endDate?: string;
}

/**
 * Period and courses of an ORGANIZATION_SUMMARY export. Both dates are inclusive days, YYYY-MM-DD.
 */
export interface OrganizationSummaryRequest {
  from: string;
  to: string;
  courses: OrganizationSummaryCourse[];
}

/**
 * What the admin asks to export; the course is required by some reports.
 */
export interface ReportExportRequest {
  exportType: ReportExportType;
  courseId?: string;
  /** Only for ORGANIZATION_SUMMARY: left out, the organization is the session's; another one is refused (403). */
  organizationId?: string;
  /** Period and courses; only for ORGANIZATION_SUMMARY. */
  organizationSummary?: OrganizationSummaryRequest;
  /** CSV when absent. */
  format?: ReportExportFormat;
  /** Only for PARAMETERS_AUDIT: the backend refuses them on any other report. */
  filters?: ReportExportAuditFilters;
  /**
   * Only for DYNAMIC_METRICS, which requires it: the report to run, as the builder ran it. Its
   * course travels inside it, so no `courseId` is sent beside it.
   */
  config?: ReportConfig;
}

/**
 * A report the admin can export, with its label and whether it needs a course.
 */
export interface ReportExportOption {
  type: ReportExportType;
  /** Spanish name, used where no translation is available (e.g. file names); the UI reads `labelKey`. */
  label: string;
  /** i18n key of the name shown in the panel. */
  labelKey: string;
  requiresCourse: boolean;
  /** True when the report is strictly platform-wide and never filters by course. */
  platformOnly?: boolean;
  /** True when the report cannot be exported without the definition of a report to run. */
  needsDefinition?: boolean;
}

/**
 * Reports offered in the export panel. Cohort, teacher panel and students at risk
 * are per course (the backend answers 400 without one); dynamic metrics export the report the
 * builder ran, whose course is part of it (the backend answers 400 without that definition);
 * parameters audit is strictly platform-wide.
 */
export const REPORT_EXPORT_OPTIONS: readonly ReportExportOption[] = [
  {
    type: 'COHORT_SUMMARY',
    label: 'Resumen de curso',
    labelKey: 'admin.reportExport.types.cohortSummary',
    requiresCourse: true,
  },
  {
    type: 'TEACHER_PANEL',
    label: 'Panel docente',
    labelKey: 'admin.reportExport.types.teacherPanel',
    requiresCourse: true,
  },
  {
    type: 'STUDENTS_AT_RISK',
    label: 'Alumnos en riesgo',
    labelKey: 'admin.reportExport.types.studentsAtRisk',
    requiresCourse: true,
  },
  {
    type: 'DYNAMIC_METRICS',
    // i18n-exempt: Spanish fallback; the dictionaries hold the translation
    label: 'Métricas dinámicas',
    labelKey: 'admin.reportExport.types.dynamicMetrics',
    requiresCourse: false,
    needsDefinition: true,
  },
  {
    type: 'PARAMETERS_AUDIT',
    // i18n-exempt: Spanish fallback; the dictionaries hold the translation
    label: 'Auditoría de parámetros',
    labelKey: 'admin.reportExport.types.parametersAudit',
    requiresCourse: false,
    platformOnly: true,
  },
];

/**
 * Whether a report needs a course to be exported.
 *
 * @param type the report type
 * @returns true for the per-course reports
 */
export function requiresCourse(type: ReportExportType): boolean {
  return REPORT_EXPORT_OPTIONS.find(option => option.type === type)?.requiresCourse ?? false;
}

/**
 * Whether a report is strictly platform-wide and cannot filter by course.
 *
 * @param type the report type
 * @returns true when the report is platform-only
 */
export function isPlatformOnly(type: ReportExportType): boolean {
  return REPORT_EXPORT_OPTIONS.find(option => option.type === type)?.platformOnly ?? false;
}

/**
 * Whether a report is exported from the definition of a report the builder ran, not from a course
 * picked in the panel.
 *
 * @param type the report type
 * @returns true when the report needs that definition (dynamic metrics)
 */
export function needsDefinition(type: ReportExportType): boolean {
  return REPORT_EXPORT_OPTIONS.find(option => option.type === type)?.needsDefinition ?? false;
}

/**
 * Readable label of a report type.
 *
 * @param type the report type
 * @returns its label, or the type itself when unknown
 */
export function reportExportLabel(type: ReportExportType): string {
  return REPORT_EXPORT_OPTIONS.find(option => option.type === type)?.label ?? type;
}

/**
 * Whether a job reached a state that will not change by itself.
 *
 * @param status the job status
 * @returns true for COMPLETED, FAILED and EXPIRED
 */
export function isTerminalExportStatus(status: ReportExportStatus): boolean {
  return status === 'COMPLETED' || status === 'FAILED' || status === 'EXPIRED';
}

/**
 * i18n key of the name of a report type.
 *
 * @param type the report type
 * @returns its key, or an empty string when unknown
 */
export function reportExportLabelKey(type: ReportExportType): string {
  // Not in the export catalogue: it is asked from the organization settings, not the export screen.
  if (type === 'ORGANIZATION_SUMMARY') {
    return 'admin.settings.periodReport.title';
  }
  return REPORT_EXPORT_OPTIONS.find(option => option.type === type)?.labelKey ?? '';
}

/** Lowercase, accent-free, dash-separated form of a text, safe inside a file name. */
function fileSlug(text: string): string {
  return text
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

/**
 * A date and time written with the system pattern (SYS-03), made safe for a file name: the
 * separators of the date and the time become hyphens and the gap between them an underscore, so
 * `05/11/2026 02:07` is `05-11-2026_02-07`.
 *
 * @param text the date and time as the system settings write it
 * @returns the text for a file name, empty when nothing usable is left
 */
export function reportExportFileStamp(text: string): string {
  return text
    .trim()
    .replace(/[/:]+/g, '-')
    .replace(/\s+/g, '_')
    .replace(/[^\p{L}\p{N}_-]+/gu, '');
}

/**
 * File name of a downloaded export, e.g. `resumen-de-curso-programacion-iv.csv`, or
 * `resumen-de-curso-programacion-iv-05-11-2026_02-07.pdf` for a PDF or an Excel, which carry the
 * date and time of the export. The course shows by its name, never by its id; without a known
 * name the file says only `curso`.
 *
 * @param job the export job
 * @param courseName name of the course of the job, when it is known
 * @param stamp date and time of the export for a file name, see `reportExportFileStamp`
 * @returns the file name
 */
export function reportExportFileName(
  job: ReportExportJob,
  courseName?: string,
  stamp?: string,
): string {
  const scope = job.courseId === null ? 'plataforma' : fileSlug(courseName ?? '') || 'curso';
  const dated = stamp && job.format !== 'CSV' ? `-${stamp}` : '';
  return `${fileSlug(reportExportLabel(job.exportType))}-${scope}${dated}.${job.format.toLowerCase()}`;
}
