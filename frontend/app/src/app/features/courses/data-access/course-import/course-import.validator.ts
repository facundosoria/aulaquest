import {
  COURSE_IMPORT_ENUM_VALUES,
  COURSE_IMPORT_STACKS,
  COURSE_IMPORT_TECHNOLOGIES,
  CourseImportEnumName,
} from './course-import.aliases';
import {
  COURSE_IMPORT_FORMAT,
  COURSE_IMPORT_LIMITS,
  COURSE_IMPORT_TEXT_LIMITS,
  CourseImportDocument,
  CourseImportIssue,
  CourseImportIssueCode,
  MIN_SECTION_NAME_LENGTH,
} from './course-import.schema';

/** Maps a canonical path (`units[0].name`) to the path the teacher wrote (`unidades[0].nombre`). */
export type CourseImportPathOf = (canonicalPath: string) => string;

type Params = Readonly<Record<string, string | number>>;
type Obj = Record<string, unknown>;

/** Known HTML tag names. Generic type names in code (`List<Object>`) must not match them alone. */
const HTML_TAG_NAMES =
  'a|abbr|b|blockquote|body|br|button|code|div|em|embed|form|h[1-6]|head|hr|html|i|iframe|img|input|li|link|meta|object|ol|p|pre|script|select|small|span|strong|style|sub|sup|svg|table|tbody|td|textarea|th|thead|tr|u|ul|video';
/** Comment or doctype: always HTML. */
const HTML_COMMENT_OR_DOCTYPE = /<!--|<!doctype/i;
/** A closing tag, anywhere. */
const HTML_CLOSING_TAG = new RegExp(`<\\/(?:${HTML_TAG_NAMES})\\s*>`, 'i');
/** An opening tag with attributes, or a self-closing tag, anywhere. */
const HTML_TAG_WITH_ATTRIBUTES = new RegExp(`<(?:${HTML_TAG_NAMES})(?:\\s[^>]*|\\s*\\/)>`, 'i');
/** A bare tag not preceded by an identifier character, in any case (`<Script>`, `<B>`). */
const HTML_BARE_TAG_AFTER_NON_IDENTIFIER = new RegExp(`(?<![\\w$])<(?:${HTML_TAG_NAMES})>`, 'i');
/** A bare tag right after an identifier character (`x<script>`): only the lower case name counts. */
const HTML_BARE_LOWERCASE_TAG_AFTER_IDENTIFIER = new RegExp(`(?<=[\\w$])<(?:${HTML_TAG_NAMES})>`);
/** Longest URL in characters, as the backend persists it. */
const MAX_URL_LENGTH = 2048;

/**
 * True when the text carries HTML: a comment or doctype, a closing tag, a tag with attributes or a
 * self-closing tag, or a bare tag. A bare `<Tag>` right after an identifier character is generic
 * syntax (`List<Object>`, `Optional<Button>`) unless its name is lower case (`List<object>`).
 * The backend applies the same rules.
 */
export function containsHtml(text: string): boolean {
  return (
    HTML_COMMENT_OR_DOCTYPE.test(text) ||
    HTML_CLOSING_TAG.test(text) ||
    HTML_TAG_WITH_ATTRIBUTES.test(text) ||
    HTML_BARE_TAG_AFTER_NON_IDENTIFIER.test(text) ||
    HTML_BARE_LOWERCASE_TAG_AFTER_IDENTIFIER.test(text)
  );
}

/**
 * True when the text holds a control character other than tab, line feed or carriage return, or an
 * unpaired UTF-16 surrogate: text the backend and the database refuse. Valid surrogate pairs (emoji)
 * are fine. A loop over the code units, so no control character needs a regex escape.
 */
export function hasInvalidCharacters(text: string): boolean {
  for (let i = 0; i < text.length; i += 1) {
    const code = text.charCodeAt(i);
    if (code < 0x20) {
      if (code !== 0x09 && code !== 0x0a && code !== 0x0d) return true;
    } else if (code === 0x7f) {
      return true;
    } else if (code >= 0xd800 && code <= 0xdbff) {
      const next = text.charCodeAt(i + 1);
      if (next < 0xdc00 || next > 0xdfff) return true;
      i += 1;
    } else if (code >= 0xdc00 && code <= 0xdfff) {
      return true;
    }
  }
  return false;
}

/** Minimum options of a multiple choice question. */
const MIN_OPTIONS = 2;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
/** Languages a practical challenge may have a frontend with (the backend's catalog). */
const FRONTEND_LANGUAGES: readonly string[] = ['JAVA', 'CSHARP'];
const COLOR_PATTERN = /^#[0-9A-Fa-f]{6}$/;
const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;
const TIME_PATTERN = /^([01]\d|2[0-3]):([0-5]\d)$/;
const GITHUB_HOSTS: readonly string[] = ['github.com', 'www.github.com'];

/** Byte limits of a practical template: one file, and all of them together. */
const TEMPLATE_LIMITS = {
  maxFileBytes: 65536,
  maxTotalBytes: 524288,
} as const;

/** One list of a practical template: its key, the source root of its files and the path they take. */
interface TemplateGroup {
  readonly key: 'starterFiles' | 'visibleTests' | 'hiddenTests';
  readonly root: string;
  readonly pattern: RegExp;
  readonly min: number;
  readonly max: number;
}

/**
 * The three lists of a practical template, each with its own maximum of files. Every path segment,
 * folder and class name alike, starts with a letter or an underscore, as a Java identifier does.
 */
const TEMPLATE_GROUPS: readonly TemplateGroup[] = [
  {
    key: 'starterFiles',
    root: 'src/main/java/',
    pattern:
      /^src\/main\/java\/ar\/edu\/utn\/(?:[A-Za-z_][A-Za-z0-9_]*\/)*[A-Za-z_][A-Za-z0-9_]*\.java$/,
    min: 1,
    max: 20,
  },
  {
    key: 'visibleTests',
    root: 'src/test/java/',
    pattern: /^src\/test\/java\/ar\/edu\/utn\/visible\/[A-Za-z_][A-Za-z0-9_]*\.java$/,
    min: 0,
    max: 10,
  },
  {
    key: 'hiddenTests',
    root: 'tests/src/test/java/',
    pattern: /^tests\/src\/test\/java\/ar\/edu\/utn\/hidden\/[A-Za-z_][A-Za-z0-9_]*\.java$/,
    min: 1,
    max: 10,
  },
];

/**
 * The package a Java file declares, read on the code without comments. `[ \t]` instead of `\s`, so
 * the keyword must start its own line and the name stays on that line.
 */
const PACKAGE_DECLARATION = /^[ \t]*package[ \t]+([\w.]+)[ \t]*;/m;
/** The annotations that make a test: JUnit 5 ones, with or without their package. */
const TEST_ANNOTATION =
  /@(?:org\.junit\.jupiter\.(?:api|params)\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b/;

/**
 * Java source without its comments, in one pass. `//` runs to the end of its line and `/* ... *\/`
 * to its close (an unclosed one runs to the end of the source). String, character and text block
 * literals are copied as they are, escapes included, so a `//` inside them is not a comment. Line
 * breaks are kept, so the lines of the code keep their numbers.
 */
export function stripJavaComments(source: string): string {
  const out: string[] = [];
  const length = source.length;
  let i = 0;
  while (i < length) {
    const char = source[i];
    const next = source[i + 1];
    if (char === '/' && next === '/') {
      const end = source.indexOf('\n', i);
      if (end === -1) break;
      i = end;
    } else if (char === '/' && next === '*') {
      const close = source.indexOf('*/', i + 2);
      const stop = close === -1 ? length : close + 2;
      // The line breaks of the comment stay; the rest of it goes.
      out.push(source.slice(i, stop).replace(/[^\n]/g, ''));
      i = stop;
    } else if (source.startsWith('"""', i)) {
      const stop = endOfLiteral(source, i + 3, '"""');
      out.push(source.slice(i, stop));
      i = stop;
    } else if (char === '"' || char === "'") {
      const stop = endOfLiteral(source, i + 1, char);
      out.push(source.slice(i, stop));
      i = stop;
    } else {
      out.push(char);
      i += 1;
    }
  }
  return out.join('');
}

/**
 * Index just after the close of a literal whose body starts at `from`. Escapes skip the next
 * character. A quote or text block that does not close ends at the line break (or the end), so an
 * unclosed literal never swallows the rest of the file.
 */
function endOfLiteral(source: string, from: number, close: string): number {
  const isTextBlock = close.length === 3;
  let j = from;
  while (j < source.length) {
    const char = source[j];
    if (char === '\\') {
      j += 2;
    } else if (source.startsWith(close, j)) {
      return j + close.length;
    } else if (!isTextBlock && char === '\n') {
      return j;
    } else {
      j += 1;
    }
  }
  return source.length;
}

/** Whether a practical challenge is one a template can be built for: Java algorithms, nothing else. */
function isTemplateSetupSupported(challenge: Obj): boolean {
  // The default modality, when `practicalType` is absent, is ALGORITHMS_WITH_AUTOMATIC_TESTS: the
  // only one a template is built for, so an absent value is supported as the explicit one is.
  const unset = (value: unknown): boolean =>
    value === undefined || value === null || value === 'NONE';
  return (
    challenge['language'] === 'JAVA' &&
    (challenge['practicalType'] === undefined ||
      challenge['practicalType'] === 'ALGORITHMS_WITH_AUTOMATIC_TESTS') &&
    challenge['stack'] === undefined &&
    unset(challenge['frontend']) &&
    unset(challenge['persistence'])
  );
}

export const isPlainObject = (value: unknown): value is Obj =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Path of a key inside an object; the root object has an empty path. */
export const childPath = (parent: string, key: string): string =>
  parent ? `${parent}.${key}` : key;

/** Path of an item inside an array. */
export const itemPath = (parent: string, index: number): string => `${parent}[${index}]`;

/** Time zone the backend computes "today" in, for the cohort start date. */
const TODAY_TIME_ZONE = 'America/Argentina/Cordoba';

/**
 * Today's calendar date in Cordoba, as UTC milliseconds the way `date` reads a YYYY-MM-DD value.
 * The browser's own zone does not matter: a teacher elsewhere gets the same "today" as the backend.
 */
function cordobaToday(): number {
  const formatter = new Intl.DateTimeFormat('en-CA', { timeZone: TODAY_TIME_ZONE });
  const [year, month, day] = formatter.format(new Date()).split('-').map(Number);
  return Date.UTC(year, month - 1, day);
}

/**
 * Checks a canonical import document and returns every problem. The input may be a document the
 * normalizer built from malformed JSON, so every field is checked at runtime, whatever its type.
 * Issue paths go through `pathOf`, which the parser uses to return the teacher's own keys.
 * `today` is injectable for specs; it defaults to today in Cordoba.
 */
export function validateCourseImport(
  doc: CourseImportDocument,
  pathOf: CourseImportPathOf = path => path,
  today: number = cordobaToday(),
): CourseImportIssue[] {
  const validation = new CourseImportValidation(pathOf, today);
  validation.document(doc);
  return validation.issues;
}

interface TextRule {
  readonly required?: boolean;
  readonly max: number;
  readonly min?: number;
}

interface NumberRule {
  readonly required?: boolean;
  readonly min?: number;
  readonly max?: number;
  readonly integer?: boolean;
}

class CourseImportValidation {
  readonly issues: CourseImportIssue[] = [];
  private readonly refs = new Set<string>();
  private readonly pathOf: CourseImportPathOf;
  /** Today, as the UTC milliseconds of its calendar date, to compare the cohort start with. */
  private readonly today: number;

  constructor(pathOf: CourseImportPathOf, today: number) {
    this.pathOf = pathOf;
    this.today = today;
  }

  document(raw: unknown): void {
    if (!isPlainObject(raw)) {
      this.report('', 'INVALID_TYPE');
      return;
    }
    this.format(raw['format']);
    const subject = this.requiredObject('subject', raw['subject']);
    if (subject) this.subject(subject);
    const cohort = this.requiredObject('cohort', raw['cohort']);
    if (cohort) this.cohort(cohort);
    // A course with no units is valid: a missing `units` key is an empty list.
    const units = this.array('units', raw['units'], false) ?? [];
    units.forEach((unit, index) => this.unit(unit, itemPath('units', index)));
  }

  /** A DATE_ORDER issue names the related field, in the teacher's keys, that the value must follow. */
  private dateOrder(path: string, relatedPath: string): void {
    this.report(path, 'DATE_ORDER', { field: this.pathOf(relatedPath) });
  }

  private report(path: string, code: CourseImportIssueCode, params?: Params): void {
    const issue: CourseImportIssue = params
      ? { path: this.pathOf(path), code, params }
      : { path: this.pathOf(path), code };
    this.issues.push(issue);
  }

  private format(value: unknown): void {
    if (value === undefined) this.report('format', 'REQUIRED');
    else if (value !== COURSE_IMPORT_FORMAT) this.report('format', 'UNSUPPORTED_FORMAT');
  }

  private requiredObject(path: string, value: unknown): Obj | undefined {
    if (value === undefined) {
      this.report(path, 'REQUIRED');
      return undefined;
    }
    return this.object(path, value);
  }

  /** Reports a value that is not an object and returns the object otherwise. */
  private object(path: string, value: unknown): Obj | undefined {
    if (isPlainObject(value)) return value;
    this.report(path, 'INVALID_TYPE');
    return undefined;
  }

  private array(path: string, value: unknown, required: boolean): unknown[] | undefined {
    if (value === undefined) {
      if (required) this.report(path, 'REQUIRED');
      return undefined;
    }
    if (Array.isArray(value)) return value as unknown[];
    this.report(path, 'INVALID_TYPE');
    return undefined;
  }

  private text(path: string, value: unknown, rule: TextRule): void {
    if (value === undefined) {
      if (rule.required) this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    const trimmed = value.trim();
    if (trimmed === '') {
      if (rule.required) this.report(path, 'BLANK');
      return;
    }
    if (hasInvalidCharacters(value)) {
      this.report(path, 'INVALID_CHARACTERS');
      return;
    }
    if (value.length > rule.max) this.report(path, 'TOO_LONG', { max: rule.max });
    if (rule.min !== undefined && trimmed.length < rule.min) {
      this.report(path, 'TOO_SHORT', { min: rule.min });
    }
    if (containsHtml(value)) this.report(path, 'HTML_NOT_ALLOWED');
  }

  private flag(path: string, value: unknown, required: boolean): void {
    if (value === undefined) {
      if (required) this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'boolean') this.report(path, 'INVALID_TYPE');
  }

  private number(path: string, value: unknown, rule: NumberRule): void {
    if (value === undefined) {
      if (rule.required) this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'number' || !Number.isFinite(value)) {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    if (rule.integer === true && !Number.isInteger(value)) {
      this.report(path, 'NOT_INTEGER');
      return;
    }
    const outOfRange =
      (rule.min !== undefined && value < rule.min) || (rule.max !== undefined && value > rule.max);
    if (!outOfRange) return;
    const params: Record<string, number> = {};
    if (rule.min !== undefined) params['min'] = rule.min;
    if (rule.max !== undefined) params['max'] = rule.max;
    this.report(path, 'OUT_OF_RANGE', params);
  }

  private enumValue(
    path: string,
    value: unknown,
    name: CourseImportEnumName,
    required: boolean,
  ): void {
    if (value === undefined) {
      if (required) this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    if (!COURSE_IMPORT_ENUM_VALUES[name].includes(value)) {
      this.report(path, 'INVALID_ENUM', { value });
    }
  }

  private ref(path: string, value: unknown): void {
    if (value === undefined) {
      this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    if (hasInvalidCharacters(value)) {
      this.report(path, 'INVALID_CHARACTERS');
      return;
    }
    if (!COURSE_IMPORT_LIMITS.refPattern.test(value)) {
      this.report(path, 'INVALID_REF');
      return;
    }
    // Refs are compared without case: `u1` and `U1` are the same reference.
    const key = value.toLowerCase();
    if (this.refs.has(key)) {
      this.report(path, 'DUPLICATE_REF');
      return;
    }
    this.refs.add(key);
  }

  /** Epoch milliseconds of a real calendar date, or undefined when the date is not valid. */
  private date(path: string, value: unknown, required: boolean): number | undefined {
    if (value === undefined) {
      if (required) this.report(path, 'REQUIRED');
      return undefined;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return undefined;
    }
    const match = DATE_PATTERN.exec(value);
    if (match) {
      const year = Number(match[1]);
      const month = Number(match[2]);
      const day = Number(match[3]);
      const time = Date.UTC(year, month - 1, day);
      const parsed = new Date(time);
      if (
        parsed.getUTCFullYear() === year &&
        parsed.getUTCMonth() === month - 1 &&
        parsed.getUTCDate() === day
      ) {
        return time;
      }
    }
    this.report(path, 'INVALID_DATE');
    return undefined;
  }

  /** Minutes after midnight of a valid HH:mm time, or undefined. */
  private time(path: string, value: unknown, required: boolean): number | undefined {
    if (value === undefined) {
      if (required) this.report(path, 'REQUIRED');
      return undefined;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return undefined;
    }
    const match = TIME_PATTERN.exec(value);
    if (!match) {
      this.report(path, 'INVALID_TIME');
      return undefined;
    }
    return Number(match[1]) * 60 + Number(match[2]);
  }

  private url(path: string, value: unknown, githubOnly: boolean): void {
    if (value === undefined) {
      this.report(path, 'REQUIRED');
      return;
    }
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    if (hasInvalidCharacters(value)) {
      this.report(path, 'INVALID_CHARACTERS');
      return;
    }
    // Same rules as the backend: the value is trimmed, spaces are refused, at most 2048 characters.
    const trimmed = value.trim();
    if (trimmed.length > MAX_URL_LENGTH || /\s/.test(trimmed)) {
      this.report(path, 'INVALID_URL');
      return;
    }
    let parsed: URL;
    try {
      parsed = new URL(trimmed);
    } catch {
      this.report(path, 'INVALID_URL');
      return;
    }
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      this.report(path, 'INVALID_URL');
      return;
    }
    if (parsed.username !== '' || parsed.password !== '') {
      this.report(path, 'URL_WITH_CREDENTIALS');
      return;
    }
    if (githubOnly && !GITHUB_HOSTS.includes(parsed.hostname)) {
      this.report(path, 'INVALID_URL');
    }
  }

  private subject(subject: Obj): void {
    const limits = COURSE_IMPORT_TEXT_LIMITS;
    this.text('subject.name', subject['name'], { required: true, max: limits.name });
    this.text('subject.shortName', subject['shortName'], { max: limits.name });
    this.text('subject.shortDescription', subject['shortDescription'], { max: limits.description });
    this.text('subject.longDescription', subject['longDescription'], {
      max: limits.longDescription,
    });
  }

  private cohort(cohort: Obj): void {
    const limits = COURSE_IMPORT_TEXT_LIMITS;
    this.text('cohort.displayName', cohort['displayName'], {
      required: true,
      max: limits.cohortDisplayName,
    });
    this.text('cohort.shortDescription', cohort['shortDescription'], {
      max: limits.cohortShortDescription,
    });
    this.text('cohort.longDescription', cohort['longDescription'], {
      max: limits.cohortLongDescription,
    });

    const start = this.date('cohort.startDate', cohort['startDate'], true);
    const end = this.date('cohort.endDate', cohort['endDate'], true);
    if (start !== undefined && end !== undefined && end <= start) {
      this.dateOrder('cohort.endDate', 'cohort.startDate');
    }
    // The backend refuses a start before today (Cordoba's today), with its own code.
    if (start !== undefined && start < this.today) {
      this.report('cohort.startDate', 'DATE_IN_PAST');
    }
    this.enumValue('cohort.modality', cohort['modality'], 'modality', true);

    const startTime = this.time('cohort.startTime', cohort['startTime'], false);
    const endTime = this.time('cohort.endTime', cohort['endTime'], false);
    if (startTime !== undefined && endTime !== undefined && endTime <= startTime) {
      this.dateOrder('cohort.endTime', 'cohort.startTime');
    }
    this.text('cohort.classroom', cohort['classroom'], { max: limits.classroom });
    this.number('cohort.maxStudents', cohort['maxStudents'], {
      integer: true,
      min: 1,
      max: limits.maxStudents,
    });

    const enrollStart = this.date(
      'cohort.enrollmentStartDate',
      cohort['enrollmentStartDate'],
      false,
    );
    const enrollEnd = this.date('cohort.enrollmentDeadline', cohort['enrollmentDeadline'], false);
    if (enrollStart !== undefined && enrollEnd !== undefined && enrollStart > enrollEnd) {
      this.dateOrder('cohort.enrollmentDeadline', 'cohort.enrollmentStartDate');
    }
    if (enrollEnd !== undefined && end !== undefined && enrollEnd > end) {
      this.dateOrder('cohort.enrollmentDeadline', 'cohort.endDate');
    }

    const color = cohort['color'];
    if (color !== undefined && (typeof color !== 'string' || !COLOR_PATTERN.test(color))) {
      this.report('cohort.color', 'INVALID_COLOR');
    }

    const tags = cohort['tags'];
    if (Array.isArray(tags) && tags.length > COURSE_IMPORT_LIMITS.maxTags) {
      this.report('cohort.tags', 'LIMIT_EXCEEDED', {
        limit: 'tags',
        max: COURSE_IMPORT_LIMITS.maxTags,
      });
    }
    this.stringList('cohort.tags', tags, {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.tag,
    });
    this.enumValue('cohort.visibility', cohort['visibility'], 'visibility', true);
    this.text('cohort.gitOrganization', cohort['gitOrganization'], { max: limits.name });
    this.flag('cohort.aiEnabled', cohort['aiEnabled'], true);
    this.biomes(cohort['biomes']);

    const professors = this.array('cohort.professors', cohort['professors'], true) ?? [];
    professors.forEach((email, index) => {
      const path = itemPath('cohort.professors', index);
      if (typeof email === 'string' && hasInvalidCharacters(email)) {
        this.report(path, 'INVALID_CHARACTERS');
      } else if (typeof email !== 'string' || !EMAIL_PATTERN.test(email)) {
        this.report(path, 'INVALID_EMAIL');
      }
    });
  }

  /** Optional list of biomes: each one a known biome, none repeated, and not empty when present. */
  private biomes(value: unknown): void {
    const path = 'cohort.biomes';
    const items = this.array(path, value, false);
    if (items === undefined) return;
    if (items.length === 0) {
      this.report(path, 'BLANK');
      return;
    }
    const seen = new Set<string>();
    items.forEach((item, index) => {
      const itemPathValue = itemPath(path, index);
      this.enumValue(itemPathValue, item, 'biome', true);
      if (typeof item !== 'string') return;
      if (seen.has(item)) this.report(itemPathValue, 'DUPLICATE_VALUE');
      seen.add(item);
    });
  }

  /** Array of text items, each checked with the same rule. */
  private stringList(path: string, value: unknown, rule: TextRule): void {
    const items = this.array(path, value, rule.required === true) ?? [];
    items.forEach((item, index) => this.text(itemPath(path, index), item, rule));
  }

  private unit(value: unknown, path: string): void {
    const unit = this.object(path, value);
    if (!unit) return;
    this.ref(childPath(path, 'ref'), unit['ref']);
    this.text(childPath(path, 'name'), unit['name'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.name,
      min: MIN_SECTION_NAME_LENGTH,
    });
    this.text(childPath(path, 'description'), unit['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
    this.flag(childPath(path, 'isVisible'), unit['isVisible'], true);
    this.contentOf(unit, path);

    const sections = this.array(childPath(path, 'sections'), unit['sections'], true) ?? [];
    sections.forEach((section, index) =>
      this.section(section, itemPath(childPath(path, 'sections'), index)),
    );
    const challenges = this.array(childPath(path, 'challenges'), unit['challenges'], true) ?? [];
    challenges.forEach((challenge, index) =>
      this.challenge(challenge, itemPath(childPath(path, 'challenges'), index)),
    );
  }

  private section(value: unknown, path: string): void {
    const section = this.object(path, value);
    if (!section) return;
    this.ref(childPath(path, 'ref'), section['ref']);
    this.text(childPath(path, 'name'), section['name'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.name,
      min: MIN_SECTION_NAME_LENGTH,
    });
    this.text(childPath(path, 'description'), section['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
    this.flag(childPath(path, 'isVisible'), section['isVisible'], true);
    this.contentOf(section, path);

    const quizzesPath = childPath(path, 'quizzes');
    (this.array(quizzesPath, section['quizzes'], true) ?? []).forEach((item, index) =>
      this.quiz(item, itemPath(quizzesPath, index)),
    );
  }

  /** The materials and pending files a unit or a section carries, checked with the same rules. */
  private contentOf(container: Record<string, unknown>, path: string): void {
    const materialsPath = childPath(path, 'materials');
    (this.array(materialsPath, container['materials'], true) ?? []).forEach((item, index) =>
      this.material(item, itemPath(materialsPath, index)),
    );
    const filesPath = childPath(path, 'pendingFiles');
    (this.array(filesPath, container['pendingFiles'], true) ?? []).forEach((item, index) =>
      this.pendingFile(item, itemPath(filesPath, index)),
    );
  }

  private material(value: unknown, path: string): void {
    const material = this.object(path, value);
    if (!material) return;
    this.ref(childPath(path, 'ref'), material['ref']);
    this.enumValue(childPath(path, 'type'), material['type'], 'materialType', true);
    this.text(childPath(path, 'title'), material['title'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.title,
    });
    this.url(childPath(path, 'url'), material['url'], material['type'] === 'GITHUB_REPO');
    this.text(childPath(path, 'description'), material['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
  }

  private pendingFile(value: unknown, path: string): void {
    const file = this.object(path, value);
    if (!file) return;
    this.text(childPath(path, 'name'), file['name'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.name,
    });
    this.text(childPath(path, 'description'), file['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
  }

  private quiz(value: unknown, path: string): void {
    const quiz = this.object(path, value);
    if (!quiz) return;
    this.ref(childPath(path, 'ref'), quiz['ref']);
    this.text(childPath(path, 'title'), quiz['title'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.title,
    });
    this.text(childPath(path, 'description'), quiz['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
    const questionsPath = childPath(path, 'questions');
    const questions = this.array(questionsPath, quiz['questions'], true) ?? [];
    if (questions.length === 0) this.report(questionsPath, 'REQUIRED');
    questions.forEach((item, index) => {
      const questionPath = itemPath(questionsPath, index);
      const question = this.object(questionPath, item);
      if (!question) return;
      this.ref(childPath(questionPath, 'ref'), question['ref']);
      this.text(childPath(questionPath, 'text'), question['text'], {
        required: true,
        max: COURSE_IMPORT_TEXT_LIMITS.questionText,
      });
      this.options(childPath(questionPath, 'options'), question['options']);
    });
  }

  /**
   * Options of a multiple choice question: at least two, one of them correct, and no two with the
   * same text (compared trimmed and in lower case, as the theory engine does).
   */
  private options(path: string, value: unknown): void {
    const items = this.array(path, value, true) ?? [];
    let correct = 0;
    const firstIndexByText = new Map<string, number>();
    items.forEach((item, index) => {
      const optionPath = itemPath(path, index);
      const option = this.object(optionPath, item);
      if (!option) return;
      const textPath = childPath(optionPath, 'text');
      this.text(textPath, option['text'], {
        required: true,
        max: COURSE_IMPORT_TEXT_LIMITS.option,
      });
      const text = option['text'];
      if (typeof text === 'string' && text.trim() !== '') {
        const key = text.trim().toLowerCase();
        const first = firstIndexByText.get(key);
        if (first === undefined) firstIndexByText.set(key, index);
        else this.report(textPath, 'DUPLICATE_OPTION', { duplicateOf: first + 1 });
      }
      this.flag(childPath(optionPath, 'correct'), option['correct'], true);
      if (option['correct'] === true) correct += 1;
    });
    // A missing list was already reported as REQUIRED by `array`; a list that is there is counted.
    if (!Array.isArray(value)) return;
    if (items.length < MIN_OPTIONS) this.report(path, 'TOO_FEW_OPTIONS', { min: MIN_OPTIONS });
    else if (items.length > COURSE_IMPORT_LIMITS.maxOptions) {
      this.report(path, 'LIMIT_EXCEEDED', { max: COURSE_IMPORT_LIMITS.maxOptions });
    } else if (correct === 0) this.report(path, 'MISSING_CORRECT_OPTION');
  }

  private challenge(value: unknown, path: string): void {
    const challenge = this.object(path, value);
    if (!challenge) return;
    this.ref(childPath(path, 'ref'), challenge['ref']);
    this.enumValue(childPath(path, 'type'), challenge['type'], 'challengeType', true);
    // The title becomes the name of the challenge's Roadmap node, which needs the section minimum.
    this.text(childPath(path, 'title'), challenge['title'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.title,
      min: MIN_SECTION_NAME_LENGTH,
    });
    this.text(childPath(path, 'description'), challenge['description'], {
      max: COURSE_IMPORT_TEXT_LIMITS.description,
    });
    this.enumValue(childPath(path, 'difficulty'), challenge['difficulty'], 'difficulty', true);
    this.enumValue(childPath(path, 'livesPolicy'), challenge['livesPolicy'], 'livesPolicy', false);
    // The roadmap generates life recovery nodes itself and refuses to create one (tpi-roadmap#479).
    // Documents stored by imports started before are still resumed: the orchestrator leaves them out.
    if (challenge['livesPolicy'] === 'RECOVERY') {
      this.report(childPath(path, 'livesPolicy'), 'RECOVERY_SYSTEM_MANAGED');
    }
    this.number(childPath(path, 'retries'), challenge['retries'], {
      required: true,
      integer: true,
      min: 0,
    });
    this.number(childPath(path, 'approvalThreshold'), challenge['approvalThreshold'], {
      required: true,
      integer: true,
      min: 0,
      max: 100,
    });

    if (challenge['type'] === 'THEORETICAL') {
      this.theoretical(challenge, path);
    } else if (challenge['type'] === 'PRACTICAL') {
      this.practical(challenge, path);
    }
  }

  private theoretical(challenge: Obj, path: string): void {
    const questionsPath = childPath(path, 'questions');
    if (challenge['questions'] === undefined) {
      this.report(questionsPath, 'MISSING_QUESTIONS');
      return;
    }
    const questions = this.array(questionsPath, challenge['questions'], true) ?? [];
    if (questions.length === 0) this.report(questionsPath, 'MISSING_QUESTIONS');
    questions.forEach((item, index) => this.theoryQuestion(item, itemPath(questionsPath, index)));
  }

  private practical(challenge: Obj, path: string): void {
    const limits = COURSE_IMPORT_TEXT_LIMITS;
    this.text(childPath(path, 'statement'), challenge['statement'], {
      required: true,
      max: limits.statement,
    });
    this.enumValue(childPath(path, 'language'), challenge['language'], 'language', true);
    this.idList(
      childPath(path, 'technologies'),
      challenge['technologies'],
      COURSE_IMPORT_TECHNOLOGIES,
    );
    this.stackValue(childPath(path, 'stack'), challenge['stack']);
    this.nullableEnum(childPath(path, 'frontend'), challenge['frontend'], 'frontend');
    this.nullableEnum(childPath(path, 'persistence'), challenge['persistence'], 'persistence');
    if (challenge['practicalType'] !== undefined) {
      this.enumValue(
        childPath(path, 'practicalType'),
        challenge['practicalType'],
        'practicalType',
        false,
      );
    }
    this.setupConflicts(path, challenge);
    this.template(challenge, path);
  }

  /**
   * Optional files of a practical challenge: the base code, the visible tests and the hidden tests.
   * Only the setup the backend can build from them is accepted (Java, algorithms, no stack, no
   * frontend, no persistence); the file rules are checked only then.
   */
  private template(challenge: Obj, path: string): void {
    if (challenge['template'] === undefined) return;
    const templatePath = childPath(path, 'template');
    const template = this.object(templatePath, challenge['template']);
    if (!template) return;
    if (!isTemplateSetupSupported(challenge)) {
      this.report(templatePath, 'PRACTICAL_TEMPLATE_UNSUPPORTED_SETUP');
      return;
    }

    const files: { readonly file: Obj; readonly path: string; readonly group: TemplateGroup }[] =
      [];
    for (const group of TEMPLATE_GROUPS) {
      const groupPath = childPath(templatePath, group.key);
      const value = template[group.key];
      const items = this.array(groupPath, value, false) ?? [];
      // A list that is missing or empty: the hidden tests have their own code, the others REQUIRED.
      if (items.length === 0 && (value === undefined || Array.isArray(value))) {
        if (group.key === 'hiddenTests') {
          this.report(groupPath, 'PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED');
        } else if (group.min > 0) {
          this.report(groupPath, 'REQUIRED');
        }
      }
      if (items.length > group.max) {
        this.report(groupPath, 'PRACTICAL_TEMPLATE_TOO_MANY_FILES', {
          max: group.max,
          actual: items.length,
        });
      }
      items.forEach((item, index) => {
        const filePath = itemPath(groupPath, index);
        const file = this.object(filePath, item);
        if (file) files.push({ file, path: filePath, group });
      });
    }

    const seen = new Set<string>();
    let totalBytes = 0;
    for (const { file, path: filePath, group } of files) {
      const pathField = childPath(filePath, 'path');
      const contentField = childPath(filePath, 'content');
      const filePathValue = file['path'];
      let validPath: string | undefined;
      if (filePathValue === undefined) {
        this.report(pathField, 'REQUIRED');
      } else if (typeof filePathValue !== 'string') {
        this.report(pathField, 'INVALID_TYPE');
      } else if (!group.pattern.test(filePathValue) || filePathValue.includes('//')) {
        this.report(pathField, 'PRACTICAL_TEMPLATE_INVALID_PATH');
      } else {
        validPath = filePathValue;
        const key = filePathValue.toLowerCase();
        if (seen.has(key)) this.report(pathField, 'PRACTICAL_TEMPLATE_DUPLICATE_PATH');
        seen.add(key);
      }

      const content = file['content'];
      if (content === undefined) {
        this.report(contentField, 'REQUIRED');
      } else if (typeof content !== 'string') {
        this.report(contentField, 'INVALID_TYPE');
      } else {
        const bytes = new TextEncoder().encode(content).length;
        totalBytes += bytes;
        if (bytes > TEMPLATE_LIMITS.maxFileBytes) {
          // Too large is the violation of this file: its content is not checked any further.
          this.report(contentField, 'PRACTICAL_TEMPLATE_FILE_TOO_LARGE', {
            max: TEMPLATE_LIMITS.maxFileBytes,
            actual: bytes,
          });
        } else if (content.trim() === '' || content.includes('\u0000')) {
          this.report(contentField, 'PRACTICAL_TEMPLATE_INVALID_CONTENT');
        } else if (validPath !== undefined) {
          this.javaFile(content, validPath, group, contentField);
        }
      }
    }
    if (totalBytes > TEMPLATE_LIMITS.maxTotalBytes) {
      this.report(templatePath, 'PRACTICAL_TEMPLATE_TOO_LARGE', {
        max: TEMPLATE_LIMITS.maxTotalBytes,
        actual: totalBytes,
      });
    }
  }

  /**
   * A Java file of a template declares the package of its folder. A test has a test annotation, and
   * a hidden test declares a type with the name of its file. Comments do not count for any of them.
   */
  private javaFile(content: string, filePath: string, group: TemplateGroup, field: string): void {
    const code = stripJavaComments(content);
    const expectedPackage = filePath
      .slice(group.root.length, filePath.lastIndexOf('/'))
      .replace(/\//g, '.');
    let valid = PACKAGE_DECLARATION.exec(code)?.[1] === expectedPackage;
    if (group.key !== 'starterFiles' && !TEST_ANNOTATION.test(code)) valid = false;
    if (group.key === 'hiddenTests') {
      const name = filePath.slice(filePath.lastIndexOf('/') + 1, -'.java'.length);
      if (!new RegExp(`\\b(class|record|interface|enum)\\s+${name}\\b`).test(code)) {
        valid = false;
      }
    }
    if (!valid) this.report(field, 'PRACTICAL_TEMPLATE_INVALID_CONTENT');
  }

  /** Array of catalog ids: each item must be one of the allowed ids. */
  private idList(path: string, value: unknown, allowed: readonly string[]): void {
    const items = this.array(path, value, true) ?? [];
    items.forEach((item, index) => {
      const itemPathValue = itemPath(path, index);
      if (typeof item !== 'string') this.report(itemPathValue, 'INVALID_TYPE');
      else if (!allowed.includes(item)) this.report(itemPathValue, 'INVALID_ENUM', { value: item });
    });
  }

  /** Optional stack id of the catalog. */
  private stackValue(path: string, value: unknown): void {
    if (value === undefined) return;
    if (typeof value !== 'string') {
      this.report(path, 'INVALID_TYPE');
      return;
    }
    if (!COURSE_IMPORT_STACKS.includes(value)) this.report(path, 'INVALID_ENUM', { value });
  }

  /** Optional enum that may also be null, which means none. */
  private nullableEnum(path: string, value: unknown, name: CourseImportEnumName): void {
    if (value === null) return;
    this.enumValue(path, value, name, false);
  }

  /**
   * Pairings the catalog refuses: a frontend only with JAVA or CSHARP; a Spring Boot stack with
   * JAVA and the java technology; an ASP.NET Core stack with CSHARP and the csharp technology; H2
   * persistence only with the spring-boot-jpa-h2 stack. Values that are not valid are reported as
   * INVALID_ENUM, not here.
   */
  private setupConflicts(path: string, challenge: Obj): void {
    const language = challenge['language'];
    const stack = challenge['stack'];
    const frontend = challenge['frontend'];
    const persistence = challenge['persistence'];
    const technologies = Array.isArray(challenge['technologies']) ? challenge['technologies'] : [];
    const conflict = (field: string): void =>
      this.report(childPath(path, field), 'INCOMPATIBLE_PRACTICAL_SETUP', { field });

    if (
      typeof frontend === 'string' &&
      COURSE_IMPORT_ENUM_VALUES.frontend.includes(frontend) &&
      frontend !== 'NONE' &&
      typeof language === 'string' &&
      COURSE_IMPORT_ENUM_VALUES.language.includes(language) &&
      !FRONTEND_LANGUAGES.includes(language)
    ) {
      conflict('frontend');
    }
    if (typeof stack === 'string' && COURSE_IMPORT_STACKS.includes(stack)) {
      const family = stack.startsWith('spring-boot')
        ? { language: 'JAVA', technology: 'java' }
        : { language: 'CSHARP', technology: 'csharp' };
      if (typeof language === 'string' && language !== family.language) conflict('language');
      if (!technologies.includes(family.technology)) conflict('technologies');
    }
    if (persistence === 'H2' && stack !== 'spring-boot-jpa-h2') conflict('persistence');
  }

  private theoryQuestion(value: unknown, path: string): void {
    const question = this.object(path, value);
    if (!question) return;
    this.ref(childPath(path, 'ref'), question['ref']);
    this.enumValue(childPath(path, 'type'), question['type'], 'questionType', true);
    this.text(childPath(path, 'statement'), question['statement'], {
      required: true,
      max: COURSE_IMPORT_TEXT_LIMITS.questionText,
    });

    switch (question['type']) {
      case 'MULTIPLE_CHOICE':
        this.options(childPath(path, 'options'), question['options']);
        break;
      case 'TRUE_FALSE':
        this.flag(childPath(path, 'answer'), question['answer'], true);
        break;
      case 'SHORT_ANSWER':
        this.text(childPath(path, 'answer'), question['answer'], {
          required: true,
          max: COURSE_IMPORT_TEXT_LIMITS.shortAnswer,
        });
        break;
      case 'NUMERIC':
        this.number(childPath(path, 'answer'), question['answer'], { required: true });
        this.number(childPath(path, 'tolerance'), question['tolerance'], { min: 0 });
        break;
      case 'OPEN_ANSWER':
        this.text(childPath(path, 'rubric'), question['rubric'], {
          max: COURSE_IMPORT_TEXT_LIMITS.longDescription,
        });
        break;
      default:
        break;
    }
  }
}
