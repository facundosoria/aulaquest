import { TestBed } from '@angular/core/testing';
import { beforeAll, describe, expect, it, vi } from 'vitest';
import { GenericMarkupView } from '../markup-view/markup-view';
import { GenericMarkdownEditor } from './markdown-editor';
import { createWysiwygEngine } from './wysiwyg-engine';

/** Lets the lazily loaded engine finish mounting. */
const settle = () => new Promise<void>(resolve => setTimeout(resolve));

describe('GenericMarkdownEditor variant="wysiwyg"', () => {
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

  async function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericMarkdownEditor);
    fixture.componentRef.setInput('label', 'Answer');
    fixture.componentRef.setInput('variant', 'wysiwyg');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    const emitted: string[] = [];
    fixture.componentInstance.value.subscribe(value => emitted.push(value));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    await vi.waitFor(() => expect(el.querySelector('.ProseMirror')).toBeTruthy());
    await settle();
    fixture.detectChanges();
    const pm = () => el.querySelector<HTMLElement>('.ProseMirror')!;
    const buttons = () =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('[role=toolbar] button'));
    const button = (name: string) => buttons().find(b => b.getAttribute('aria-label') === name)!;
    const key = (target: HTMLElement, name: string, init: KeyboardEventInit = {}) => {
      const event = new KeyboardEvent('keydown', {
        key: name,
        bubbles: true,
        cancelable: true,
        ...init,
      });
      target.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };
    const selectAll = () => {
      pm().focus();
      key(pm(), 'a', { ctrlKey: true });
    };
    const paste = (data: { 'text/plain'?: string; 'text/html'?: string }) => {
      const event = new Event('paste', { bubbles: true, cancelable: true });
      Object.defineProperty(event, 'clipboardData', {
        value: {
          types: Object.keys(data),
          getData: (type: keyof typeof data) => data[type] ?? '',
        },
      });
      pm().dispatchEvent(event);
    };
    const click = (name: string) => {
      button(name).click();
      fixture.detectChanges();
    };
    return { fixture, el, emitted, pm, buttons, button, key, selectAll, paste, click };
  }

  it('keeps the tabs variant by default', () => {
    const fixture = TestBed.createComponent(GenericMarkdownEditor);
    fixture.componentRef.setInput('label', 'Answer');
    fixture.detectChanges();
    expect(fixture.componentInstance.variant()).toBe('tabs');
    expect(fixture.nativeElement.querySelector('[role=tablist]')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.ProseMirror')).toBeNull();
  });

  it('renders one editable textbox with no tabs and the field chrome', async () => {
    const { el, pm } = await setup({
      hint: 'Be kind',
      error: 'Required',
      required: true,
      maxLength: 100,
      showCount: true,
    });
    expect(el.querySelector('[role=tablist]')).toBeNull();
    expect(el.querySelectorAll('[contenteditable=true]').length).toBe(1);
    const label = el.querySelector('.field-label')!;
    expect(label.textContent?.trim()).toBe('Answer');
    expect(label.classList).toContain('tpi-req');
    expect(pm().getAttribute('role')).toBe('textbox');
    expect(pm().getAttribute('aria-multiline')).toBe('true');
    expect(pm().getAttribute('aria-labelledby')).toBe(label.id);
    expect(pm().getAttribute('aria-required')).toBe('true');
    expect(pm().getAttribute('aria-invalid')).toBe('true');
    expect(pm().getAttribute('aria-disabled')).toBe('false');
    const ids = pm().getAttribute('aria-describedby')!.split(' ');
    expect(ids).toEqual([
      el.querySelector('.tpi-err')!.id,
      el.querySelector('.tpi-hint:not(.count)')!.id,
      el.querySelector('.count')!.id,
    ]);
    expect(el.querySelector('.count')!.textContent).toContain('0/100');
  });

  it('keeps the attributes in sync with the inputs', async () => {
    const { fixture, pm } = await setup();
    expect(pm().getAttribute('aria-invalid')).toBeNull();
    fixture.componentRef.setInput('error', 'Too long');
    fixture.componentRef.setInput('required', true);
    fixture.detectChanges();
    expect(pm().getAttribute('aria-invalid')).toBe('true');
    expect(pm().getAttribute('aria-required')).toBe('true');
    expect(pm().getAttribute('aria-describedby')).toContain(fixture.componentInstance.errorId);
  });

  it('loads Markdown, shows it formatted and emits Markdown after a user edit', async () => {
    const { el, emitted, pm, selectAll, paste } = await setup({
      value: '# Title\n\n**bold** text',
    });
    expect(pm().querySelector('h1')?.textContent).toBe('Title');
    expect(pm().querySelector('strong')?.textContent).toBe('bold');
    expect(emitted).toEqual([]);
    selectAll();
    paste({ 'text/plain': 'typed by the user' });
    await vi.waitFor(() => expect(emitted).toEqual(['typed by the user']));
    expect(el.querySelector('.ProseMirror')?.textContent).toBe('typed by the user');
  });

  it('replaces the content on an external value change without emitting', async () => {
    const { fixture, emitted, pm } = await setup({ value: 'first' });
    fixture.componentRef.setInput('value', '## second');
    fixture.detectChanges();
    await vi.waitFor(() => expect(pm().querySelector('h2')?.textContent).toBe('second'));
    await new Promise(resolve => setTimeout(resolve, 300));
    expect(emitted).toEqual([]);
  });

  it('does not emit when it only normalises the loaded Markdown', async () => {
    const { emitted, pm } = await setup({ value: '*a*\n\n\n\n* x' });
    expect(pm().querySelector('em')).toBeTruthy();
    await new Promise(resolve => setTimeout(resolve, 300));
    expect(emitted).toEqual([]);
  });

  it('is read-only and disables the toolbar when disabled', async () => {
    const { fixture, pm, buttons } = await setup({ disabled: true, value: 'x' });
    expect(pm().getAttribute('contenteditable')).toBe('false');
    expect(pm().getAttribute('aria-disabled')).toBe('true');
    expect(buttons().length).toBe(8);
    expect(buttons().every(b => b.disabled)).toBe(true);
    fixture.componentRef.setInput('disabled', false);
    fixture.detectChanges();
    expect(pm().getAttribute('contenteditable')).toBe('true');
    expect(buttons().every(b => !b.disabled)).toBe(true);
  });

  it('shows the placeholder only while the document is empty', async () => {
    const { fixture, el, selectAll, paste } = await setup({ placeholder: 'Write here' });
    const surface = () => el.querySelector('.surface')!;
    expect(surface().getAttribute('data-placeholder')).toBe('Write here');
    expect(surface().classList).toContain('is-empty');
    selectAll();
    paste({ 'text/plain': 'hi' });
    fixture.detectChanges();
    expect(surface().classList).not.toContain('is-empty');
  });

  it('focuses the editable area with focus()', async () => {
    const { fixture, pm } = await setup();
    fixture.componentInstance.focus();
    expect(document.activeElement).toBe(pm());
  });

  it('focuses the textarea with focus() in the tabs variant', () => {
    const fixture = TestBed.createComponent(GenericMarkdownEditor);
    fixture.componentRef.setInput('label', 'Answer');
    document.body.append(fixture.nativeElement);
    fixture.detectChanges();
    fixture.componentInstance.focus();
    expect(document.activeElement).toBe(fixture.nativeElement.querySelector('textarea'));
    fixture.nativeElement.remove();
  });

  describe('toolbar', () => {
    const cases: [string, string, RegExp][] = [
      ['Negrita', 'x', /^\*\*x\*\*$/],
      ['Cursiva', 'x', /^(\*x\*|_x_)$/],
      ['Código en línea', 'x', /^`x`$/],
      ['Lista con viñetas', 'x', /^[*-] x$/],
      ['Título', 'x', /^## x$/],
      ['Cita', 'x', /^> x$/],
      ['Bloque de código', 'x', /^```\nx\n```$/],
    ];
    for (const [name, text, expected] of cases) {
      it(`${name} formats the selection`, async () => {
        const { fixture, emitted, selectAll, click } = await setup({ value: text });
        selectAll();
        click(name);
        expect(emitted.at(-1)).toMatch(expected);
        expect(fixture.componentInstance.value()).toMatch(expected);
      });
    }

    it('keeps List<String> verbatim inside a code block', async () => {
      const { emitted, selectAll, click } = await setup({ value: 'List<String> items' });
      selectAll();
      click('Bloque de código');
      expect(emitted.at(-1)).toBe('```\nList<String> items\n```');
    });

    it('keeps List<String> verbatim when loaded from a fenced block', async () => {
      const { fixture, pm } = await setup({ value: '```\nList<String> items\n```' });
      expect(pm().querySelector('pre code')?.textContent).toBe('List<String> items');
      expect(fixture.componentInstance.value()).toBe('```\nList<String> items\n```');
    });

    it('turns a heading back into a paragraph when pressed again', async () => {
      const { emitted, selectAll, click } = await setup({ value: '## x' });
      selectAll();
      click('Título');
      expect(emitted.at(-1)).toBe('x');
    });

    it('formats with the keyboard shortcut', async () => {
      const { emitted, selectAll, pm, key } = await setup({ value: 'x' });
      selectAll();
      key(pm(), 'b', { ctrlKey: true });
      await vi.waitFor(() => expect(emitted.at(-1)).toBe('**x**'));
    });

    it('reflects the active format in aria-pressed', async () => {
      const { fixture, selectAll, button, click } = await setup({ value: 'x' });
      expect(button('Negrita').getAttribute('aria-pressed')).toBe('false');
      expect(button('Cita').hasAttribute('aria-pressed')).toBe(false);
      selectAll();
      click('Negrita');
      fixture.detectChanges();
      expect(button('Negrita').getAttribute('aria-pressed')).toBe('true');
      expect(button('Cursiva').getAttribute('aria-pressed')).toBe('false');
      click('Negrita');
      expect(button('Negrita').getAttribute('aria-pressed')).toBe('false');
    });

    it('keeps the editor focused on mouse use', async () => {
      const { button } = await setup({ value: 'x' });
      const event = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
      button('Negrita').dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
    });

    it('has one tab stop that moves with the arrows, Home and End', async () => {
      const { buttons, key } = await setup();
      const stops = () => buttons().map(b => b.getAttribute('tabindex'));
      expect(stops()).toEqual(['0', '-1', '-1', '-1', '-1', '-1', '-1', '-1']);
      buttons()[0].focus();
      key(buttons()[0], 'ArrowRight');
      expect(document.activeElement).toBe(buttons()[1]);
      expect(stops()[1]).toBe('0');
      expect(stops()[0]).toBe('-1');
      key(buttons()[1], 'End');
      expect(document.activeElement).toBe(buttons()[7]);
      key(buttons()[7], 'ArrowRight');
      expect(document.activeElement).toBe(buttons()[0]);
      key(buttons()[0], 'ArrowLeft');
      expect(document.activeElement).toBe(buttons()[7]);
      key(buttons()[7], 'Home');
      expect(document.activeElement).toBe(buttons()[0]);
    });

    it('returns to the editor on Escape and reaches the toolbar with Alt+F10', async () => {
      const { el, pm, buttons, key } = await setup();
      expect(el.querySelector('[role=toolbar]')!.getAttribute('aria-label')).toBe(
        'Formato del texto',
      );
      pm().focus();
      key(pm(), 'F10', { altKey: true });
      expect(document.activeElement).toBe(buttons()[0]);
      key(buttons()[0], 'ArrowRight');
      key(buttons()[1], 'Escape');
      expect(document.activeElement).toBe(pm());
      key(pm(), 'F10', { altKey: true });
      expect(document.activeElement).toBe(buttons()[1]);
    });
  });

  describe('link', () => {
    const urlField = (el: HTMLElement) => el.querySelector<HTMLInputElement>('.link-row input')!;
    const typeUrl = (el: HTMLElement, url: string) => {
      urlField(el).value = url;
      urlField(el).dispatchEvent(new Event('input', { bubbles: true }));
    };
    const apply = (fixture: { detectChanges(): void }, el: HTMLElement) => {
      el.querySelector<HTMLButtonElement>('.link-row button')!.click();
      fixture.detectChanges();
    };

    it('rejects an address with a dangerous scheme', async () => {
      const { fixture, el, emitted, selectAll, click } = await setup({ value: 'x' });
      selectAll();
      click('Enlace');
      await vi.waitFor(() => expect(document.activeElement).toBe(urlField(el)));
      typeUrl(el, 'javascript:alert(1)');
      apply(fixture, el);
      expect(el.querySelector('.link-row .tpi-err')?.textContent).toContain('http://');
      expect(el.querySelector('.link-row')).toBeTruthy();
      expect(emitted).toEqual([]);
    });

    it('links the selection with a valid address and returns focus to the editor', async () => {
      const { fixture, el, emitted, pm, selectAll, click } = await setup({ value: 'x' });
      selectAll();
      click('Enlace');
      fixture.detectChanges();
      typeUrl(el, 'https://x.dev');
      apply(fixture, el);
      expect(emitted.at(-1)).toBe('[x](https://x.dev)');
      expect(el.querySelector('.link-row')).toBeNull();
      expect(document.activeElement).toBe(pm());
      expect(pm().querySelector('a')?.getAttribute('href')).toBe('https://x.dev');
    });

    it('opens from Mod-k, prefills the current address and cancels with Escape', async () => {
      const { fixture, el, pm, selectAll, click, key } = await setup({
        value: '[x](https://x.dev)',
      });
      selectAll();
      fixture.detectChanges();
      key(pm(), 'k', { ctrlKey: true });
      await vi.waitFor(() => expect(urlField(el)).toBeTruthy());
      expect(urlField(el).value).toBe('https://x.dev');
      expect(
        el.querySelector<HTMLButtonElement>('[aria-label=Enlace]')!.getAttribute('aria-pressed'),
      ).toBe('true');
      key(urlField(el), 'Escape');
      expect(el.querySelector('.link-row')).toBeNull();
      expect(document.activeElement).toBe(pm());
      void click;
    });

    it('inserts the address as a link when nothing is selected', async () => {
      const { fixture, el, emitted, click } = await setup();
      click('Enlace');
      fixture.detectChanges();
      typeUrl(el, 'mailto:a@b.dev');
      apply(fixture, el);
      // A link whose text is its address is written as an autolink.
      expect(emitted.at(-1)).toMatch(
        /^(<mailto:a@b\.dev>|\[mailto:a@b\.dev\]\(mailto:a@b\.dev\))$/,
      );
      expect(el.querySelector('.ProseMirror a')?.getAttribute('href')).toBe('mailto:a@b.dev');
    });
  });

  describe('paste', () => {
    it('turns pasted HTML into equivalent Markdown', async () => {
      const { emitted, selectAll, paste } = await setup();
      selectAll();
      paste({
        'text/html': '<h2>T</h2><ul><li>a</li></ul><a href="https://x.dev">l</a>',
        'text/plain': 'T a l',
      });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(emitted[0]).toMatch(/^## T\n\n[*-] a\n\n\[l\]\(https:\/\/x\.dev\)$/);
    });

    it('drops the address of a pasted link with a dangerous scheme', async () => {
      const { emitted, pm, selectAll, paste } = await setup();
      selectAll();
      paste({
        'text/html':
          '<p><a href="javascript:alert(1)">js</a> <a href="data:text/html,x">data</a> <a href="https://ok.dev">ok</a></p>',
        'text/plain': 'js data ok',
      });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(emitted[0]).not.toMatch(/javascript:|data:/i);
      expect(emitted[0]).toContain('[ok](https://ok.dev)');
      expect(pm().textContent).toContain('js');
      expect(
        Array.from(pm().querySelectorAll('a')).every(
          a => !/^(javascript|data|vbscript):/i.test(a.getAttribute('href') ?? ''),
        ),
      ).toBe(true);
    });

    it('sees through a scheme disguised with case, spaces and tabs', async () => {
      const { emitted, pm, selectAll, paste } = await setup();
      selectAll();
      paste({
        'text/html':
          '<p><a href="  JaVa&#9;ScRiPt:alert(1)">x</a> <a href="https://ok.dev">ok</a></p>',
        'text/plain': 'x ok',
      });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(emitted[0]).not.toMatch(/script/i);
      expect(pm().querySelectorAll('a').length).toBe(1);
    });

    it('unlinks a blocked scheme from a loaded value on the first edit, keeping relative links', async () => {
      const { emitted, pm, paste } = await setup({
        value: '[js](javascript:alert\\(1\\)) [rel](/docs) [top](#top)',
      });
      pm().focus();
      paste({ 'text/plain': 'x' });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(emitted[0]).not.toMatch(/javascript:/i);
      expect(emitted[0]).toContain('js');
      expect(emitted[0]).toContain('[rel](/docs)');
      expect(emitted[0]).toContain('[top](#top)');
    });

    it('unlinks a blocked scheme from a value updated after mount', async () => {
      const { fixture, pm, emitted, paste } = await setup({ value: 'seed' });
      fixture.componentRef.setInput(
        'value',
        'plain text\n\n[a](javascript:alert(1)) second paragraph',
      );
      fixture.detectChanges();
      await settle();
      expect(pm().querySelector('a[href^="javascript:"]')).toBeNull();
      pm().focus();
      paste({ 'text/plain': '!' });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(emitted[0]).not.toMatch(/javascript:/i);
    });

    it('does not load a pasted remote image, and keeps it in the Markdown', async () => {
      const { emitted, pm, selectAll, paste } = await setup();
      selectAll();
      paste({
        'text/html': '<p>see <img src="https://tracker.example/p.png" alt="chart"></p>',
        'text/plain': 'see chart',
      });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      // `img.ProseMirror-separator` is the editor's own cursor helper and has no `src`.
      expect(pm().querySelector('img[src]')).toBeNull();
      expect(pm().querySelector('[data-type="image"]')?.textContent).toBe('chart');
      expect(emitted[0]).toContain('![chart](https://tracker.example/p.png');
    });

    it('keeps HTML source typed as plain text literal', async () => {
      const { emitted, pm, selectAll, paste } = await setup();
      selectAll();
      paste({ 'text/plain': '<script>alert(1)</script>' });
      await vi.waitFor(() => expect(emitted.length).toBe(1));
      expect(pm().querySelector('script')).toBeNull();
      expect(pm().textContent).toBe('<script>alert(1)</script>');
    });
  });

  describe('counter', () => {
    it('announces near the limit and at the limit like the tabs variant', async () => {
      const { fixture, el } = await setup({ maxLength: 10, showCount: true, value: '123456789' });
      const status = () => el.querySelector('[role=status]')!.textContent;
      expect(status()).toBe('Te acercás al límite de caracteres');
      fixture.componentRef.setInput('value', '1234567890');
      fixture.detectChanges();
      expect(status()).toBe('Límite de caracteres alcanzado');
      expect(el.querySelector('.count .tpi-sr-only')?.textContent).toBe('10 de 10 caracteres');
    });
  });

  describe('disabled', () => {
    async function openLinkField(setup_: Awaited<ReturnType<typeof setup>>) {
      const { fixture, el, click } = setup_;
      (el.querySelector('.ProseMirror') as HTMLElement).focus();
      click('Enlace');
      const input = el.querySelector<HTMLInputElement>('.link-field input, input')!;
      input.value = 'https://x.dev';
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      return input;
    }

    it('closes the address field when the editor becomes disabled', async () => {
      const ctx = await setup({ value: 'text' });
      await openLinkField(ctx);
      ctx.fixture.componentRef.setInput('disabled', true);
      ctx.fixture.detectChanges();
      expect(ctx.el.querySelector('input')).toBeNull();
    });

    it('does not apply a link once the editor is disabled', async () => {
      const ctx = await setup({ value: 'text' });
      const input = await openLinkField(ctx);
      ctx.fixture.componentRef.setInput('disabled', true);
      ctx.fixture.detectChanges();
      input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      ctx.fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve, 300));
      expect(ctx.emitted).toEqual([]);
    });
  });

  describe('flushing', () => {
    it('emits a pending edit on Ctrl+Enter without waiting for the debounce', async () => {
      const { emitted, pm, selectAll, paste, key } = await setup();
      selectAll();
      paste({ 'text/plain': 'ready' });
      key(pm(), 'Enter', { ctrlKey: true });
      expect(emitted).toEqual(['ready']);
    });

    it('emits a pending edit when the variant changes before the debounce ends', async () => {
      const { fixture, emitted, selectAll, paste } = await setup();
      selectAll();
      paste({ 'text/plain': 'kept' });
      fixture.componentRef.setInput('variant', 'tabs');
      fixture.detectChanges();
      expect(emitted).toEqual(['kept']);
    });
  });

  describe('host value changes during an engine remount', () => {
    it('applies the latest host value after a variant switch starts remounting', async () => {
      const { fixture, pm } = await setup({ value: 'before remount' });
      fixture.componentRef.setInput('variant', 'tabs');
      fixture.detectChanges();
      fixture.componentRef.setInput('variant', 'wysiwyg');
      fixture.detectChanges();
      fixture.componentRef.setInput('value', 'updated during mount');
      fixture.detectChanges();
      await vi.waitFor(() => expect(pm()).toBeTruthy());
      await settle();
      expect(pm().textContent).toContain('updated during mount');
      expect(pm().textContent).not.toContain('before remount');
    });
  });

  describe('when the component is destroyed', () => {
    it('delivers a pending edit to the host even inside the debounce', async () => {
      const { fixture, emitted, selectAll, paste } = await setup();
      selectAll();
      paste({ 'text/plain': 'last words' });
      fixture.destroy();
      expect(emitted).toEqual(['last words']);
    });
  });

  describe('focus() requested during a load that is abandoned', () => {
    it('does not take focus later when the variant comes back to wysiwyg', async () => {
      const other = document.createElement('input');
      document.body.appendChild(other);
      const fixture = TestBed.createComponent(GenericMarkdownEditor);
      fixture.componentRef.setInput('label', 'Answer');
      fixture.componentRef.setInput('variant', 'wysiwyg');
      fixture.componentInstance.focus();
      fixture.detectChanges();
      // The variant leaves before the engine mounted: the request is stale.
      fixture.componentRef.setInput('variant', 'tabs');
      fixture.detectChanges();
      await settle();
      other.focus();
      fixture.componentRef.setInput('variant', 'wysiwyg');
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      await vi.waitFor(() => expect(el.querySelector('.ProseMirror')).toBeTruthy());
      await settle();
      expect(document.activeElement).toBe(other);
      other.remove();
    });
  });

  describe('focus()', () => {
    it('focuses the editor as soon as it has loaded when called before', async () => {
      const fixture = TestBed.createComponent(GenericMarkdownEditor);
      fixture.componentRef.setInput('label', 'Answer');
      fixture.componentRef.setInput('variant', 'wysiwyg');
      fixture.componentInstance.focus();
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      await vi.waitFor(() => expect(el.querySelector('.ProseMirror')).toBeTruthy());
      await vi.waitFor(() => expect(document.activeElement).toBe(el.querySelector('.ProseMirror')));
    });
  });

  describe('lifecycle', () => {
    it('removes the editor when the variant goes back to tabs', async () => {
      const { fixture, el } = await setup({ value: 'x' });
      fixture.componentRef.setInput('variant', 'tabs');
      fixture.detectChanges();
      expect(el.querySelector('.ProseMirror')).toBeNull();
      expect(el.querySelector('textarea')?.value).toBe('x');
    });

    it('destroys the editor with the component', async () => {
      const { fixture, el } = await setup({ value: 'x' });
      fixture.destroy();
      await settle();
      expect(el.querySelector('.ProseMirror')).toBeNull();
    });
  });
});

describe('wysiwyg round trip', () => {
  /** Rendered structure of Markdown in the kit's safe renderer, minus per-instance ids. */
  function render(source: string): string {
    const fixture = TestBed.createComponent(GenericMarkupView);
    fixture.componentRef.setInput('source', source);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).innerHTML
      .replace(/<!--[\s\S]*?-->/g, '')
      .replace(/\s(id|for|aria-[a-z]+|ng-[a-z-]+|_ng[a-z-]*)="[^"]*"/g, '')
      .trim();
  }

  async function roundTrip(markdown: string): Promise<string> {
    const root = document.createElement('div');
    document.body.append(root);
    const engine = await createWysiwygEngine({
      root,
      initial: markdown,
      attributes: () => ({}),
      editable: () => true,
      onMarkdown: () => undefined,
      onState: () => undefined,
      onBlur: () => undefined,
    });
    const result = engine.markdown();
    await engine.destroy();
    root.remove();
    return result;
  }

  const fixtures: Record<string, string> = {
    'emphasis with an asterisk': '*a*',
    'emphasis with an underscore': '_a_',
    'nested list': '- one\n  - two\n    - three\n- four',
    'fenced code with generics': '```java\nList<String> items = new ArrayList<>();\n```',
    link: '[docs](https://x.dev)',
    mention: 'Hola @agente, mirá esto',
    'asterisks between digits': '2*3*4',
    'hash without a space': '#include <stdio.h>',
    'underscore in a word': 'my_var and other_var',
    strikethrough: 'a ~~gone~~ b',
    'task list': '- [ ] open\n- [x] closed',
    table: '| a | b |\n| - | - |\n| 1 | 2 |',
  };
  for (const [name, markdown] of Object.entries(fixtures)) {
    it(`renders ${name} the same after the editor`, async () => {
      expect(render(await roundTrip(markdown))).toBe(render(markdown));
    });
  }

  it('keeps the characters of a code block exactly', async () => {
    expect(await roundTrip('```\nList<String> a = b;\n```')).toContain('List<String> a = b;');
  });
});
