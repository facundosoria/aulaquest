/**
 * A piece of a statement or an option: prose the student reads as it is written, or a code block
 * the professor fenced with three backticks (decision O-3 of the plan: Markdown with ``` in the
 * text, no separate field). Code keeps its lines, indentation and tabs; `lang` is only there when
 * the fence names a language.
 */
export type StatementSegment =
  | { kind: 'text'; value: string }
  | { kind: 'code'; lang?: string; value: string }
  | { kind: 'reading'; lang: string; value: string };

/**
 * The tag of a fence that holds a text to read instead of code: ```` ```reading ````, optionally
 * followed by the language of the passage (```` ```reading en ````) so a reader that speaks
 * another language announces it right. It is answered about, but it is not code.
 */
export const READING_FENCE = 'reading';

/**
 * A line that opens a block: three backticks, an optional language tag, nothing else. Only the
 * reading fence takes a second word, the language of its passage.
 */
const OPENING_FENCE = /^[ \t]*```[ \t]*([^\s`]*)(?:[ \t]+([A-Za-z-]+))?[ \t]*$/;

/** A line that closes a block: three backticks and nothing else. */
const CLOSING_FENCE = /^[ \t]*```[ \t]*$/;

/**
 * Splits a statement into prose and code blocks, in the order they are written. It never
 * interprets the text: the segments are plain strings that the view shows escaped.
 *
 * A block that is never closed is not code: its opening line stays as prose, so a typo does not
 * hide the rest of the question inside a code block. Backticks in the middle of a line are prose.
 * @param statement the statement or option as the backend stores it
 * @returns the segments; empty for an empty statement
 */
export function parseStatementSegments(statement: string): StatementSegment[] {
  const lines = statement.replace(/\r\n?/g, '\n').split('\n');
  const segments: StatementSegment[] = [];
  let prose: string[] = [];
  let index = 0;

  while (index < lines.length) {
    const match = OPENING_FENCE.exec(lines[index]);
    const opening = match && (!match[2] || match[1] === READING_FENCE) ? match : null;
    const closing = opening ? findClosingFence(lines, index + 1) : -1;
    if (opening && closing !== -1) {
      pushProse(segments, prose);
      prose = [];
      const value = lines.slice(index + 1, closing).join('\n');
      segments.push(
        opening[1] === READING_FENCE
          ? { kind: 'reading', lang: opening[2] ?? '', value: value.trim() }
          : opening[1]
            ? { kind: 'code', lang: opening[1], value }
            : { kind: 'code', value },
      );
      index = closing + 1;
      continue;
    }
    prose.push(lines[index]);
    index += 1;
  }

  pushProse(segments, prose);
  return segments;
}

/**
 * The line that closes the block opened before `start`.
 * @param lines the statement split into lines
 * @param start the first line after the opening fence
 * @returns its index, or -1 when the block is never closed
 */
function findClosingFence(lines: readonly string[], start: number): number {
  return lines.findIndex((line, index) => index >= start && CLOSING_FENCE.test(line));
}

/**
 * Adds the prose collected so far as one text segment. Blank lines at its edges belong to the
 * spacing around the blocks, so they are dropped; the indentation of its lines is kept.
 * @param segments the segments built so far, extended in place
 * @param prose the lines of the prose, in order
 */
function pushProse(segments: StatementSegment[], prose: readonly string[]): void {
  let first = 0;
  let last = prose.length;
  while (first < last && prose[first].trim() === '') first += 1;
  while (last > first && prose[last - 1].trim() === '') last -= 1;
  if (first === last) return;
  segments.push({ kind: 'text', value: prose.slice(first, last).join('\n') });
}
