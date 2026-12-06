/**
 * Domain models of the challenge-owned LLM grading rubric (Practical evaluator).
 *
 * They mirror the camelCase view of the backend DTOs: the shared case converter maps them to the
 * snake_case wire. A criterion is public (label, description, weight); an instruction section is
 * private teacher guidance and never reaches a student.
 */

/** Which evaluator new attempts of the challenge pin. */
export type GradingEvaluator = 'INTERNAL' | 'LLM';

/** Percentage the criteria weights must add up to, exactly. */
export const LLM_RUBRIC_WEIGHT_TOTAL = 100;

/** Smallest and biggest weight a single criterion may carry. */
export const LLM_RUBRIC_WEIGHT_MIN = 0.01;
export const LLM_RUBRIC_WEIGHT_MAX = 100;

/** Weights may carry two decimals; the backend rejects anything else that does not total 100. */
const WEIGHT_SCALE = 2;

/** Lowercase snake_case identifier the backend accepts for a criterion or a private section. */
const IDENTIFIER = /^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$/;

/** One public grading expectation. `weight` is a percentage. */
export interface LlmGradingCriterion {
  readonly criterionId: string;
  readonly label: string;
  readonly description: string;
  /** Decimal percentage, as the backend stores it (a number after the case converter). */
  readonly weight: number | string;
}

/** One private teacher instruction. Its content never leaves the teacher's read. */
export interface LlmGradingInstructionSection {
  readonly sectionId: string;
  readonly title: string;
  readonly content: string;
}

/** Body of `PUT /challenges/{id}/llm-grading-rubric`: both collections, always complete. */
export interface LlmGradingRubricRequest {
  readonly criteria: readonly LlmGradingCriterion[];
  readonly instructionSections: readonly LlmGradingInstructionSection[];
}

/** Creator-only projection: the immutable version and its private guidance. */
export interface LlmGradingRubric extends LlmGradingRubricRequest {
  readonly rubricVersionId: string;
  readonly challengeId: string;
  readonly rubricVersion: number;
  readonly promptTemplateVersion: string;
}

/** Public projection: criteria only, never private sections or the prompt identity. */
export interface LlmGradingCriteria {
  readonly rubricVersionId: string;
  readonly challengeId: string;
  readonly rubricVersion: number;
  readonly criteria: readonly LlmGradingCriterion[];
}

/** Effective evaluator of the challenge. */
export interface LlmGradingEvaluator {
  readonly challengeId: string;
  readonly evaluator: GradingEvaluator;
}

/** A criterion as the form holds it: the weight is the raw text of its field. */
export interface LlmCriterionDraft {
  readonly criterionId: string;
  readonly label: string;
  readonly description: string;
  readonly weight: string;
}

/** An instruction section as the form holds it. */
export interface LlmSectionDraft {
  readonly sectionId: string;
  readonly title: string;
  readonly content: string;
}

/** Everything the teacher edits, before validation. */
export interface LlmRubricDraft {
  readonly criteria: readonly LlmCriterionDraft[];
  readonly sections: readonly LlmSectionDraft[];
}

/** A validation failure the screen turns into a message next to its field. */
export interface LlmRubricIssue {
  /** `criteria`, `weights` or `sections`; the screen groups its messages that way. */
  readonly field: 'criteria' | 'weights' | 'sections';
  /** Index inside the collection, for a message attached to one row. */
  readonly index: number | null;
  /** Translation key under `llmGradingRubric.validation`. */
  readonly key: string;
  /** Values interpolated by the message, e.g. the total that does not add up. */
  readonly params?: Readonly<Record<string, string | number>>;
}

/** Rounds a weight to the two decimals the backend compares. */
export function roundWeight(value: number): number {
  const factor = 10 ** WEIGHT_SCALE;
  return Math.round((value + Number.EPSILON) * factor) / factor;
}

/** @returns whether the value is the lowercase snake_case identifier the backend stores. */
export function isValidIdentifier(value: string): boolean {
  return IDENTIFIER.test(value);
}

/** Reads a weight from the text of its field; anything that is not a number counts as 0. */
export function weightValue(weight: number | string | null | undefined): number {
  const value = typeof weight === 'number' ? weight : Number(weight ?? 0);
  return Number.isFinite(value) ? value : 0;
}

/** Total of the criteria weights, rounded to the scale the backend compares. */
export function weightsTotal(criteria: readonly { weight: number | string }[]): number {
  return roundWeight(
    criteria.reduce((total, criterion) => total + weightValue(criterion.weight), 0),
  );
}

/**
 * Lowercase snake_case identifier, derived from a visible text.
 * @param text the label or title the teacher wrote
 * @param prefix what the identifier starts with when the text does not start with a letter
 */
export function identifierFrom(text: string, prefix: 'criterion' | 'section'): string {
  const slug = text
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
  return /^[a-z]/.test(slug) ? slug : `${prefix}_${slug || 'new'}`;
}

/** Lowercase snake_case identifier, derived from the visible label. */
export function criterionIdFrom(label: string): string {
  return identifierFrom(label, 'criterion');
}

/** @returns `identifier` made unique against `used`, appending `_2`, `_3`, ... */
export function uniqueIdentifier(identifier: string, used: readonly string[]): string {
  if (!used.includes(identifier)) return identifier;
  let suffix = 2;
  while (used.includes(`${identifier}_${suffix}`)) suffix++;
  return `${identifier}_${suffix}`;
}

/**
 * Names the rows the teacher added after their label (criteria) or title (sections). A row that
 * comes from the stored rubric or the template keeps its identifier, so renaming it never breaks
 * the feedback already published for it; an added row without text keeps its placeholder.
 * @param draft the draft as the form holds it
 * @param kept the stored (or template) content whose identifiers must not change
 * @returns the same draft with the identifiers the backend will store
 */
export function withDerivedIdentifiers(
  draft: LlmRubricDraft,
  kept: LlmRubricDraft | null,
): LlmRubricDraft {
  const keptCriteria = new Set(kept?.criteria.map(criterion => criterion.criterionId) ?? []);
  const keptSections = new Set(kept?.sections.map(section => section.sectionId) ?? []);
  const criteria = derive(
    draft.criteria,
    criterion => criterion.criterionId,
    criterion => (keptCriteria.has(criterion.criterionId) ? null : criterion.label),
    (criterion, criterionId) => ({ ...criterion, criterionId }),
    'criterion',
  );
  const sections = derive(
    draft.sections,
    section => section.sectionId,
    section => (keptSections.has(section.sectionId) ? null : section.title),
    (section, sectionId) => ({ ...section, sectionId }),
    'section',
  );
  return { criteria, sections };
}

/** Renames each row whose `textOf` is not blank, unique against every identifier that stays. */
function derive<T>(
  rows: readonly T[],
  idOf: (row: T) => string,
  textOf: (row: T) => string | null,
  withId: (row: T, id: string) => T,
  prefix: 'criterion' | 'section',
): T[] {
  const renamed = (row: T): boolean => !!textOf(row)?.trim();
  const used = rows.filter(row => !renamed(row)).map(idOf);
  return rows.map(row => {
    if (!renamed(row)) return row;
    const id = uniqueIdentifier(identifierFrom(textOf(row) ?? '', prefix), used);
    used.push(id);
    return withId(row, id);
  });
}

/** The draft that mirrors a stored rubric; an unconfigured one starts from the template. */
export function draftOf(rubric: LlmGradingRubricRequest): LlmRubricDraft {
  return {
    criteria: rubric.criteria.map(criterion => ({
      criterionId: criterion.criterionId,
      label: criterion.label,
      description: criterion.description,
      weight: String(weightValue(criterion.weight)),
    })),
    sections: rubric.instructionSections.map(section => ({
      sectionId: section.sectionId,
      title: section.title,
      content: section.content,
    })),
  };
}

/** The body sent to the backend: the texts, trimmed, with the weights the fields hold. */
export function requestOf(draft: LlmRubricDraft): LlmGradingRubricRequest {
  return {
    criteria: draft.criteria.map(criterion => ({
      criterionId: criterion.criterionId,
      label: criterion.label.trim(),
      description: criterion.description.trim(),
      weight: weightValue(criterion.weight),
    })),
    instructionSections: draft.sections.map(section => ({
      sectionId: section.sectionId,
      title: section.title.trim(),
      content: section.content,
    })),
  };
}

/**
 * Validates the draft against the backend rules that the UI can check first: at least one
 * criterion with a label and a description, weights from 0.01 to 100 that add up to exactly 100,
 * lowercase snake_case identifiers, and sections with a title and content.
 * @param draft the draft as the form holds it
 * @returns every issue found, in the order the screen shows them; empty when it can be saved
 */
export function validateLlmRubric(draft: LlmRubricDraft): readonly LlmRubricIssue[] {
  const issues: LlmRubricIssue[] = [];

  if (draft.criteria.length === 0) {
    issues.push({ field: 'criteria', index: null, key: 'noCriteria' });
  }

  const ids = new Set<string>();
  draft.criteria.forEach((criterion, index) => {
    if (!criterion.label.trim()) {
      issues.push({ field: 'criteria', index, key: 'labelRequired' });
    }
    if (!criterion.description.trim()) {
      issues.push({ field: 'criteria', index, key: 'descriptionRequired' });
    }
    if (ids.has(criterion.criterionId)) {
      issues.push({
        field: 'criteria',
        index,
        key: 'duplicateCriterion',
        params: { criterion: criterion.criterionId },
      });
    }
    if (!isValidIdentifier(criterion.criterionId)) {
      issues.push({
        field: 'criteria',
        index,
        key: 'invalidCriterionId',
        params: { criterion: criterion.criterionId },
      });
    }
    ids.add(criterion.criterionId);

    const weight = weightValue(criterion.weight);
    if (weight < LLM_RUBRIC_WEIGHT_MIN || weight > LLM_RUBRIC_WEIGHT_MAX) {
      issues.push({
        field: 'weights',
        index,
        key: 'weightRange',
        params: { min: LLM_RUBRIC_WEIGHT_MIN, max: LLM_RUBRIC_WEIGHT_MAX },
      });
    }
  });

  const total = weightsTotal(draft.criteria);
  if (draft.criteria.length > 0 && total !== LLM_RUBRIC_WEIGHT_TOTAL) {
    issues.push({ field: 'weights', index: null, key: 'weightTotal', params: { total } });
  }

  const sectionIds = new Set<string>();
  draft.sections.forEach((section, index) => {
    if (!section.title.trim()) {
      issues.push({ field: 'sections', index, key: 'sectionTitleRequired' });
    }
    if (!section.content.trim()) {
      issues.push({ field: 'sections', index, key: 'sectionContentRequired' });
    }
    if (sectionIds.has(section.sectionId)) {
      issues.push({
        field: 'sections',
        index,
        key: 'duplicateSection',
        params: { section: section.sectionId },
      });
    }
    if (!isValidIdentifier(section.sectionId)) {
      issues.push({
        field: 'sections',
        index,
        key: 'invalidSectionId',
        params: { section: section.sectionId },
      });
    }
    sectionIds.add(section.sectionId);
  });

  return issues;
}
