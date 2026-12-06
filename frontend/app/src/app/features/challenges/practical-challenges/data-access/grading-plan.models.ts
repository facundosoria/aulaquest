/**
 * Models of the hybrid grading plan (`/challenges/{id}/grading-plan`): system-checked items and
 * AI-graded items in ONE document whose absolute weights add up to exactly 100.
 *
 * They are the camelCase view of the wire the case-converter interceptor maps to and from
 * snake_case. The pure helpers here build and change a document; checking it lives in
 * `grading-plan-draft.ts`.
 */
import {
  LlmCriterionDraft,
  LlmGradingInstructionSection,
  identifierFrom,
  roundWeight,
  uniqueIdentifier,
} from './llm-grading-rubric.models';
import { adjustLlmWeights } from './plan-items';

/** Who grades an item: the system (`DETERMINISTIC`) or the AI (`NON_DETERMINISTIC`). */
export type PlanSource = 'DETERMINISTIC' | 'NON_DETERMINISTIC';

/** What an item points to. */
export type PlanRefType = 'DIMENSION' | 'CATALOG_CRITERION' | 'LLM_CRITERION';

/** Dimensions the plan can weigh (performance is not part of the plan yet). */
export type PlanDimension = 'CORRECTNESS' | 'COMPLEXITY' | 'STYLE';

/** Order in which the dimensions are offered. */
export const PLAN_DIMENSIONS: readonly PlanDimension[] = ['CORRECTNESS', 'COMPLEXITY', 'STYLE'];

/** Limits of the document. */
export const PLAN_MAX_ITEMS = 64;
export const PLAN_MAX_SECTIONS = 16;
export const PLAN_ID_MAX_LENGTH = 64;
/** Weight a new item starts with; the teacher then scales the plan back to 100. */
export const PLAN_NEW_ITEM_WEIGHT = 10;
export const PLAN_DEFAULT_THRESHOLD = 60;

/** Texts and parameters of an item. The server fills them for system items. */
export interface PlanItemConfiguration {
  readonly label: string;
  readonly description: string;
  /** Free map; keys are camelCase here (`styleChecks`). */
  readonly params: Readonly<Record<string, unknown>>;
}

/** One evaluation of the plan. */
export interface GradingPlanItem {
  readonly itemId: string;
  readonly source: PlanSource;
  readonly refType: PlanRefType;
  readonly refId: string;
  /** Absolute percentage, greater than 0 and up to 100, with two decimals at most. */
  readonly weight: number;
  /** Higher runs first. */
  readonly priority: number;
  /** Minimum (0 to 100) the item has to reach for the attempt to pass; null when it has none. */
  readonly minimum: number | null;
  readonly configuration: PlanItemConfiguration;
}

/** What the teacher edits and the backend stores. */
export interface GradingPlanDocument {
  readonly schemaVersion: number;
  readonly language: string;
  /** Grade (0 to 100) needed to pass. */
  readonly passingThreshold: number;
  readonly items: readonly GradingPlanItem[];
  readonly instructionSections: readonly LlmGradingInstructionSection[];
  /**
   * Base rules of the AI prompt written by the teacher in place of the platform's; absent or null keeps
   * the platform's.
   */
  readonly promptInstructions?: string | null;
}

/** An immutable version of the plan. */
export interface GradingPlanVersion {
  readonly planVersionId: string;
  readonly version: number;
  readonly createdAt: string;
  readonly document: GradingPlanDocument;
}

/** `GET` and `PUT /grading-plan`. */
export interface GradingPlanState {
  /** The last saved version, active or waiting. */
  readonly candidate: GradingPlanVersion | null;
  /** The version new attempts use. */
  readonly active: GradingPlanVersion | null;
  /** AI items of the candidate whose prompt nobody approved yet. */
  readonly pendingPromptItemIds: readonly string[];
}

/** Body of `PUT /grading-plan`. */
export interface GradingPlanRequest {
  /** The candidate the edit started from; null when there was none (a stale id answers 409). */
  readonly expectedCandidateVersionId: string | null;
  readonly document: GradingPlanDocument;
  /** Saving also approves the prompt of every AI item this content renders (one step, no second approval). */
  readonly approvePrompts?: boolean;
}

/** A hypothetical result supplied by the teacher for one plan item. */
export interface PlanSimulationItemInput {
  readonly itemId: string;
  readonly state: 'EVALUATED' | 'NOT_APPLICABLE';
  /** Required for EVALUATED, absent for NOT_APPLICABLE; AI item scores are integers. */
  readonly score?: number;
}

/** One synthetic student outcome. Every plan item must appear exactly once. */
export interface PlanSimulationCaseInput {
  readonly caseId: string;
  readonly label?: string;
  readonly items: readonly PlanSimulationItemInput[];
}

/** Body of `POST /grading-plan/simulations`; document may still be an unsaved draft. */
export interface GradingPlanSimulationRequest {
  readonly document: GradingPlanDocument;
  readonly cases: readonly PlanSimulationCaseInput[];
}

export type PlanSimulationReason =
  | 'PASSED'
  | 'BELOW_THRESHOLD'
  | 'MINIMUM_NOT_MET'
  | 'BELOW_THRESHOLD_AND_MINIMUM_NOT_MET'
  | 'ALL_NOT_APPLICABLE';

/** One calculator result row. `null` values mean the item did not contribute. */
export interface PlanSimulationItemResult {
  readonly itemId: string;
  readonly source: PlanSource;
  readonly state: 'EVALUATED' | 'NOT_APPLICABLE';
  readonly score: number | null;
  readonly weight: number | null;
  readonly effectiveWeight: number | null;
  readonly contribution: number | null;
  readonly exactContribution: number | null;
  readonly minimum: number | null;
  readonly minimumMet: boolean | null;
}

/** Result of calculating one hypothetical student against the draft. */
export interface PlanSimulationCaseResult {
  readonly caseId: string;
  readonly label: string | null;
  readonly items: readonly PlanSimulationItemResult[];
  readonly automaticGrade: number | null;
  readonly suggestedPass: boolean | null;
  readonly failedMinimumItemIds: readonly string[];
  readonly reason: PlanSimulationReason;
}

/** Response of `POST /grading-plan/simulations`. */
export interface GradingPlanSimulationResponse {
  readonly passingThreshold: number;
  readonly cases: readonly PlanSimulationCaseResult[];
}

/** The prompt an AI item sends, as the teacher reviews it. JSON travels as text. */
export interface PlanPrompt {
  readonly rubricVersionId: string;
  readonly promptTemplateVersion: string;
  readonly previewSha256: string;
  readonly systemInstructions: string;
  readonly inputJson: string;
  readonly outputSchemaJson: string;
  /** Rules in force that the teacher may rewrite, never the fixed contract. */
  readonly editableInstructions?: string;
  /** Platform's editable rules, to restore and to recognize the default text. */
  readonly defaultInstructions?: string;
  readonly approvalStatus: string;
  readonly approvedBy: string | null;
  readonly approvedAt: string | null;
}

/** `GET /versions/{id}/prompts` entry. */
export interface PlanPromptEntry {
  readonly planVersionId: string;
  readonly itemId: string;
  readonly prompt: PlanPrompt;
  /** Only a draft preview carries them: the base rules in force (the part the teacher edits) and the platform's own. */
  readonly editableInstructions?: string;
  readonly defaultInstructions?: string;
}

/** A catalog criterion as much as the plan needs of it. */
export interface PlanCatalogCriterion {
  readonly id: string;
  readonly name: string;
  readonly description: string;
}

/** A plan an empty challenge starts from: correctness for everything. */
export function emptyPlanDocument(language: string): GradingPlanDocument {
  return {
    schemaVersion: 1,
    language,
    passingThreshold: PLAN_DEFAULT_THRESHOLD,
    items: [{ ...newDimensionItem('CORRECTNESS', [], []), weight: 100 }],
    instructionSections: [],
  };
}

/**
 * The document an edit starts from: the candidate, else the active version, else a fresh plan.
 * @param state what the backend answered, or undefined while it is loading
 * @param language language of the challenge, for the fresh plan
 */
export function planBase(
  state: GradingPlanState | undefined,
  language: string,
): GradingPlanDocument {
  return state?.candidate?.document ?? state?.active?.document ?? emptyPlanDocument(language);
}

/** Lowercase snake_case id of at most 64 characters, unique among `used`. */
export function planItemId(label: string, used: readonly string[]): string {
  const base = identifierFrom(label, 'criterion').slice(0, PLAN_ID_MAX_LENGTH - 4);
  const id = uniqueIdentifier(base, used);
  return id.slice(0, PLAN_ID_MAX_LENGTH);
}

/**
 * Dimensions that can still be added.
 * @param applicable dimensions the language weighs, lowercase as the language catalog sends them
 * @param items items already in the plan
 */
export function addableDimensions(
  applicable: readonly string[],
  items: readonly GradingPlanItem[],
): readonly PlanDimension[] {
  return PLAN_DIMENSIONS.filter(
    dimension =>
      applicable.includes(dimension.toLowerCase()) &&
      !items.some(entry => entry.refType === 'DIMENSION' && entry.refId === dimension),
  );
}

/** A system dimension. Only Style carries parameters: the style checks. */
export function newDimensionItem(
  dimension: PlanDimension,
  used: readonly string[],
  styleChecks: readonly string[],
): GradingPlanItem {
  return {
    itemId: planItemId(dimension.toLowerCase(), used),
    source: 'DETERMINISTIC',
    refType: 'DIMENSION',
    refId: dimension,
    weight: PLAN_NEW_ITEM_WEIGHT,
    priority: 1,
    minimum: null,
    configuration: {
      label: '',
      description: '',
      // An empty list is never sent: without the key the server applies the language defaults.
      params:
        dimension === 'STYLE' && styleChecks.length > 0 ? { styleChecks: [...styleChecks] } : {},
    },
  };
}

/** A criterion of the closed catalog; the server fills in its default parameters. */
export function newCatalogItem(
  criterion: PlanCatalogCriterion,
  used: readonly string[],
  params: Readonly<Record<string, unknown>> = {},
): GradingPlanItem {
  return {
    itemId: planItemId(criterion.id, used),
    source: 'DETERMINISTIC',
    refType: 'CATALOG_CRITERION',
    refId: criterion.id,
    weight: PLAN_NEW_ITEM_WEIGHT,
    priority: 1,
    minimum: null,
    configuration: { label: criterion.name, description: criterion.description, params },
  };
}

/** A criterion the AI grades; its id is derived from the label and doubles as `refId`. */
export function newLlmItem(
  label: string,
  description: string,
  used: readonly string[],
): GradingPlanItem {
  const itemId = planItemId(label, used);
  return {
    itemId,
    source: 'NON_DETERMINISTIC',
    refType: 'LLM_CRITERION',
    refId: itemId,
    weight: PLAN_NEW_ITEM_WEIGHT,
    priority: 1,
    minimum: null,
    configuration: { label: label.trim(), description: description.trim(), params: {} },
  };
}

/** Sum of the weights, rounded to the two decimals the backend compares. */
export function planWeightsTotal(items: readonly Pick<GradingPlanItem, 'weight'>[]): number {
  return roundWeight(items.reduce((total, entry) => total + entry.weight, 0));
}

/** Scales the weights proportionally so they add up to exactly 100 (see `adjustLlmWeights`). */
export function adjustPlanWeights(items: readonly GradingPlanItem[]): GradingPlanItem[] {
  const drafts: LlmCriterionDraft[] = items.map(entry => ({
    criterionId: entry.itemId,
    label: '',
    description: '',
    weight: String(entry.weight),
  }));
  const adjusted = adjustLlmWeights(drafts);
  return items.map((entry, index) => ({ ...entry, weight: Number(adjusted[index].weight) }));
}
