/**
 * Checks, change counting and sidebar rows of a grading plan draft. Pure: the tab owns the draft.
 */
import { snakeToCamel } from '../../../../core/utils/case-converter.util';

import { GradingPlanDocument, GradingPlanItem, planWeightsTotal } from './grading-plan.models';
import { roundWeight } from './llm-grading-rubric.models';
import { PlanItem } from './plan-items';
import { CatalogCriterion, CatalogParam, RubricIssue, paramKey } from './rubric-document.models';
import { criterionSupport } from './rubric-draft';

/** Tones the sidebar tells the items apart with. */
const TONES = 9;

/** A problem of the plan, placed where the teacher can fix it. */
export interface PlanIssue {
  /** `plan` belongs to no row; `item` and `section` carry the index in their list. */
  readonly target: 'plan' | 'item' | 'threshold' | 'section';
  readonly index: number | null;
  /** Field of the row (`weight`, `minimum`, `label`, `description`, `params`, `title`, `content`). */
  readonly field: string | null;
  /** Key under `rubricAuthoring.gradingPlan.validation`, or `server` for a backend answer. */
  readonly key: string;
  readonly params?: Readonly<Record<string, string | number>>;
  /** Backend code of a `server` issue, to pick its text. */
  readonly code?: string;
}

const inRange = (value: number): boolean => Number.isFinite(value) && value >= 0 && value <= 100;

/** Limits of the backend document (`GradingPlanLimits`). */
const MAX_LABEL_LENGTH = 160;
const MAX_DESCRIPTION_LENGTH = 8000;
const MAX_PARAMS = 32;

/** What the checks know about the challenge: its language and the catalog of criteria. */
export interface PlanContext {
  readonly language?: string;
  /** Criteria of the closed catalog by id. */
  readonly catalog?: ReadonlyMap<string, CatalogCriterion>;
  /** Dimensions the language weighs, lowercase. */
  readonly applicableDimensions?: readonly string[];
}

type AddIssue = (
  target: PlanIssue['target'],
  index: number | null,
  field: string | null,
  key: string,
  params?: PlanIssue['params'],
) => void;

/** Checks one parameter value against what the catalog announces; null when it is fine. */
function paramProblem(param: CatalogParam, value: unknown): 'paramRange' | 'paramInvalid' | null {
  if (value === undefined || value === null) return null;
  if (param.type === 'INTEGER' || param.type === 'DECIMAL') {
    if (typeof value !== 'number' || !Number.isFinite(value)) return 'paramInvalid';
    if (param.type === 'INTEGER' && !Number.isInteger(value)) return 'paramInvalid';
    const outside =
      (param.min !== undefined && value < param.min) ||
      (param.max !== undefined && value > param.max);
    return outside ? 'paramRange' : null;
  }
  if (param.type === 'TEXT_LIST') {
    if (!Array.isArray(value)) return 'paramInvalid';
    const outside =
      (param.min !== undefined && value.length < param.min) ||
      (param.max !== undefined && value.length > param.max);
    return outside ? 'paramRange' : null;
  }
  return null;
}

/** The checks that need the language or the catalog: applicability and parameter ranges. */
function checkReference(
  entry: GradingPlanItem,
  index: number,
  context: PlanContext,
  add: AddIssue,
): void {
  if (entry.refType === 'DIMENSION') {
    const applicable = context.applicableDimensions;
    if (applicable && !applicable.includes(entry.refId.toLowerCase())) {
      add('item', index, null, 'dimensionNotApplicable');
    }
    return;
  }
  const criterion =
    entry.refType === 'CATALOG_CRITERION' ? context.catalog?.get(entry.refId) : undefined;
  if (!criterion) return;
  if (
    context.language &&
    criterionSupport(criterion, context.language).applicability === 'NOT_APPLICABLE'
  ) {
    add('item', index, null, 'criterionNotApplicable');
  }
  for (const param of criterion.params) {
    const problem = paramProblem(param, entry.configuration.params[paramKey(param.id)]);
    if (problem) {
      add('item', index, `param:${param.id}`, problem, {
        min: param.min ?? 0,
        max: param.max ?? 0,
      });
    }
  }
}

/**
 * The checks the backend makes before it answers a generic 400, so each reason shows next to its
 * field: weights, total, unique ids, texts of AI items, minimums and the threshold.
 * @param document the plan as it would be sent
 * @returns every issue found, in the order the screen shows them; empty when it can be saved
 */
export function validatePlan(
  document: GradingPlanDocument,
  context: PlanContext = {},
): readonly PlanIssue[] {
  const issues: PlanIssue[] = [];
  const add = (
    target: PlanIssue['target'],
    index: number | null,
    field: string | null,
    key: string,
    params?: PlanIssue['params'],
  ): void => {
    issues.push({ target, index, field, key, params });
  };

  if (document.items.length === 0) add('plan', null, null, 'noItems');
  if (!inRange(document.passingThreshold)) add('threshold', null, null, 'thresholdRange');
  else if (roundWeight(document.passingThreshold) !== document.passingThreshold) {
    add('threshold', null, null, 'thresholdDecimals');
  }

  const ids = new Set<string>();
  const refs = new Set<string>();
  document.items.forEach((entry, index) => {
    if (ids.has(entry.itemId)) add('item', index, null, 'duplicateItem');
    ids.add(entry.itemId);
    const ref = `${entry.source}:${entry.refType}:${entry.refId}`;
    if (refs.has(ref)) add('item', index, null, 'duplicateRef');
    refs.add(ref);
    checkReference(entry, index, context, add);
    if (!(entry.weight > 0 && entry.weight <= 100)) add('item', index, 'weight', 'weightRange');
    else if (roundWeight(entry.weight) !== entry.weight)
      add('item', index, 'weight', 'weightDecimals');
    if (!Number.isInteger(entry.priority) || entry.priority < 1) {
      add('item', index, 'priority', 'priorityInvalid');
    }
    if (entry.minimum !== null && !inRange(entry.minimum))
      add('item', index, 'minimum', 'minimumRange');
    else if (entry.minimum !== null && roundWeight(entry.minimum) !== entry.minimum) {
      add('item', index, 'minimum', 'minimumDecimals');
    }
    checkLimits(entry, index, add);
    if (entry.source === 'NON_DETERMINISTIC') {
      if (!entry.configuration.label.trim()) add('item', index, 'label', 'labelRequired');
      if (!entry.configuration.description.trim()) {
        add('item', index, 'description', 'descriptionRequired');
      }
    }
  });

  const total = planWeightsTotal(document.items);
  if (document.items.length > 0 && total !== 100) add('plan', null, null, 'weightTotal', { total });

  document.instructionSections.forEach((section, index) => {
    if (!section.title.trim()) add('section', index, 'title', 'sectionTitleRequired');
    if (!section.content.trim()) add('section', index, 'content', 'sectionContentRequired');
  });
  return issues;
}

/** The size limits of the backend: label, description and parameters; a style list is never empty. */
function checkLimits(entry: GradingPlanItem, index: number, add: AddIssue): void {
  const { label, description, params } = entry.configuration;
  if (label.length > MAX_LABEL_LENGTH) add('item', index, 'label', 'labelTooLong');
  if (description.length > MAX_DESCRIPTION_LENGTH) {
    add('item', index, 'description', 'descriptionTooLong');
  }
  if (Object.keys(params).length > MAX_PARAMS) add('item', index, 'params', 'tooManyParams');
  const checks = params['styleChecks'];
  if (entry.refType === 'DIMENSION' && entry.refId === 'STYLE' && Array.isArray(checks)) {
    if (checks.length === 0) add('item', index, 'styleChecks', 'styleChecksEmpty');
  }
}

const ITEM_PATH = /^document\.items\[(\d+)\](?:\.(.+))?$/;
// The backend sends the Java property path (camelCase); snake_case is accepted too.
const SECTION_PATH = /^document\.(?:instructionSections|instruction_sections)\[(\d+)\](?:\.(.+))?$/;
const PARAM_PATH = /^configuration\.params(?:\.|\[)([^\].[]+)\]?/;

/** The field a path remainder names: `configuration.label` is the `label` field. */
function fieldOf(rest: string | undefined): string | null {
  if (!rest) return null;
  const param = PARAM_PATH.exec(rest);
  if (param) return `param:${param[1]}`;
  const parts = rest.split('.').map(part => snakeToCamel(part.replace(/\[[^\]]*\]/g, '')));
  return parts[0] === 'configuration' ? (parts[1] ?? null) : parts[0];
}

/**
 * Places the `errors[]` of a `VALIDATION_ERROR` answer on the row and field of their path
 * (`document.items[0].weight`).
 */
export function locateServerIssues(errors: readonly RubricIssue[]): readonly PlanIssue[] {
  return errors.map((error): PlanIssue => {
    const base = { key: 'server', code: error.code };
    const item = ITEM_PATH.exec(error.field);
    if (item) {
      return { ...base, target: 'item', index: Number(item[1]), field: fieldOf(item[2]) };
    }
    const section = SECTION_PATH.exec(error.field);
    if (section) {
      return { ...base, target: 'section', index: Number(section[1]), field: fieldOf(section[2]) };
    }
    if (
      error.field === 'document.passingThreshold' ||
      error.field === 'document.passing_threshold'
    ) {
      return { ...base, target: 'threshold', index: null, field: null };
    }
    return { ...base, target: 'plan', index: null, field: null };
  });
}

const sameParams = (a: GradingPlanItem, b: GradingPlanItem): boolean =>
  JSON.stringify(a.configuration.params) === JSON.stringify(b.configuration.params);

/** Place of each item when the plan is graded: the higher the priority, the earlier; ties share it. */
export function evaluationOrder(items: readonly GradingPlanItem[]): ReadonlyMap<string, number> {
  return new Map(
    items.map(entry => [
      entry.itemId,
      1 + items.filter(other => other.priority > entry.priority).length,
    ]),
  );
}

/** How many things differ from the base document; the page shows it in its header. */
export function countPlanChanges(base: GradingPlanDocument, draft: GradingPlanDocument): number {
  let changed = base.passingThreshold !== draft.passingThreshold ? 1 : 0;

  const stored = new Map(base.items.map(entry => [entry.itemId, entry]));
  for (const entry of draft.items) {
    const original = stored.get(entry.itemId);
    if (!original) {
      changed++;
      continue;
    }
    stored.delete(entry.itemId);
    if (original.weight !== entry.weight) changed++;
    if (original.priority !== entry.priority) changed++;
    if (original.minimum !== entry.minimum) changed++;
    if (original.configuration.label !== entry.configuration.label) changed++;
    if (original.configuration.description !== entry.configuration.description) changed++;
    if (!sameParams(original, entry)) changed++;
  }
  changed += stored.size;

  const sections = new Map(base.instructionSections.map(section => [section.sectionId, section]));
  for (const section of draft.instructionSections) {
    const original = sections.get(section.sectionId);
    if (!original) {
      changed++;
      continue;
    }
    sections.delete(section.sectionId);
    if (original.title !== section.title) changed++;
    if (original.content !== section.content) changed++;
  }
  if ((base.promptInstructions ?? null) !== (draft.promptInstructions ?? null)) changed++;
  return changed + sections.size;
}

/** The two groups of the sidebar. */
export interface PlanNavGroups {
  readonly systemItems: readonly PlanItem[];
  /** The items the AI grades. */
  readonly aiItems: readonly PlanItem[];
}

/** Key of the sidebar row of an item. */
export const planItemKey = (itemId: string): string => `item:${itemId}`;

/**
 * Turns the plan into the rows of the sidebar.
 * @param document the draft
 * @param issues issues of the draft, from `validatePlan` or the backend
 */
export function planNavItems(
  document: GradingPlanDocument,
  issues: readonly PlanIssue[],
): PlanNavGroups {
  const flagged = (index: number): boolean =>
    issues.some(
      issue =>
        (issue.target === 'item' && issue.index === index) ||
        (issue.target === 'plan' && issue.key === 'weightTotal'),
    );
  const row = (entry: GradingPlanItem, index: number): PlanItem => {
    const dimension = entry.refType === 'DIMENSION';
    return {
      key: planItemKey(entry.itemId),
      family: entry.source === 'DETERMINISTIC' ? 'system' : 'ai',
      label: dimension
        ? `rubricAuthoring.dimensions.${entry.refId.toLowerCase()}`
        : entry.configuration.label || entry.refId,
      literal: !dimension,
      share: entry.weight,
      minimum: entry.minimum,
      applicable: true,
      hasIssues: flagged(index),
      tone: index % TONES,
    };
  };
  const rows = document.items.map(row);
  return {
    systemItems: rows.filter(entry => entry.family === 'system'),
    aiItems: rows.filter(entry => entry.family === 'ai'),
  };
}

/** What saving the plan will do, shown before the teacher saves. */
export interface PublishPreview {
  /** No item needs a prompt reviewed, so the saved version becomes the active one right away. */
  readonly activatesNow: boolean;
  /** AI items whose prompt has to be approved before the version activates. */
  readonly aiItemIds: readonly string[];
}

/** The backend activates in the same save unless an AI item has an unapproved prompt. */
export function publishPreview(document: GradingPlanDocument): PublishPreview {
  const aiItemIds = document.items
    .filter(entry => entry.source === 'NON_DETERMINISTIC')
    .map(entry => entry.itemId);
  return { activatesNow: aiItemIds.length === 0, aiItemIds };
}
