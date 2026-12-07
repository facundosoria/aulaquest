import {
  canonicalEnumValue,
  canonicalIdValue,
  CourseImportEnumName,
  courseImportDisplayKey,
  courseImportKeyOf,
  CourseImportKey,
  CourseImportKeyLanguage,
  courseImportLanguageOf,
  FORBIDDEN_FIELD_KEYS,
  normalizeImportKey,
} from './course-import.aliases';
import {
  childPath,
  CourseImportPathOf,
  isPlainObject,
  itemPath,
  validateCourseImport,
} from './course-import.validator';
import {
  COURSE_IMPORT_FORMAT,
  COURSE_IMPORT_LIMITS,
  CourseImportDocument,
  CourseImportIssue,
  CourseImportIssueCode,
  CourseImportParseResult,
} from './course-import.schema';

type Obj = Record<string, unknown>;

/** Containers (objects and arrays) may nest twice the object depth limit; more is refused. */
const MAX_CONTAINER_DEPTH = COURSE_IMPORT_LIMITS.maxDepth * 2;

/**
 * A Markdown code block, the way an AI assistant wraps JSON. Both fences must open a line: a fence
 * inside a JSON string never does (JSON strings hold no raw line breaks), so a statement with a
 * Markdown code sample does not end the block early. el equipo del módulo is the opening fence, group 2 the body.
 */
const FENCE_BLOCK = /((?:^|\n)[ \t]*```(?:json)?[ \t]*\r?\n)([\s\S]*?)\r?\n[ \t]*```/i;
const FENCE_OPEN = /^```(?:json)?\s*/i;
const FENCE_CLOSE = /\s*```$/;
/** Same block pattern, global, to count the blocks of a text. */
const FENCE_BLOCK_ALL = new RegExp(FENCE_BLOCK.source, 'gi');

/** The JSON inside the pasted text, and where it starts in that text (for line and column). */
interface CourseImportSource {
  readonly text: string;
  readonly offset: number;
}

/**
 * Finds the JSON in the pasted text. A fenced block is taken even with prose before or after it
 * (a typical AI answer); an unclosed fence or none is only trimmed of its marks.
 */
function sourceOf(text: string): CourseImportSource {
  const leading = text.length - text.trimStart().length;
  const trimmed = text.trim();
  // Plain JSON is taken as is, whatever Markdown its strings hold.
  if (trimmed.startsWith('{') || trimmed.startsWith('[')) return { text: trimmed, offset: leading };
  const block = FENCE_BLOCK.exec(trimmed);
  if (block) {
    const body = block[2] ?? '';
    const bodyStart = block.index + (block[1] ?? '').length;
    const lead = body.length - body.trimStart().length;
    return { text: body.trim(), offset: leading + bodyStart + lead };
  }
  const open = FENCE_OPEN.exec(trimmed);
  const start = open ? open[0].length : 0;
  const close = FENCE_CLOSE.exec(trimmed);
  const end = close && close.index >= start ? close.index : trimmed.length;
  return { text: trimmed.slice(start, end), offset: leading + start };
}

/** Removes a Markdown code fence an AI assistant may have wrapped the JSON in. */
export function stripCourseImportFence(text: string): string {
  return sourceOf(text).text;
}

/** Number of fenced blocks in the text; a fence inside a JSON string is not one (see FENCE_BLOCK). */
function countFencedBlocks(text: string): number {
  return [...text.matchAll(FENCE_BLOCK_ALL)].length;
}

/** 1-based line and column of a character index of the text. */
function lineAndColumn(text: string, index: number): { line: number; column: number } {
  let line = 1;
  let column = 1;
  for (let i = 0; i < index && i < text.length; i += 1) {
    if (text[i] === '\n') {
      line += 1;
      column = 1;
    } else {
      column += 1;
    }
  }
  return { line, column };
}

/** The position V8 and other engines put in a JSON.parse message: `... at position 12 ...`. */
const JSON_POSITION = /position (\d+)/;

/** Invalid JSON, with the line and column of the error when the engine gives a position. */
function invalidJson(text: string, message: string, offset: number): CourseImportIssue {
  const match = JSON_POSITION.exec(message);
  if (!match) return { path: '', code: 'INVALID_JSON' };
  const { line, column } = lineAndColumn(text, offset + Number(match[1]));
  return { path: '', code: 'INVALID_JSON_AT', params: { line, column } };
}

/**
 * Parses a course import document written with Spanish, English or Portuguese keys (mixed keys
 * are accepted). Returns the canonical document when there are no errors; otherwise the errors,
 * with paths that point at the keys the teacher wrote.
 */
export function parseCourseImport(text: string): CourseImportParseResult {
  if (new TextEncoder().encode(text).length > COURSE_IMPORT_LIMITS.maxBytes) {
    return failure([{ path: '', code: 'DOCUMENT_TOO_LARGE' }]);
  }
  // Each block is one course: two of them would silently drop the second, so nothing is applied.
  const blocks = countFencedBlocks(text);
  if (blocks > 1) return failure([issue('', 'MULTIPLE_DOCUMENTS', { count: blocks })]);
  const { text: source, offset } = sourceOf(text);

  // JSON.parse keeps the last of two equal keys without a word, so the source is scanned first.
  const duplicates = findDuplicateKeys(source);
  if (duplicates.length > 0) {
    return failure(duplicates.map(({ path, key }) => issue(path, 'DUPLICATE_KEY', { key })));
  }

  let raw: unknown;
  try {
    raw = JSON.parse(source);
  } catch (error) {
    const message = error instanceof Error ? error.message : '';
    return failure([invalidJson(text, message, offset)]);
  }
  if (Array.isArray(raw)) return failure([arrayRootIssue(raw)]);
  if (!isPlainObject(raw)) return failure([{ path: '', code: 'INVALID_TYPE' }]);

  const walk = walkDocument(raw);
  if (walk.tooDeep) return failure([{ path: '', code: 'TOO_DEEP' }]);

  const state: NormalizeState = {
    errors: walk.forbidden.map(path => issue(path, 'FORBIDDEN_FIELD')),
    warnings: [],
    origin: new Map([['', '']]),
    lang: new Map(),
  };
  const canonical = normalizeDocument(raw, state);
  const pathOf: CourseImportPathOf = path => displayPath(state, path);
  const issues = validateCourseImport(canonical as unknown as CourseImportDocument, pathOf);
  const errors = [...state.errors, ...issues];
  if (errors.length > 0) {
    return { ok: false, document: null, errors, warnings: state.warnings };
  }
  return {
    ok: true,
    document: canonical as unknown as CourseImportDocument,
    errors: [],
    warnings: state.warnings,
    keyLanguages: Object.fromEntries(state.lang),
  };
}

function issue(
  path: string,
  code: CourseImportIssueCode,
  params?: Readonly<Record<string, string | number>>,
): CourseImportIssue {
  return params ? { path, code, params } : { path, code };
}

function failure(errors: readonly CourseImportIssue[]): CourseImportParseResult {
  return { ok: false, document: null, errors, warnings: [] };
}

/**
 * Issue for a root that is an array. Two or more course documents in the array are a multiple
 * documents problem, counted; anything else is the generic type error of a root that is not an object.
 */
function arrayRootIssue(items: readonly unknown[]): CourseImportIssue {
  const documents = items.filter(
    item =>
      isPlainObject(item) && Object.keys(item).some(key => courseImportKeyOf(key) === 'format'),
  ).length;
  return documents >= 2
    ? issue('', 'MULTIPLE_DOCUMENTS', { count: documents })
    : { path: '', code: 'INVALID_TYPE' };
}

interface DuplicateKey {
  readonly path: string;
  readonly key: string;
}

interface ScanFrame {
  readonly isObject: boolean;
  readonly path: string;
  readonly keys: Set<string>;
  expectKey: boolean;
  key: string;
  index: number;
}

/**
 * Finds keys written twice in the same object, with their path. A small scanner over the raw
 * text: it does not validate the JSON, which JSON.parse does afterwards.
 */
function findDuplicateKeys(source: string): DuplicateKey[] {
  const found: DuplicateKey[] = [];
  const frames: ScanFrame[] = [];
  let i = 0;
  while (i < source.length) {
    const char = source[i];
    if (char === '"') {
      const end = stringEnd(source, i);
      const top = frames[frames.length - 1];
      if (top?.isObject && top.expectKey) {
        const key = decodeKey(source.slice(i, end));
        const path = childPath(top.path, key);
        if (top.keys.has(key)) found.push({ path, key });
        top.keys.add(key);
        top.key = key;
        top.expectKey = false;
      }
      i = end;
      continue;
    }
    if (char === '{' || char === '[') {
      frames.push({
        isObject: char === '{',
        path: valuePath(frames),
        keys: new Set<string>(),
        expectKey: char === '{',
        key: '',
        index: 0,
      });
    } else if (char === '}' || char === ']') {
      frames.pop();
    } else if (char === ',') {
      const top = frames[frames.length - 1];
      if (top?.isObject) top.expectKey = true;
      else if (top) top.index += 1;
    }
    i += 1;
  }
  return found;
}

/** Path of the value that starts now, given the innermost open container. */
function valuePath(frames: readonly ScanFrame[]): string {
  const top = frames[frames.length - 1];
  if (!top) return '';
  return top.isObject ? childPath(top.path, top.key) : itemPath(top.path, top.index);
}

/** Index just after the closing quote of the string that starts at `start`. */
function stringEnd(source: string, start: number): number {
  let i = start + 1;
  while (i < source.length) {
    const char = source[i];
    if (char === '\\') i += 2;
    else if (char === '"') return i + 1;
    else i += 1;
  }
  return source.length;
}

function decodeKey(literal: string): string {
  try {
    return JSON.parse(literal) as string;
  } catch {
    return literal.slice(1, -1);
  }
}

interface WalkNode {
  readonly value: unknown;
  readonly path: string;
  readonly objects: number;
  readonly containers: number;
}

/**
 * One pass over the parsed document, iterative so a deep input cannot exhaust the stack: it
 * refuses documents nested too deeply and collects every credential key, at any level.
 */
function walkDocument(root: unknown): { tooDeep: boolean; forbidden: string[] } {
  const forbidden: string[] = [];
  const stack: WalkNode[] = [{ value: root, path: '', objects: 0, containers: 0 }];
  while (stack.length > 0) {
    const node = stack.pop();
    if (!node) break;
    const depth = node.containers + 1;
    if (Array.isArray(node.value)) {
      if (depth > MAX_CONTAINER_DEPTH) return { tooDeep: true, forbidden: [] };
      node.value.forEach((item, index) => {
        if (typeof item === 'object' && item !== null) {
          stack.push({
            value: item,
            path: itemPath(node.path, index),
            objects: node.objects,
            containers: depth,
          });
        }
      });
    } else if (isPlainObject(node.value)) {
      const objects = node.objects + 1;
      if (objects > COURSE_IMPORT_LIMITS.maxDepth || depth > MAX_CONTAINER_DEPTH) {
        return { tooDeep: true, forbidden: [] };
      }
      for (const [key, child] of Object.entries(node.value)) {
        const path = childPath(node.path, key);
        if (FORBIDDEN_FIELD_KEYS.has(normalizeImportKey(key))) forbidden.push(path);
        if (typeof child === 'object' && child !== null) {
          stack.push({ value: child, path, objects, containers: depth });
        }
      }
    }
  }
  return { tooDeep: false, forbidden };
}

interface NormalizeState {
  readonly errors: CourseImportIssue[];
  readonly warnings: CourseImportIssue[];
  /** Canonical path -> path the teacher wrote, for every key and array item that was read. */
  readonly origin: Map<string, string>;
  /** Canonical object path -> language of the keys the teacher wrote in that object. */
  readonly lang: Map<string, CourseImportKeyLanguage>;
}

const ROOT_KEYS = keysOf('format', 'schemaVersion', 'subject', 'cohort', 'units');
const SUBJECT_KEYS = keysOf('name', 'shortName', 'shortDescription', 'longDescription');
const COHORT_KEYS = keysOf(
  'displayName',
  'shortDescription',
  'longDescription',
  'startDate',
  'endDate',
  'modality',
  'startTime',
  'endTime',
  'classroom',
  'maxStudents',
  'enrollmentStartDate',
  'enrollmentDeadline',
  'color',
  'tags',
  'visibility',
  'gitOrganization',
  'aiEnabled',
  'biomes',
  'professors',
);
const UNIT_KEYS = keysOf(
  'ref',
  'name',
  'description',
  'isVisible',
  'materials',
  'pendingFiles',
  'sections',
  'challenges',
);
const SECTION_KEYS = keysOf(
  'ref',
  'name',
  'description',
  'isVisible',
  'materials',
  'quizzes',
  'pendingFiles',
);
const MATERIAL_KEYS = keysOf('ref', 'type', 'title', 'url', 'description');
const PENDING_FILE_KEYS = keysOf('name', 'description');
const QUIZ_KEYS = keysOf('ref', 'title', 'description', 'questions');
const QUIZ_QUESTION_KEYS = keysOf('ref', 'text', 'options');
const OPTION_KEYS = keysOf('text', 'correct');
const CHALLENGE_BASE_KEYS = keysOf(
  'ref',
  'type',
  'title',
  'description',
  'difficulty',
  'retries',
  'approvalThreshold',
  'livesPolicy',
);
const THEORETICAL_KEYS = keysOf('questions');
const PRACTICAL_KEYS = keysOf(
  'statement',
  'language',
  'practicalType',
  'technologies',
  'stack',
  'frontend',
  'persistence',
  'template',
);
const TEMPLATE_KEYS = keysOf('starterFiles', 'visibleTests', 'hiddenTests');
const TEMPLATE_FILE_KEYS = keysOf('path', 'content');
const THEORY_QUESTION_KEYS = keysOf(
  'ref',
  'type',
  'statement',
  'options',
  'answer',
  'tolerance',
  'rubric',
);

/** Set of canonical keys; the names are checked against the alias table at load time. */
function keysOf(...names: readonly CourseImportKey[]): ReadonlySet<CourseImportKey> {
  return new Set(names);
}

/**
 * Builds the canonical document: keys mapped from any language, enum values mapped to their
 * canonical value, defaults applied. Values of the wrong type are kept as they are, so the
 * validator reports them with the right code.
 */
function normalizeDocument(raw: Obj, state: NormalizeState): Obj {
  const doc = pick(raw, '', ROOT_KEYS, state);
  if (doc['schemaVersion'] !== undefined) {
    const origin = originOf(state, 'schemaVersion');
    if (doc['format'] === undefined) {
      doc['format'] = doc['schemaVersion'] === 1 ? COURSE_IMPORT_FORMAT : doc['schemaVersion'];
      state.origin.set('format', origin);
    } else {
      state.errors.push({ path: origin, code: 'UNSUPPORTED_FORMAT' });
    }
    delete doc['schemaVersion'];
  }
  if (doc['subject'] !== undefined) doc['subject'] = subjectOf(doc['subject'], 'subject', state);
  if (doc['cohort'] !== undefined) doc['cohort'] = cohortOf(doc['cohort'], 'cohort', state);
  withDefault(doc, 'units', []);
  mapField(doc, 'units', '', state, (value, path) => unitOf(value, path, state));
  return doc;
}

/**
 * Reads the keys of an object: maps each one to its canonical key, drops credential keys (they
 * are reported by the walk), and reports unknown keys and two keys with the same meaning.
 */
function pick(
  raw: Obj,
  canonicalPath: string,
  allowed: ReadonlySet<CourseImportKey>,
  state: NormalizeState,
): Obj {
  const out: Obj = {};
  const origin = originOf(state, canonicalPath);
  for (const rawKey of Object.keys(raw)) {
    if (FORBIDDEN_FIELD_KEYS.has(normalizeImportKey(rawKey))) continue;
    const path = childPath(origin, rawKey);
    const key = courseImportKeyOf(rawKey);
    if (key === undefined || !allowed.has(key)) {
      state.errors.push({ path, code: 'UNKNOWN_KEY' });
      continue;
    }
    if (out[key] !== undefined) {
      state.errors.push({ path, code: 'LANGUAGE_CONFLICT' });
      continue;
    }
    out[key] = raw[rawKey];
    state.origin.set(childPath(canonicalPath, key), path);
  }
  const language = courseImportLanguageOf(Object.keys(raw));
  if (language !== undefined) state.lang.set(canonicalPath, language);
  return out;
}

function originOf(state: NormalizeState, canonicalPath: string): string {
  return state.origin.get(canonicalPath) ?? canonicalPath;
}

/** Normalizes an array-valued key in place, item by item. */
function mapField(
  parent: Obj,
  key: string,
  parentPath: string,
  state: NormalizeState,
  normalize: (value: unknown, path: string) => unknown,
): void {
  if (parent[key] !== undefined) {
    parent[key] = mapArray(parent[key], childPath(parentPath, key), state, normalize);
  }
}

function mapArray(
  value: unknown,
  canonicalPath: string,
  state: NormalizeState,
  normalize: (item: unknown, path: string) => unknown,
): unknown {
  if (!Array.isArray(value)) return value;
  const origin = originOf(state, canonicalPath);
  return value.map((item, index) => {
    const path = itemPath(canonicalPath, index);
    state.origin.set(path, itemPath(origin, index));
    return normalize(item, path);
  });
}

function enumField(obj: Obj, key: string, name: CourseImportEnumName): void {
  const value = obj[key];
  if (typeof value === 'string') obj[key] = canonicalEnumValue(name, value);
}

/** Trims and lower-cases a free id (stack, technology) when it is a string. */
function idField(obj: Obj, key: string): void {
  const value = obj[key];
  if (typeof value === 'string') obj[key] = canonicalIdValue(value);
}

function withDefault(obj: Obj, key: string, value: unknown): void {
  if (obj[key] === undefined) obj[key] = value;
}

function subjectOf(value: unknown, path: string, state: NormalizeState): unknown {
  return isPlainObject(value) ? pick(value, path, SUBJECT_KEYS, state) : value;
}

function cohortOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const cohort = pick(value, path, COHORT_KEYS, state);
  enumField(cohort, 'modality', 'modality');
  enumField(cohort, 'visibility', 'visibility');
  withDefault(cohort, 'visibility', 'PRIVATE');
  withDefault(cohort, 'aiEnabled', false);
  withDefault(cohort, 'tags', []);
  withDefault(cohort, 'professors', []);
  // No default for the biomes: absent means every biome is available.
  mapField(cohort, 'biomes', path, state, item =>
    typeof item === 'string' ? canonicalEnumValue('biome', item) : item,
  );
  return cohort;
}

function unitOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const unit = pick(value, path, UNIT_KEYS, state);
  withDefault(unit, 'isVisible', true);
  withDefault(unit, 'materials', []);
  withDefault(unit, 'pendingFiles', []);
  withDefault(unit, 'sections', []);
  withDefault(unit, 'challenges', []);
  mapField(unit, 'materials', path, state, (item, itemPath) => materialOf(item, itemPath, state));
  mapField(unit, 'pendingFiles', path, state, (item, itemPath) =>
    isPlainObject(item) ? pick(item, itemPath, PENDING_FILE_KEYS, state) : item,
  );
  mapField(unit, 'sections', path, state, (item, itemPath) => sectionOf(item, itemPath, state));
  mapField(unit, 'challenges', path, state, (item, itemPath) => challengeOf(item, itemPath, state));
  return unit;
}

function sectionOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const section = pick(value, path, SECTION_KEYS, state);
  withDefault(section, 'isVisible', true);
  withDefault(section, 'materials', []);
  withDefault(section, 'quizzes', []);
  withDefault(section, 'pendingFiles', []);
  mapField(section, 'materials', path, state, (item, itemPath) =>
    materialOf(item, itemPath, state),
  );
  mapField(section, 'quizzes', path, state, (item, itemPath) => quizOf(item, itemPath, state));
  mapField(section, 'pendingFiles', path, state, (item, itemPath) =>
    isPlainObject(item) ? pick(item, itemPath, PENDING_FILE_KEYS, state) : item,
  );
  return section;
}

function materialOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const material = pick(value, path, MATERIAL_KEYS, state);
  enumField(material, 'type', 'materialType');
  return material;
}

function quizOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const quiz = pick(value, path, QUIZ_KEYS, state);
  mapField(quiz, 'questions', path, state, (item, itemPath) => {
    if (!isPlainObject(item)) return item;
    const question = pick(item, itemPath, QUIZ_QUESTION_KEYS, state);
    mapField(question, 'options', itemPath, state, (option, optionPath) =>
      isPlainObject(option) ? pick(option, optionPath, OPTION_KEYS, state) : option,
    );
    return question;
  });
  return quiz;
}

/** The challenge type decides which keys the challenge may carry. */
function challengeOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const typeKey = Object.keys(value).find(key => courseImportKeyOf(key) === 'type');
  const rawType = typeKey === undefined ? undefined : value[typeKey];
  const type =
    typeof rawType === 'string' ? canonicalEnumValue('challengeType', rawType) : undefined;
  const typeKeys =
    type === 'PRACTICAL'
      ? PRACTICAL_KEYS
      : type === 'THEORETICAL'
        ? THEORETICAL_KEYS
        : new Set<CourseImportKey>([...PRACTICAL_KEYS, ...THEORETICAL_KEYS]);
  const allowed = new Set<CourseImportKey>([...CHALLENGE_BASE_KEYS, ...typeKeys]);

  const challenge = pick(value, path, allowed, state);
  enumField(challenge, 'type', 'challengeType');
  enumField(challenge, 'difficulty', 'difficulty');
  enumField(challenge, 'livesPolicy', 'livesPolicy');
  enumField(challenge, 'practicalType', 'practicalType');
  enumField(challenge, 'language', 'language');
  enumField(challenge, 'frontend', 'frontend');
  enumField(challenge, 'persistence', 'persistence');
  idField(challenge, 'stack');
  if (challenge['type'] === 'PRACTICAL') {
    withDefault(challenge, 'technologies', []);
    mapField(challenge, 'technologies', path, state, item =>
      typeof item === 'string' ? canonicalIdValue(item) : item,
    );
    if (challenge['template'] !== undefined) {
      challenge['template'] = templateOf(challenge['template'], childPath(path, 'template'), state);
    }
  }
  mapField(challenge, 'questions', path, state, (item, itemPath) => {
    if (!isPlainObject(item)) return item;
    const question = pick(item, itemPath, THEORY_QUESTION_KEYS, state);
    enumField(question, 'type', 'questionType');
    mapField(question, 'options', itemPath, state, (option, optionPath) =>
      isPlainObject(option) ? pick(option, optionPath, OPTION_KEYS, state) : option,
    );
    return question;
  });
  return challenge;
}

/** The files a practical challenge starts with: each list of files, and each file, in the teacher's keys. */
function templateOf(value: unknown, path: string, state: NormalizeState): unknown {
  if (!isPlainObject(value)) return value;
  const template = pick(value, path, TEMPLATE_KEYS, state);
  for (const key of ['starterFiles', 'visibleTests', 'hiddenTests']) {
    mapField(template, key, path, state, (item, itemPath) =>
      isPlainObject(item) ? pick(item, itemPath, TEMPLATE_FILE_KEYS, state) : item,
    );
  }
  return template;
}

/**
 * The path the teacher reads for a canonical path. A key that was read has its own path. A key
 * that is missing (REQUIRED) takes the path of its parent plus the key's name in the parent's
 * language, e.g. `cursada.fechaInicio` for a document written in Spanish.
 */
function displayPath(state: NormalizeState, canonicalPath: string): string {
  let current = canonicalPath;
  for (;;) {
    const found = state.origin.get(current);
    if (found !== undefined) {
      if (current === canonicalPath) return found;
      const rest = canonicalPath.slice(current.length);
      const key = current === '' ? rest : rest.startsWith('.') ? rest.slice(1) : '';
      if (!/^[A-Za-z]+$/.test(key)) return found + rest;
      return childPath(found, courseImportDisplayKey(key, state.lang.get(current)));
    }
    if (current === '') return canonicalPath;
    current = parentPath(current);
  }
}

function parentPath(path: string): string {
  if (path.endsWith(']')) return path.slice(0, path.lastIndexOf('['));
  const dot = path.lastIndexOf('.');
  return dot === -1 ? '' : path.slice(0, dot);
}
