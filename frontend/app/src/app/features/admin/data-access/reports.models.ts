/**
 * Sprint 2 report contracts (S2-00). They mirror the backend DTOs of
 * `reporting/dtos/{dynamic,panel,kpi}`; every owner completes their part.
 */

export type RiskLevel = 'GREEN' | 'YELLOW' | 'RED';

/** Freshness of one source theme: `NO_EVENTS` when the theme never published. */
export type SourceFreshnessStatus = 'FRESH' | 'STALE' | 'NO_EVENTS';

/** Freshness of one source theme a report reads from (HU10). */
export interface SourceFreshness {
  /** Source theme, e.g. "T03". */
  sourceTeam: string;
  status: SourceFreshnessStatus;
  /** ISO instant of the last event received, or null when none arrived yet. */
  lastEventAt: string | null;
  minutesSinceLastEvent: number | null;
}

/** Freshness of the data behind a report, computed by the backend at read time (PAR-23). */
export interface DataFreshness {
  /** ISO instant: the report holds every event up to it. Null when no source published. */
  asOf: string | null;
  /** True when any source exceeds the threshold or never published. */
  stale: boolean;
  thresholdMinutes: number;
  sources: SourceFreshness[];
}

/** Closed list of dimensions a report can be grouped by. There is no teacher dimension. */
export type ReportDimension = 'WEEK' | 'CHALLENGE' | 'RISK_LEVEL' | 'COURSE';

/** Closed list of metrics a report can compute. */
export type ReportMetric =
  | 'ACTIVE_STUDENTS'
  | 'WEEKLY_ACTIVITY'
  | 'RESOLUTION_PACE'
  | 'APPROVAL_RATE'
  | 'FAILURE_RATE'
  | 'AVG_RESOLUTION_TIME'
  | 'AI_TUTOR_USAGE'
  | 'XP_EARNED'
  | 'RISK_DISTRIBUTION'
  | 'CSAT_SATISFIED_PCT'
  | 'CSAT_DETRACTOR_PCT'
  | 'SURVEY_RESPONSES'
  | 'SURVEY_ABSTENTIONS'
  | 'PROMOTION_RATE'
  | 'DROPOUT_RATE'
  | 'LATE_SUBMISSIONS';

/** Whether a metric of the catalog can be used in a report today (backend MetricAvailability). */
export type MetricAvailability = 'AVAILABLE' | 'AWAITING_CONTRACT' | 'NOT_PROVIDED';

/** Entry of the metric catalog, as GET /reports/metrics answers it (ReportMetricInfoDto). */
export interface ReportMetricInfo {
  metric: ReportMetric;
  /** Theme that supplies the data, e.g. "T03" ("T12" is this Backoffice). */
  sourceTeam: string;
  availability: MetricAvailability;
  /** Caveat of the backend, or null. It is English and may name theme codes: the builder does not show it. */
  note: string | null;
}

/** Definition of a dynamic report; the metrics are also the result columns. */
export interface ReportConfig {
  /** Null for the whole platform (ADMIN only). */
  courseId: string | null;
  metrics: ReportMetric[];
  groupBy: ReportDimension[];
  riskLevels: RiskLevel[];
  /** ISO date, inclusive. */
  from: string;
  /** ISO date, inclusive. */
  to: string;
}

/** Saved report template, visible only to its owner. */
export interface ReportTemplate {
  id: number | null;
  name: string;
  courseId: string | null;
  config: ReportConfig;
  favorite: boolean;
}

/** Values of one dimension that keep, or leave out, the rows of a run. */
export interface ReportDimensionFilter {
  dimension: ReportDimension;
  /** The values the engine groups by: ids for courses and challenges. */
  values: string[];
}

/** Bounds of one metric a row must meet to stay in the run; a row without a value never does. */
export interface ReportRange {
  metric: ReportMetric;
  min?: number;
  max?: number;
  /** True when the row must be greater than `min`, not equal to it. */
  minExclusive?: boolean;
}

/**
 * Runs a saved template or an inline config, never both. The Backoffice filters and sorts every
 * row before it cuts the page, so the page and `totalElements` cover the whole report.
 */
export interface ReportRunRequest {
  templateId: number | null;
  config: ReportConfig | null;
  page: number;
  size: number;
  /** Metrics or dimensions of the report, each `KEY` or `KEY,asc|desc`, the first key first. */
  sort?: string[];
  /**
   * Without `sort`, the rows follow the order of these values and the unlisted ones go after them;
   * it never filters. The names live in other services, so a screen sorts by name with it.
   */
  order?: ReportDimensionFilter;
  include?: ReportDimensionFilter[];
  /** A row stays when it meets at least one of these: a free text search over several dimensions. */
  includeAny?: ReportDimensionFilter[];
  exclude?: ReportDimensionFilter[];
  ranges?: ReportRange[];
}

export interface ReportRow {
  dimensions: Partial<Record<ReportDimension, string>>;
  /** A metric is null when the backend has no data for it in that group. */
  values: Partial<Record<ReportMetric, number | null>>;
}

export interface ReportRunResponse {
  metrics: ReportMetric[];
  groupBy: ReportDimension[];
  rows: ReportRow[];
  /** Requested metrics whose source contract is not available yet. */
  unavailableMetrics: ReportMetric[];
  page: number;
  size: number;
  /** Rows of the whole report that pass the filters of the request. */
  totalElements: number;
  /**
   * Rows the engine computed before the filters: zero means a report without data, more than zero
   * with no row left means nothing passed the filters. Absent from a Backoffice that predates it.
   */
  unfilteredElements?: number;
  /** Null when the engine does not report it: ReportRunResponseDto.freshness has no default. */
  freshness: DataFreshness | null;
}

export interface StudentActivitySummary {
  courseId: string;
  studentId: string;
  lastActivityAt: string | null;
  attempts: number;
  passed: number;
  failed: number;
  /** Challenges passed by the student (distinct from passed attempts). */
  challenges_passed?: number | null;
  challengesPassed?: number | null;
  /** Challenges failed by the student. */
  challenges_failed?: number | null;
  challengesFailed?: number | null;
  livesExhausted: number;
  riskLevel: RiskLevel | null;
  riskFactors: string | null;
  riskComputedAt: string | null;
  previousRiskLevel: RiskLevel | null;
  /** Player level (gamification). */
  level?: number | null;
  /** Experience earned towards current level. */
  currentXp?: number | null;
  /** Total experience needed for current level. */
  levelXp?: number | null;
  /** Current lives remaining. */
  lives?: number | null;
  /** Maximum lives pool (e.g. 5). */
  maxLives?: number | null;
  /**
   * Lives the student has right now, as the bank (T08) last reported them. Null when T08 sent no
   * balance for the student; absent from backends that predate the field. It may exceed the
   * maximum of the cohort: a student keeps their lives when PAR-12 is lowered. It may be 0.
   */
  currentLives?: number | null;
  /** Total coins balance. */
  coins?: number | null;
}

/** Where the lives configuration of a cohort comes from: its own PAR-12, the global one, or the factory default. */
export type LivesConfigSource = 'COHORT' | 'GLOBAL' | 'FACTORY_DEFAULT';

/** PAR-12 in force for a cohort (initial and maximum lives), with where it was resolved from. */
export interface LivesConfig {
  initialLives: number;
  maxLives: number;
  source: LivesConfigSource;
}

/** Teacher panel of one course; it never contains data from other courses. */
export interface TeacherPanelResponse {
  /** Null for the panel of the whole platform, which has no course. */
  courseId: string | null;
  students: StudentActivitySummary[];
  riskDistribution: Partial<Record<RiskLevel, number>>;
  courseApprovalRate: number | null;
  freshness: DataFreshness;
  /** Effective PAR-12 of the cohort; absent from backends that predate the field. */
  livesConfig?: LivesConfig | null;
}
