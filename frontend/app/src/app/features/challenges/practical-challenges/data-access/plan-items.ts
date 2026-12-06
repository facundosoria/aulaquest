import {
  LlmCriterionDraft,
  LlmRubricDraft,
  LlmRubricIssue,
  weightValue,
} from './llm-grading-rubric.models';
import { RUBRIC_AREAS, RubricArea } from './rubric-document.models';
import { IssueLocation, RubricDraft } from './rubric-draft';
import { normalizeRelativeWeights } from './rubric-weights';

/** Who corrects an item of the plan. */
export type PlanFamily = 'system' | 'ai';

/** One row of the evaluation plan sidebar. */
export interface PlanItem {
  /** `area:<area>` | `llm:<criterionId>` | `instructions`. */
  readonly key: string;
  readonly family: PlanFamily;
  /** Translation key for the system areas, the teacher's own text for an AI criterion. */
  readonly label: string;
  /** Percent of the final grade; null for the instructions row, which carries no weight. */
  readonly share: number | null;
  readonly applicable: boolean;
  readonly hasIssues: boolean;
  /** 0 to 8, picks the colour of the row (`[data-tone]`); every item of the plan has its own. */
  readonly tone: number;
  /** The label is the teacher's or server's own text, not a translation key (system items). */
  readonly literal?: boolean;
  /** Minimum (0 to 100) the item has to reach, shown under its share. */
  readonly minimum?: number | null;
  /** Private instruction sections, only for the instructions row. */
  readonly count?: number;
}

const AREA_PREFIX = 'area:';
/** Colours the sidebar tells the items apart with; the ninth repeats the first. */
const TONES = 9;

/** Scopes of an issue that belong to one area; `areas` belongs to all that weigh, `global` to none. */
const AREA_SCOPES: Partial<Record<RubricArea, readonly IssueLocation['scope'][]>> = {
  style: ['style'],
  customCriteria: ['criteria', 'criterion', 'policy'],
};

/**
 * Turns the draft of the internal rubric into the rows of the sidebar.
 * @param draft what the professor is editing, with the weights still relative
 * @param applicable areas the language can weigh
 * @param issues where on the screen each validation issue belongs
 * @returns one row per area, in presentation order, with the share the backend will store
 */
export function systemPlanItems(
  draft: RubricDraft,
  applicable: readonly RubricArea[],
  issues: readonly IssueLocation[],
): readonly PlanItem[] {
  const split = normalizeRelativeWeights(draft.areas, RUBRIC_AREAS, applicable);
  return RUBRIC_AREAS.map((area, tone) => ({
    key: `${AREA_PREFIX}${area}`,
    family: 'system',
    label: `rubricAuthoring.dimensions.${area}`,
    share: split?.[area] ?? 0,
    applicable: applicable.includes(area),
    hasIssues: issues.some(
      issue =>
        (AREA_SCOPES[area]?.includes(issue.scope) ?? false) ||
        // A problem of the weights as a whole belongs to every area that takes weight.
        (issue.scope === 'areas' && (split?.[area] ?? 0) > 0),
    ),
    tone,
  }));
}

/**
 * Turns the draft of the LLM rubric into the rows of the sidebar.
 * @param draft criteria and private sections as the form holds them
 * @param issues validation issues of the draft
 * @returns one row per criterion plus the fixed instructions row
 */
export function aiPlanItems(
  draft: LlmRubricDraft,
  issues: readonly LlmRubricIssue[],
): readonly PlanItem[] {
  const criteria = draft.criteria.map((criterion, index) => ({
    key: `llm:${criterion.criterionId}`,
    family: 'ai' as const,
    label: criterion.label,
    share: weightValue(criterion.weight),
    applicable: true,
    hasIssues: issues.some(
      issue =>
        (issue.field === 'criteria' || issue.field === 'weights') &&
        // An issue without row (the weights do not add up) belongs to the weights of every row.
        (issue.index === index || (issue.field === 'weights' && issue.index === null)),
    ),
    tone: index % TONES,
  }));
  return [
    ...criteria,
    {
      key: 'instructions',
      family: 'ai',
      label: 'rubricAuthoring.plan.instructions',
      share: null,
      applicable: true,
      hasIssues: issues.some(issue => issue.field === 'sections'),
      tone: 0,
      count: draft.sections.length,
    },
  ];
}

/**
 * @param key key of a plan item
 * @returns the area it stands for, or null when it is not a system area
 */
export function areaOfItem(key: string): RubricArea | null {
  const area = key.startsWith(AREA_PREFIX) ? key.slice(AREA_PREFIX.length) : null;
  return RUBRIC_AREAS.find(candidate => candidate === area) ?? null;
}

/**
 * Scales the weights proportionally so they add up to exactly 100, with two decimals. The cents
 * left over after flooring go to the biggest fractional parts (largest remainder).
 * @param criteria criteria as the form holds them
 * @returns the same criteria with the adjusted weights; unchanged while every weight is 0
 */
export function adjustLlmWeights(criteria: readonly LlmCriterionDraft[]): LlmCriterionDraft[] {
  const CENTS = 10_000;
  const values = criteria.map(criterion => Math.max(0, weightValue(criterion.weight)));
  const sum = values.reduce((total, value) => total + value, 0);
  if (sum === 0) return [...criteria];

  const parts = values.map((value, index) => {
    const exact = (value * CENTS) / sum;
    return { index, cents: Math.floor(exact), fraction: exact - Math.floor(exact) };
  });
  const missing = CENTS - parts.reduce((total, part) => total + part.cents, 0);
  [...parts]
    .sort((a, b) => b.fraction - a.fraction || a.index - b.index)
    .slice(0, missing)
    .forEach(part => part.cents++);

  // The weight input accepts 0.01 at the least: a tiny or zero share is lifted to that, and the
  // cents it needs come from the biggest shares so the total stays exactly 100.
  const MIN_CENTS = 1;
  let lifted = 0;
  for (const part of parts) {
    if (part.cents < MIN_CENTS) {
      lifted += MIN_CENTS - part.cents;
      part.cents = MIN_CENTS;
    }
  }
  while (lifted > 0) {
    const biggest = parts.reduce((max, part) => (part.cents > max.cents ? part : max));
    if (biggest.cents <= MIN_CENTS) break;
    biggest.cents--;
    lifted--;
  }

  return criteria.map((criterion, index) => ({
    ...criterion,
    weight: String(parts[index].cents / 100),
  }));
}
