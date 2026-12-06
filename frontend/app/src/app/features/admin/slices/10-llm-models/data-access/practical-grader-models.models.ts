/** A model the organization admits for grading practical challenges with AI. */
export interface PracticalGraderModel {
  /** Protocol of the provider (`openai-compatible`, `anthropic`...), as llm-service names it. */
  readonly providerKey: string;
  readonly modelId: string;
}

/** `PUT /llm/admin/practical-grader-models`: replaces the whole list of the organization. */
export interface PracticalGraderModelsRequest {
  readonly models: readonly PracticalGraderModel[];
}

/** The answer of the list: the bare array or llm-service's `{ models }` or `{ items }` envelope. */
export type PracticalGraderModelsAnswer =
  | readonly PracticalGraderModel[]
  | { readonly models?: readonly PracticalGraderModel[] }
  | { readonly items?: readonly PracticalGraderModel[] }
  | null
  | undefined;

/**
 * @param raw the list answer
 * @returns the admitted models it carries; empty when the organization admits any chat model
 */
export function practicalGraderListOf(
  raw: PracticalGraderModelsAnswer,
): readonly PracticalGraderModel[] {
  if (!raw) {
    return [];
  }
  if (Array.isArray(raw)) {
    return raw as readonly PracticalGraderModel[];
  }
  const envelope = raw as {
    models?: readonly PracticalGraderModel[];
    items?: readonly PracticalGraderModel[];
  };
  return envelope.models ?? envelope.items ?? [];
}

/**
 * @param model a model of a provider
 * @returns the key that tells it apart in a set of selected models
 */
export function practicalGraderKey(model: PracticalGraderModel): string {
  return `${model.providerKey}::${model.modelId}`;
}

/**
 * Whether a model may be offered to a teacher for grading. An empty list admits any model, as the
 * back does; the server stays the authority and answers 422 for the rest.
 *
 * @param admitted the list the administration saved
 * @param model the model to offer
 * @returns whether the teacher may pick it
 */
export function isAdmittedForGrading(
  admitted: readonly PracticalGraderModel[],
  model: PracticalGraderModel,
): boolean {
  const key = practicalGraderKey(model);
  return admitted.length === 0 || admitted.some(item => practicalGraderKey(item) === key);
}
