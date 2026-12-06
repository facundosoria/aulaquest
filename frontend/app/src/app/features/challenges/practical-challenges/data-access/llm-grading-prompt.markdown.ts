import { POLICY_ORIGINAL } from './llm-grading-prompt.policy';
import { prettyJson, promptInputView } from './llm-grading-prompt.models';

/** Translates an i18n key; the two screens pass their own i18n port. */
export type PromptTranslate = (key: string, params?: Record<string, string | number>) => string;

/** The parts of a saved prompt the teacher reads. */
export interface PromptText {
  readonly promptTemplateVersion: string;
  readonly systemInstructions: string;
  readonly inputJson: string;
  readonly outputSchemaJson: string;
  /** Rules in force that the teacher may rewrite, when the backend answers them separately. */
  readonly editableInstructions?: string;
  /** Platform's editable rules, when the backend answers them separately. */
  readonly defaultInstructions?: string;
}

type PolicyBlock = 'base' | 'comments' | 'refactoring' | 'readable';

/** The blocks that make up the policy of each template version, in the order the backend joins them. */
const POLICY_BLOCKS: Readonly<Record<string, readonly PolicyBlock[]>> = {
  'practical-grading-v1': ['base'],
  'practical-grading-v2': ['base', 'comments'],
  'practical-grading-v3': ['base', 'comments', 'refactoring'],
  'practical-grading-v4': ['base', 'readable'],
};

const KNOWN_PLACEHOLDERS: ReadonlySet<string> = new Set([
  'attempt.language',
  'attempt.frozen_statement',
  'attempt.file_path',
  'attempt.file_content',
  'sandbox.tests_total',
  'sandbox.case_outcomes_reported',
  'sandbox.case_outcomes_passed',
  'sandbox.case_outcomes_timed_out',
]);

const BASE_KEY = 'llmPromptApproval.';

/** Line breaks of the Markdown text. */
const NEW_LINE = String.fromCharCode(10);
const BLANK_LINE = NEW_LINE + NEW_LINE;

/** @returns the plain-language meaning of a `{{token}}`, or nothing when it is not a known one */
export function placeholderLabel(token: string, t: PromptTranslate): string {
  if (KNOWN_PLACEHOLDERS.has(token)) {
    return t(`${BASE_KEY}placeholders.${token.replace('.', '_')}`);
  }
  return token.startsWith('refactoring.') ? t(`${BASE_KEY}placeholders.refactoring`) : '';
}

/** Whitespace is not part of the policy: the backend wraps its text blocks by lines. */
function collapse(text: string): string {
  return text.replace(/\s+/g, ' ').trim();
}

/**
 * The platform policy in the language of the screen, or `null` when there is no translation that
 * says exactly what the text received says: an unknown template version, or any difference with the
 * original of that version (a rule added, removed or changed). The model always receives the
 * original text; this is only for reading, so a text that differs is shown as it came.
 */
export function readablePolicy(prompt: PromptText, t: PromptTranslate): string | null {
  const blocks = POLICY_BLOCKS[prompt.promptTemplateVersion];
  if (!blocks) return null;
  const known = collapse(blocks.map(block => POLICY_ORIGINAL[block]).join(' '));
  if (collapse(prompt.systemInstructions) !== known) return null;
  return blocks.map(block => t(`${BASE_KEY}policy.${block}`).trim()).join(BLANK_LINE);
}

/** Whether the response schema asks for comments on lines of the code. */
function schemaAsksForComments(outputSchemaJson: string): boolean {
  try {
    const schema = JSON.parse(outputSchemaJson) as { required?: unknown };
    return Array.isArray(schema.required) && schema.required.includes('comments');
  } catch {
    return false;
  }
}

/**
 * The prompt as one Markdown text, in the order the model reads it: the platform rules, the
 * criteria, the private guidance, the data each correction adds and the shape of the answer. The
 * markers of each attempt are named in plain words instead of `{{…}}` tokens. It is a reading aid:
 * what is approved is still the backend's own preview, fingerprint included.
 */
export function promptMarkdown(prompt: PromptText, t: PromptTranslate): string {
  return promptsMarkdown([prompt], t);
}

/**
 * The prompts of several AI items as one text: the rules and the shape of the answer once, then
 * the criteria of every item in order, and the guidance and the data without repeating any. Each
 * item is still evaluated with its own prompt; this is how the teacher reads all of them together.
 * @param prompts the prompts to read, in the order of the plan; the first one gives the rules
 * @param t translates an i18n key
 * @param weightOf the weight a prompt's criteria have in the plan; without it each criterion shows
 *        the weight its own rubric gives it
 */
export function promptsMarkdown(
  prompts: readonly PromptText[],
  t: PromptTranslate,
  weightOf?: (index: number) => number | null,
): string {
  const { rules, rest } = promptsMarkdownParts(prompts, t, weightOf);
  return rules ? [rules, rest].join(BLANK_LINE) : '';
}

/**
 * The same text as {@link promptsMarkdown}, split where the teacher's part ends: the platform rules
 * (which the teacher may rewrite) and everything the system completes (criteria, guidance, data and
 * the shape of the answer), which the teacher cannot. With `hideContract` the data and the shape of
 * the answer are left out of the text; with `hideGuidance` the private guidance is left out too.
 */
export function promptsMarkdownParts(
  prompts: readonly PromptText[],
  t: PromptTranslate,
  weightOf?: (index: number) => number | null,
  options: { readonly hideContract?: boolean; readonly hideGuidance?: boolean } = {},
): { readonly rules: string; readonly rest: string } {
  const key = (name: string, params?: Record<string, string | number>): string =>
    t(BASE_KEY + name, params);
  if (prompts.length === 0) return { rules: '', rest: '' };
  // Prompts of one plan share their rules; if they ever differ, every distinct text is read.
  const rules = new Map<string, string>();
  for (const prompt of prompts) {
    const text = readablePolicy(prompt, t) ?? prompt.systemInstructions.trim();
    rules.set(collapse(prompt.systemInstructions), text);
  }
  const rulesPart = ['# ' + key('document.rules'), ...rules.values()].join(BLANK_LINE);
  const parts: string[] = [];
  const views = prompts.map(prompt => promptInputView(prompt.inputJson));
  const readable = views.flatMap((view, index) => (view ? [{ view, index }] : []));
  if (readable.length !== views.length) {
    return {
      rules: rulesPart,
      rest: [
        '# ' + key('document.criteria'),
        prompts.map(prompt => prettyJson(prompt.inputJson)).join(BLANK_LINE),
      ].join(BLANK_LINE),
    };
  }
  const criteria = readable.flatMap(({ view, index }) =>
    view.criteria.map(criterion => ({ criterion, weight: weightOf?.(index) ?? criterion.weight })),
  );
  parts.push(
    '# ' + key('document.criteria'),
    criteria
      .map(
        ({ criterion, weight }, position) =>
          `${position + 1}. **${criterion.label}** (${key('criteria.weight', { weight })}): ${criterion.description}`,
      )
      .join(NEW_LINE),
  );
  if (!options.hideGuidance) {
    const sections = new Map<string, string>();
    for (const { view } of readable) {
      for (const section of view.privateSections) {
        sections.set(
          `${section.title}|${section.content}`,
          `## ${section.title}${BLANK_LINE}${section.content.trim()}`,
        );
      }
    }
    if (sections.size > 0) {
      parts.push('# ' + key('document.guidance'), ...sections.values());
    }
  }
  // How the data is sent and how the answer comes back is the contract with the model: the teacher
  // does not read it here, and it travels with every prompt all the same.
  if (options.hideContract) return { rules: rulesPart, rest: parts.join(BLANK_LINE) };
  const placeholders = [...new Set(readable.flatMap(({ view }) => view.placeholders))];
  if (placeholders.length > 0) {
    parts.push(
      '# ' + key('document.data'),
      key('document.dataBody'),
      placeholders.map(token => `- ${placeholderLabel(token, t) || token}`).join(NEW_LINE),
    );
  }
  const withComments = prompts.some(prompt => schemaAsksForComments(prompt.outputSchemaJson));
  parts.push(
    '# ' + key('document.format'),
    key('document.formatBody') + (withComments ? ' ' + key('document.formatComments') : ''),
  );
  return { rules: rulesPart, rest: parts.join(BLANK_LINE) };
}
