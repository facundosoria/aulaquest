import { ChallengeType } from './practical-challenges.models';
import { InlineBlankKind, LineRange, linesOf } from './inline-attempt.models';

/**
 * Authoring model of the answer key of an inline challenge (bug hunting and
 * code completion). The key lives in the hidden `tests` branch of the template
 * repository at {@link ANSWER_KEY_PATH}. The editor writes it as JSON, which is
 * also valid YAML, so the backend reads it as is and no YAML library is needed
 * here. A key written by hand in plain YAML is not editable in the form: the
 * page keeps it untouched and tells the professor to edit it in the repository.
 */

/** Repository path of the answer key, on the hidden branch. */
export const ANSWER_KEY_PATH = 'tests/answer-key.yml';

/**
 * Repository path of the Java code shown to the student. Other languages use the main source of
 * their layout, which the authoring page passes to {@link toAnswerKeyFile}.
 */
export const INLINE_SOURCE_PATH = 'src/main/java/ar/edu/utn/Main.java';

/** Repository path of the README the template requires. */
export const INLINE_README_PATH = 'README.md';

/** How the blanks of a code completion add up. */
export type InlineScoringMode = 'ALL_OR_NOTHING' | 'PROPORTIONAL';

/**
 * A bug the professor marks. It carries no description: the backend never shows one to the
 * student, so the editor does not ask for it.
 */
export interface BugDraft {
  readonly id: string;
  readonly lines: LineRange;
}

/** A blank: options to pick from, or the expected text and its alternatives. */
export interface BlankDraft {
  readonly id: string;
  readonly options: readonly string[];
  /** The right answer: one of the options, or the expected text. */
  readonly correct: string;
  /** Other texts accepted for a written answer. */
  readonly accepted: readonly string[];
}

/** The editable answer key. */
export interface AnswerKeyDraft {
  readonly type: ChallengeType;
  readonly scoringMode: InlineScoringMode;
  /** How the student answers every blank of the challenge. */
  readonly answerMode: InlineBlankKind;
  readonly bugs: readonly BugDraft[];
  readonly blanks: readonly BlankDraft[];
}

/** Matches a blank marker; the group is the blank id. */
const MARKER = /\/\*@blank id=([A-Za-z0-9_-]+)@\*\//g;

/** Matches a blank marker, to highlight the blanks in the code editor. */
export const BLANK_MARKER_PATTERN = /\/\*@blank id=[A-Za-z0-9_-]+@\*\//;

/** Prefix of the blank ids the editor generates. */
const GENERATED_ID_PREFIX = 'blank-';

/** A fragment of the code, as offsets of the text. */
export interface CodeSpan {
  readonly start: number;
  readonly end: number;
}

/**
 * Empty answer key of a type.
 * @param type the inline challenge type
 * @returns an answer key with no bugs nor blanks
 */
export const emptyAnswerKey = (type: ChallengeType): AnswerKeyDraft => ({
  type,
  scoringMode: 'ALL_OR_NOTHING',
  answerMode: 'OPTIONS',
  bugs: [],
  blanks: [],
});

/** Keeps the texts of a list that are not empty, trimmed. */
const filled = (texts: readonly string[]): string[] =>
  texts.map(text => text.trim()).filter(text => text !== '');

/**
 * Writes the answer key file.
 * @param key the answer key
 * @param source repository path of the code shown to the student
 * @returns the file content, JSON (valid YAML)
 */
export const toAnswerKeyFile = (key: AnswerKeyDraft, source = INLINE_SOURCE_PATH): string => {
  const base = { schema_version: 1, type: key.type, source };
  const body =
    key.type === ChallengeType.BugHunting
      ? {
          ...base,
          bugs: key.bugs.map(bug => ({
            id: bug.id,
            lines: { from: bug.lines.from, to: bug.lines.to },
          })),
        }
      : {
          ...base,
          scoring_mode: key.scoringMode,
          blanks: key.blanks.map(blank =>
            key.answerMode === 'FREE_TEXT'
              ? {
                  id: blank.id,
                  kind: 'FREE_TEXT',
                  correct: blank.correct.trim(),
                  accepted: filled(blank.accepted),
                }
              : {
                  id: blank.id,
                  kind: 'OPTIONS',
                  options: filled(blank.options),
                  correct: blank.correct.trim(),
                },
          ),
        };
  return `${JSON.stringify(body, null, 2)}\n`;
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const asText = (value: unknown): string =>
  typeof value === 'string'
    ? value
    : typeof value === 'number' || typeof value === 'boolean'
      ? String(value)
      : '';

/**
 * Reads an answer key file written by {@link toAnswerKeyFile} (or any JSON key).
 * @param content the file content
 * @param type the inline challenge type
 * @returns the answer key, or undefined when the file is not JSON
 */
export const fromAnswerKeyFile = (
  content: string,
  type: ChallengeType,
): AnswerKeyDraft | undefined => {
  let parsed: unknown;
  try {
    parsed = JSON.parse(content);
  } catch {
    return undefined;
  }
  if (!isRecord(parsed)) {
    return undefined;
  }
  const bugs = Array.isArray(parsed['bugs']) ? parsed['bugs'] : [];
  const blanks = Array.isArray(parsed['blanks']) ? parsed['blanks'] : [];
  const written = blanks.some(blank => isRecord(blank) && blank['kind'] === 'FREE_TEXT');
  return {
    type,
    scoringMode: parsed['scoring_mode'] === 'PROPORTIONAL' ? 'PROPORTIONAL' : 'ALL_OR_NOTHING',
    answerMode: written ? 'FREE_TEXT' : 'OPTIONS',
    bugs: bugs.filter(isRecord).map(bug => {
      const lines = isRecord(bug['lines']) ? bug['lines'] : {};
      return {
        id: asText(bug['id']),
        lines: { from: Number(lines['from']) || 1, to: Number(lines['to']) || 1 },
      };
    }),
    blanks: blanks.filter(isRecord).map(blank => ({
      id: asText(blank['id']),
      options: Array.isArray(blank['options']) ? blank['options'].map(asText) : [],
      correct: asText(blank['correct']),
      accepted: Array.isArray(blank['accepted']) ? blank['accepted'].map(asText) : [],
    })),
  };
};

/**
 * Lists the blank ids marked in a source, in order and without repeats.
 * @param source the code
 * @returns the blank ids
 */
export const blankIdsOf = (source: string): string[] => [
  ...new Set([...source.matchAll(MARKER)].map(match => match[1])),
];

/**
 * Builds the marker of a blank.
 * @param id the blank id
 * @returns the marker that stands for the blank in the code
 */
export const blankMarker = (id: string): string => `/*@blank id=${id}@*/`;

/**
 * Picks the id of a new blank: the first `blank-N` used neither by a marker of
 * the code nor by a blank of the key.
 * @param source the code
 * @param key the answer key
 * @returns the id for the new blank
 */
export const nextBlankId = (source: string, key: AnswerKeyDraft): string => {
  const used = new Set([...blankIdsOf(source), ...key.blanks.map(blank => blank.id)]);
  let number = 1;
  while (used.has(`${GENERATED_ID_PREFIX}${number}`)) {
    number++;
  }
  return `${GENERATED_ID_PREFIX}${number}`;
};

/**
 * Narrows a selection of the code to its text without the surrounding blanks,
 * so marking it keeps the spaces around the blank.
 * @param source the code
 * @param span the selected fragment
 * @returns the narrowed fragment, empty when it holds only whitespace
 */
export const trimSpan = (source: string, span: CodeSpan): CodeSpan => {
  let { start, end } = span;
  while (start < end && /\s/.test(source[start])) {
    start++;
  }
  while (end > start && /\s/.test(source[end - 1])) {
    end--;
  }
  return { start, end };
};

/**
 * Tells whether a selection of the code can become a blank: it has text, it
 * stays on one line (the student picks one option per blank) and it does not
 * touch a blank already marked.
 * @param source the code
 * @param span the selected fragment
 * @returns true when the fragment can be marked as a blank
 */
export const isMarkableSpan = (source: string, span: CodeSpan): boolean => {
  if (span.start < 0 || span.end > source.length) {
    return false;
  }
  const { start, end } = trimSpan(source, span);
  if (start >= end || source.slice(start, end).includes('\n')) {
    return false;
  }
  return ![...source.matchAll(MARKER)].some(
    match => start < match.index + match[0].length && match.index < end,
  );
};

/**
 * Finds where the marker of a blank sits in the code.
 * @param source the code
 * @param id the blank id
 * @returns the fragment the marker takes, undefined when it is not in the code
 */
export const markerSpan = (source: string, id: string): CodeSpan | undefined => {
  const start = source.indexOf(blankMarker(id));
  return start < 0 ? undefined : { start, end: start + blankMarker(id).length };
};

/**
 * Keeps the blanks of the key in line with the markers of the source: a new
 * marker gets an empty blank, a removed marker drops its blank.
 * @param key the answer key
 * @param source the code
 * @returns the key with one blank per marker, in the order of the source
 */
export const syncBlanksWithSource = (key: AnswerKeyDraft, source: string): AnswerKeyDraft => {
  const byId = new Map(key.blanks.map(blank => [blank.id, blank]));
  return {
    ...key,
    blanks: blankIdsOf(source).map(
      id => byId.get(id) ?? { id, options: ['', ''], correct: '', accepted: [] },
    ),
  };
};

/**
 * Lists what keeps an answer key from being saved, so the form can say it
 * before the backend does.
 * @param key the answer key
 * @param source the code whose markers and bug ranges must be valid
 * @returns translation keys of the problems, empty when the key is valid
 */
export const answerKeyProblems = (key: AnswerKeyDraft, source: string): string[] => {
  const problems: string[] = [];
  if (key.type === ChallengeType.BugHunting) {
    const lineCount = linesOf(source).length;
    if (key.bugs.length === 0) {
      problems.push('inlineAuthoring.problems.noBugs');
    }
    if (
      key.bugs.some(
        bug => bug.lines.from < 1 || bug.lines.to < bug.lines.from || bug.lines.to > lineCount,
      )
    ) {
      problems.push('inlineAuthoring.problems.bugOutside');
    }
    if (
      key.bugs.some((bug, index) =>
        key.bugs
          .slice(index + 1)
          .some(other => bug.lines.from <= other.lines.to && other.lines.from <= bug.lines.to),
      )
    ) {
      problems.push('inlineAuthoring.problems.bugOverlap');
    }
    return problems;
  }
  const markerIds = [...source.matchAll(MARKER)].map(match => match[1]);
  if (new Set(markerIds).size !== markerIds.length) {
    problems.push('inlineAuthoring.problems.duplicateBlank');
  }
  if (key.blanks.length === 0) {
    problems.push('inlineAuthoring.problems.noBlanks');
  }
  if (key.answerMode === 'FREE_TEXT') {
    if (key.blanks.some(blank => blank.correct.trim() === '')) {
      problems.push('inlineAuthoring.problems.blankAnswer');
    }
    return problems;
  }
  if (
    key.blanks.some(blank => {
      const options = blank.options.map(option => option.trim()).filter(option => option !== '');
      return (
        options.length < 2 ||
        new Set(options).size !== options.length ||
        !options.includes(blank.correct.trim())
      );
    })
  ) {
    problems.push('inlineAuthoring.problems.blankOptions');
  }
  return problems;
};
