import { compareText } from '../../../core/format';
import { foldText } from '../../../core/utils/fold-text';
/** Most people one message may mention (HU3/16). */
export const MAX_MENTIONS = 10;

/** Most suggestions the composer lists at once. */
export const MAX_MENTION_SUGGESTIONS = 6;

/** What may follow a mention: the end, a space or punctuation. */
const MENTION_END = '$|[\\s.,;:!?)]';

/** A member of the channel that can be mentioned. */
export interface MentionCandidate {
  readonly userId: string;
  readonly name: string;
  readonly role: string;
}

/** The `@word` being typed: where the `@` is and what follows it up to the caret. */
export interface MentionQuery {
  readonly start: number;
  readonly query: string;
}

/** Text after a suggestion was picked, with the caret placed after the inserted name. */
export interface MentionInsertion {
  readonly text: string;
  readonly caret: number;
}

/**
 * The mention being typed at the caret, or `null`. The `@` has to start the text or follow
 * a space, so an e-mail address does not open the suggestions, and nothing between the `@`
 * and the caret may be a space.
 */
export function activeMentionQuery(text: string, caret: number | null): MentionQuery | null {
  if (caret === null || caret < 1 || caret > text.length) {
    return null;
  }
  const before = text.slice(0, caret);
  const start = before.lastIndexOf('@');
  if (start < 0 || (start > 0 && !/\s/.test(before[start - 1]))) {
    return null;
  }
  const query = before.slice(start + 1);
  return /\s/.test(query) ? null : { start, query };
}

/**
 * Members whose name has a word starting with the query, ignoring case and accents, in
 * name order. People already mentioned are left out.
 */
export function filterMentionCandidates(
  candidates: readonly MentionCandidate[],
  query: string,
  alreadyMentioned: ReadonlySet<string> = new Set(),
  limit = MAX_MENTION_SUGGESTIONS,
  locale?: string,
): MentionCandidate[] {
  const wanted = foldText(query);
  return candidates
    .filter(candidate => !alreadyMentioned.has(candidate.userId))
    .filter(candidate =>
      foldText(candidate.name)
        .split(/\s+/)
        .some(word => word.startsWith(wanted)),
    )
    .sort((left, right) => compareText(left.name, right.name, locale))
    .slice(0, limit);
}

/** Replaces the `@query` at the caret with `@Name ` and puts the caret after it. */
export function insertMention(
  text: string,
  caret: number,
  mention: MentionQuery,
  name: string,
): MentionInsertion {
  const inserted = `@${name} `;
  const after = text.slice(caret).replace(/^ /, '');
  return {
    text: text.slice(0, mention.start) + inserted + after,
    caret: mention.start + inserted.length,
  };
}

/**
 * The people picked that the final text still mentions as `@Name`, at most
 * `MAX_MENTIONS`: a mention whose name was edited or deleted is not sent.
 */
export function mentionedUserIds(text: string, picked: ReadonlyMap<string, string>): string[] {
  const ids: string[] = [];
  for (const [userId, name] of picked) {
    if (ids.length < MAX_MENTIONS && mentions(text, name)) {
      ids.push(userId);
    }
  }
  return ids;
}

/** A piece of a message: plain text, a link, or the `@Name` of someone it mentions. */
export interface MessageSegment {
  readonly text: string;
  /** Name of the person mentioned, or `null` for plain text. */
  readonly mention: string | null;
  /** http(s) address when this piece is a link. */
  readonly href?: string | null;
}

/** Splits plain text so each http(s) address can be opened. Trailing punctuation stays text. */
export function linkSegments(text: string): MessageSegment[] {
  const segments: MessageSegment[] = [];
  let last = 0;
  for (const match of text.matchAll(/https?:\/\/[^\s<]+/gi)) {
    const start = match.index ?? 0;
    const href = match[0].replace(/[),.;:!?]+$/u, '');
    if (!href) continue;
    if (start > last) {
      segments.push({ text: text.slice(last, start), mention: null, href: null });
    }
    segments.push({ text: href, mention: null, href });
    last = start + href.length;
  }
  if (last < text.length) {
    segments.push({ text: text.slice(last), mention: null, href: null });
  }
  return segments.length > 0 ? segments : [{ text, mention: null, href: null }];
}

/**
 * Splits a message into plain text and the `@Name` of the people it mentions, so the bubble
 * can mark them. A longer name wins over a shorter one it starts with ("Ana Gil" over "Ana").
 */
export function mentionSegments(text: string, names: readonly string[]): MessageSegment[] {
  const unique = [...new Set(names.filter(name => name.trim()))].sort(
    (left, right) => right.length - left.length,
  );
  if (unique.length === 0) {
    return [{ text, mention: null }];
  }
  const pattern = new RegExp(
    `(^|\\s)@(${unique.map(escapeRegExp).join('|')})(?=${MENTION_END})`,
    'gu',
  );
  const segments: MessageSegment[] = [];
  let last = 0;
  for (const match of text.matchAll(pattern)) {
    const start = match.index + match[1].length;
    if (start > last) {
      segments.push({ text: text.slice(last, start), mention: null });
    }
    segments.push({ text: `@${match[2]}`, mention: match[2] });
    last = start + match[2].length + 1;
  }
  if (last < text.length) {
    segments.push({ text: text.slice(last), mention: null });
  }
  return segments;
}

function mentions(text: string, name: string): boolean {
  return new RegExp(`(^|\\s)@${escapeRegExp(name)}(?=${MENTION_END})`, 'u').test(text);
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
