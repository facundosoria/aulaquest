/**
 * Rules the chat composer applies to the text it accepts, mirroring the message rule of the
 * backend (PR #276): plain text plus the 103 agreed emojis, nothing else.
 *
 * The two pure functions are the rule itself. `composerInsertion` and `writeComposerField` are the
 * small DOM half both composers share, so the wiring that rewrites a field is written once.
 */
import { CHAT_EMOJI_CODE_POINTS } from './chat-emoji.catalog';

const EMOJI_VARIATION_SELECTOR = 0xfe0f;
const ZERO_WIDTH_JOINER = 0x200d;
const KEYCAP = 0x20e3;
const REGIONAL_INDICATOR_START = 0x1f1e6;
const REGIONAL_INDICATOR_END = 0x1f1ff;
const EMOJI_MODIFIER_START = 0x1f3fb;
const EMOJI_MODIFIER_END = 0x1f3ff;
const TAG_START = 0xe0020;
const TAG_END = 0xe007f;
/** Below this code point only two characters are pictographic, and neither is drawn as an emoji. */
const PICTOGRAPHIC_START = 0x2190;

const EMOJI_PRESENTATION = /^\p{Emoji_Presentation}$/u;
const EXTENDED_PICTOGRAPHIC = /^\p{Extended_Pictographic}$/u;

/** What is left of a text once the emojis the chat refuses are gone. */
export interface EmojiStrip {
  readonly text: string;
  readonly removed: boolean;
}

/** The text of a composer field after an edit, and where the caret belongs. */
export interface EmojiInsertion {
  readonly text: string;
  readonly caret: number;
}

/** The text of a composer field after something is pasted or dropped into it. */
export interface ComposerInsertion extends EmojiInsertion {
  readonly removed: boolean;
}

/**
 * Whether a code point is one the rule has to look at: the pieces an emoji is built from (a flag,
 * a tag sequence, a keycap, a skin tone) and the pictographic characters themselves. Arrows such
 * as `→` are emoji-capable but pictographic no more than `©` or `™`, so they stay.
 */
function isPictographic(codePoint: number | undefined): boolean {
  if (codePoint === undefined) {
    return false;
  }
  if (codePoint >= REGIONAL_INDICATOR_START && codePoint <= REGIONAL_INDICATOR_END) {
    return true;
  }
  if (codePoint >= TAG_START && codePoint <= TAG_END) {
    return true;
  }
  if (codePoint === KEYCAP) {
    return true;
  }
  if (codePoint >= EMOJI_MODIFIER_START && codePoint <= EMOJI_MODIFIER_END) {
    return true;
  }
  if (codePoint < PICTOGRAPHIC_START) {
    return false;
  }
  const character = String.fromCodePoint(codePoint);
  return EMOJI_PRESENTATION.test(character) || EXTENDED_PICTOGRAPHIC.test(character);
}

/**
 * Takes out of a message every emoji the chat does not accept, and reports whether it took any out.
 *
 * The agreed list is the whole rule: an emoji outside it, the pieces that build one (a skin tone,
 * a keycap, a flag) and a zero-width joiner that only holds emojis together all go. Accents, other
 * scripts, digits, punctuation and the symbols that are not emojis stay.
 */
export function stripUnsupportedEmoji(text: string): EmojiStrip {
  const codePoints = Array.from(text, character => character.codePointAt(0) ?? 0);
  if (codePoints.length === 0) {
    return { text, removed: false };
  }
  const kept: string[] = [];
  let removed = false;
  for (let index = 0; index < codePoints.length; index += 1) {
    const codePoint = codePoints[index];
    if (codePoint === ZERO_WIDTH_JOINER) {
      // Joiners between letters of a script are part of the word; between emojis they are not.
      if (isPictographic(codePoints[index - 1]) || isPictographic(codePoints[index + 1])) {
        removed = true;
        continue;
      }
      kept.push(String.fromCodePoint(codePoint));
      continue;
    }
    if (!isPictographic(codePoint) || CHAT_EMOJI_CODE_POINTS.has(codePoint)) {
      kept.push(String.fromCodePoint(codePoint));
      continue;
    }
    removed = true;
    // The variation selector belongs to the character in front of it, so it goes with it.
    if (codePoints[index + 1] === EMOJI_VARIATION_SELECTOR) {
      index += 1;
    }
  }
  return { text: kept.join(''), removed };
}

/** Keeps a position inside the text, so a stale selection cannot slice past its ends. */
function clampIndex(position: number, length: number): number {
  return Math.min(Math.max(position, 0), length);
}

/** Writes an emoji over the selection of a value, and says where the caret ends up. */
export function insertAtCaret(
  value: string,
  selectionStart: number | null,
  selectionEnd: number | null,
  emoji: string,
): EmojiInsertion {
  const start = clampIndex(selectionStart ?? value.length, value.length);
  const end = clampIndex(selectionEnd ?? start, value.length);
  const from = Math.min(start, end);
  const to = Math.max(start, end);
  return {
    text: `${value.slice(0, from)}${emoji}${value.slice(to)}`,
    caret: from + emoji.length,
  };
}

/**
 * What a field is left with when something is typed, pasted or dropped at the caret: what arrives
 * loses the emojis the chat refuses, and the result never grows past the limit of a message.
 */
export function composerInsertion(
  value: string,
  selectionStart: number | null,
  selectionEnd: number | null,
  incoming: string,
  maxLength: number,
): ComposerInsertion {
  const start = clampIndex(selectionStart ?? value.length, value.length);
  const end = clampIndex(selectionEnd ?? start, value.length);
  const from = Math.min(start, end);
  const to = Math.max(start, end);
  const cleaned = stripUnsupportedEmoji(incoming);
  const room = Math.max(0, maxLength - value.length + (to - from));
  const insertion = insertAtCaret(value, from, to, cleaned.text.slice(0, room));
  return { ...insertion, removed: cleaned.removed };
}

/**
 * Puts a corrected text and caret in a field and tells it the value changed, so the component that
 * owns the field sees the same edit it would see from the keyboard.
 */
export function writeComposerField(field: HTMLInputElement, text: string, caret: number): void {
  field.value = text;
  field.setSelectionRange(caret, caret);
  field.dispatchEvent(new Event('input', { bubbles: true }));
}
