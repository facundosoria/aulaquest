/**
 * Domain models for the evaluation rubric authoring of a practical challenge
 * (el equipo del módulo). They mirror the camelCase view of the `EvaluationRubricController`
 * DTOs: the shared case-converter interceptor maps them to the snake_case wire,
 * and the payloads are NOT wrapped in the standard envelopes.
 */

/** How the rubric of a challenge is defined: a catalog preset or custom weights. */
export type RubricMode = 'preset' | 'custom';

/** Evaluation dimensions that carry a weight. */
export type RubricDimension = 'correctness' | 'performance' | 'complexity' | 'style';

/** Dimensions in the order they are presented. */
export const RUBRIC_DIMENSIONS: readonly RubricDimension[] = [
  'correctness',
  'performance',
  'complexity',
  'style',
];

/**
 * Closed catalog of the style criteria the engine can apply to the Style
 * dimension. `NAME_NOT_DESCRIPTIVE` is not part of it: it is informative, takes
 * no points off and the backend rejects it as an unknown id.
 */
export type RubricStyleCheck =
  | 'NAMING'
  | 'LONG_METHOD'
  | 'DUPLICATE_LITERAL'
  | 'UNUSED_CODE'
  | 'EMPTY_OR_BROAD_CATCH'
  | 'SYSTEM_OUT_OUTSIDE_MAIN'
  | 'LARGE_CLASS';

/** The three criteria every rubric applies unless the professor chooses otherwise. */
export const RUBRIC_COMMON_STYLE_CHECKS: readonly RubricStyleCheck[] = [
  'NAMING',
  'LONG_METHOD',
  'DUPLICATE_LITERAL',
];

/** The criteria that only count when the professor turns them on. */
export const RUBRIC_OPTIONAL_STYLE_CHECKS: readonly RubricStyleCheck[] = [
  'UNUSED_CODE',
  'EMPTY_OR_BROAD_CATCH',
  'SYSTEM_OUT_OUTSIDE_MAIN',
  'LARGE_CLASS',
];

/** Every style criterion, in catalog order: the order the backend returns them in. */
export const RUBRIC_STYLE_CHECKS: readonly RubricStyleCheck[] = [
  ...RUBRIC_COMMON_STYLE_CHECKS,
  ...RUBRIC_OPTIONAL_STYLE_CHECKS,
];

/** Integer weights from 0 to 100 that add up to exactly 100. A weight of 0 turns the dimension off. */
export type RubricWeights = Readonly<Record<RubricDimension, number>>;

/**
 * Body of `PUT /challenges/{id}/evaluation-rubric`. `weights` travels only in
 * `custom` mode; `presetName` and `presetVersion` are always required.
 * `styleChecks` lists the active style criteria. It travels only in `custom`
 * mode (the backend answers 400 to a preset that includes it); omitting it in
 * `custom` mode keeps the three common ones. An empty list is valid only when
 * the Style weight is 0.
 */
export interface EvaluationRubricRequest {
  readonly mode: RubricMode;
  readonly presetName: string;
  readonly presetVersion: number;
  readonly weights?: RubricWeights;
  readonly styleChecks?: readonly RubricStyleCheck[];
}

/** Longest display name the backend accepts for a profile of the professor library. */
export const LIBRARY_PROFILE_NAME_MAX_LENGTH = 100;

/**
 * Body of `POST /evaluation-profiles/mine`: the custom rubric of `PUT .../evaluation-rubric`
 * (same base preset, weights and style checks, validated the same way) plus the display name,
 * and no `mode`. The configurable criteria block is not part of a library profile yet.
 */
export interface LibraryProfileRequest {
  readonly name: string;
  readonly presetName: string;
  readonly presetVersion: number;
  readonly weights: RubricWeights;
  readonly styleChecks?: readonly RubricStyleCheck[];
}

/**
 * Body of `PUT /challenges/{id}/evaluation-rubric` that selects one profile of the library of the
 * calling professor. Nothing else travels with it: the backend rejects the preset fields.
 */
export interface LibraryProfileSelection {
  readonly mode: 'library';
  readonly libraryProfileId: string;
}

/**
 * Evaluation rubric as the backend resolves it, both for a challenge and for
 * each entry of the preset catalog (`GET /evaluation-profiles`) and of the
 * professor library (`GET /evaluation-profiles/mine`).
 * `correctnessThreshold` is owned by the profile and is read-only.
 * `styleChecks` is always present, in catalog order and without duplicates;
 * rubrics stored before the criteria existed report the three common ones.
 * `libraryName` is the display name of a library profile and is absent for any other rubric.
 */
export interface EvaluationRubricResponse {
  readonly applicableDimensions?: readonly RubricDimension[];
  readonly availableStyleChecks?: readonly RubricStyleCheck[];
  readonly defaultStyleChecks?: readonly RubricStyleCheck[];
  readonly mode: RubricMode;
  readonly evaluationProfileId: string;
  readonly profileName: string;
  readonly profileVersion: number;
  readonly presetName: string;
  readonly presetVersion: number;
  readonly language: string;
  readonly correctnessThreshold: number;
  readonly weights: RubricWeights & { readonly customCriteria?: number | null };
  readonly styleChecks: readonly RubricStyleCheck[];
  readonly libraryName?: string;
}

/**
 * Data edge of the rubric: a backend or gateway that does not report `styleChecks` yet
 * answers like a rubric stored before the criteria existed, with the three common ones.
 * @param rubric the rubric as it came on the wire
 * @returns the rubric with `styleChecks` always present
 */
export const withStyleChecks = (rubric: EvaluationRubricResponse): EvaluationRubricResponse => ({
  ...rubric,
  styleChecks:
    rubric.styleChecks ??
    rubric.defaultStyleChecks ??
    (rubric.language.toUpperCase() === 'JAVA' ? RUBRIC_COMMON_STYLE_CHECKS : []),
});
