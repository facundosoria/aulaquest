import { isMap, isScalar, isSeq, Node, visit, YAMLMap } from 'yaml';

import { parseOrThrow } from '../grading-yaml.util';

import {
  METHODS_CARD_TYPE_ID,
  SCORING_MODES,
  TestCardDraft,
  TestCardScoring,
  TestCardVisibility,
  VISIBILITY_VALUES,
} from './test-card.model';

/**
 * Suites of `grading.yml` read as cards. `unsupported` is true when the file holds something the
 * cards cannot represent, so the form must neither show nor rewrite its suites.
 */
export interface GradingSuitesRead {
  readonly cards: TestCardDraft[];
  readonly retiredIds?: string[];
  readonly unsupported: boolean;
}

/** Card type id of a suite that selects a whole class. */
const CLASS_CARD_TYPE_ID = 'class';

/**
 * Suite keys `compileSuitesYaml` writes back. The form rewrites only `suites`
 * (`patchGradingSuites`), so the rest of the file is never checked here.
 */
const SUITE_KEYS = new Set(['id', 'name', 'points', 'scoring', 'visibility', 'select']);
const SELECT_KEYS = new Set(['classes', 'methods']);

/**
 * Integer forms of the SnakeYAML 1.1 resolver the Sandbox uses. The `yaml` 1.1 schema also reads
 * `08`, `30.0` or `1e2` as integers, but SnakeYAML reads them as text or a decimal and rejects them.
 */
const SNAKEYAML_INT =
  /^[-+]?(0b[01_]+|0[0-7_]+|0|[1-9][0-9_]*|0x[0-9a-fA-F_]+|[1-9][0-9_]*(:[0-5]?[0-9])+)$/;

/**
 * Decimal forms of the SnakeYAML 1.1 resolver (plain and leading-dot), e.g. `33.33` or `.5`,
 * optionally with an exponent. The Sandbox accepts `points` as a decimal (BigDecimal) now, so a
 * suite's points can be either this or {@link SNAKEYAML_INT}; it never needs sexagesimal or
 * `.inf`/`.nan`, which a points value could not sensibly be.
 */
const SNAKEYAML_FLOAT = /^[-+]?([0-9][0-9_]*\.[0-9_]*|\.[0-9][0-9_]*)([eE][-+]?[0-9]+)?$/;

const NO_SUITES: GradingSuitesRead = { cards: [], unsupported: false };
const UNSUPPORTED: GradingSuitesRead = { cards: [], unsupported: true };

/**
 * Thrown inside the reader when a value cannot be represented as a card.
 */
class UnsupportedSuiteError extends Error {}

/**
 * Reads the `suites` of `grading.yml` into card drafts, in suite order. Pure and never throws:
 * invalid YAML gives no cards (the store already reports it as `yamlInvalid`).
 * @param text the `grading.yml` text, or null when the file does not exist
 * @returns the drafts, or no drafts and `unsupported` when the file cannot be edited as cards
 */
export function readGradingSuites(text: string | null): GradingSuitesRead {
  if (text === null || text.trim() === '') {
    return NO_SUITES;
  }
  try {
    const root = parseOrThrow(text).contents;
    if (!isMap(root)) {
      return NO_SUITES;
    }
    // Suites of another schema version may mean something else.
    const schemaVersion = root.get('schemaVersion', true);
    if (schemaVersion !== undefined && optionalInteger(schemaVersion) !== 1) {
      throw new UnsupportedSuiteError();
    }
    const retiredNode = root.get('retiredIds', true);
    const retiredIds = parseRetiredIds(retiredNode);
    const suites = root.get('suites', true);
    if (suites === undefined) {
      return { cards: [], ...(retiredIds !== undefined ? { retiredIds } : {}), unsupported: false };
    }
    if (!isSeq(suites)) {
      throw new UnsupportedSuiteError();
    }
    // `patchGradingSuites` cuts the suites out of the text: inside a one-line flow mapping it would
    // cut the closing brace, and an anchor in them would leave its aliases elsewhere undefined.
    if (root.flow || hasAnchor(suites)) {
      throw new UnsupportedSuiteError();
    }
    return {
      cards: suites.items.map(suite => suiteToDraft(suite)),
      ...(retiredIds !== undefined ? { retiredIds } : {}),
      unsupported: false,
    };
  } catch (error) {
    return error instanceof UnsupportedSuiteError ? UNSUPPORTED : NO_SUITES;
  }
}

/**
 * Maps one suite to a loaded card, which keeps its id even when renamed.
 * @param suite the suite node
 * @returns the card draft
 */
function suiteToDraft(suite: unknown): TestCardDraft {
  const map = mapOrThrow(suite);
  assertOnlyKeys(map, SUITE_KEYS);
  const select = mapOrThrow(map.get('select', true));
  assertOnlyKeys(select, SELECT_KEYS);

  const classes = textList(select.get('classes', true));
  if (classes.length > 1) {
    throw new UnsupportedSuiteError();
  }
  const methods = textList(select.get('methods', true));

  return {
    typeId: methods.length > 0 ? METHODS_CARD_TYPE_ID : CLASS_CARD_TYPE_ID,
    name: optionalText(map.get('name', true)),
    id: optionalText(map.get('id', true)),
    idEdited: true,
    points: optionalPoints(map.get('points', true)),
    scoring: oneOf<TestCardScoring>(map.get('scoring', true), SCORING_MODES),
    visibility:
      map.get('visibility', true) === undefined
        ? 'tests'
        : oneOf<TestCardVisibility>(map.get('visibility', true), VISIBILITY_VALUES),
    className: classes[0] ?? '',
    methods,
    collapsed: false,
  };
}

/**
 * @param node the `suites` node
 * @returns true when it or any node inside it declares an anchor (`&name`)
 */
function hasAnchor(node: Node): boolean {
  let found = node.anchor !== undefined;
  visit(node, {
    Node(_key, inner) {
      if (inner.anchor !== undefined) {
        found = true;
        return visit.BREAK;
      }
      return undefined;
    },
  });
  return found;
}

/**
 * @param node a YAML node
 * @returns the node as a mapping
 * @throws UnsupportedSuiteError when it is not a mapping
 */
function mapOrThrow(node: unknown): YAMLMap {
  if (!isMap(node)) {
    throw new UnsupportedSuiteError();
  }
  return node;
}

/**
 * @param map mapping to check
 * @param allowed keys the cards can represent
 * @throws UnsupportedSuiteError when the mapping has any other key
 */
function assertOnlyKeys(map: YAMLMap, allowed: ReadonlySet<string>): void {
  const unknown = map.items.some(
    pair =>
      !isScalar(pair.key) || typeof pair.key.value !== 'string' || !allowed.has(pair.key.value),
  );
  if (unknown) {
    throw new UnsupportedSuiteError();
  }
}

/**
 * @param node scalar node, or undefined when the key is missing
 * @returns its string value, empty when missing
 * @throws UnsupportedSuiteError when it is not a string
 */
function optionalText(node: unknown): string {
  return node === undefined ? '' : text(node);
}

/**
 * @param node scalar node
 * @returns its string value
 * @throws UnsupportedSuiteError when it is not a string scalar
 */
function text(node: unknown): string {
  if (!isScalar(node) || typeof node.value !== 'string') {
    throw new UnsupportedSuiteError();
  }
  return node.value;
}

/**
 * @param node sequence node of strings, or undefined when the key is missing
 * @returns the strings in source order, empty when missing
 * @throws UnsupportedSuiteError when it is not a sequence of strings
 */
function textList(node: unknown): string[] {
  if (node === undefined) {
    return [];
  }
  if (!isSeq(node)) {
    throw new UnsupportedSuiteError();
  }
  return node.items.map(item => text(item));
}

/**
 * @param node scalar node, or undefined when the key is missing
 * @returns its integer value, null when missing
 * @throws UnsupportedSuiteError when it is not an integer for the Sandbox
 */
function optionalInteger(node: unknown): number | null {
  if (node === undefined) {
    return null;
  }
  if (
    !isScalar(node) ||
    typeof node.value !== 'number' ||
    !Number.isInteger(node.value) ||
    !SNAKEYAML_INT.test(node.source ?? '')
  ) {
    throw new UnsupportedSuiteError();
  }
  return node.value;
}

/**
 * Like {@link optionalInteger}, but for `points`: the Sandbox reads it as a decimal (BigDecimal)
 * now, so an integer or a plain/leading-dot decimal source both resolve; anything else (text,
 * sexagesimal, `.inf`/`.nan`) is unsupported.
 * @param node scalar node, or undefined when the key is missing
 * @returns its numeric value, null when missing
 * @throws UnsupportedSuiteError when it is not a number the Sandbox would accept for points
 */
function optionalPoints(node: unknown): number | null {
  if (node === undefined) {
    return null;
  }
  const source = isScalar(node) ? (node.source ?? '') : '';
  if (
    !isScalar(node) ||
    typeof node.value !== 'number' ||
    !Number.isFinite(node.value) ||
    !(SNAKEYAML_INT.test(source) || SNAKEYAML_FLOAT.test(source))
  ) {
    throw new UnsupportedSuiteError();
  }
  return node.value;
}

/**
 * @param node scalar node
 * @param allowed values the cards offer
 * @returns the value
 * @throws UnsupportedSuiteError when it is missing or not one of the allowed values
 */
function oneOf<T extends string>(node: unknown, allowed: readonly T[]): T {
  const value = node === undefined ? undefined : text(node);
  if (value === undefined || !(allowed as readonly string[]).includes(value)) {
    throw new UnsupportedSuiteError();
  }
  return value as T;
}

/**
 * Reads the optional `retiredIds` root key with tolerance: returns the strings when it is a sequence
 * of strings; returns undefined when missing or when holding any non-string item or other YAML type.
 */
function parseRetiredIds(node: unknown): string[] | undefined {
  if (!isSeq(node)) {
    return undefined;
  }
  const ids: string[] = [];
  for (const item of node.items) {
    if (!isScalar(item) || typeof item.value !== 'string') {
      return undefined;
    }
    ids.push(item.value);
  }
  return ids;
}
