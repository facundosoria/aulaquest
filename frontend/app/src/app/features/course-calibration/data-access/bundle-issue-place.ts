/** Names of the bundle that have a translated label (`calibrationFlow.bundle.place.<name>`). */
const KNOWN_PLACES = [
  'dimensions',
  'golden_cases',
  'skills',
  'transcript',
  'levels',
  'reference_scores',
  'score_source',
  'score_justifications',
  'rehearsal_scores',
  'weight',
  'teacher_prompt',
  'schema_version',
] as const;

/**
 * Says where a JSON pointer of the bundle points to, in words: `/golden_cases/2/reference_scores`
 * reads "Caso 3 · Nota de referencia". A name it does not know stays as the agent wrote it, so the
 * teacher can still pass it on.
 *
 * @param path JSON pointer of the error or warning (`/dimensions/0/weight`)
 * @param label translates a known name (a `calibrationFlow.bundle.place.<name>` key)
 * @returns the place in words; the whole file when the pointer is empty
 */
export function describeIssuePlace(path: string, label: (name: string) => string): string {
  const tokens = path.split('/').filter(token => token !== '');
  if (tokens.length === 0) return label('whole');
  const parts: string[] = [];
  for (const token of tokens) {
    if (/^\d+$/.test(token) && parts.length > 0) {
      parts[parts.length - 1] = `${parts[parts.length - 1]} ${Number(token) + 1}`;
      continue;
    }
    parts.push((KNOWN_PLACES as readonly string[]).includes(token) ? label(token) : token);
  }
  return parts.join(' · ');
}
