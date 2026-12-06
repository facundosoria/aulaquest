import { describe, expect, it } from 'vitest';
import { applyMarkdown } from './markdown-format';

describe('applyMarkdown', () => {
  describe('inline commands', () => {
    it('wraps the selection in bold markers and keeps the text selected', () => {
      expect(applyMarkdown('say hello now', 4, 9, 'bold')).toEqual({
        value: 'say **hello** now',
        selectionStart: 6,
        selectionEnd: 11,
      });
    });

    it('inserts markers around the cursor when nothing is selected', () => {
      expect(applyMarkdown('ab', 1, 1, 'bold')).toEqual({
        value: 'a****b',
        selectionStart: 3,
        selectionEnd: 3,
      });
    });

    it('wraps in italic markers', () => {
      expect(applyMarkdown('word', 0, 4, 'italic').value).toBe('*word*');
    });

    it('removes the markers when the selection includes them', () => {
      expect(applyMarkdown('a **b** c', 2, 7, 'bold')).toEqual({
        value: 'a b c',
        selectionStart: 2,
        selectionEnd: 3,
      });
    });

    it('removes the markers when they surround the selection', () => {
      expect(applyMarkdown('a **b** c', 4, 5, 'bold')).toEqual({
        value: 'a b c',
        selectionStart: 2,
        selectionEnd: 3,
      });
    });

    it('does not mistake bold markers for italic ones', () => {
      expect(applyMarkdown('**b**', 0, 5, 'italic').value).toBe('***b***');
    });

    it('handles a selection at both edges of the string', () => {
      expect(applyMarkdown('x', 0, 1, 'italic')).toEqual({
        value: '*x*',
        selectionStart: 1,
        selectionEnd: 2,
      });
    });

    it('counts unicode text by UTF-16 positions', () => {
      expect(applyMarkdown('hi 😀 ñ', 3, 5, 'bold')).toEqual({
        value: 'hi **😀** ñ',
        selectionStart: 5,
        selectionEnd: 7,
      });
    });

    it('wraps every line of a multi-line selection as one block', () => {
      expect(applyMarkdown('a\nb', 0, 3, 'bold').value).toBe('**a\nb**');
    });
  });

  describe('code', () => {
    describe('a selection on one line, or a cursor in the middle of text: inline code', () => {
      it('wraps the selection in backticks and keeps it selected', () => {
        expect(applyMarkdown('word', 0, 4, 'code')).toEqual({
          value: '`word`',
          selectionStart: 1,
          selectionEnd: 5,
        });
      });

      it('restores the original text when applied twice on a selection inside a sentence', () => {
        const once = applyMarkdown('say hi now', 4, 6, 'code');
        expect(once.value).toBe('say `hi` now');
        expect(applyMarkdown(once.value, once.selectionStart, once.selectionEnd, 'code')).toEqual({
          value: 'say hi now',
          selectionStart: 4,
          selectionEnd: 6,
        });
      });

      it('inserts a pair of backticks around a cursor in the middle of a line', () => {
        expect(applyMarkdown('ab', 1, 1, 'code')).toEqual({
          value: 'a``b',
          selectionStart: 2,
          selectionEnd: 2,
        });
      });
    });

    describe('a selection with a line break, or a cursor on an empty line: fenced block', () => {
      it('wraps a multi-line selection as one block and keeps the code selected', () => {
        expect(applyMarkdown('a\nb', 0, 3, 'code')).toEqual({
          value: '```\na\nb\n```',
          selectionStart: 4,
          selectionEnd: 7,
        });
      });

      it('keeps the fences on their own lines when the selection starts or ends mid-line', () => {
        expect(applyMarkdown('say a\nb now', 4, 7, 'code')).toEqual({
          value: 'say \n```\na\nb\n```\n now',
          selectionStart: 9,
          selectionEnd: 12,
        });
      });

      it('leaves out the newline that ends a whole-line selection (Shift+Down, triple click)', () => {
        expect(applyMarkdown('a\nlet x\nb', 2, 8, 'code')).toEqual({
          value: 'a\n```\nlet x\n```\nb',
          selectionStart: 6,
          selectionEnd: 11,
        });
      });

      it('inserts an empty block with the cursor inside when the line is empty', () => {
        expect(applyMarkdown('', 0, 0, 'code')).toEqual({
          value: '```\n\n```',
          selectionStart: 4,
          selectionEnd: 4,
        });
        expect(applyMarkdown('a\n\nb', 2, 2, 'code')).toEqual({
          value: 'a\n```\n\n```\nb',
          selectionStart: 6,
          selectionEnd: 6,
        });
      });

      it('uses a longer fence when the selection already contains one', () => {
        const value = 'mirá:\n```js\nfoo()\n```';
        expect(applyMarkdown(value, 0, value.length, 'code')).toEqual({
          value: '````\nmirá:\n```js\nfoo()\n```\n````',
          selectionStart: 5,
          selectionEnd: 5 + value.length,
        });
      });
    });

    describe('inside a fenced block: remove the fences', () => {
      it('removes them, language included, when the selection includes them', () => {
        expect(applyMarkdown('```java\nlet x\n```', 0, 17, 'code')).toEqual({
          value: 'let x',
          selectionStart: 0,
          selectionEnd: 5,
        });
      });

      it('removes them when they surround the selection', () => {
        expect(applyMarkdown('a\n```java\nlet x\n```\nb', 10, 15, 'code')).toEqual({
          value: 'a\nlet x\nb',
          selectionStart: 2,
          selectionEnd: 7,
        });
      });

      it('removes them when the cursor is inside the block, never cutting the code', () => {
        expect(applyMarkdown('```java\nlet x = 1;\n```', 12, 12, 'code')).toEqual({
          value: 'let x = 1;',
          selectionStart: 0,
          selectionEnd: 10,
        });
      });

      it('restores the original text when a whole-line block is applied twice', () => {
        const once = applyMarkdown('a\nlet x\nb', 2, 8, 'code');
        expect(
          applyMarkdown(once.value, once.selectionStart, once.selectionEnd, 'code').value,
        ).toBe('a\nlet x\nb');
      });
    });

    describe('text that only looks like a fence', () => {
      it('does not merge two blocks when the selection sits between them', () => {
        const value = '```\ncode1\n```\nand then\n```\ncode2\n```';
        expect(applyMarkdown(value, 14, 22, 'code').value).toBe(
          '```\ncode1\n```\n`and then`\n```\ncode2\n```',
        );
      });

      it('does not read a ``` in the middle of a line as a fence', () => {
        expect(applyMarkdown('usá ```x\nfoo\n```', 9, 12, 'code').value).toBe(
          'usá ```x\n`foo`\n```',
        );
      });
    });
  });

  describe('codeBlock command', () => {
    it('wraps single-line selection in a fenced block', () => {
      expect(applyMarkdown('foo', 0, 3, 'codeBlock')).toEqual({
        value: '```\nfoo\n```',
        selectionStart: 4,
        selectionEnd: 7,
      });
    });

    it('removes fences when applied inside a fenced block', () => {
      expect(applyMarkdown('```ts\nconst a = 1;\n```', 8, 12, 'codeBlock')).toEqual({
        value: 'const a = 1;',
        selectionStart: 0,
        selectionEnd: 12,
      });
    });
  });

  describe('link', () => {
    it('uses the selection as label and selects the url placeholder', () => {
      expect(applyMarkdown('see docs', 4, 8, 'link')).toEqual({
        value: 'see [docs](https://)',
        selectionStart: 11,
        selectionEnd: 19,
      });
    });

    it('inserts a template and selects its label when nothing is selected', () => {
      expect(applyMarkdown('', 0, 0, 'link')).toEqual({
        value: '[texto](https://)',
        selectionStart: 1,
        selectionEnd: 6,
      });
    });
  });

  describe('line commands', () => {
    it('prefixes each selected line with a list marker using bulletList', () => {
      expect(applyMarkdown('a\nb\nc', 0, 3, 'bulletList')).toEqual({
        value: '- a\n- b\nc',
        selectionStart: 0,
        selectionEnd: 7,
      });
    });

    it('works from the middle of a line and shifts a collapsed cursor', () => {
      expect(applyMarkdown('one\ntwo', 5, 5, 'quote')).toEqual({
        value: 'one\n> two',
        selectionStart: 7,
        selectionEnd: 7,
      });
    });

    it('toggles the prefix off when every line already has it', () => {
      expect(applyMarkdown('- a\n- b', 0, 7, 'bulletList')).toEqual({
        value: 'a\nb',
        selectionStart: 0,
        selectionEnd: 3,
      });
    });

    it('adds the prefix only to the lines that lack it', () => {
      expect(applyMarkdown('- a\nb', 0, 5, 'bulletList').value).toBe('- a\n- b');
    });

    it('toggles a heading on and off', () => {
      const on = applyMarkdown('Title', 0, 0, 'heading');
      expect(on.value).toBe('## Title');
      expect(applyMarkdown(on.value, on.selectionStart, on.selectionEnd, 'heading').value).toBe(
        'Title',
      );
    });

    it('does not include the next line when the selection ends after a newline', () => {
      expect(applyMarkdown('a\nb', 0, 2, 'quote').value).toBe('> a\nb');
    });

    it('skips blank lines inside a multi-line selection', () => {
      expect(applyMarkdown('a\n\nb', 0, 4, 'bulletList')).toEqual({
        value: '- a\n\n- b',
        selectionStart: 0,
        selectionEnd: 8,
      });
    });
  });
});
