/** Keys a stored open answer may keep its text under: `answer` is what the front saves, `text` an older form. */
const TEXT_KEYS = ['answer', 'text'] as const;

/**
 * The text of an open answer as the professor should read it. The back already unwraps the `{answer}`
 * object the front saves, but an answer stored in another shape reaches the screen as raw JSON
 * (`{"text":"…"}`): this unwraps it, so the professor never reads braces or keys.
 * @param raw the answer as the back sends it
 * @returns the plain text; the raw value when it is not JSON; `null` when there is no answer
 */
export function openAnswerText(raw: string | null | undefined): string | null {
  if (raw === null || raw === undefined || raw.trim() === '') {
    return null;
  }
  const trimmed = raw.trim();
  if (!trimmed.startsWith('{') && !trimmed.startsWith('"')) {
    return raw;
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(trimmed);
  } catch {
    return raw;
  }
  if (typeof parsed === 'string') {
    return parsed;
  }
  if (typeof parsed === 'object' && parsed !== null && !Array.isArray(parsed)) {
    const record = parsed as Record<string, unknown>;
    const key = TEXT_KEYS.find(candidate => typeof record[candidate] === 'string');
    if (key) {
      return record[key] as string;
    }
  }
  return raw;
}
