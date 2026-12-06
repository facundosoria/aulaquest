/**
 * Kit tones a tag can take. `danger` is left out on purpose (red reads as an error, not as a topic),
 * `neutral` is the status of an unanswered post and `secondary` renders exactly like `primary` in
 * the kit, so it would only skew the draw. The `outline` appearance is not an option either: it
 * ignores the tone and paints every badge grey. What is left is three hues, and two of them
 * (`primary` and `success`) are also the colors of the answered and resolved status badges: the
 * text of the status always says it, but a categorical palette would need a kit issue.
 */
const TAG_TONES = ['primary', 'success', 'gold'] as const;

export type TagTone = (typeof TAG_TONES)[number];

/**
 * Tone of a tag. It comes from the name, not from the position, so a tag has the same color in
 * every card. The back sends no color for tags: this is presentation only.
 * @param name the name of the tag
 * @returns the kit tone for that name
 */
export function tagTone(name: string): TagTone {
  let hash = 0;
  for (const char of name.trim().toLowerCase()) {
    hash = (hash * 31 + (char.codePointAt(0) ?? 0)) >>> 0;
  }
  return TAG_TONES[hash % TAG_TONES.length] ?? 'primary';
}
