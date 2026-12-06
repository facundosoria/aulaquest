import type { ArcadeTone } from '@2026-p4-fe/ui';

/**
 * Indicators monitored by configurable alerts in reporting (HU14).
 * Matches ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator on the backend.
 */
export type AlertIndicator =
  | 'FAILURE_RATE'
  | 'INACTIVITY_DAYS'
  | 'HIGH_RISK_STUDENTS_RATE'
  | 'DROPOUT_RATE'
  | 'CSAT_SATISFACTION'
  | 'CSAT_DETRACTORS';

/**
 * Lifecycle status of an alert.
 * Matches ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus on the backend.
 */
export type AlertStatus = 'ACTIVE' | 'RESOLVED';

/**
 * Configurable alert threshold returned by the Backoffice (HU14, Task #326).
 */
export interface AlertThreshold {
  id: string;
  indicator: AlertIndicator;
  courseId: string | null;
  minValue: number | null;
  maxValue: number | null;
  enabled: boolean;
  durationMinutes?: number | null;
  createdAt: string;
  updatedAt: string | null;
}

/**
 * Payload sent to create or update an alert threshold.
 */
export interface AlertThresholdRequest {
  indicator: AlertIndicator;
  courseId?: string | null;
  minValue?: number | null;
  maxValue?: number | null;
  enabled?: boolean;
  durationMinutes?: number | null;
}

/**
 * Internal alert record evaluated by the reporting engine.
 */
export interface Alert {
  id: string;
  thresholdId: string;
  indicator: AlertIndicator;
  courseId: string | null;
  currentValue: number;
  status: AlertStatus;
  triggeredAt: string;
  resolvedAt: string | null;
  details: string | null;
  durationMinutes?: number | null;
  notifiedAt?: string | null;
  notifiedBy?: string | null;
  dispatchedNoticesCount?: number | null;
}

/**
 * Request payload sent to notify affected students of an active alert (HU23 / S3-28 / S3-30).
 */
export interface AlertNotificationRequest {
  studentIds?: string[];
  reason?: string;
}

/**
 * Affected student representation displayed in the accessible notification modal.
 * Always displays the student's full name, never their raw technical UUID (HU23 / CA2).
 */
export interface AffectedStudentItem {
  id: string;
  name: string;
  riskTone?: ArcadeTone;
  riskLabel?: string;
}

/** Backend endpoints for alert thresholds and active alerts. */
export const ALERT_THRESHOLDS_ENDPOINT = '/backoffice/reports/alert-thresholds';
export const ALERTS_ENDPOINT = '/backoffice/reports/alerts';

/** Unit an indicator is measured in; `unitText` (alert-labels.ts) says it in the user's language. */
export type AlertUnit = 'percent' | 'days';

/** Unit of each monitored indicator, as the backend measures it. */
export const ALERT_INDICATOR_UNITS: Record<AlertIndicator, AlertUnit> = {
  FAILURE_RATE: 'percent',
  INACTIVITY_DAYS: 'days',
  HIGH_RISK_STUDENTS_RATE: 'percent',
  DROPOUT_RATE: 'percent',
  CSAT_SATISFACTION: 'percent',
  CSAT_DETRACTORS: 'percent',
};

/** All available indicators for dropdown selection. */
export const ALERT_INDICATORS: AlertIndicator[] = [
  'FAILURE_RATE',
  'INACTIVITY_DAYS',
  'HIGH_RISK_STUDENTS_RATE',
  'DROPOUT_RATE',
  'CSAT_SATISFACTION',
  'CSAT_DETRACTORS',
];

/**
 * Indicators with operational telemetry and active data feeds in the backend.
 * Indicators without operational feeds (DROPOUT_RATE, CSAT_SATISFACTION, CSAT_DETRACTORS)
 * are excluded from creation to prevent configuring thresholds that can never trigger.
 */
export const OPERATIONAL_ALERT_INDICATORS: AlertIndicator[] = [
  'FAILURE_RATE',
  'INACTIVITY_DAYS',
  'HIGH_RISK_STUDENTS_RATE',
];

/** Who receives a manual alert: every enrolled student, or the chosen ones (#11865). */
export type ManualAlertRecipients = 'ALL_COURSE' | 'SELECTED';

/** Body of `POST /reports/alerts/manual`; the interceptor sends it in snake_case. */
export interface ManualAlertRequest {
  courseId: string;
  title: string;
  message: string;
  recipients: ManualAlertRecipients;
  studentIds?: string[];
}

/** A manual alert as the Backoffice returns it. */
export interface ManualAlert {
  id: string;
  courseId: string;
  title: string;
  message: string;
  recipients: ManualAlertRecipients;
  noticesCount: number;
  createdBy: string;
  createdAt: string;
  replayed: boolean;
}

/** A student of the course, shown by name and never by id. */
export interface CourseStudent {
  id: string;
  name: string;
}

/** Limits of a manual alert, the same as the backend (V46). */
export const MANUAL_ALERT_TITLE_MAX_LENGTH = 120;
export const MANUAL_ALERT_MESSAGE_MAX_LENGTH = 450;
/** Most students one manual alert can name (`student_ids`), the same as the backend. */
export const MANUAL_ALERT_MAX_SELECTED_STUDENTS = 500;

/** Backend endpoint of the manual alerts. */
export const MANUAL_ALERTS_ENDPOINT = '/backoffice/reports/alerts/manual';

/** One bounded history window, after the shared snake_case interceptor. */
export interface AlertPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
}

/** Server filters and zero-based window, shared by the container and list. */
export interface AlertPageQuery {
  page: number;
  size: number;
  status?: AlertStatus;
  courseId?: string;
  platform?: boolean;
  q?: string;
  indicators?: AlertIndicator[];
  /** Exact filter: only the alerts of this indicator (`indicator=FAILURE_RATE`), independent of `q`. */
  indicator?: AlertIndicator;
  courses?: string[];
  globalMatch?: boolean;
  /** Order asked to the backend (`triggered_at,desc`); its own default order when missing. */
  sort?: string;
}

/** Tab counters obtained without downloading either history. */
export interface AlertSummary {
  activeAlerts: number;
  manualAlerts: number;
}

/**
 * Columns of the alerts history the backend can order by, by the name of its wire field. The
 * course names come from another service, so that column is not here: a header is sortable only
 * when the server orders by it, because the table only holds one page (AD-03). The indicator is not
 * here on purpose: the table shows its translated name while the server orders by its code, so the
 * header would look unsorted in every language but English.
 */
export const ALERT_SORT_FIELDS: Readonly<Record<string, string>> = {
  status: 'status',
  value: 'current_value',
  triggeredAt: 'triggered_at',
  notification: 'notified_at',
};

/**
 * Value of the notification cell of an alert that was never notified (`notified_at` is null).
 *
 * The backend orders a missing `notified_at` last when ascending and first when descending
 * (`nullsLast` / `nullsFirst`, `AlertSortResolver`). The kit also re-sorts the page on screen by
 * comparing the cell values as text, so a never-notified row holds this far-future instant: it ends
 * up last in ascending and first in descending, the same as the server's order.
 *
 * It is a sort value, not a display one: the table sorts a column by the cell under its key, so it
 * lives in `notification` (the column's key) while `notificationText` is what the cell shows. That
 * comparison is textual, so it matches the server only while the wire emits instants in one format
 * (UTC, `Z`, same precision); another offset or sub-second precision would order the page and the
 * history differently.
 */
export const NOT_NOTIFIED_SORT_VALUE = '9999-12-31T23:59:59Z';

/** The same for the manual alerts; the course and the author are names of other services. */
export const MANUAL_ALERT_SORT_FIELDS: Readonly<Record<string, string>> = {
  title: 'title',
  notices: 'notices_count',
  sentAt: 'created_at',
};

/** Default page size options for alerts and thresholds tables. */
export const DEFAULT_PAGE_SIZE_OPTIONS: readonly number[] = [10, 20, 50];

/** Default page size options for cards view. */
export const CARDS_PAGE_SIZE_OPTIONS: readonly number[] = [6, 12, 24];

/** Standard default page size for alert tables and threshold tables. */
export const DEFAULT_PAGE_SIZE = 10;

/** Standard default page size for cards view. */
export const CARDS_DEFAULT_PAGE_SIZE = 6;

/** Wire value of a header sort (`triggered_at,desc`); undefined for a column the server cannot order. */
export function sortParam(
  fields: Readonly<Record<string, string>>,
  key: string,
  direction: string,
): string | undefined {
  const field = fields[key];
  return field === undefined ? undefined : `${field},${direction === 'desc' ? 'desc' : 'asc'}`;
}
