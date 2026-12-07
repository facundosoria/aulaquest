import { I18nPort } from '../../../../../core/i18n';

import {
  ReportConfig,
  ReportMetric,
  ReportRunRequest,
  ReportTemplate,
} from '../../../data-access/reports.models';
import { translatedOr } from '../../../data-access/risk-labels';
import { TEAM_NAMES } from '../../../data-access/team-names';

/** Catalog of the metrics a report can compute (15-T1). */
export const REPORT_METRICS_ENDPOINT = '/backoffice/reports/metrics';

/** Templates of the caller: list and save (15-T3). */
export const REPORT_TEMPLATES_ENDPOINT = '/backoffice/reports/templates';

/** Runs a template or an inline config (15-T2/T4). */
export const REPORT_RUN_ENDPOINT = '/backoffice/reports/run';

/** Page size bounds of a run, mirroring ReportRunRequestDto on the backend. */
export const MIN_PAGE_SIZE = 1;
export const MAX_PAGE_SIZE = 100;
export const DEFAULT_PAGE_SIZE = 20;

/**
 * Rows of a report the builder loads at most. The backend sends them 100 at a time, the builder
 * joins them and pages, searches and filters them here, because the names of courses and
 * challenges are only known to the front. A bigger report is cut and says so.
 */
export const MAX_LOADED_ROWS = 1000;

/** UI label of every metric and grouping dimension; they live with the shared report contracts. */
export {
  DIMENSION_LABELS,
  METRIC_LABELS,
  dimensionLabel,
  metricLabel,
} from '../../../data-access/report-labels';

/**
 * UI name of the theme that supplies a metric, keyed by the `sourceTeam` code of the
 * catalog. Internal codes (T03, Motor de desafíos) never reach the screen; an unknown code has no entry
 * and the reason says "su fuente de datos". T12 is this Backoffice: its own metrics (risk
 * distribution) are always available, so it only shows if that ever changes.
 */
export const METRIC_SOURCE_NAMES: Readonly<Partial<Record<string, string>>> = TEAM_NAMES;

/** Reason of a metric its source never supplies, when the generic one would say too little. */
export const NOT_PROVIDED_REASONS: Readonly<Partial<Record<ReportMetric, string>>> = {
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  AI_TUTOR_USAGE: 'El módulo de Desafíos no informa si se usó el tutor IA en cada intento.',
};

/**
 * Metrics the builder no longer offers. The backend still names them in the templates already
 * saved and in the exports it already made, so they stay in `ReportMetric` and keep their label,
 * but the form never lists them as a choice and never keeps them selected, even when an older
 * catalog still sends them.
 */
export const RETIRED_METRICS: readonly ReportMetric[] = ['AI_TUTOR_USAGE'];

/** UI label of every risk level; it lives with the shared report contracts. */
export { RISK_LEVEL_LABELS } from '../../../data-access/risk-labels';

/** Known source name; unknown source codes never become user-facing labels. */
export function reportSourceLabel(code: string, i18n?: I18nPort): string | undefined {
  if (!Object.hasOwn(METRIC_SOURCE_NAMES, code)) return undefined;
  return translatedOr(
    i18n,
    `admin.reportBuilder.sources.${code.toLowerCase()}`,
    METRIC_SOURCE_NAMES[code] ?? '',
  );
}

/**
 * Builds the request that runs an inline config. The backend accepts either a
 * template or a config, never both, so the template is always null here.
 *
 * @param config report definition built in the form
 * @param page zero-based page to read
 * @param size rows per page, between MIN_PAGE_SIZE and MAX_PAGE_SIZE
 */
export function configRunRequest(
  config: ReportConfig,
  page = 0,
  size = DEFAULT_PAGE_SIZE,
): ReportRunRequest {
  return { templateId: null, config, page, size };
}

/** What the form asks to save: the current definition under a name. */
export interface TemplateSaveRequest {
  name: string;
  favorite: boolean;
  config: ReportConfig;
}

/** Shown when the user tries to save a template without a name. */
// i18n-exempt: Spanish fallback; the dictionaries hold the translation
export const TEMPLATE_NAME_REQUIRED_MESSAGE = 'Poné un nombre para la plantilla.';

/**
 * Builds the template the backend saves. Its course is the one of the config,
 * so both always agree; the id stays null until the backend assigns it.
 *
 * @param request name, favorite flag and definition coming from the form
 */
export function newTemplate(request: TemplateSaveRequest): ReportTemplate {
  return {
    id: null,
    name: request.name,
    courseId: request.config.courseId,
    config: request.config,
    favorite: request.favorite,
  };
}

/**
 * Orders the caller's templates for the list: favorites first, then by name.
 *
 * @param templates templates as the backend returned them
 * @returns a new sorted array; the input is not mutated
 */
export function sortTemplates(templates: readonly ReportTemplate[]): ReportTemplate[] {
  return [...templates].sort(
    (left, right) =>
      Number(right.favorite) - Number(left.favorite) || left.name.localeCompare(right.name, 'es'),
  );
}

/**
 * Row count in words, singular for one row.
 *
 * @param count number of rows
 */
export function rowsLabel(count: number, i18n?: I18nPort): string {
  return translatedOr(
    i18n,
    `admin.reportBuilder.${count === 1 ? 'oneRow' : 'manyRows'}`,
    count === 1 ? '1 fila' : `${count} filas`,
    { count },
  );
}
