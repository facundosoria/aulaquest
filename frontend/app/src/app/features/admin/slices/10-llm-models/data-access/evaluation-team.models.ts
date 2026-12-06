/** The functions of the evaluation and calibration team, as llm-service names them in its read. */
export type EvaluationTeamFunction =
  'evaluator' | 'evaluator_b' | 'evaluator_arbiter' | 'calibration_copilot';

/** Team functions assigned directly from their own cards in the models grid. */
export type AssignableEvaluationTeamFunction =
  'evaluator_b' | 'evaluator_arbiter' | 'calibration_copilot';

/** The team rows in the order the screen lists them. */
export const EVALUATION_TEAM_FUNCTIONS: readonly EvaluationTeamFunction[] = [
  'evaluator',
  'evaluator_b',
  'evaluator_arbiter',
  'calibration_copilot',
];

/** Functions an administrator assigns directly. The main evaluator is proposed and calibrated. */
export const ASSIGNABLE_TEAM_FUNCTIONS: readonly AssignableEvaluationTeamFunction[] = [
  'evaluator_b',
  'evaluator_arbiter',
  'calibration_copilot',
];

/** Stable card id used for drag-and-drop ordering in the models grid. */
export function evaluationTeamCardId(fn: AssignableEvaluationTeamFunction): string {
  return fn.toUpperCase();
}

/** What changing a member does to the calibrations already certified. */
export type TeamChangeImpact = 'recalibrate' | 'none';

/** One function of the team with the model the organization assigned (all null when it has none). */
export interface EvaluationTeamMember {
  readonly function: EvaluationTeamFunction;
  readonly modelDeploymentId: string | null;
  readonly credentialId: string | null;
  readonly credentialName: string | null;
  readonly providerKey: string | null;
  readonly modelId: string | null;
  /** Whether the model has its limits loaded. */
  readonly limitsCertified: boolean;
  readonly limitsSource: 'MANUAL' | 'PROVIDER' | null;
}

/** `GET /llm/model-assignments/evaluation-team`. */
export interface EvaluationTeam {
  readonly members: readonly EvaluationTeamMember[];
  /** Present only when the second evaluator is of the same family as the main one. */
  readonly warning?: { readonly code: string; readonly message?: string } | null;
}

/** The code llm-service uses for the same-family warning; the screen picks its own text. */
export const SAME_FAMILY_WARNING = 'EVALUATOR_B_SAME_FAMILY';

/**
 * @param fn a team function
 * @returns what changing it does: the second evaluator and the arbiter ask teachers to recalibrate
 */
export function changeImpactOf(fn: EvaluationTeamFunction): TeamChangeImpact {
  return fn === 'evaluator_b' || fn === 'evaluator_arbiter' ? 'recalibrate' : 'none';
}

/**
 * @param team the team as read
 * @param fn a team function
 * @returns its member, or undefined when the answer lacks it
 */
export function memberOf(
  team: EvaluationTeam | null | undefined,
  fn: EvaluationTeamFunction,
): EvaluationTeamMember | undefined {
  return team?.members.find(member => member.function === fn);
}

/**
 * The family of a model: the letters of its name before the first digit or dash, without the
 * provider prefix (`openai/gpt-6` is `gpt`). The same rule llm-service applies.
 *
 * @param modelId model as the provider names it
 * @returns the lowercase line, empty without a name
 */
export function modelFamilyOf(modelId: string | null | undefined): string {
  const name = (modelId ?? '').trim().toLowerCase();
  const bare = name.slice(name.lastIndexOf('/') + 1);
  return /^[a-z]*/.exec(bare)?.[0] ?? '';
}

/**
 * @param first a model
 * @param second another model
 * @returns whether both belong to the same family; a nameless model has none
 */
export function sameModelFamily(
  first: string | null | undefined,
  second: string | null | undefined,
): boolean {
  const line = modelFamilyOf(first);
  return line !== '' && line === modelFamilyOf(second);
}
