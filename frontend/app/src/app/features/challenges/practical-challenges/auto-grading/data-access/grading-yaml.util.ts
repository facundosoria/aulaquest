import { Document, isMap, isScalar, isSeq, parseDocument, Scalar, YAMLMap } from 'yaml';

import { splitEvenly } from './totals/grading-totals';

/**
 * `grading.yml` could not be read. `message` is the parser's English text, for diagnostics only:
 * screens name `line` (1-based) instead, which is `null` when the error has no position, such as
 * a root that is not a mapping.
 */
export class GradingYamlParseError extends Error {
  constructor(
    message = 'Invalid YAML document',
    readonly line: number | null = null,
    readonly column: number | null = null,
  ) {
    super(message);
    this.name = 'GradingYamlParseError';
  }
}

export interface GradingExecutionConfig {
  profile: string | null;
  timeoutSec: number | null;
  memoryMb: number | null;
  retiredIds?: string[];
}

export interface PatchGradingExecutionChange {
  profile: string;
  timeoutSec: number;
  memoryMb: number;
}

function parseInteger(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return Math.trunc(value);
  }
  return null;
}

function toInteger(value: number): number {
  return Math.round(value);
}

export function defaultDocument(change: PatchGradingExecutionChange): {
  schemaVersion: number;
  profile: string;
  limits: {
    timeoutSec: number;
    memoryMb: number;
  };
} {
  return {
    schemaVersion: 1,
    profile: change.profile,
    limits: {
      timeoutSec: toInteger(change.timeoutSec),
      memoryMb: toInteger(change.memoryMb),
    },
  };
}

/**
 * YAML version of `grading.yml`: the Sandbox reads it with SnakeYAML, which implements YAML 1.1
 * (`017` is 15, `yes` is a boolean), so the front reads and writes it the same way.
 */
const GRADING_YAML_OPTIONS = { version: '1.1' } as const;

export function parseOrThrow(text: string): Document {
  const doc = parseDocument(text, GRADING_YAML_OPTIONS);
  if (doc.errors.length > 0) {
    const position = doc.errors[0].linePos?.[0];
    throw new GradingYamlParseError(
      doc.errors.map(error => error.message).join('; ') || 'Invalid YAML document',
      position?.line ?? null,
      position?.col ?? null,
    );
  }
  if (doc.contents !== null && !isMap(doc.contents)) {
    throw new GradingYamlParseError('Expected root YAML mapping');
  }
  return doc;
}

function toYamlString(doc: Document): string {
  const output = doc.toString();
  return output.endsWith('\n') ? output : `${output}\n`;
}

export function readGradingExecution(text: string | null): GradingExecutionConfig {
  if (text === null || text.trim() === '') {
    return { profile: null, timeoutSec: null, memoryMb: null };
  }

  const doc = parseOrThrow(text);
  if (doc.contents === null) {
    return { profile: null, timeoutSec: null, memoryMb: null };
  }

  if (!isMap(doc.contents)) {
    throw new GradingYamlParseError('Expected root YAML mapping');
  }

  const rawProfile = doc.get('profile');
  const profile = typeof rawProfile === 'string' ? rawProfile : null;

  const limitsNode = doc.get('limits');
  let timeoutSec: number | null = null;
  let memoryMb: number | null = null;

  if (isMap(limitsNode)) {
    timeoutSec = parseInteger(limitsNode.get('timeoutSec'));
    memoryMb = parseInteger(limitsNode.get('memoryMb'));
  }

  const rawRetired = doc.get('retiredIds');
  let retiredIds: string[] | undefined;
  if (isSeq(rawRetired)) {
    const val = rawRetired.toJSON();
    if (Array.isArray(val) && val.every(item => typeof item === 'string')) {
      retiredIds = val;
    }
  }

  return {
    profile,
    timeoutSec,
    memoryMb,
    ...(retiredIds !== undefined ? { retiredIds } : {}),
  };
}

export function patchGradingExecution(
  text: string | null,
  change: PatchGradingExecutionChange,
): string {
  const timeoutSec = toInteger(change.timeoutSec);
  const memoryMb = toInteger(change.memoryMb);

  if (text === null || text.trim() === '') {
    const doc = new Document(defaultDocument(change), GRADING_YAML_OPTIONS);
    return toYamlString(doc);
  }

  const doc: Document = parseOrThrow(text);

  if (doc.contents === null) {
    doc.contents = doc.createNode(defaultDocument(change));
    return toYamlString(doc);
  }

  if (!isMap(doc.contents)) {
    throw new GradingYamlParseError('Expected root YAML mapping');
  }

  if (doc.has('profile')) {
    doc.set('profile', change.profile);
  } else {
    const schemaIndex = doc.contents.items.findIndex(
      item => isScalar(item.key) && item.key.value === 'schemaVersion',
    );
    const profilePair = doc.createPair('profile', change.profile);
    if (schemaIndex !== -1) {
      doc.contents.items.splice(schemaIndex + 1, 0, profilePair);
    } else {
      doc.contents.items.unshift(profilePair);
    }
  }

  if (doc.has('limits')) {
    const limitsNode = doc.get('limits');
    if (isMap(limitsNode)) {
      // New scalars, so a limit written in octal (`020`) is not rewritten in that format.
      limitsNode.set('timeoutSec', new Scalar(timeoutSec));
      limitsNode.set('memoryMb', new Scalar(memoryMb));
    } else {
      doc.set('limits', {
        timeoutSec,
        memoryMb,
      });
    }
  } else {
    const suitesIndex = doc.contents.items.findIndex(
      item => isScalar(item.key) && item.key.value === 'suites',
    );
    const limitsPair = doc.createPair('limits', {
      timeoutSec,
      memoryMb,
    });
    if (suitesIndex !== -1) {
      doc.contents.items.splice(suitesIndex, 0, limitsPair);
    } else {
      doc.contents.items.push(limitsPair);
    }
  }

  return toYamlString(doc);
}

/**
 * Replaces the top-level `key` of `grading.yml` with the given block and keeps every other byte of
 * the file. An empty block removes the key; a missing key is appended at the end.
 * @param text current `grading.yml` text
 * @param key top-level key to write
 * @param block the key and its value, with LF line endings, or '' to remove the key
 * @returns the patched text, keeping the line endings of the file
 * @throws GradingYamlParseError when the text is not a valid YAML mapping
 */
function patchTopLevelBlock(text: string, key: string, block: string): string {
  const doc = parseOrThrow(text);
  const crlf = text.includes('\r\n');
  const newline = crlf ? '\r\n' : '\n';
  const body = crlf ? block.replace(/\n/g, newline) : block;
  const pair = isMap(doc.contents)
    ? doc.contents.items.find(item => isScalar(item.key) && item.key.value === key)
    : undefined;
  if (!pair || !isScalar(pair.key) || !pair.key.range) {
    if (body === '') {
      return text;
    }
    const head = text.trim() === '' || /\r?\n$/.test(text) ? text : `${text}${newline}`;
    return `${head}${body}`;
  }
  const start = pair.key.range[0];
  const node = pair.value as { range?: [number, number, number] } | null;
  let end = node?.range?.[2] ?? pair.key.range[2];
  // A block value already ends after its last line break; a flow or empty value ends on its line.
  if (text[end - 1] !== '\n') {
    const lineEnd = text.indexOf('\n', end);
    end = lineEnd === -1 ? text.length : lineEnd + 1;
  }
  return `${text.slice(0, start)}${body}${text.slice(end)}`;
}

/**
 * Replaces the `suites` of `grading.yml` with the given block and keeps every other byte of the file
 * (comments, formatting, `profile`, `limits` and any other key), so editing a card only rewrites
 * the suites. Appends the block when the file has no `suites`.
 * @param text current `grading.yml` text
 * @param suitesYaml the `suites` block from `compileSuitesYaml`, with LF line endings
 * @returns the patched text, keeping the line endings of the file
 * @throws GradingYamlParseError when the text is not a valid YAML mapping
 */
export function patchGradingSuites(text: string, suitesYaml: string): string {
  return patchTopLevelBlock(text, 'suites', suitesYaml);
}

/**
 * Writes the `retiredIds` of `grading.yml` and keeps every other byte of the file. The form keeps
 * them in the same draft as the suites, so validating or saving from any tab sees the same ids.
 * @param text current `grading.yml` text
 * @param retiredYaml the block from `compileRetiredIdsYaml`, or '' when no id is retired
 * @returns the patched text, with the key removed when no id is retired
 * @throws GradingYamlParseError when the text is not a valid YAML mapping
 */
export function patchGradingRetiredIds(text: string, retiredYaml: string): string {
  return patchTopLevelBlock(text, 'retiredIds', retiredYaml);
}

/**
 * Writes the `suite_to_component` map of `grading.yml` and keeps every other byte of the file.
 * @param text current `grading.yml` text
 * @param mapYaml the block with LF line endings, or '' to remove the key
 * @returns the patched text, keeping the line endings of the file
 * @throws GradingYamlParseError when the text is not a valid YAML mapping
 */
export function patchGradingSuiteToComponent(text: string, mapYaml: string): string {
  return patchTopLevelBlock(text, 'suite_to_component', mapYaml);
}

/**
 * Rewrites the weights of a proposed `grading.yml` when the proposal brings new suites: every suite, new
 * and existing, gets the equal share the "Repartir en partes iguales" button sets (`splitEvenly`), so the
 * previous weights do not matter. A suite is new when its id is not in the current draft's file.
 * @param currentText `grading.yml` of the draft before the proposal, or null when it has none
 * @param proposedText `grading.yml` the proposal brings
 * @returns the proposed text with equal weights; the same text when nothing is new or it cannot be read
 */
export function rebalanceProposedWeights(currentText: string | null, proposedText: string): string {
  let doc: Document;
  try {
    doc = parseOrThrow(proposedText);
  } catch {
    return proposedText;
  }
  const seq = doc.get('suites');
  if (!isSeq(seq)) return proposedText;
  const suites = seq.items.filter((item): item is YAMLMap => isMap(item));
  const known = suiteIdsOf(currentText);
  const hasNew = suites.some(suite => {
    const id = suite.get('id');
    return typeof id !== 'string' || !known.has(id);
  });
  const equal = splitEvenly(suites.length);
  if (!hasNew || equal === null) return proposedText;

  suites.forEach((suite, index) => suite.set('points', equal[index]));
  return toYamlString(doc);
}

/** The ids of the suites a `grading.yml` text declares; empty when it has none or cannot be read. */
function suiteIdsOf(text: string | null): Set<string> {
  if (text === null || text.trim() === '') return new Set();
  try {
    const suites = parseOrThrow(text).get('suites');
    if (!isSeq(suites)) return new Set();
    return new Set(
      suites.items.flatMap(item => {
        const id = isMap(item) ? item.get('id') : undefined;
        return typeof id === 'string' ? [id] : [];
      }),
    );
  } catch {
    return new Set();
  }
}
