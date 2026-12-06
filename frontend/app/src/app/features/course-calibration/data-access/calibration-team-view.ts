import { RunMetric, RunTeam, TeamDimension, TeamLevel, TeamReading } from './calibration.models';

/** One criterion of a case as the teacher reads it: her level against A, B and the arbiter. */
export interface TeamCriterionView {
  key: string;
  criterion: string;
  resolution: TeamDimension['resolution'];
  /** The team did not decide: the case is a doubt, not a hit. */
  doubt: boolean;
  /** The arbiter had to step in because A and B chose different levels. */
  arbitrated: boolean;
  teacherLevel: TeamLevel | null;
  teamLevel: TeamLevel | null;
  /** The team settled on the level of the teacher; null while undecided or without reference. */
  matches: boolean | null;
  a: TeamReading | null;
  b: TeamReading | null;
  arbiter: TeamDimension['arbiter'] | null;
}

/** A case of the golden set with the team's reading of each criterion. */
export interface TeamCaseView {
  caseId: string;
  label: string;
  /** Some criterion stayed in doubt: the case counts as a doubt, never as a hit. */
  doubt: boolean;
  criteria: TeamCriterionView[];
}

/** The team part of the detail of one run. */
export interface TeamAttemptView {
  cases: TeamCaseView[];
  /** The run was certified without B or the arbiter. It does not block the activation. */
  incomplete: boolean;
  doubtfulCases: number;
}

/**
 * @param metrics the metrics of a run
 * @param team the team of the run, when the server reports it
 * @param caseLabel the name of a case ("Caso 2")
 * @param criterionLabel the name of a criterion
 * @returns the team's reading case by case, or null when the run did not use the team (older runs)
 */
export function teamAttemptOf(
  metrics: readonly RunMetric[],
  team: RunTeam | null | undefined,
  caseLabel: (caseId: string) => string,
  criterionLabel: (key: string) => string,
): TeamAttemptView | null {
  const order: string[] = [];
  const groups = new Map<string, TeamCriterionView[]>();
  for (const row of metrics) {
    if (!row.team || !row.dimension) continue;
    if (!groups.has(row.case_id)) order.push(row.case_id);
    groups.set(row.case_id, [
      ...(groups.get(row.case_id) ?? []),
      criterionOf(row.dimension, criterionLabel(row.dimension), row.team),
    ]);
  }
  const incomplete = !!team && !team.complete;
  if (!order.length && !incomplete) return null;
  const cases = order.map(caseId => {
    const criteria = groups.get(caseId) ?? [];
    return {
      caseId,
      label: caseLabel(caseId),
      doubt: criteria.some(item => item.doubt),
      criteria,
    };
  });
  return {
    cases,
    incomplete,
    doubtfulCases: team?.doubtful_cases ?? cases.filter(item => item.doubt).length,
  };
}

function criterionOf(key: string, criterion: string, team: TeamDimension): TeamCriterionView {
  const doubt = team.resolution === 'DOUBT';
  const teamLevel = doubt ? null : (team.level ?? null);
  const teacherLevel = team.reference_level ?? null;
  return {
    key,
    criterion,
    resolution: team.resolution,
    doubt,
    arbitrated: !!team.arbiter,
    teacherLevel,
    teamLevel,
    matches: teamLevel && teacherLevel ? teamLevel === teacherLevel : null,
    a: team.a ?? null,
    b: team.b ?? null,
    arbiter: team.arbiter ?? null,
  };
}
