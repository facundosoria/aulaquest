import { ChallengeType } from './practical-challenges.models';
import { SqlItemFeedback, SqlItemFeedbackWire, toSqlItemFeedback } from './sql-attempt.models';

/**
 * Models of the inline attempts (el equipo del módulo): bug hunting and code completion, solved
 * in the browser. The service sends and reads these endpoints without the
 * case-converter interceptor, because the answer of a code completion is keyed
 * by blank ids the professor wrote (they are data, not field names). The wire
 * shapes are therefore spelled in snake_case here and mapped explicitly.
 */

/** Inclusive, 1-based range of lines of the code. */
export interface LineRange {
  readonly from: number;
  readonly to: number;
}

/** Answer of an inline attempt. */
export interface InlineAnswer {
  /** Ranges the student marked as bugs (bug hunting). */
  readonly bugRanges: readonly LineRange[];
  /** Option picked for each blank, by blank id (code completion). */
  readonly blanks: Readonly<Record<string, string>>;
  /** Script of an SQL attempt; absent in the other types. */
  readonly sql?: string | null;
}

/** How the student answers a blank: picking an option or writing it. */
export type InlineBlankKind = 'OPTIONS' | 'FREE_TEXT';

/** Longest written answer a blank accepts, as the backend checks it. */
export const MAX_WRITTEN_ANSWER = 500;

/** A blank as the student sees it, without its correct answer. */
export interface InlineBlank {
  readonly blankId: string;
  /** Number shown in the code placeholder, from 1. */
  readonly number: number;
  readonly kind: InlineBlankKind;
  /** Options to pick from; empty for a written answer. */
  readonly options: readonly string[];
}

/** What the student needs to solve an inline attempt. */
export interface InlineAttemptView {
  readonly attemptId: string;
  readonly challengeId: string;
  readonly challengeType: ChallengeType;
  readonly title: string;
  readonly statement: string;
  /** Code, with `[[n]]` placeholders for the blanks. */
  readonly source: string;
  readonly lineCount: number;
  readonly blanks: readonly InlineBlank[];
  readonly answer: InlineAnswer;
  readonly revision: number;
  readonly savedAt: string | null;
  readonly status: 'IN_PROGRESS' | 'SUBMITTED';
  readonly deadline: string | null;
  readonly submittedAt: string | null;
}

/** Verdict of one graded item: `bugs`, or a blank id. */
export interface InlineItemResult {
  readonly itemId: string;
  readonly correct: boolean;
  /** Verdict and detail of a dataset; only SQL attempts carry it. */
  readonly feedback?: SqlItemFeedback;
}

/** Grade of an inline attempt. */
export interface InlineResult {
  readonly attemptId: string;
  readonly status: 'IN_PROGRESS' | 'GRADED';
  readonly quality: number | null;
  readonly submittedAt: string | null;
  readonly items: readonly InlineItemResult[];
}

/** Outcome of an autosave. */
export interface InlineAnswerSaved {
  readonly revision: number;
  readonly savedAt: string;
}

/** Wire form of {@link InlineAnswer}. */
export interface InlineAnswerWire {
  readonly bug_ranges?: readonly LineRange[] | null;
  readonly blanks?: Readonly<Record<string, string>> | null;
  readonly sql?: string | null;
}

/** Wire form of {@link InlineAttemptView}. */
export interface InlineAttemptViewWire {
  readonly attempt_id: string;
  readonly challenge_id: string;
  readonly challenge_type: ChallengeType;
  readonly title: string;
  readonly statement: string;
  readonly source: string;
  readonly line_count: number;
  readonly blanks?: readonly {
    blank_id: string;
    number: number;
    kind?: string;
    options: readonly string[];
  }[];
  readonly answer?: InlineAnswerWire | null;
  readonly revision: number;
  readonly saved_at?: string | null;
  readonly status: 'IN_PROGRESS' | 'SUBMITTED';
  readonly deadline?: string | null;
  readonly submitted_at?: string | null;
}

/** Wire form of {@link InlineResult}. */
export interface InlineResultWire {
  readonly attempt_id: string;
  readonly status: 'IN_PROGRESS' | 'GRADED';
  readonly quality?: number | null;
  readonly submitted_at?: string | null;
  readonly items?: readonly {
    item_id: string;
    correct: boolean;
    feedback?: SqlItemFeedbackWire | null;
  }[];
}

/** Wire form of {@link InlineAnswerSaved}. */
export interface InlineAnswerSavedWire {
  readonly revision: number;
  readonly saved_at: string;
}

/** How the items of an inline attempt add up to its grade. */
export type InlineScoringMode = 'ALL_OR_NOTHING' | 'PROPORTIONAL';

/** A range the student marked as a bug, judged against the answer key. */
export interface InlineReviewRange extends LineRange {
  /** Whether the range is exactly one of the bugs of the key. */
  readonly correct: boolean;
}

/** A bug of the answer key, as the teacher declared it. */
export interface InlineReviewBug {
  readonly id: string;
  readonly lines: LineRange;
  readonly description: string | null;
}

/** A blank with the answer of the student next to the expected one. */
export interface InlineReviewBlank {
  readonly blankId: string;
  /** Number shown in the code placeholder, from 1. */
  readonly number: number;
  readonly kind: InlineBlankKind;
  /** What the student answered; null when the blank was left empty. */
  readonly answer: string | null;
  readonly correct: boolean;
  /** The right answer: an option, or the expected text. */
  readonly expected: string;
  /** Other texts accepted for a written answer. */
  readonly accepted: readonly string[];
}

/**
 * Teacher review of an inline attempt: the answer of the student next to the answer key. Only a
 * teacher of the cohort reads it, since it carries the key.
 */
export interface InlineReview {
  readonly attemptId: string;
  readonly challengeType: ChallengeType;
  /** How the items add up to the grade; bug hunting is always all or nothing. */
  readonly scoringMode: InlineScoringMode;
  /** Code, with `[[n]]` placeholders for the blanks. */
  readonly source: string;
  readonly markedRanges: readonly InlineReviewRange[];
  readonly bugs: readonly InlineReviewBug[];
  readonly blanks: readonly InlineReviewBlank[];
}

/** Wire form of {@link InlineReview}. */
export interface InlineReviewWire {
  readonly attempt_id: string;
  readonly challenge_type: ChallengeType;
  readonly scoring_mode?: string | null;
  readonly source: string;
  readonly marked_ranges?: readonly InlineReviewRange[] | null;
  readonly bugs?: readonly {
    id: string;
    lines: LineRange;
    description?: string | null;
  }[];
  readonly blanks?: readonly {
    blank_id: string;
    number: number;
    kind?: string;
    answer?: string | null;
    correct: boolean;
    expected: string;
    accepted?: readonly string[] | null;
  }[];
}

/** Item id of the verdict that covers every bug range. */
export const BUGS_ITEM = 'bugs';

/** An answer nobody saved yet. */
export const EMPTY_ANSWER: InlineAnswer = { bugRanges: [], blanks: {} };

/**
 * Maps the wire answer.
 * @param wire answer as it travels
 * @returns the answer
 */
export const toInlineAnswer = (wire: InlineAnswerWire | null | undefined): InlineAnswer => ({
  bugRanges: [...(wire?.bug_ranges ?? [])],
  blanks: { ...(wire?.blanks ?? {}) },
  ...(wire?.sql != null ? { sql: wire.sql } : {}),
});

/**
 * Maps an answer to its wire form. The answer of an SQL attempt is its script
 * alone: the ranges and the blanks do not apply to it.
 * @param answer the answer
 * @returns the answer as it travels
 */
export const toInlineAnswerWire = (answer: InlineAnswer): InlineAnswerWire =>
  answer.sql != null
    ? { sql: answer.sql }
    : {
        bug_ranges: answer.bugRanges,
        blanks: answer.blanks,
      };

/**
 * Maps the wire view.
 * @param wire view as it travels
 * @returns the view
 */
export const toInlineAttemptView = (wire: InlineAttemptViewWire): InlineAttemptView => ({
  attemptId: wire.attempt_id,
  challengeId: wire.challenge_id,
  challengeType: wire.challenge_type,
  title: wire.title,
  statement: wire.statement,
  source: wire.source,
  lineCount: wire.line_count,
  blanks: (wire.blanks ?? []).map(blank => ({
    blankId: blank.blank_id,
    number: blank.number,
    kind: blank.kind === 'FREE_TEXT' ? 'FREE_TEXT' : 'OPTIONS',
    options: [...blank.options],
  })),
  answer: toInlineAnswer(wire.answer),
  revision: wire.revision,
  savedAt: wire.saved_at ?? null,
  status: wire.status,
  deadline: wire.deadline ?? null,
  submittedAt: wire.submitted_at ?? null,
});

/**
 * Maps the wire result.
 * @param wire result as it travels
 * @returns the result
 */
export const toInlineResult = (wire: InlineResultWire): InlineResult => ({
  attemptId: wire.attempt_id,
  status: wire.status,
  quality: wire.quality ?? null,
  submittedAt: wire.submitted_at ?? null,
  items: (wire.items ?? []).map(item => ({
    itemId: item.item_id,
    correct: item.correct,
    ...(item.feedback ? { feedback: toSqlItemFeedback(item.feedback) } : {}),
  })),
});

/**
 * Maps the teacher review of an inline attempt from the wire.
 * @param wire the review as the backend sends it
 * @returns the review
 */
export const toInlineReview = (wire: InlineReviewWire): InlineReview => ({
  attemptId: wire.attempt_id,
  challengeType: wire.challenge_type,
  // Anything but an explicit PROPORTIONAL is all or nothing, as the key's default is.
  scoringMode: wire.scoring_mode === 'PROPORTIONAL' ? 'PROPORTIONAL' : 'ALL_OR_NOTHING',
  source: wire.source,
  markedRanges: (wire.marked_ranges ?? []).map(range => ({
    from: range.from,
    to: range.to,
    correct: range.correct,
  })),
  bugs: (wire.bugs ?? []).map(bug => ({
    id: bug.id,
    lines: { from: bug.lines.from, to: bug.lines.to },
    description: bug.description?.trim() ? bug.description.trim() : null,
  })),
  blanks: (wire.blanks ?? []).map(blank => ({
    blankId: blank.blank_id,
    number: blank.number,
    kind: blank.kind === 'FREE_TEXT' ? 'FREE_TEXT' : 'OPTIONS',
    answer: blank.answer?.trim() ? blank.answer : null,
    correct: blank.correct,
    expected: blank.expected,
    accepted: [...(blank.accepted ?? [])],
  })),
});

/**
 * Tells whether a challenge type is solved in the browser.
 * @param type challenge type
 * @returns true for bug hunting and code completion
 */
export const isInlineType = (type: ChallengeType | string | null | undefined): boolean =>
  type === ChallengeType.BugHunting || type === ChallengeType.CodeCompletion;

/**
 * Tells whether a challenge type is authored with an answer key instead of a project: the inline
 * types and the SQL query, whose key (not a test suite) is what grades the attempt.
 * @param type challenge type
 * @returns true when the setup page edits the key and the project editor stays out
 */
export const isKeyAuthoredType = (type: ChallengeType | string | null | undefined): boolean =>
  isInlineType(type) || type === ChallengeType.SqlQuery;

/**
 * Splits code into its lines, ignoring a trailing line break.
 * @param source the code
 * @returns its lines
 */
export const linesOf = (source: string): string[] => {
  const lines = source.replace(/\r\n/g, '\n').split('\n');
  return lines.length > 1 && lines[lines.length - 1] === '' ? lines.slice(0, -1) : lines;
};

/**
 * Readable label of a range.
 * @param range the range
 * @returns `5` or `5–7`
 */
export const rangeLabel = (range: LineRange): string =>
  range.from === range.to ? `${range.from}` : `${range.from}–${range.to}`;

/**
 * Adds a range to a list, replacing any range it overlaps and keeping the list
 * sorted, so the same line is never marked twice.
 * @param ranges current ranges
 * @param added range to add
 * @returns the new ranges
 */
export const addRange = (ranges: readonly LineRange[], added: LineRange): LineRange[] =>
  [...ranges.filter(range => range.to < added.from || range.from > added.to), added].sort(
    (first, second) => first.from - second.from,
  );
