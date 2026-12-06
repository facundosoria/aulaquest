import {
  PlatformApprovalRate,
  PlatformRiskCounts,
  PlatformRiskDistribution,
} from '../../07-admin-dashboard-shell/data-access/platform-overview.models';
import { ReportMetric, ReportRow } from '../../../data-access/reports.models';

export {
  PLATFORM_OVERVIEW_ENDPOINT,
  type PlatformApprovalRate,
  type PlatformOverview,
  type PlatformRiskCounts,
  type PlatformRiskDistribution,
  platformRiskCounts,
} from '../../07-admin-dashboard-shell/data-access/platform-overview.models';

export { REPORT_RUN_ENDPOINT } from '../../15-report-builder/data-access/report-builder.models';

/**
 * Consolidated indicators for one course row in the academic summary.
 * Designed to provide aggregate visibility without exposing individual student data.
 */
export interface AcademicCourseRow {
  /** Cohort/Course identifier (UUID or code). */
  courseId: string;
  /** Human-readable course display name resolved from CourseLookupService. */
  courseName: string;
  /** Number of active students in the selected period. */
  activeStudents: number | null;
  /** Percentage of approved challenges/students (0-100). */
  approvalRate: number | null;
  /** Percentage of failed challenges/students (0-100). */
  failureRate: number | null;
  /** Percentage of promoted students (0-100). */
  promotionRate: number | null;
  /** Percentage of dropouts (0-100). */
  dropoutRate: number | null;
  /** Count or percentage of late submissions. */
  lateSubmissions: number | null;
  [key: string]: string | number | boolean | null;
}

/** Top-level platform KPIs summary. */
export interface AcademicSummaryKpis {
  generatedAt: string;
  approvalRate: PlatformApprovalRate;
  riskDistribution: PlatformRiskDistribution;
  riskCounts: PlatformRiskCounts | null;
}

/** Metrics requested to the report run endpoint for the academic summary. */
export const ACADEMIC_SUMMARY_METRICS: readonly ReportMetric[] = [
  'ACTIVE_STUDENTS',
  'APPROVAL_RATE',
  'FAILURE_RATE',
  'PROMOTION_RATE',
  'DROPOUT_RATE',
  'LATE_SUBMISSIONS',
];

/**
 * Maps a raw backend report row into an `AcademicCourseRow`.
 *
 * @param row raw row from `/backoffice/reports/run`
 * @param courseName resolved friendly name of the course
 */
export function mapReportRowToAcademicCourse(
  row: ReportRow,
  courseName?: string,
): AcademicCourseRow {
  const courseId = row.dimensions.COURSE ?? '';
  const values = row.values ?? {};

  const trimmedName = courseName?.trim();
  const fallbackName = courseId.length > 0 ? courseId : '—';
  const resolvedName = trimmedName && trimmedName.length > 0 ? trimmedName : fallbackName;

  return {
    courseId,
    courseName: resolvedName,
    activeStudents: values.ACTIVE_STUDENTS ?? null,
    approvalRate: values.APPROVAL_RATE ?? null,
    failureRate: values.FAILURE_RATE ?? null,
    promotionRate: values.PROMOTION_RATE ?? null,
    dropoutRate: values.DROPOUT_RATE ?? null,
    lateSubmissions: values.LATE_SUBMISSIONS ?? null,
  };
}
