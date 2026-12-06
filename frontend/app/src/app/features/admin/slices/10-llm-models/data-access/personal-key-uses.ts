import { map, Observable, of } from 'rxjs';

import { MINE_SCOPE } from '../../09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../09-llm-providers/data-access/llm-providers.service';
import { isAdmittedForGrading, PracticalGraderModel } from './practical-grader-models.models';
import {
  CourseAssignment,
  CourseDeployment,
  LlmFunction,
  ModelChoice,
  PersonalKeyUse,
} from './function-models.models';

/** The course function each personal-key use runs, to look up the models recommended for it. */
export const FUNCTION_OF_USE: Readonly<Record<PersonalKeyUse, LlmFunction>> = {
  generator: 'GENERATOR',
  tutor: 'TUTOR',
  moderator: 'MODERATOR',
  authoring: 'AUTHORING',
  practical_grader: 'PRACTICAL_GRADER',
  open_answer_grader: 'OPEN_ANSWER_GRADER',
  agent: 'AGENT',
  code_agent: 'CODE_AGENT',
  evaluator: 'EVALUATOR',
  embedding: 'EMBEDDING',
};

/** Every use of a personal key the panel shows, in the order the cards show them. */
export const PERSONAL_KEY_USES = Object.keys(FUNCTION_OF_USE) as readonly PersonalKeyUse[];

/** Kind of model a use takes from the teacher's keys: the embedding use takes embedding models. */
export function modelKindOfUse(use: PersonalKeyUse): 'embedding' | 'chat' {
  return use === 'embedding' ? 'embedding' : 'chat';
}

/**
 * Functions llm-service recommends a model for: a personal key only turns on those models there
 * (`RecommendedModels.admits`). Any other function takes any chat model of the key.
 */
const RECOMMENDED_ONLY: readonly LlmFunction[] = ['TUTOR', 'GENERATOR', 'MODERATOR'];

/**
 * Whether a model of the teacher's keys can be turned on for a use: only the recommended ones where
 * llm-service recommends one, the model the administration calibrated for the evaluator, and any
 * chat model elsewhere. The server stays the authority and answers 422 for the rest.
 *
 * @param use the use of the personal key
 * @param choice a model of one of the teacher's keys
 * @param evaluatorModelId model the course evaluator runs, or null while it is unknown
 * @param graderAdmitted models the administration admits for grading; empty admits any
 * @returns whether the selector may offer it
 */
export function admitsPersonalModel(
  use: PersonalKeyUse,
  choice: ModelChoice,
  evaluatorModelId: string | null,
  graderAdmitted: readonly PracticalGraderModel[] = [],
): boolean {
  const fn = FUNCTION_OF_USE[use];
  if (use === 'practical_grader' && graderAdmitted.length > 0) {
    return isAdmittedForGrading(graderAdmitted, choice);
  }
  if (use === 'evaluator') {
    return evaluatorModelId !== null && choice.modelId === evaluatorModelId;
  }
  return !RECOMMENDED_ONLY.includes(fn) || choice.recommendedFor.includes(fn);
}

/**
 * @param use the use of the personal key
 * @returns the translation key of what to say when no model of the teacher can be turned on
 */
export function noPersonalModelsKey(use: PersonalKeyUse): string {
  if (use === 'evaluator') {
    return 'courses.aiSettings.personal.noSameModel';
  }
  if (use === 'embedding') {
    return 'courses.aiSettings.personal.noEmbeddingModels';
  }
  return RECOMMENDED_ONLY.includes(FUNCTION_OF_USE[use])
    ? 'courses.aiSettings.personal.noRecommendedModels'
    : 'courses.aiSettings.personal.noModels';
}

/**
 * What the course runs for the tutor when the personal key fails: the principal, then the backups
 * in priority order. A model missing from the deployments is left out.
 *
 * @param assignments what the course uses for each function
 * @param deployments every model the course may pick
 * @returns one "key · model" label per step of the chain, empty when the tutor has no principal
 */
export function tutorFallbackOf(
  assignments: readonly CourseAssignment[],
  deployments: readonly CourseDeployment[],
): string[] {
  const assignment = assignments.find(item => item.function === 'TUTOR');
  if (!assignment?.principalModelDeploymentId) {
    return [];
  }
  const ids = [
    assignment.principalModelDeploymentId,
    ...[...assignment.backups]
      .sort((a, b) => a.priority - b.priority)
      .map(backup => backup.modelDeploymentId),
  ];
  return ids.flatMap(id => {
    const deployment = deployments.find(item => item.id === id);
    return deployment
      ? [`${deployment.credentialName ?? deployment.provider} · ${deployment.modelId}`]
      : [];
  });
}

/**
 * The registered row of a model of one of the teacher's keys, registering it first when the
 * provider only offers it.
 *
 * @param providers the providers API
 * @param choice the model picked
 * @returns the deployment id to turn on
 */
export function registeredDeploymentId(
  providers: Pick<LlmProvidersService, 'registerModel'>,
  choice: ModelChoice,
): Observable<string> {
  if (choice.deploymentId) {
    return of(choice.deploymentId);
  }
  return providers
    .registerModel(MINE_SCOPE, choice.credentialId, choice.modelId, choice.kind ?? undefined)
    .pipe(map(model => model.id));
}
