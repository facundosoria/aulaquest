/**
 * Sections of a Markdown statement that are written for the generator or the maintainers of the
 * template repository, not for the student. The statement of an algorithms challenge is the README
 * of its template, so such notes arrive in it and must not reach the student.
 *
 * A section is internal when its heading names the generator or says it is internal, or when it is
 * wrapped between the `<!-- internal:start -->` and `<!-- internal:end -->` comments.
 */
const INTERNAL_HEADING = /\b(generator|internal)\b/i;
const HEADING = /^ {0,3}(#{1,6})\s+(.*?)\s*#*\s*$/;
const FENCE = /^ {0,3}(```|~~~)/;
const INTERNAL_START = /<!--\s*internal:start\s*-->/i;
const INTERNAL_END = /<!--\s*internal:end\s*-->/i;

/**
 * Removes the internal sections from a Markdown statement. A heading-marked section runs until the
 * next heading of the same or a higher level. Fenced code is never read as headings or markers.
 * @param markdown statement as authored
 * @returns the statement the student may read
 */
export function withoutInternalSections(markdown: string): string {
  const kept: string[] = [];
  let fence: string | null = null;
  let skipLevel: number | null = null;
  let inMarkedBlock = false;
  for (const line of markdown.split('\n')) {
    const fenceMatch = FENCE.exec(line);
    if (fenceMatch) {
      if (fence === null) fence = fenceMatch[1];
      else if (fence === fenceMatch[1]) fence = null;
    } else if (fence === null) {
      if (INTERNAL_START.test(line)) inMarkedBlock = true;
      const heading = HEADING.exec(line);
      if (heading) {
        const level = heading[1].length;
        if (skipLevel !== null && level <= skipLevel) skipLevel = null;
        if (skipLevel === null && INTERNAL_HEADING.test(heading[2])) skipLevel = level;
      }
    }
    const hidden = inMarkedBlock || skipLevel !== null;
    if (INTERNAL_END.test(line) && fence === null) inMarkedBlock = false;
    else if (!hidden) kept.push(line);
  }
  return kept
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trimEnd();
}
