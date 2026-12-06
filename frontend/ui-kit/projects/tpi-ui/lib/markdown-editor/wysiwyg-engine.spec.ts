import { afterEach, beforeAll, describe, expect, it } from 'vitest';
import { EditorState } from '@milkdown/prose/state';
import { Schema } from '@milkdown/prose/model';
import { changedRanges, createWysiwygEngine, type WysiwygEngine } from './wysiwyg-engine';

const settle = () => new Promise<void>(resolve => setTimeout(resolve));

describe('wysiwyg engine', () => {
  // jsdom has no layout: ProseMirror measures a Range to scroll the selection into view.
  beforeAll(() => {
    Range.prototype.getClientRects ??= () =>
      ({
        length: 0,
        item: () => null,
        [Symbol.iterator]: () => [][Symbol.iterator](),
      }) as unknown as DOMRectList;
    Range.prototype.getBoundingClientRect ??= () => new DOMRect();
  });

  const mounted: { engine: WysiwygEngine; root: HTMLElement }[] = [];

  async function mount(initial: string, editable = true) {
    const root = document.createElement('div');
    document.body.appendChild(root);
    const engine = await createWysiwygEngine({
      root,
      initial,
      attributes: () => ({}),
      editable: () => editable,
      onMarkdown: () => undefined,
      onState: () => undefined,
      onBlur: () => undefined,
    });
    mounted.push({ engine, root });
    await settle();
    const pm = root.querySelector<HTMLElement>('.ProseMirror')!;
    /** Puts the caret `offset` characters into the n-th text node under any match of `selector`. */
    const caret = async (selector: string, offset: number, nth = 0) => {
      pm.focus();
      const texts: Node[] = [];
      for (const element of pm.querySelectorAll(selector)) {
        const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
        for (let node = walker.nextNode(); node; node = walker.nextNode()) texts.push(node);
      }
      const node = texts[nth];
      const range = document.createRange();
      range.setStart(node, offset);
      range.collapse(true);
      const selection = window.getSelection()!;
      selection.removeAllRanges();
      selection.addRange(range);
      document.dispatchEvent(new Event('selectionchange'));
      await settle();
    };
    /** Selects everything the editor holds, across paragraphs. */
    const selectAll = async () => {
      pm.focus();
      const range = document.createRange();
      range.selectNodeContents(pm);
      const selection = window.getSelection()!;
      selection.removeAllRanges();
      selection.addRange(range);
      document.dispatchEvent(new Event('selectionchange'));
      await settle();
    };
    return { engine, pm, caret, selectAll };
  }

  afterEach(async () => {
    for (const { engine, root } of mounted.splice(0)) {
      await engine.destroy();
      root.remove();
    }
  });

  it('limits text-edit scan ranges to the changed portion of a long document', () => {
    const schema = new Schema({
      nodes: {
        doc: { content: 'paragraph+' },
        paragraph: { group: 'block', content: 'text*', toDOM: () => ['p', 0] },
        text: { group: 'inline' },
      },
      marks: {},
    });
    const doc = schema.node('doc', null, [
      schema.node('paragraph', null, schema.text('a'.repeat(30_000))),
    ]);
    const transaction = EditorState.create({ schema, doc }).tr.insertText('b', 15_000);
    expect(changedRanges([transaction])).toEqual([{ from: 15_000, to: 15_001 }]);
  });

  it('maps multiple changed ranges to their positions in the final document', () => {
    const schema = new Schema({
      nodes: {
        doc: { content: 'paragraph+' },
        paragraph: { group: 'block', content: 'text*', toDOM: () => ['p', 0] },
        text: { group: 'inline' },
      },
      marks: {},
    });
    const doc = schema.node('doc', null, [
      schema.node('paragraph', null, schema.text('a'.repeat(30_000))),
    ]);
    const transaction = EditorState.create({ schema, doc })
      .tr.insertText('b', 100)
      .insertText('c', 15_000);
    expect(changedRanges([transaction])).toEqual([
      { from: 100, to: 101 },
      { from: 15_000, to: 15_001 },
    ]);
  });

  describe('GFM', () => {
    it('keeps strikethrough, task lists and tables as they were written', async () => {
      const { engine } = await mount(
        '~~gone~~\n\n- [ ] task\n- [x] done\n\n| a | b |\n| - | - |\n| 1 | 2 |',
      );
      const markdown = engine.markdown();
      expect(markdown).toContain('~~gone~~');
      expect(markdown).toMatch(/^[-*] \[ \] task$/m);
      expect(markdown).toMatch(/^[-*] \[x\] done$/m);
      expect(markdown).toContain('| a | b |');
      expect(markdown).not.toContain('\\[');
      expect(markdown).not.toContain('\\~');
    });
  });

  describe('links', () => {
    it.each([true, false])(
      'sanitizes a blocked link from initially loaded editor content (editable: %s)',
      async editable => {
        const { engine, pm } = await mount('[js](javascript:alert(1))', editable);
        expect(pm.querySelector('a[href^="javascript:"]')).toBeNull();
        expect(engine.markdown()).toBe('js');
      },
    );

    it.each([true, false])(
      'sanitizes a blocked link set after mount via setMarkdown (editable: %s)',
      async editable => {
        const { engine, pm } = await mount('seed', editable);
        engine.setMarkdown('[js](javascript:alert(1))');
        expect(pm.querySelector('a[href^="javascript:"]')).toBeNull();
        expect(engine.markdown()).toBe('js');
      },
    );

    it.each(['tel:+5411', 'ftp://example.org/file', 'custom:value', 'localhost:3000/path'])(
      'keeps safe scheme %s when a link mark changes the document',
      async href => {
        const { engine, selectAll } = await mount('Call');
        await selectAll();
        engine.applyLink(href);
        expect(engine.markdown()).toContain(`[Call](${href})`);
      },
    );

    it('removes a link with the caret inside it', async () => {
      const { engine, caret } = await mount('[hello](https://x.dev) world');
      await caret('a', 2);
      engine.applyLink('');
      expect(engine.markdown()).toBe('hello world');
    });

    it('changes the address of the whole link from a caret inside it', async () => {
      const { engine, caret } = await mount('[hello](https://x.dev) world');
      await caret('a', 2);
      engine.applyLink('https://y.dev');
      expect(engine.markdown()).toBe('[hello](https://y.dev) world');
    });

    it('treats a link split by formatting as one link', async () => {
      const { engine, caret } = await mount('[**a**b](https://x.dev) tail');
      await caret('a', 0, 1);
      engine.applyLink('https://y.dev');
      const markdown = engine.markdown();
      expect(markdown).not.toContain('x.dev');
      // Milkdown writes the two formatted parts as two adjacent links with the same address.
      expect(markdown.match(/https:\/\/y\.dev/g)).toHaveLength(2);
      expect(markdown).toContain('tail');
    });

    it('removes a link split by formatting from any of its parts', async () => {
      const { engine, caret } = await mount('[**a**b](https://x.dev) tail');
      await caret('a', 1, 1);
      engine.applyLink('');
      expect(engine.markdown()).toBe('**a**b tail');
    });
  });

  describe('images', () => {
    const url = 'https://tracker.example/pixel.png';

    it('draws an image as its description and never creates an <img src>', async () => {
      const { engine, pm } = await mount(`before ![a pixel](${url}) after`);
      // `img.ProseMirror-separator` is the editor's own cursor helper and has no `src`.
      expect(pm.querySelector('img[src]')).toBeNull();
      expect(pm.querySelector('[data-type="image"]')?.textContent).toBe('a pixel');
      expect(pm.querySelector('[data-type="image"]')?.getAttribute('title')).toBe(url);
      expect(engine.markdown()).toBe(`before ![a pixel](${url}) after`);
    });

    it('falls back to the address when the image has no description', async () => {
      const { pm } = await mount(`![](${url})`);
      expect(pm.querySelector('img[src]')).toBeNull();
      expect(pm.querySelector('[data-type="image"]')?.textContent).toBe(url);
    });

    it('keeps the image through a round trip untouched', async () => {
      const { engine } = await mount(`![alt](${url} "title")\n\ntext`);
      expect(engine.markdown()).toContain(`![alt](${url} "title")`);
    });
  });

  describe('task items', () => {
    const source = '- [ ] open\n- [x] closed';
    const states = (pm: HTMLElement) =>
      Array.from(pm.querySelectorAll('li[data-item-type="task"]')).map(li =>
        li.getAttribute('data-checked'),
      );

    it('exposes the state of each task for the styles to draw', async () => {
      const { pm } = await mount(source);
      expect(states(pm)).toEqual(['false', 'true']);
    });

    it('toggles a task with a click on its box', async () => {
      const { engine, pm } = await mount(source);
      pm.querySelector('li')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await settle();
      expect(states(pm)).toEqual(['true', 'true']);
      expect(engine.markdown()).toBe('* [x] open\n* [x] closed');
    });

    it('does not toggle a task in a read-only editor', async () => {
      const { pm } = await mount(source, false);
      pm.querySelector('li')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await settle();
      expect(states(pm)).toEqual(['false', 'true']);
    });

    it('leaves the task alone when the click lands on its text', async () => {
      const { pm } = await mount(source);
      pm.querySelector('li p')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await settle();
      expect(states(pm)).toEqual(['false', 'true']);
    });

    it('toggles the task at the caret with Ctrl+Shift+X', async () => {
      const { pm, caret } = await mount(source);
      await caret('li p', 1);
      pm.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: 'x',
          ctrlKey: true,
          shiftKey: true,
          bubbles: true,
          cancelable: true,
        }),
      );
      await settle();
      expect(states(pm)).toEqual(['true', 'true']);
    });

    it('ignores Ctrl+Shift+X in a plain list item', async () => {
      const { engine, pm, caret } = await mount('- plain');
      await caret('li p', 1);
      pm.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: 'x',
          ctrlKey: true,
          shiftKey: true,
          bubbles: true,
          cancelable: true,
        }),
      );
      await settle();
      expect(engine.markdown()).toBe('* plain');
    });
  });

  describe('links over a selection', () => {
    it('clears every link the selection touches, not only the first', async () => {
      const { engine, selectAll } = await mount('[a](https://x.dev) and [b](https://y.dev)');
      await selectAll();
      engine.applyLink('');
      expect(engine.markdown()).toBe('a and b');
    });

    it('clears links in several paragraphs', async () => {
      const { engine, selectAll } = await mount('[a](https://x.dev)\n\n[b](https://y.dev)');
      await selectAll();
      engine.applyLink('');
      expect(engine.markdown()).toBe('a\n\nb');
    });

    it('points every selected link at the new address', async () => {
      const { engine, selectAll } = await mount('[a](https://x.dev)\n\n[b](https://y.dev)');
      await selectAll();
      engine.applyLink('https://z.dev');
      const markdown = engine.markdown();
      expect(markdown).not.toMatch(/x\.dev|y\.dev/);
      expect(markdown.match(/https:\/\/z\.dev/g)).toHaveLength(2);
    });
  });

  describe('block toggles take out the block they name', () => {
    it('removes the quote around a list, keeping the list', async () => {
      const { engine, caret } = await mount('> - item');
      await caret('li', 1);
      engine.run('quote');
      expect(engine.markdown()).toBe('* item');
    });

    it('removes the list inside a quote, keeping the quote', async () => {
      const { engine, caret } = await mount('> - item');
      await caret('li', 1);
      engine.run('bulletList');
      expect(engine.markdown()).toBe('> item');
    });

    it('turns an ordered list nested in a bullet list into a bullet list', async () => {
      const { engine, caret } = await mount('- a\n  1. b');
      await caret('ol li', 0);
      engine.run('bulletList');
      expect(engine.markdown()).toBe('* a\n  * b');
    });
  });

  describe('keeping the text between links and the caret', () => {
    const linkAtCaret = (engine: WysiwygEngine) => {
      engine.applyLink('https://caret.dev');
      return engine.markdown();
    };

    it('leaves text between two selected links out of the link', async () => {
      const { engine, selectAll } = await mount('[a](https://x.dev "T") and [b](https://y.dev)');
      await selectAll();
      engine.applyLink('https://z.dev');
      expect(engine.markdown()).toBe('[a](https://z.dev "T") and [b](https://z.dev)');
    });

    it('keeps the caret in the text when the quote is taken out', async () => {
      const { engine, caret } = await mount('> quoted\n\nnext');
      await caret('blockquote p', 2);
      engine.run('quote');
      expect(linkAtCaret(engine)).toBe('qu<https://caret.dev>oted\n\nnext');
    });

    it('keeps the caret in its item when a numbered list becomes a bullet list', async () => {
      const { engine, caret } = await mount('1. one\n2. two\n\nnext');
      await caret('li p', 1);
      engine.run('bulletList');
      expect(engine.markdown()).toBe('* one\n* two\n\nnext');
      expect(linkAtCaret(engine)).toContain('o<https://caret.dev>ne');
    });
  });

  describe('block toggles after a select-all', () => {
    const pressSelectAll = async (pm: HTMLElement) => {
      pm.focus();
      pm.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'a', ctrlKey: true, bubbles: true, cancelable: true }),
      );
      await settle();
    };

    it('takes the quote out instead of nesting another', async () => {
      const { engine, pm } = await mount('> q');
      await pressSelectAll(pm);
      engine.run('quote');
      expect(engine.markdown()).toBe('q');
    });

    it('takes the item out of the bullet list instead of nesting another', async () => {
      const { engine, pm } = await mount('- one');
      await pressSelectAll(pm);
      engine.run('bulletList');
      expect(engine.markdown()).toBe('one');
    });
  });

  describe('block toggles', () => {
    it('takes the item out of a bullet list when pressed again', async () => {
      const { engine, caret } = await mount('- one');
      await caret('li', 1);
      engine.run('bulletList');
      expect(engine.markdown()).toBe('one');
    });

    it('wraps a paragraph in a quote and unwraps it instead of nesting', async () => {
      const { engine, caret } = await mount('q');
      await caret('p', 0);
      engine.run('quote');
      expect(engine.markdown()).toBe('> q');
      await caret('blockquote p', 0);
      engine.run('quote');
      expect(engine.markdown()).toBe('q');
    });
  });
});
