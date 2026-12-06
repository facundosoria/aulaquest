import { METHODS_CARD_TYPE_ID, TestCard } from '../cards/test-card.model';

/**
 * Form model compiled to `grading.yml`: the profile and limits of the challenge plus its cards.
 */
export interface GradingFormModel {
  readonly profileId: string;
  readonly timeoutSec: number | null;
  readonly memoryMb: number | null;
  readonly cards: readonly TestCard[];
  readonly retiredIds?: readonly string[];
}

/**
 * Scalars that may go unquoted: they cannot be read back as a number or another YAML type.
 */
const PLAIN_SCALAR = /^[A-Za-z][A-Za-z0-9_.-]*$/;

/**
 * YAML 1.1 tokens that SnakeYAML resolves to booleans or null, compared in lower case.
 */
const YAML_KEYWORDS = new Set(['y', 'n', 'yes', 'no', 'true', 'false', 'on', 'off', 'null', '~']);

/**
 * Compiles the form model to the canonical `grading.yml` (`schemaVersion: 1`, without `image`).
 * The single compile point for validating and saving. Pure and never throws:
 * missing values are omitted so the Sandbox reports them on their exact path.
 * @param model profile, limits and cards of the form
 * @returns the YAML text, with LF line endings and a single trailing newline
 */
export function compileGradingYaml(model: GradingFormModel): string {
  const lines = ['schemaVersion: 1', `profile: ${plainOrQuoted(model.profileId)}`];

  if (model.timeoutSec !== null || model.memoryMb !== null) {
    lines.push('limits:');
    if (model.timeoutSec !== null) {
      lines.push(`  timeoutSec: ${model.timeoutSec}`);
    }
    if (model.memoryMb !== null) {
      lines.push(`  memoryMb: ${model.memoryMb}`);
    }
  }

  return `${lines.join('\n')}\n${compileSuitesYaml(model.cards)}${compileRetiredIdsYaml(model.retiredIds ?? [])}`;
}

/**
 * Compiles the retired ids to the `retiredIds` block of `grading.yml`, the same text
 * `compileGradingYaml` writes. The form writes it into an existing file with `patchGradingRetiredIds`.
 * @param retiredIds ids that earlier saves had and that cannot be reused
 * @returns the `retiredIds` key and its list with a trailing newline, or '' when there are none
 */
export function compileRetiredIdsYaml(retiredIds: readonly string[]): string {
  if (retiredIds.length === 0) {
    return '';
  }
  return `${['retiredIds:', ...retiredIds.map(id => `  - ${plainOrQuoted(id)}`)].join('\n')}\n`;
}

/**
 * Compiles the cards to the `suites` block of `grading.yml`, the same text `compileGradingYaml`
 * writes. The form writes it into an existing file with `patchGradingSuites`.
 * @param cards cards of the form, in suite order
 * @returns the `suites` key and its list, with LF line endings and a trailing newline
 */
export function compileSuitesYaml(cards: readonly TestCard[]): string {
  if (cards.length === 0) {
    return 'suites: []\n';
  }
  const lines = ['suites:'];
  cards.forEach((card, index) => {
    if (index > 0) {
      lines.push('');
    }
    lines.push(...suiteLines(card));
  });
  return `${lines.join('\n')}\n`;
}

/**
 * Lines of one suite, as an item of the `suites` list.
 * @param card card compiled to the suite
 * @returns the suite lines, the first one carrying the list marker
 */
function suiteLines(card: TestCard): string[] {
  const fields: string[] = [];

  if (card.id !== '') {
    fields.push(`id: ${plainOrQuoted(card.id)}`);
  }
  if (card.name !== '') {
    fields.push(`name: ${quoted(card.name)}`);
  }
  if (card.points !== null) {
    fields.push(`points: ${card.points}`);
  }
  fields.push(`scoring: ${plainOrQuoted(card.scoring)}`);
  if (card.visibility !== 'tests') {
    fields.push(`visibility: ${plainOrQuoted(card.visibility)}`);
  }
  fields.push('select:');
  fields.push(...selectLines(card).map(line => `  ${line}`));

  return fields.map((field, index) => (index === 0 ? `  - ${field}` : `    ${field}`));
}

/**
 * Lines of the `select` block: the class, plus the methods only for a methods card.
 * @param card card whose selection is compiled
 * @returns the `select` lines, relative to the `select` key
 */
function selectLines(card: TestCard): string[] {
  const lines =
    card.className === '' ? ['classes: []'] : ['classes:', `  - ${plainOrQuoted(card.className)}`];

  if (card.typeId === METHODS_CARD_TYPE_ID && card.methods.length > 0) {
    lines.push('methods:', ...card.methods.map(method => `  - ${plainOrQuoted(method)}`));
  }

  return lines;
}

/**
 * Writes a scalar unquoted only when YAML 1.1 would still read it back as the same string.
 * @param value scalar to write
 * @returns the scalar, unquoted or double-quoted
 */
function plainOrQuoted(value: string): string {
  return PLAIN_SCALAR.test(value) && !YAML_KEYWORDS.has(value.toLowerCase())
    ? value
    : quoted(value);
}

/**
 * Writes a double-quoted YAML scalar, escaping backslash, double quote and tab.
 * @param value text to quote
 * @returns the quoted scalar
 */
function quoted(value: string): string {
  const escaped = value.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\t/g, '\\t');
  return `"${escaped}"`;
}
