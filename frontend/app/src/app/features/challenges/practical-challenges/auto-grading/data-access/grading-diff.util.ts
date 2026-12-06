/**
 * Summary of the line differences between two pieces of YAML.
 */
export interface GradingYamlLineSummary {
  /** Lines present in the current YAML that are not in the published one. */
  readonly addedLines: number;
  /** Lines present in the published YAML that are not in the current one. */
  readonly removedLines: number;
  /** Whether both texts are equal line by line. */
  readonly identical: boolean;
}

/**
 * Splits a YAML text into comparable lines, dropping the trailing empty line
 * produced by the trailing newline of the compiled document.
 *
 * @param text YAML text to split
 * @returns the significant lines of the text
 */
function toLines(text: string): string[] {
  if (text === '') {
    return [];
  }
  const lines = text.split('\n');
  if (lines[lines.length - 1] === '') {
    lines.pop();
  }
  return lines;
}

/**
 * Counts how many lines were added and removed between two YAML texts, using a
 * line-level longest common subsequence. The counts are what the textual summary
 * of the diff panel announces, so the user reads the same numbers a screen reader
 * gets, without depending on the colored Monaco gutter.
 *
 * @param published the currently published YAML, or null when there is none
 * @param current the compiled YAML of the working copy
 * @returns the added/removed line counts and whether both texts are identical
 */
export function summarizeGradingYamlDiff(
  published: string | null,
  current: string,
): GradingYamlLineSummary {
  if (published === null) {
    return { addedLines: 0, removedLines: 0, identical: false };
  }

  const publishedLines = toLines(published);
  const currentLines = toLines(current);

  // `lengths[i][j]` is the length of the longest common subsequence of
  // `publishedLines[i..]` and `currentLines[j..]`.
  const lengths: number[][] = Array.from({ length: publishedLines.length + 1 }, () =>
    new Array<number>(currentLines.length + 1).fill(0),
  );

  for (let i = publishedLines.length - 1; i >= 0; i--) {
    for (let j = currentLines.length - 1; j >= 0; j--) {
      lengths[i][j] =
        publishedLines[i] === currentLines[j]
          ? lengths[i + 1][j + 1] + 1
          : Math.max(lengths[i + 1][j], lengths[i][j + 1]);
    }
  }

  const commonLines = lengths[0][0];
  const addedLines = currentLines.length - commonLines;
  const removedLines = publishedLines.length - commonLines;

  return {
    addedLines,
    removedLines,
    identical: addedLines === 0 && removedLines === 0,
  };
}
