import {
  AnswerKeyDraft,
  BlankDraft,
  CodeSpan,
  InlineScoringMode,
  blankIdsOf,
  blankMarker,
  isMarkableSpan,
  markerSpan,
  nextBlankId,
  trimSpan,
} from './inline-answer-key';
import { InlineBlankKind, LineRange, linesOf } from './inline-attempt.models';
import { ChallengeType } from './practical-challenges.models';

/**
 * Pure rules of the inline challenge workbench (bug hunting and code completion), shared by the
 * professor setup and the student attempt: line marks kept as blocks of consecutive lines, the
 * rows of the code with their blanks and the edits of the answer key.
 */

/** A blank marker of the authoring source; the group is the blank id. */
const MARKER = /\/\*@blank id=([A-Za-z0-9_-]+)@\*\//g;

/** A blank placeholder of the code the student reads; the group is the blank number. */
const PLACEHOLDER = /\[\[(\d+)\]\]/g;

/**
 * Lines held by a list of ranges.
 * @param ranges the ranges
 * @returns the lines, ascending and without repeats
 */
export const linesInRanges = (ranges: readonly LineRange[]): number[] => {
  const lines = new Set<number>();
  for (const range of ranges) {
    for (let line = range.from; line <= range.to; line++) {
      lines.add(line);
    }
  }
  return [...lines].sort((first, second) => first - second);
};

/**
 * Groups lines into blocks of consecutive lines: the marks the professor and the student make are
 * a set of lines, and the backend compares them as ranges, so both sides send the same blocks.
 * @param lines the marked lines, in any order
 * @returns one range per block of consecutive lines, ascending
 */
export const blocksOfLines = (lines: Iterable<number>): LineRange[] => {
  const sorted = [...new Set(lines)]
    .filter(line => Number.isInteger(line) && line >= 1)
    .sort((first, second) => first - second);
  const blocks: LineRange[] = [];
  for (const line of sorted) {
    const last = blocks[blocks.length - 1];
    if (last && line === last.to + 1) {
      blocks[blocks.length - 1] = { from: last.from, to: line };
    } else {
      blocks.push({ from: line, to: line });
    }
  }
  return blocks;
};

/**
 * Rewrites ranges as blocks of consecutive lines, merging the ones that touch or overlap.
 * @param ranges the ranges
 * @returns the blocks
 */
export const normalizeBlocks = (ranges: readonly LineRange[]): LineRange[] =>
  blocksOfLines(linesInRanges(ranges));

/**
 * Tells whether a line is marked.
 * @param ranges the marked ranges
 * @param line the line
 * @returns true when a range holds it
 */
export const isLineMarked = (ranges: readonly LineRange[], line: number): boolean =>
  ranges.some(range => range.from <= line && line <= range.to);

/**
 * Marks a line, or unmarks it when it was marked.
 * @param ranges the marked ranges
 * @param line the line
 * @returns the new blocks
 */
export const toggleLine = (ranges: readonly LineRange[], line: number): LineRange[] => {
  const lines = new Set(linesInRanges(ranges));
  if (lines.has(line)) {
    lines.delete(line);
  } else {
    lines.add(line);
  }
  return blocksOfLines(lines);
};

/**
 * Marks every line between two lines, both included.
 * @param ranges the marked ranges
 * @param first one end of the span
 * @param last the other end
 * @returns the new blocks
 */
export const markLineSpan = (
  ranges: readonly LineRange[],
  first: number,
  last: number,
): LineRange[] => {
  const lines = linesInRanges(ranges);
  for (let line = Math.min(first, last); line <= Math.max(first, last); line++) {
    lines.push(line);
  }
  return blocksOfLines(lines);
};

/**
 * Unmarks every line between two lines, both included.
 * @param ranges the marked ranges
 * @param first one end of the span
 * @param last the other end
 * @returns the new blocks
 */
export const unmarkLineSpan = (
  ranges: readonly LineRange[],
  first: number,
  last: number,
): LineRange[] =>
  blocksOfLines(
    linesInRanges(ranges).filter(
      line => line < Math.min(first, last) || line > Math.max(first, last),
    ),
  );

/**
 * Tells whether every line between two lines is marked.
 * @param ranges the marked ranges
 * @param first one end of the span
 * @param last the other end
 * @returns true when no line of the span is left unmarked
 */
export const isSpanMarked = (
  ranges: readonly LineRange[],
  first: number,
  last: number,
): boolean => {
  for (let line = Math.min(first, last); line <= Math.max(first, last); line++) {
    if (!isLineMarked(ranges, line)) return false;
  }
  return true;
};

/**
 * What picking the first and the last line of a block does: marks every line between both, or
 * unmarks them when all of them were already marked.
 * @param ranges the marked ranges
 * @param first one end of the span
 * @param last the other end
 * @returns the new blocks
 */
export const toggleLineSpan = (
  ranges: readonly LineRange[],
  first: number,
  last: number,
): LineRange[] =>
  isSpanMarked(ranges, first, last)
    ? unmarkLineSpan(ranges, first, last)
    : markLineSpan(ranges, first, last);

/** A piece of a line of the authoring source: code, or the marker of a blank. */
export interface CodePiece {
  readonly text: string;
  /** Offset of the piece in the whole source. */
  readonly start: number;
  /** Id of the blank, when the piece is its marker. */
  readonly blankId?: string;
}

/** A line of the authoring source, split at its blank markers. */
export interface CodeRow {
  /** 1-based line number. */
  readonly number: number;
  /** Offset of the line in the whole source. */
  readonly start: number;
  readonly pieces: readonly CodePiece[];
}

/**
 * Splits the authoring source into its lines and each line at its blank markers, keeping the
 * offsets of the source so a selection of the code maps back to it. A trailing line break does not
 * open a new line, as the backend counts them.
 * @param source the code, with blank markers
 * @returns its rows
 */
export const authoringRows = (source: string): CodeRow[] => {
  const raw = source.split('\n');
  if (raw.length > 1 && raw[raw.length - 1] === '') {
    raw.pop();
  }
  const rows: CodeRow[] = [];
  let offset = 0;
  raw.forEach((line, index) => {
    const text = line.endsWith('\r') ? line.slice(0, -1) : line;
    const pieces: CodePiece[] = [];
    let last = 0;
    for (const match of text.matchAll(MARKER)) {
      if (match.index > last) {
        pieces.push({ text: text.slice(last, match.index), start: offset + last });
      }
      pieces.push({ text: match[0], start: offset + match.index, blankId: match[1] });
      last = match.index + match[0].length;
    }
    if (last < text.length || pieces.length === 0) {
      pieces.push({ text: text.slice(last), start: offset + last });
    }
    rows.push({ number: index + 1, start: offset, pieces });
    offset += line.length + 1;
  });
  return rows;
};

/** A piece of a line of the code the student reads: code, or the place of a blank. */
export interface AnswerPiece {
  readonly text: string;
  /** Number of the blank, when the piece is its placeholder. */
  readonly blankNumber?: number;
}

/** A line of the code the student reads, split at its blank placeholders. */
export interface AnswerRow {
  readonly number: number;
  readonly pieces: readonly AnswerPiece[];
}

/**
 * Splits the code the student reads into its lines and each line at its `[[n]]` placeholders.
 * @param source the code, as the backend renders it
 * @returns its rows
 */
export const answerRows = (source: string): AnswerRow[] =>
  linesOf(source).map((text, index) => {
    const pieces: AnswerPiece[] = [];
    let last = 0;
    for (const match of text.matchAll(PLACEHOLDER)) {
      if (match.index > last) {
        pieces.push({ text: text.slice(last, match.index) });
      }
      pieces.push({ text: match[0], blankNumber: Number(match[1]) });
      last = match.index + match[0].length;
    }
    if (last < text.length || pieces.length === 0) {
      pieces.push({ text: text.slice(last) });
    }
    return { number: index + 1, pieces };
  });

/**
 * Line of the source an offset falls on.
 * @param source the code
 * @param offset the offset
 * @returns the 1-based line
 */
export const lineOfOffset = (source: string, offset: number): number =>
  source.slice(0, Math.max(0, offset)).split('\n').length;

/**
 * Line where the marker of a blank sits.
 * @param source the authoring source
 * @param blankId the blank
 * @returns the 1-based line, undefined when the marker is not in the source
 */
export const blankLine = (source: string, blankId: string): number | undefined => {
  const span = markerSpan(source, blankId);
  return span ? lineOfOffset(source, span.start) : undefined;
};

/**
 * Number each blank shows: its order of appearance in the source, as the backend numbers them.
 * @param source the authoring source
 * @returns the number of each blank, by id
 */
export const blankNumbers = (source: string): ReadonlyMap<string, number> =>
  new Map(blankIdsOf(source).map((id, index) => [id, index + 1]));

/** Keeps the texts of a list that are not empty, trimmed. */
const filled = (texts: readonly string[]): string[] =>
  texts.map(text => text.trim()).filter(text => text !== '');

/**
 * Cleans the alternatives of a blank: trimmed, without empty ones, repeats or the correct answer.
 * @param texts the alternatives as typed, one per line
 * @param correct the correct answer
 * @returns the alternatives to keep
 */
export const cleanAlternatives = (texts: readonly string[], correct: string): string[] => {
  const right = correct.trim();
  return [...new Set(filled(texts))].filter(text => text !== right);
};

/**
 * The alternatives of a blank, as the professor edits them: the wrong options when the student
 * picks, or the other accepted answers when the student writes.
 * @param blank the blank
 * @param mode how the student answers
 * @returns the alternatives
 */
export const blankAlternatives = (blank: BlankDraft, mode: InlineBlankKind): string[] =>
  mode === 'FREE_TEXT' ? filled(blank.accepted) : cleanAlternatives(blank.options, blank.correct);

/** Code and answer key, edited together because a blank lives in both. */
export interface KeyedSource {
  readonly source: string;
  readonly key: AnswerKeyDraft;
}

/** A blank just marked: the new code and key, and the id of the blank. */
export interface MarkedBlank extends KeyedSource {
  readonly blankId: string;
}

/**
 * Marks a fragment of the code as a blank: its text becomes the correct answer and its place in
 * the code takes the marker of the blank.
 * @param source the authoring source
 * @param key the answer key
 * @param span the selected fragment
 * @returns the new code, key and blank id, or undefined when the fragment cannot be a blank
 */
export const markBlank = (
  source: string,
  key: AnswerKeyDraft,
  span: CodeSpan,
): MarkedBlank | undefined => {
  if (!isMarkableSpan(source, span)) {
    return undefined;
  }
  const trimmed = trimSpan(source, span);
  const answer = source.slice(trimmed.start, trimmed.end);
  const blankId = nextBlankId(source, key);
  return {
    blankId,
    source: source.slice(0, trimmed.start) + blankMarker(blankId) + source.slice(trimmed.end),
    key: {
      ...key,
      blanks: [...key.blanks, { id: blankId, options: [answer], correct: answer, accepted: [] }],
    },
  };
};

/**
 * Removes a blank: its correct answer goes back to the code, in the place of its marker.
 * @param source the authoring source
 * @param key the answer key
 * @param blankId the blank
 * @returns the new code and key
 */
export const removeBlank = (source: string, key: AnswerKeyDraft, blankId: string): KeyedSource => {
  const blank = key.blanks.find(candidate => candidate.id === blankId);
  const correct = blank?.correct.trim() ?? '';
  const restored = correct !== '' ? correct : (filled(blank?.options ?? [])[0] ?? '');
  const span = markerSpan(source, blankId);
  return {
    source: span ? source.slice(0, span.start) + restored + source.slice(span.end) : source,
    key: { ...key, blanks: key.blanks.filter(candidate => candidate.id !== blankId) },
  };
};

/** What the professor sets in the configuration of a blank. */
export interface BlankSettings {
  readonly correct: string;
  /** Wrong options, or other accepted answers when the student writes. */
  readonly alternatives: readonly string[];
}

/**
 * Applies the configuration of a blank. With options the correct answer goes first, followed by
 * the wrong ones; written, the accepted answers are kept apart. The other list of the blank is
 * kept, so switching how the student answers loses nothing.
 * @param key the answer key
 * @param blankId the blank
 * @param settings the correct answer and its alternatives
 * @returns the new key
 */
export const configureBlank = (
  key: AnswerKeyDraft,
  blankId: string,
  settings: BlankSettings,
): AnswerKeyDraft => {
  const correct = settings.correct.trim();
  const alternatives = cleanAlternatives(settings.alternatives, correct);
  return {
    ...key,
    blanks: key.blanks.map(blank => {
      if (blank.id !== blankId) {
        return blank;
      }
      return key.answerMode === 'FREE_TEXT'
        ? { ...blank, correct, accepted: alternatives }
        : { ...blank, correct, options: [correct, ...alternatives] };
    }),
  };
};

/**
 * Changes how the student answers every blank. With options the correct answer must be one of
 * them, so it is added when missing.
 * @param key the answer key
 * @param mode how the student answers
 * @returns the new key
 */
export const withAnswerMode = (key: AnswerKeyDraft, mode: InlineBlankKind): AnswerKeyDraft => ({
  ...key,
  answerMode: mode,
  blanks:
    mode === 'FREE_TEXT'
      ? key.blanks
      : key.blanks.map(blank => {
          const correct = blank.correct.trim();
          return correct && !filled(blank.options).includes(correct)
            ? { ...blank, correct, options: [correct, ...blank.options] }
            : blank;
        }),
});

/**
 * Sets how the blanks add up.
 * @param key the answer key
 * @param mode the scoring mode
 * @returns the new key
 */
export const withScoringMode = (key: AnswerKeyDraft, mode: InlineScoringMode): AnswerKeyDraft => ({
  ...key,
  scoringMode: mode,
});

/**
 * Replaces the bugs of the key with blocks of lines, numbered in order.
 * @param key the answer key
 * @param ranges the marked lines, as ranges
 * @returns the new key
 */
export const withBugBlocks = (
  key: AnswerKeyDraft,
  ranges: readonly LineRange[],
): AnswerKeyDraft => ({
  ...key,
  bugs: normalizeBlocks(ranges).map((lines, index) => ({ id: `bug-${index + 1}`, lines })),
});

/** Something that keeps the configuration of an inline challenge from being saved. */
export type AuthoringIssue =
  | { readonly kind: 'statement' }
  | { readonly kind: 'code' }
  | { readonly kind: 'noBugs' }
  | { readonly kind: 'bugOutside' }
  | { readonly kind: 'bugOverlap' }
  | { readonly kind: 'noBlanks' }
  | { readonly kind: 'duplicateBlank' }
  | { readonly kind: 'blankAnswer'; readonly blankId: string; readonly number: number }
  | { readonly kind: 'blankOptions'; readonly blankId: string; readonly number: number };

/**
 * Lists what keeps the configuration from being saved, each problem on its own so the screen can
 * take the professor to it: the statement, the code, the bugs, or one blank.
 * @param statement the statement
 * @param source the authoring source
 * @param key the answer key
 * @returns the problems, empty when everything is ready
 */
export const authoringIssues = (
  statement: string,
  source: string,
  key: AnswerKeyDraft,
): AuthoringIssue[] => {
  const issues: AuthoringIssue[] = [];
  if (statement.trim() === '') {
    issues.push({ kind: 'statement' });
  }
  if (source.trim() === '') {
    issues.push({ kind: 'code' });
  }
  if (key.type === ChallengeType.BugHunting) {
    const lineCount = linesOf(source).length;
    if (key.bugs.length === 0) {
      issues.push({ kind: 'noBugs' });
    }
    if (
      key.bugs.some(
        bug => bug.lines.from < 1 || bug.lines.to < bug.lines.from || bug.lines.to > lineCount,
      )
    ) {
      issues.push({ kind: 'bugOutside' });
    }
    if (
      key.bugs.some((bug, index) =>
        key.bugs
          .slice(index + 1)
          .some(other => bug.lines.from <= other.lines.to && other.lines.from <= bug.lines.to),
      )
    ) {
      issues.push({ kind: 'bugOverlap' });
    }
    return issues;
  }
  const markers = [...source.matchAll(MARKER)].map(match => match[1]);
  if (new Set(markers).size !== markers.length) {
    issues.push({ kind: 'duplicateBlank' });
  }
  if (key.blanks.length === 0) {
    issues.push({ kind: 'noBlanks' });
  }
  const numbers = blankNumbers(source);
  for (const blank of key.blanks) {
    const number = numbers.get(blank.id) ?? 0;
    if (blank.correct.trim() === '') {
      issues.push({ kind: 'blankAnswer', blankId: blank.id, number });
    } else if (key.answerMode === 'OPTIONS' && blankAlternatives(blank, 'OPTIONS').length === 0) {
      issues.push({ kind: 'blankOptions', blankId: blank.id, number });
    }
  }
  return issues;
};

/**
 * Guesses the language of the code the student reads, only to color its keywords: the attempt
 * does not say it. Anything unknown stays plain text.
 * @param source the code
 * @returns a language id of the highlighter
 */
export const guessCodeLanguage = (source: string): string => {
  if (
    /^\s*package\s+[\w.]+;/m.test(source) ||
    /\bpublic\s+(static\s+)?(class|void|int)\b/.test(source)
  ) {
    return 'java';
  }
  if (/\busing\s+System\b|\bnamespace\s+\w+|\bConsole\.Write/.test(source)) {
    return 'csharp';
  }
  if (/^\s*(SELECT|INSERT|UPDATE|DELETE|CREATE|WITH)\b/im.test(source)) {
    return 'sql';
  }
  if (/\b(function|const|let)\b|=>|console\.log/.test(source)) {
    return 'javascript';
  }
  return 'plaintext';
};
