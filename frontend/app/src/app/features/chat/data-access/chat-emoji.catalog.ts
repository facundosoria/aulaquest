/**
 * The emojis the chat accepts, in the order the team agreed (list of 103, backend PR #276).
 *
 * The order and the grouping are the contract with the backend: `chat-emoji.catalog.spec.ts`
 * pins the whole list against one literal string, so a change on either side has to be made on
 * both. Each entry is stored the way the agreed file has it, without the emoji variation
 * selector; `displayEmoji` adds it back for the glyphs that need it to render in colour.
 */
export type ChatEmojiGroupId = 'faces' | 'sad' | 'gestures' | 'hearts';

/** One block of the picker: the emojis of a group, in the agreed order. */
export interface ChatEmojiGroup {
  readonly id: ChatEmojiGroupId;
  readonly emojis: readonly string[];
}

/** Smiling, happy and playful faces. */
const FACES =
  '😀😃😄😁😆😅😂🤣😊😇🙂🙃😉😌😍🥰😘😗😙😚😋😛😜🤪😝🤗🤭🤔🤨😐😑😶😏😒🙄😬😔😪😴😷🤒🤕🤢🥵🥶🥴😵🤯🤠🥳😎🤓🧐😕😟🙁😮😲😳🥺';

/** Sad, tired and angry faces. */
const SAD = '😢😭😱😖😞😓😩😫🥱😤😡😠🤬';

/** Hands and gestures. */
const GESTURES = '👍👎👏🙌🙏🤝✌🤞🤟🤘👌👋🤙💪👀✋';

/** Hearts and symbols. */
const HEARTS = '❤🧡💛💚💙💜🖤🤍💔💯🔥✨🎉⭐';

/** The four groups of the picker, in the order they are shown. */
export const CHAT_EMOJI_GROUPS: readonly ChatEmojiGroup[] = [
  { id: 'faces', emojis: Array.from(FACES) },
  { id: 'sad', emojis: Array.from(SAD) },
  { id: 'gestures', emojis: Array.from(GESTURES) },
  { id: 'hearts', emojis: Array.from(HEARTS) },
];

/** The agreed emojis, in the order of the agreed file. */
export const CHAT_EMOJIS: readonly string[] = CHAT_EMOJI_GROUPS.flatMap(group => group.emojis);

/** The agreed emojis as code points, which is the unit the message rule works with. */
export const CHAT_EMOJI_CODE_POINTS: ReadonlySet<number> = new Set(
  CHAT_EMOJIS.map(emoji => emoji.codePointAt(0) ?? 0),
);

/** Code points that have no glyph of their own: the emoji variation selector. */
const EMOJI_VARIATION_SELECTOR = '\uFE0F';

/**
 * The glyph to show and to insert. `❤` and `✌` default to the text presentation, so they carry the
 * variation selector to be drawn as emojis; the backend ignores it and accepts both forms.
 */
const NEEDS_EMOJI_PRESENTATION = new Set(['\u2764', '\u270C']);

/** The form of an agreed emoji that renders and reads as an emoji. */
export function displayEmoji(emoji: string): string {
  return NEEDS_EMOJI_PRESENTATION.has(emoji) ? `${emoji}${EMOJI_VARIATION_SELECTOR}` : emoji;
}
