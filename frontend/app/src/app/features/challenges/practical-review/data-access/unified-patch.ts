/** Kind of a row of a parsed patch. `hunk` is the `@@` band that opens each hunk. */
export type PatchRowKind = 'hunk' | 'context' | 'add' | 'del';

/**
 * One row of a unified patch. Line numbers are `null` where the side does not exist: an added
 * line has no old number, a deleted line has no new number, and a hunk band has neither.
 */
export interface PatchRow {
  kind: PatchRowKind;
  oldLine: number | null;
  newLine: number | null;
  /** The line without its sign; for `hunk`, the whole `@@ ... @@ context` header. */
  text: string;
}

/** `@@ -a[,b] +c[,d] @@ context`. Counts are optional: GitHub omits them for one-line hunks. */
const HUNK_HEADER = /^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@/;
const NO_NEWLINE = '\\';

/**
 * Parses GitHub's unified patch of one file into rows the viewer can render with line numbers.
 * Lines before the first hunk are ignored. The `\ No newline at end of file` marker is skipped,
 * because it describes the file and not a line of it.
 * @param patch unified patch as Practical sends it
 * @returns the rows in order, hunk bands included
 */
export function parseUnifiedPatch(patch: string): PatchRow[] {
  const rows: PatchRow[] = [];
  const lines = patch.split('\n');
  // A patch that ends with a newline leaves one empty string last: it is not a context line.
  if (lines[lines.length - 1] === '') lines.pop();

  let oldLine = 0;
  let newLine = 0;
  let inHunk = false;

  for (const raw of lines) {
    const header = HUNK_HEADER.exec(raw);
    if (header) {
      oldLine = Number(header[1]);
      newLine = Number(header[2]);
      inHunk = true;
      rows.push({ kind: 'hunk', oldLine: null, newLine: null, text: raw });
      continue;
    }
    if (!inHunk || raw.startsWith(NO_NEWLINE)) continue;

    const sign = raw.charAt(0);
    const text = raw.slice(1);
    if (sign === '+') {
      rows.push({ kind: 'add', oldLine: null, newLine, text });
      newLine += 1;
    } else if (sign === '-') {
      rows.push({ kind: 'del', oldLine, newLine: null, text });
      oldLine += 1;
    } else {
      rows.push({ kind: 'context', oldLine, newLine, text });
      oldLine += 1;
      newLine += 1;
    }
  }
  return rows;
}

/** Start and length of both sides of a hunk, as its `@@` header states them. */
export interface HunkRange {
  readonly oldStart: number;
  readonly oldCount: number;
  readonly newStart: number;
  readonly newCount: number;
}

/**
 * Reads the ranges of a `@@ -a[,b] +c[,d] @@` header. Counts default to 1, as in the header
 * itself. Returns `null` for a line that is not a hunk header.
 * @param header the header line
 * @returns the ranges, or `null`
 */
export function parseHunkHeader(header: string): HunkRange | null {
  const match = /^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@/.exec(header);
  if (!match) return null;
  return {
    oldStart: Number(match[1]),
    oldCount: match[2] === undefined ? 1 : Number(match[2]),
    newStart: Number(match[3]),
    newCount: match[4] === undefined ? 1 : Number(match[4]),
  };
}
