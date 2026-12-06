import { describe, expect, it, vi } from 'vitest';

import { CHAT_EMOJIS } from './chat-emoji.catalog';
import {
  composerInsertion,
  insertAtCaret,
  stripUnsupportedEmoji,
  writeComposerField,
} from './chat-emoji.logic';

/** Emojis the chat does not accept, as escapes so the spec cannot drift on a copy/paste. */
const UNICORN = '\u{1F984}';
const PIZZA = '\u{1F355}';
const ARGENTINA = '\u{1F1E6}\u{1F1F7}';
const KEYCAP_ONE = '1\uFE0F\u20E3';
const THUMBS_DARK = '\u{1F44D}\u{1F3FD}';
const FAMILY = '\u{1F468}\u200D\u{1F469}\u200D\u{1F467}';
const SMILING = '\u{1F600}';
const PERSIAN_JOINED = 'می\u200Dخواهم';

describe('chat emoji logic', () => {
  describe('stripUnsupportedEmoji', () => {
    it('leaves every agreed emoji untouched, with and without U+FE0F', () => {
      for (const emoji of CHAT_EMOJIS) {
        expect(stripUnsupportedEmoji(`hola ${emoji} que tal`)).toEqual({
          text: `hola ${emoji} que tal`,
          removed: false,
        });
        expect(stripUnsupportedEmoji(`hola ${emoji}\uFE0F que tal`)).toEqual({
          text: `hola ${emoji}\uFE0F que tal`,
          removed: false,
        });
      }
    });

    it('takes out a pictographic emoji nobody agreed to, and says it did', () => {
      expect(stripUnsupportedEmoji(`cerca ${UNICORN} de casa`)).toEqual({
        text: 'cerca  de casa',
        removed: true,
      });
      expect(stripUnsupportedEmoji(`pizza ${PIZZA}`)).toEqual({ text: 'pizza ', removed: true });
    });

    it('takes out a flag, which is two regional indicators', () => {
      expect(stripUnsupportedEmoji(`vamos ${ARGENTINA}`)).toEqual({
        text: 'vamos ',
        removed: true,
      });
    });

    it('takes out a keycap, keeping the digit that carried it', () => {
      expect(stripUnsupportedEmoji(KEYCAP_ONE)).toEqual({ text: '1\uFE0F', removed: true });
    });

    it('takes out a skin tone and keeps the agreed gesture under it', () => {
      expect(stripUnsupportedEmoji(THUMBS_DARK)).toEqual({ text: '\u{1F44D}', removed: true });
    });

    it('takes out a family and the joiners that hold it together', () => {
      expect(stripUnsupportedEmoji(`mi ${FAMILY}`)).toEqual({ text: 'mi ', removed: true });
    });

    it('takes out a joiner between two agreed emojis, which is not an agreed sequence', () => {
      expect(stripUnsupportedEmoji(`${SMILING}\u200D${SMILING}`)).toEqual({
        text: `${SMILING}${SMILING}`,
        removed: true,
      });
    });

    it('keeps a joiner that joins the letters of another script', () => {
      expect(stripUnsupportedEmoji(PERSIAN_JOINED)).toEqual({
        text: PERSIAN_JOINED,
        removed: false,
      });
    });

    it('keeps accents, other scripts, digits, punctuation, arrows and symbols', () => {
      const untouched = ['áéíóúñü ¿Qué? ¡Hola!', '日本語', 'العربية', 'नमस्ते', '© ® ™ → 1 # *'];

      for (const text of untouched) {
        expect(stripUnsupportedEmoji(text)).toEqual({ text, removed: false });
      }
    });

    it('does nothing to an empty string', () => {
      expect(stripUnsupportedEmoji('')).toEqual({ text: '', removed: false });
    });

    it('cleans a very long message quickly', () => {
      const message = `${'hola mundo '.repeat(2000)}${UNICORN}`;
      const started = Date.now();

      const result = stripUnsupportedEmoji(message);

      expect(result.removed).toBe(true);
      expect(result.text).not.toContain(UNICORN);
      expect(Date.now() - started).toBeLessThan(1000);
    });
  });

  describe('insertAtCaret', () => {
    it('inserts at the caret and reports where the caret goes', () => {
      expect(insertAtCaret('hola mundo', 5, 5, SMILING)).toEqual({
        text: `hola ${SMILING}mundo`,
        caret: 7,
      });
    });

    it('replaces the selected text', () => {
      expect(insertAtCaret('hola mundo', 5, 10, SMILING)).toEqual({
        text: `hola ${SMILING}`,
        caret: 7,
      });
    });

    it('appends at the end when the field has no caret', () => {
      expect(insertAtCaret('hola', null, null, SMILING)).toEqual({
        text: `hola${SMILING}`,
        caret: 6,
      });
    });

    it('clamps a position that falls outside the text', () => {
      expect(insertAtCaret('hola', 99, 120, SMILING)).toEqual({
        text: `hola${SMILING}`,
        caret: 6,
      });
      expect(insertAtCaret('hola', -3, -1, SMILING)).toEqual({
        text: `${SMILING}hola`,
        caret: 2,
      });
    });
  });

  describe('composerInsertion', () => {
    it('cleans what arrives and leaves the caret after it', () => {
      expect(composerInsertion('hola ', 5, 5, `${SMILING}${UNICORN}`, 2000)).toEqual({
        text: `hola ${SMILING}`,
        caret: 7,
        removed: true,
      });
    });

    it('reports nothing removed when what arrives is allowed', () => {
      expect(composerInsertion('', 0, 0, `hola ${SMILING}`, 2000)).toEqual({
        text: `hola ${SMILING}`,
        caret: 7,
        removed: false,
      });
    });

    it('never pastes past the limit of the message', () => {
      const result = composerInsertion('abc', 3, 3, 'de😀fg', 5);

      expect(result.text).toBe('abcde');
      expect(result.caret).toBe(5);
    });
  });

  describe('writeComposerField', () => {
    it('writes the text, the caret, and tells the field the value changed', () => {
      const field = document.createElement('input');
      const edited = vi.fn();
      field.addEventListener('input', edited);

      writeComposerField(field, `hola ${SMILING}`, 7);

      expect(field.value).toBe(`hola ${SMILING}`);
      expect(field.selectionStart).toBe(7);
      expect(field.selectionEnd).toBe(7);
      expect(edited).toHaveBeenCalledTimes(1);
    });
  });
});
