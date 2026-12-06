import {
  GoldenSetVersion,
  HistoryRun,
  MAX_FINAL_MAE,
  MAX_INDIVIDUAL_ERROR,
  RUN_FAILURE_CODES,
  RunMetric,
} from './calibration.models';
import { RubricPack } from './catalogs.models';

/**
 * A run as the teacher reads it. A technical failure never reads as if the rubric had failed
 * (AGENTS.md, backoffice lists): `serverFailed` and `cancelled` say "launch it again".
 */
export type RunStatus =
  'active' | 'running' | 'passed' | 'notPassed' | 'serverFailed' | 'cancelled' | 'expired';

/** Badge tone of each status (the kit's family map: done, running, attention, failed, idle). */
export type StatusTone = 'success' | 'primary' | 'gold' | 'danger' | 'neutral';

export const RUN_STATUS_TONE: Record<RunStatus, StatusTone> = {
  active: 'success',
  running: 'primary',
  passed: 'success',
  notPassed: 'danger',
  serverFailed: 'gold',
  cancelled: 'neutral',
  expired: 'neutral',
};

/** @returns the plain-language status of a run of the history */
export function runStatus(run: HistoryRun, activeRunId: string | null): RunStatus {
  if (run.id === activeRunId) return 'active';
  switch (run.state) {
    case 'QUEUED':
    case 'RUNNING':
      return 'running';
    case 'PASSED':
      return 'passed';
    case 'FAILED':
      return run.failure_code && RUN_FAILURE_CODES.includes(run.failure_code)
        ? 'serverFailed'
        : 'notPassed';
    case 'CANCELLED':
      return 'cancelled';
    default:
      return 'expired';
  }
}

/** How far the evaluator was from the teacher, in points: ok within PAR-14, bad beyond twice. */
export type DifferenceTone = 'success' | 'warning' | 'danger';

export function differenceTone(points: number, limit = MAX_FINAL_MAE): DifferenceTone {
  if (points <= limit) return 'success';
  return points <= limit * 2 ? 'warning' : 'danger';
}

/** The average distance of the evaluator per criterion, the largest first. */
export interface CriterionDifference {
  key: string;
  points: number;
}

/** @returns the average absolute error of each criterion of a run */
export function differenceByCriterion(metrics: readonly RunMetric[]): CriterionDifference[] {
  const groups = new Map<string, number[]>();
  for (const row of metrics) {
    const key = row.dimension ?? row.subcriterion_id ?? '';
    if (!key) continue;
    groups.set(key, [...(groups.get(key) ?? []), row.absolute_error]);
  }
  return [...groups.entries()]
    .map(([key, errors]) => ({ key, points: round(average(errors)) }))
    .sort((a, b) => b.points - a.points);
}

/** The teacher's score and the evaluator's, averaged over the criteria of a case. */
export interface CaseComparison {
  caseId: string;
  teacher: number;
  evaluator: number;
  difference: number;
  tone: DifferenceTone;
}

/** @returns one row per case, in the order the cases first appear */
export function comparisonByCase(metrics: readonly RunMetric[]): CaseComparison[] {
  const order: string[] = [];
  const groups = new Map<string, RunMetric[]>();
  for (const row of metrics) {
    if (!groups.has(row.case_id)) order.push(row.case_id);
    groups.set(row.case_id, [...(groups.get(row.case_id) ?? []), row]);
  }
  return order.map(caseId => {
    const rows = groups.get(caseId) ?? [];
    const teacher = Math.round(average(rows.map(row => row.human_score)));
    const evaluator = Math.round(average(rows.map(row => row.model_score)));
    const difference = evaluator - teacher;
    return {
      caseId,
      teacher,
      evaluator,
      difference,
      tone: differenceTone(Math.abs(difference), MAX_INDIVIDUAL_ERROR),
    };
  });
}

/** @returns the name and version of the rubric a run used, when the course still lists it */
export function rubricLabelOf(
  run: Pick<HistoryRun, 'rubric_version_id'>,
  packs: readonly RubricPack[],
): { name: string; version: number } | null {
  const pack = packs.find(item => item.id === run.rubric_version_id);
  return pack ? { name: pack.name, version: pack.version } : null;
}

/**
 * @returns the published test cases prepared for a rubric version (`prepared_for_rubric_version_id`),
 *   newest first
 */
export function casesForRubric(
  sets: readonly GoldenSetVersion[],
  rubricVersionId: string,
): GoldenSetVersion[] {
  return sets
    .filter(
      item => item.state === 'PUBLISHED' && item.prepared_for_rubric_version_id === rubricVersionId,
    )
    .sort((a, b) => b.version - a.version);
}

/**
 * @param sets the test cases offered for a rubric, the best first
 * @param savedId the test cases of the calibration in use, when there is one
 * @returns the cases a launch starts on: the saved ones while they are offered, else the first
 */
export function startingCasesId(
  sets: readonly { id: string }[],
  savedId: string | null | undefined,
): string {
  return sets.find(item => item.id === savedId)?.id ?? sets[0]?.id ?? '';
}

const average = (values: readonly number[]): number =>
  values.length ? values.reduce((sum, value) => sum + value, 0) / values.length : 0;

const round = (value: number): number => Math.round(value * 10) / 10;
