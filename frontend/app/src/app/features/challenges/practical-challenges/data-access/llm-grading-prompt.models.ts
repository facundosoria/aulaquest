/**
 * Models of the grading prompt the creator reviews before the LLM evaluator may be used.
 *
 * They mirror the camelCase view of the backend DTOs (the shared case converter maps them to the
 * snake_case wire). The three text parts of the preview are JSON strings written by the backend:
 * their inner keys stay snake_case because the converter never touches the content of a string.
 */

/** Whether the creator already acknowledged this exact prompt. */
export type LlmPromptApprovalStatus = 'PENDING' | 'APPROVED';

/** Backend problem code answered while the current prompt has not been approved. */
export const PROMPT_APPROVAL_REQUIRED_CODE = 'PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED';

/** Slug of the same problem, the last segment of its `type` URL. */
export const PROMPT_APPROVAL_REQUIRED_SLUG = 'grading-prompt-approval-required';

/** Creator-only preview of the prompt, bound to one immutable rubric version by its fingerprint. */
export interface LlmGradingPrompt {
  readonly rubricVersionId: string;
  readonly promptTemplateVersion: string;
  /** Fingerprint the approval must echo back unchanged. */
  readonly previewSha256: string;
  /** Fixed platform policy, shared with the real inference. */
  readonly systemInstructions: string;
  /** JSON string: saved criteria and private guidance, with `{{…}}` placeholders per attempt. */
  readonly inputJson: string;
  /** JSON string: the response schema the model must follow. */
  readonly outputSchemaJson: string;
  /**
   * Rules in force that the teacher may rewrite: their own text or the platform's editable rules.
   * Never the fixed contract, even though `systemInstructions` contains both.
   */
  readonly editableInstructions?: string;
  /** Platform's editable rules, to restore and to recognize the default text. */
  readonly defaultInstructions?: string;
  readonly approvalStatus: LlmPromptApprovalStatus;
  readonly approvedBy: string | null;
  readonly approvedAt: string | null;
}

/**
 * Normalizes the rules the way the backend stores them (`\r\n` to `\n`, outer blanks removed), so
 * what the teacher sends and what the plan answers are compared over the same text.
 * @param text rules as typed
 * @returns the text the backend stores
 */
export const normalizePromptInstructions = (text: string): string =>
  text.replace(/\r\n/g, '\n').trim();

/** Body of the approval: exactly the identity and fingerprint the creator previewed. */
export interface LlmGradingPromptApprovalRequest {
  readonly rubricVersionId: string;
  readonly previewSha256: string;
}

/** A graded expectation as the prompt lists it. */
export interface PromptCriterionView {
  readonly criterionId: string;
  readonly label: string;
  readonly description: string;
  readonly weight: number;
}

/** A private guidance block as the prompt lists it. */
export interface PromptSectionView {
  readonly sectionId: string;
  readonly title: string;
  readonly content: string;
}

/** What the screen shows in plain language out of the input JSON of the prompt. */
export interface PromptInputView {
  readonly criteria: readonly PromptCriterionView[];
  readonly privateSections: readonly PromptSectionView[];
  /** Distinct `{{…}}` tokens (without braces) the backend fills in for every attempt. */
  readonly placeholders: readonly string[];
}

const PLACEHOLDER = /\{\{\s*([^{}\s]+)\s*\}\}/g;

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const text = (value: unknown): string => (typeof value === 'string' ? value : '');

const records = (value: unknown): Record<string, unknown>[] =>
  Array.isArray(value) ? value.filter(isRecord) : [];

/** @returns the parsed JSON, or `undefined` when the text is not valid JSON */
const parse = (source: string): unknown => {
  try {
    return JSON.parse(source) as unknown;
  } catch {
    return undefined;
  }
};

/** Collects every `{{token}}` of a value, in order of appearance and without repeating any. */
const collectPlaceholders = (value: unknown, found: Set<string>): void => {
  if (typeof value === 'string') {
    for (const match of value.matchAll(PLACEHOLDER)) found.add(match[1]);
  } else if (Array.isArray(value)) {
    value.forEach(item => collectPlaceholders(item, found));
  } else if (isRecord(value)) {
    Object.values(value).forEach(item => collectPlaceholders(item, found));
  }
};

/**
 * Reads the input JSON of a prompt preview. A text that does not have the expected shape gives
 * `null`, so the screen can still show the raw text instead of hiding what is being approved.
 */
export function promptInputView(inputJson: string): PromptInputView | null {
  const root = parse(inputJson);
  if (!isRecord(root) || !Array.isArray(root['criteria'])) return null;

  const criteria = records(root['criteria']).map(item => ({
    criterionId: text(item['criterion_id']),
    label: text(item['label']),
    description: text(item['description']),
    weight: Number(item['weight']),
  }));
  const privateSections = records(root['private_instruction_sections']).map(item => ({
    sectionId: text(item['section_id']),
    title: text(item['title']),
    content: text(item['content']),
  }));

  const found = new Set<string>();
  // Only the per-attempt parts carry tokens; the saved criteria are the creator's own text.
  collectPlaceholders(root['submission'], found);
  collectPlaceholders(root['execution_evidence'], found);
  collectPlaceholders(root['refactoring_evidence'], found);

  return { criteria, privateSections, placeholders: [...found] };
}

/** Re-indents a JSON text for display; text that is not JSON is returned as it came. */
export function prettyJson(source: string): string {
  const value = parse(source);
  return value === undefined ? source : JSON.stringify(value, null, 2);
}
