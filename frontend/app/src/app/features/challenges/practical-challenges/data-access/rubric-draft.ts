import {
  CatalogCriterion,
  CatalogParam,
  CriteriaCatalog,
  CriterionApplicability,
  CriterionImportance,
  CriterionParamValue,
  DocumentItem,
  PendingPolicy,
  RUBRIC_AREAS,
  RubricArea,
  RubricAreaWeights,
  RubricDocument,
  RubricIssue,
  paramKey,
} from './rubric-document.models';
import { normalizeAreaWeights, rescaleWeightsForDisplay } from './rubric-weights';

/** Schema version the backend accepts today. */
const SCHEMA_VERSION = 1;

/** How the editor holds one criterion while the professor works on it. */
export interface CriterionDraft {
  readonly enabled: boolean;
  /** Level of importance, or null when the document gives the criterion an exact weight. */
  readonly importance: CriterionImportance | null;
  /** Exact share of the block the document gave the criterion, kept until another level is chosen. */
  readonly exactWeight: number | null;
  /** Parameter values keyed as the document carries them (see `paramKey`). */
  readonly params: Readonly<Record<string, CriterionParamValue>>;
}

/** What the professor is editing: the whole document, with the area weights still relative. */
export interface RubricDraft {
  readonly presetName?: string;
  readonly presetVersion?: number;
  readonly correctnessThreshold?: number;
  /** Relative slider positions, not yet normalized. */
  readonly areas: RubricAreaWeights;
  readonly styleChecks: readonly string[];
  readonly pendingPolicy: PendingPolicy;
  readonly criteria: Readonly<Record<string, CriterionDraft>>;
  /** Criteria the source document listed, in its order: they keep being listed even when off. */
  readonly listed: readonly string[];
  /** Whether the source document had a criteria block. */
  readonly hadCriteriaBlock: boolean;
}

/** Support of one language for one criterion. */
export interface CriterionSupport {
  readonly applicability: CriterionApplicability;
  readonly reason: string;
}

/** Where on the screen an issue of the document belongs. */
export interface IssueLocation {
  readonly scope: 'areas' | 'style' | 'policy' | 'criteria' | 'criterion' | 'global';
  readonly criterionId?: string;
  readonly paramId?: string;
}

/**
 * Flattens the categories of the catalog.
 * @param catalog the closed catalog of criteria
 * @returns every criterion, in display order
 */
export const catalogCriteria = (catalog: CriteriaCatalog): readonly CatalogCriterion[] =>
  catalog.categories.flatMap(category => category.criteria);

/**
 * What a language can do with a criterion. The catalog is asked without a language so the
 * criteria that do not apply are still listed, and the answer is read from `support`.
 * @param criterion criterion of the catalog
 * @param language language of the challenge
 * @returns the applicability and the reason, empty when the criterion applies fully
 */
export function criterionSupport(criterion: CatalogCriterion, language: string): CriterionSupport {
  const own = criterion.support?.find(entry => entry.language === language);
  return {
    applicability: own?.applicability ?? criterion.applicability ?? 'APPLICABLE',
    reason: own?.reason ?? criterion.reason ?? '',
  };
}

/**
 * Areas a language can weigh: its applicable dimensions plus the criteria block when at least one
 * criterion can be evaluated in it.
 * @param dimensions dimensions the language produces
 * @param catalog the closed catalog of criteria
 * @param language language of the challenge
 * @returns the areas that can carry weight
 */
export function applicableAreas(
  dimensions: readonly string[],
  catalog: CriteriaCatalog,
  language: string,
): readonly RubricArea[] {
  const hasCriteria = catalogCriteria(catalog).some(
    criterion => criterionSupport(criterion, language).applicability !== 'NOT_APPLICABLE',
  );
  return RUBRIC_AREAS.filter(area =>
    area === 'customCriteria' ? hasCriteria : dimensions.includes(area),
  );
}

/**
 * Values a criterion starts with: the default of every parameter.
 * @param criterion criterion of the catalog
 * @returns the defaults, keyed as the document carries them
 */
export function defaultParams(criterion: CatalogCriterion): Record<string, CriterionParamValue> {
  const params: Record<string, CriterionParamValue> = {};
  for (const param of criterion.params) {
    if (param.default !== undefined && param.default !== null) {
      params[paramKey(param.id)] = param.default;
    }
  }
  return params;
}

const isParamValue = (value: unknown): value is CriterionParamValue =>
  typeof value === 'string' ||
  typeof value === 'number' ||
  typeof value === 'boolean' ||
  (Array.isArray(value) && value.every(entry => typeof entry === 'string'));

function criterionDraft(
  criterion: CatalogCriterion,
  item: DocumentItem | undefined,
): CriterionDraft {
  const stored: Record<string, CriterionParamValue> = {};
  for (const [key, value] of Object.entries(item?.params ?? {})) {
    if (isParamValue(value)) stored[key] = value;
  }
  const exactWeight = item?.exactWeight ?? null;
  return {
    enabled: item ? (item.enabled ?? true) : false,
    importance: exactWeight === null ? (item?.importance ?? criterion.defaultImportance) : null,
    exactWeight,
    params: { ...defaultParams(criterion), ...stored },
  };
}

/**
 * Builds the draft that mirrors a document: where editing starts and what cancel goes back to.
 * A criterion the document does not list starts off, with its defaults.
 * @param document the rubric as the backend exports it
 * @param catalog the closed catalog of criteria
 * @param defaultStyleChecks style criteria a rubric evaluates when it does not choose
 * @returns the draft, with the area weights rescaled for display
 */
export function draftFromDocument(
  document: RubricDocument,
  catalog: CriteriaCatalog,
  defaultStyleChecks: readonly string[] = [],
): RubricDraft {
  const items = document.criteria?.items ?? [];
  const criteria: Record<string, CriterionDraft> = {};
  for (const criterion of catalogCriteria(catalog)) {
    criteria[criterion.id] = criterionDraft(
      criterion,
      items.find(item => item.criterionId === criterion.id),
    );
  }
  return {
    presetName: document.base.presetName,
    presetVersion: document.base.presetVersion,
    correctnessThreshold: document.base.correctnessThreshold,
    areas: rescaleWeightsForDisplay(
      { ...document.base.weights, customCriteria: document.criteria?.blockWeight ?? 0 },
      RUBRIC_AREAS,
    ),
    styleChecks: document.base.styleChecks ?? defaultStyleChecks,
    pendingPolicy: document.criteria?.pendingPolicy ?? 'HOLD',
    criteria,
    listed: items.map(item => item.criterionId).filter(id => id in criteria),
    hadCriteriaBlock: document.criteria !== undefined,
  };
}

function itemFromDraft(id: string, draft: CriterionDraft): DocumentItem {
  return {
    criterionId: id,
    enabled: draft.enabled,
    ...(draft.exactWeight === null || draft.importance !== null
      ? { importance: draft.importance ?? undefined }
      : { exactWeight: draft.exactWeight }),
    params: draft.params,
  };
}

/**
 * Builds the document the backend validates and publishes from the draft. The relative weights are
 * normalized here to integers that add up to 100 between the four dimensions and the criteria
 * block. A criterion is listed when the source listed it or when the professor turned it on.
 * @param draft what the professor is editing
 * @param language language of the challenge
 * @param applicable areas that can carry weight
 * @returns the document, or null while every weight is 0
 */
export function documentFromDraft(
  draft: RubricDraft,
  language: string,
  applicable: readonly RubricArea[],
): RubricDocument | null {
  const split = normalizeAreaWeights(draft.areas, applicable);
  if (!split) return null;
  const ids = [
    ...draft.listed,
    ...Object.keys(draft.criteria).filter(
      id => draft.criteria[id].enabled && !draft.listed.includes(id),
    ),
  ];
  const withCriteria = draft.hadCriteriaBlock || split.customCriteria > 0 || ids.length > 0;
  return {
    schemaVersion: SCHEMA_VERSION,
    language,
    base: {
      presetName: draft.presetName,
      presetVersion: draft.presetVersion,
      weights: {
        correctness: split.correctness,
        performance: split.performance,
        complexity: split.complexity,
        style: split.style,
      },
      correctnessThreshold: draft.correctnessThreshold,
      // With no weight on Style there is nothing to choose and an empty list is sent.
      styleChecks: split.style === 0 ? [] : draft.styleChecks,
    },
    ...(withCriteria
      ? {
          criteria: {
            blockWeight: split.customCriteria,
            pendingPolicy: draft.pendingPolicy,
            items: ids.map(id => itemFromDraft(id, draft.criteria[id])),
          },
        }
      : {}),
  };
}

const sameList = (left: readonly string[], right: readonly string[]): boolean =>
  left.length === right.length && left.every(entry => right.includes(entry));

const sameValue = (
  left: CriterionParamValue | undefined,
  right: CriterionParamValue | undefined,
): boolean =>
  Array.isArray(left) && Array.isArray(right)
    ? left.length === right.length && left.every((entry, index) => entry === right[index])
    : left === right;

function sameCriterion(left: CriterionDraft, right: CriterionDraft): boolean {
  const keys = new Set([...Object.keys(left.params), ...Object.keys(right.params)]);
  return (
    left.enabled === right.enabled &&
    left.importance === right.importance &&
    left.exactWeight === right.exactWeight &&
    [...keys].every(key => sameValue(left.params[key], right.params[key]))
  );
}

/**
 * Counts what differs between two drafts, in the unit the professor thinks in: each area that
 * moved, the style criteria, the pending policy, the base of a preset and each criterion count one.
 * @param current the draft being edited
 * @param stored the draft that mirrors the stored rubric
 * @returns how many things differ; zero means nothing to save
 */
export function countDraftChanges(current: RubricDraft, stored: RubricDraft): number {
  const moved = RUBRIC_AREAS.filter(area => current.areas[area] !== stored.areas[area]).length;
  const criteria = Object.keys(current.criteria).filter(
    id => !sameCriterion(current.criteria[id], stored.criteria[id] ?? current.criteria[id]),
  ).length;
  const base =
    current.presetName !== stored.presetName ||
    current.presetVersion !== stored.presetVersion ||
    current.correctnessThreshold !== stored.correctnessThreshold;
  return (
    moved +
    criteria +
    (sameList(current.styleChecks, stored.styleChecks) ? 0 : 1) +
    (current.pendingPolicy === stored.pendingPolicy ? 0 : 1) +
    (base ? 1 : 0)
  );
}

/**
 * Whether two drafts produce the same rubric, whatever the scale their sliders sit at.
 * @param left a draft
 * @param right another draft
 * @param applicable areas that can carry weight
 * @returns true when both split the grade the same way and configure the same criteria
 */
export function sameRubric(
  left: RubricDraft,
  right: RubricDraft,
  applicable: readonly RubricArea[],
): boolean {
  const leftSplit = normalizeAreaWeights(left.areas, applicable);
  const rightSplit = normalizeAreaWeights(right.areas, applicable);
  if (!leftSplit || !rightSplit) return false;
  return (
    RUBRIC_AREAS.every(area => leftSplit[area] === rightSplit[area]) &&
    left.correctnessThreshold === right.correctnessThreshold &&
    left.pendingPolicy === right.pendingPolicy &&
    (leftSplit.style === 0 || sameList(left.styleChecks, right.styleChecks)) &&
    Object.keys(left.criteria).every(id =>
      right.criteria[id] ? sameCriterion(left.criteria[id], right.criteria[id]) : false,
    )
  );
}

/**
 * Locates an issue of the document on the screen from the path of its field.
 * @param field path such as `criteria.items[2].params.max_lines`
 * @param document the document the issue was found in, to resolve the position of a criterion
 * @returns the part of the screen the issue belongs to
 */
export function locateIssue(field: string, document: RubricDocument | null): IssueLocation {
  const item = /^criteria\.items\[(\d+)](?:\.(.+))?$/.exec(field);
  if (item) {
    const criterionId = document?.criteria?.items[Number(item[1])]?.criterionId;
    const param = /^params\.(.+)$/.exec(item[2] ?? '');
    return criterionId
      ? { scope: 'criterion', criterionId, ...(param ? { paramId: param[1] } : {}) }
      : { scope: 'criteria' };
  }
  if (field.startsWith('base.weights') || field === 'criteria.block_weight') {
    return { scope: 'areas' };
  }
  if (field.startsWith('base.style_checks')) return { scope: 'style' };
  if (field === 'criteria.pending_policy') return { scope: 'policy' };
  if (field.startsWith('criteria')) return { scope: 'criteria' };
  return { scope: 'global' };
}

/**
 * Groups the issues of a document by the criterion they belong to.
 * @param issues issues found by the backend
 * @param document the document they were found in
 * @returns issues per criterion id, per parameter id when the issue names one
 */
export function issuesByCriterion(
  issues: readonly RubricIssue[],
  document: RubricDocument | null,
): ReadonlyMap<string, readonly (RubricIssue & { readonly paramId?: string })[]> {
  const grouped = new Map<string, (RubricIssue & { readonly paramId?: string })[]>();
  for (const issue of issues) {
    const location = locateIssue(issue.field, document);
    if (location.scope !== 'criterion' || !location.criterionId) continue;
    grouped.set(location.criterionId, [
      ...(grouped.get(location.criterionId) ?? []),
      { ...issue, paramId: location.paramId },
    ]);
  }
  return grouped;
}

/**
 * Reads what the professor typed into a numeric field. Text that is not a number stays text so
 * the backend can say what is wrong with it instead of the value silently turning into zero.
 * @param param parameter of the catalog
 * @param text what was typed
 * @returns the number, or the text when it is not a valid number of the parameter type
 */
export function parseNumericParam(param: CatalogParam, text: string): CriterionParamValue {
  const pattern = param.type === 'INTEGER' ? /^-?\d+$/ : /^-?\d+([.,]\d+)?$/;
  return pattern.test(text.trim()) ? Number(text.trim().replace(',', '.')) : text;
}
