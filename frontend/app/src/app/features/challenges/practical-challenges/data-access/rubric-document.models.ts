/**
 * Models of the full evaluation rubric document (el equipo del módulo): the four base dimensions plus the block of
 * configurable criteria. They are the camelCase view of the wire the case-converter interceptor
 * maps to and from snake_case, so the keys of a criterion `params` map arrive camelized
 * (`maxStatements`) while the ids the catalog announces stay as the backend sends them
 * (`max_statements`): {@link paramKey} bridges both.
 */
import { snakeToCamel } from '../../../../core/utils/case-converter.util';

import { RubricDimension } from './rubric-authoring.models';

/** Weight of one criterion inside the criteria block when no exact weight is set. */
export type CriterionImportance = 'LOW' | 'MEDIUM' | 'HIGH';

/** What the criteria block does when a criterion could not be evaluated. */
export type PendingPolicy = 'HOLD' | 'EXCLUDE';

/** Whether a language can evaluate a criterion. */
export type CriterionApplicability = 'APPLICABLE' | 'PARTIAL' | 'NOT_APPLICABLE';

/** Type of a criterion parameter. */
export type CriterionParamType = 'INTEGER' | 'DECIMAL' | 'BOOLEAN' | 'TEXT' | 'TEXT_LIST';

/** Value a criterion parameter can hold. */
export type CriterionParamValue = string | number | boolean | readonly string[];

/** The five areas a professor weighs: the four base dimensions and the criteria block. */
export type RubricArea = RubricDimension | 'customCriteria';

/** Areas in the order they are presented. */
export const RUBRIC_AREAS: readonly RubricArea[] = [
  'correctness',
  'performance',
  'complexity',
  'style',
  'customCriteria',
];

/** Relative or normalized weight of each area. */
export type RubricAreaWeights = Readonly<Record<RubricArea, number>>;

/** Importance levels, from the lightest to the heaviest. */
export const CRITERION_IMPORTANCES: readonly CriterionImportance[] = ['LOW', 'MEDIUM', 'HIGH'];

/** One parameter of a criterion, as the catalog describes it. */
export interface CatalogParam {
  readonly id: string;
  readonly type: CriterionParamType;
  readonly name: string;
  readonly help: string;
  readonly example?: string;
  readonly min?: number;
  readonly max?: number;
  readonly default?: CriterionParamValue;
  readonly allowed?: readonly string[];
}

/** What one language can do with a criterion. */
export interface CatalogSupport {
  readonly language: string;
  readonly applicability: CriterionApplicability;
  readonly reason?: string;
}

/** One criterion of the closed catalog. */
export interface CatalogCriterion {
  readonly id: string;
  readonly name: string;
  readonly description: string;
  readonly defaultImportance: CriterionImportance;
  readonly params: readonly CatalogParam[];
  readonly applicability?: CriterionApplicability;
  readonly reason?: string;
  readonly support?: readonly CatalogSupport[];
}

/** A group of criteria. */
export interface CatalogCategory {
  readonly id: string;
  readonly name: string;
  readonly criteria: readonly CatalogCriterion[];
}

/** `GET /criteria-catalog`. */
export interface CriteriaCatalog {
  readonly language?: string;
  readonly categories: readonly CatalogCategory[];
}

/** Points of the final grade of each base dimension. */
export type DocumentWeights = Readonly<Record<RubricDimension, number>>;

/** Base block of the document: the dimensions the engine always had. */
export interface DocumentBase {
  readonly presetName?: string;
  readonly presetVersion?: number;
  readonly weights: DocumentWeights;
  readonly correctnessThreshold?: number;
  readonly styleChecks?: readonly string[];
}

/** One criterion of the block, as stored in the document. */
export interface DocumentItem {
  readonly criterionId: string;
  readonly enabled?: boolean;
  readonly importance?: CriterionImportance;
  readonly exactWeight?: number;
  readonly params?: Readonly<Record<string, unknown>>;
}

/** The criteria block of the document. */
export interface DocumentCriteria {
  readonly blockWeight: number;
  readonly pendingPolicy?: PendingPolicy;
  readonly items: readonly DocumentItem[];
}

/** The rubric as the professor edits it and the backend validates, publishes and exports it. */
export interface RubricDocument {
  readonly schemaVersion: number;
  readonly language: string;
  readonly base: DocumentBase;
  readonly criteria?: DocumentCriteria;
}

/** Real share of the final grade of each area and criterion, as the backend computed it. */
export interface RubricEffectiveWeights {
  readonly dimensions: Readonly<Record<string, number>>;
  readonly items: readonly {
    readonly criterionId: string;
    readonly enabled: boolean;
    readonly applicability: CriterionApplicability;
    readonly weightInBlock: number;
    readonly weightOfTotal: number;
  }[];
}

/** A warning of a valid rubric, located by the path of its field. */
export interface RubricWarning {
  readonly path: string;
  readonly code: string;
  readonly message?: string;
  readonly params?: Readonly<Record<string, unknown>>;
}

/** `POST /evaluation-rubric/validate` answer. */
export interface RubricValidationResponse {
  readonly valid: boolean;
  readonly rubric: RubricDocument;
  readonly effectiveWeights: RubricEffectiveWeights;
  readonly warnings: readonly RubricWarning[];
}

/** One ready-made rubric of the catalog of presets. */
export interface CriteriaPreset {
  readonly id: string;
  readonly name: string;
  readonly description: string;
  readonly rubric: RubricValidationResponse;
}

/** `GET /criteria-presets`. */
export interface CriteriaPresetsResponse {
  readonly language: string;
  readonly presets: readonly CriteriaPreset[];
}

/** A problem of the document located by the path of its field. */
export interface RubricIssue {
  readonly field: string;
  readonly code: string;
  readonly message?: string;
  readonly params?: Readonly<Record<string, unknown>>;
}

/** Outcome of the last dry run for the document the professor has on screen. */
export interface RubricValidationState {
  readonly status: 'idle' | 'checking' | 'valid' | 'invalid' | 'failed';
  /** The document the dry run was made for, to place each issue on the screen. */
  readonly document: RubricDocument | null;
  /** The normalized rubric and its effective weights, when the document is valid. */
  readonly result: RubricValidationResponse | null;
  /** The problems found, when the document is not valid. */
  readonly issues: readonly RubricIssue[];
}

/** Nothing has been checked yet. */
export const IDLE_VALIDATION: RubricValidationState = {
  status: 'idle',
  document: null,
  result: null,
  issues: [],
};

/**
 * Name of the key a criterion parameter takes in the document once the case converter ran over
 * it: the catalog announces `max_statements` and the document carries `maxStatements`.
 * @param paramId id of the parameter, as the catalog announces it
 * @returns the key of the parameter in the camelCase view of the document
 */
export const paramKey = (paramId: string): string => snakeToCamel(paramId);
