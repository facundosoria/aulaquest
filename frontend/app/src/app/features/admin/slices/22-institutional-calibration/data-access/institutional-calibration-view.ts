import { HistoryRun } from '../../../../course-calibration/data-access/calibration.models';
import {
  EvaluatorCandidate,
  toCalibrationRuns,
} from '../../13-golden-set-runs/data-access/calibration-run.models';

/** The admin's single "Calibración" tab: the hub, with "Lanzar calibración" below it. */
export const INSTITUTIONAL_CALIBRATION_PATH = '/admin/llm/golden-set';

/** The pair every institutional calibration uses: a template and a golden set, both published. */
export interface ProfilePair {
  rubricId: string;
  goldenSetId: string;
}

/** A version as the selects and the history name it. */
interface NamedVersion {
  name: string;
  version: number;
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === 'object' && !Array.isArray(value);

/** @returns the pair of the institutional profile, or null when llm-service sent none */
export function profilePairOf(value: unknown): ProfilePair | null {
  if (!isRecord(value)) return null;
  const rubricId = value['rubric_version_id'];
  const goldenSetId = value['golden_set_version_id'];
  return typeof rubricId === 'string' && typeof goldenSetId === 'string'
    ? { rubricId, goldenSetId }
    : null;
}

function firstString(...values: unknown[]): string | undefined {
  return values.find((value): value is string => typeof value === 'string');
}

/** @returns the institutional runs that carry an id and a state, as the history reads them */
export function historyRunsOf(value: unknown): HistoryRun[] {
  return toCalibrationRuns(value).flatMap(run => {
    const record = run as unknown as Record<string, unknown>;
    const id = firstString(record['id'], record['run_id'], record['runId']);
    const state = firstString(record['state'], record['status']);
    return id !== undefined && state !== undefined
      ? [{ ...record, id, state } as unknown as HistoryRun]
      : [];
  });
}

/** @returns "Plantilla institucional · v2", or empty when the version is not known */
export function versionLabel(item: NamedVersion | undefined): string {
  return item ? `${item.name} · v${item.version}` : '';
}

/** @returns "Anthropic · claude-sonnet-5-5": the key and the model of a candidate */
export function candidateLabel(candidate: EvaluatorCandidate): string {
  const name = [candidate.display_name, candidate.credential_name, candidate.provider_key].find(
    value => !!value,
  );
  const parts = [name, candidate.model_id];
  return parts.filter(part => !!part).join(' · ') || candidate.id;
}

/** @returns the average error of each dimension of a run detail, the largest first */
export function errorsByDimension(detail: unknown): { key: string; points: number }[] {
  const errors = isRecord(detail) ? detail['errors_by_dimension'] : null;
  if (!isRecord(errors)) return [];
  return Object.entries(errors)
    .filter((entry): entry is [string, number] => typeof entry[1] === 'number')
    .map(([key, points]) => ({ key, points: Math.round(points * 10) / 10 }))
    .sort((a, b) => b.points - a.points);
}
