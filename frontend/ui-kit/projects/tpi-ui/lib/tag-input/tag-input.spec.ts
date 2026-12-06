import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericTagInput } from './tag-input';

const SUGGESTIONS = [
  { id: '1', name: 'angular' },
  { id: '2', name: 'testing' },
  { id: '3', name: 'rxjs' },
];

describe('GenericTagInput', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericTagInput);
    fixture.componentRef.setInput('label', 'Tags');
    fixture.componentRef.setInput('suggestions', SUGGESTIONS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const input = el.querySelector('input') as HTMLInputElement;
    const queries: string[] = [];
    fixture.componentInstance.query.subscribe(q => queries.push(q));
    const type = (text: string) => {
      input.value = text;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    const key = (k: string) => {
      const event = new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true });
      input.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };
    const tags = () => Array.from(el.querySelectorAll('.tag-text')).map(t => t.textContent);
    const status = () =>
      el.querySelector('[role=status]')?.textContent?.replace(/\s+/g, ' ').trim();
    return { fixture, el, input, type, key, tags, status, queries };
  }

  it('has a visible label tied to the field and exposes a list-autocomplete combobox', () => {
    const { el, input } = setup();
    expect(el.querySelector('label')?.getAttribute('for')).toBe(input.id);
    expect(input.getAttribute('role')).toBe('combobox');
    expect(input.getAttribute('aria-autocomplete')).toBe('list');
    expect(input.getAttribute('aria-expanded')).toBe('false');
  });

  it('describes the field with the error and the hint and marks it invalid', () => {
    const { el, input } = setup({ hint: 'Up to 5', error: 'Pick a tag' });
    const ids = input.getAttribute('aria-describedby')!.split(' ');
    expect(ids).toEqual([el.querySelector('.tpi-err')!.id, el.querySelector('.tpi-hint')!.id]);
    expect(input.getAttribute('aria-invalid')).toBe('true');
  });

  it('commits free text with Enter, trims it and announces it', () => {
    const { fixture, input, type, key, tags, status } = setup({ suggestions: [] });
    type('  new   tag ');
    const event = key('Enter');
    expect(event.defaultPrevented).toBe(true);
    expect(fixture.componentInstance.value()).toEqual(['new tag']);
    expect(tags()).toEqual(['new tag']);
    expect(input.value).toBe('');
    expect(status()).toContain('Etiqueta agregada: new tag');
  });

  it('commits comma-separated entries and keeps the remainder in the field', () => {
    const { fixture, input, type } = setup({ suggestions: [] });
    type('one, two,thr');
    expect(fixture.componentInstance.value()).toEqual(['one', 'two']);
    expect(input.value).toBe('thr');
    type('thr,');
    expect(fixture.componentInstance.value()).toEqual(['one', 'two', 'thr']);
    expect(input.value).toBe('');
  });

  it('ignores duplicates case-insensitively and empty entries', () => {
    const { fixture, type, key } = setup({ suggestions: [], value: ['Angular'] });
    type('angular');
    key('Enter');
    type('   ');
    key('Enter');
    type(',,');
    expect(fixture.componentInstance.value()).toEqual(['Angular']);
  });

  it('does not submit a form on Enter with nothing to commit', () => {
    const { key } = setup({ suggestions: [] });
    expect(key('Enter').defaultPrevented).toBe(false);
  });

  it('emits the typed query, trimmed, and clears it after a commit', () => {
    const { type, key, queries } = setup();
    type(' ang');
    type('angu');
    key('Enter');
    expect(queries).toEqual(['ang', 'angu', '']);
  });

  it('lists the suggestions that are not selected and picks one by its canonical name', () => {
    const { fixture, el, input, type } = setup({ value: ['rxjs'] });
    type('a');
    expect(input.getAttribute('aria-expanded')).toBe('true');
    const list = document.getElementById(input.getAttribute('aria-controls')!) as HTMLElement;
    expect(list.getAttribute('role')).toBe('listbox');
    const names = Array.from(el.querySelectorAll('[role=option]')).map(o => o.textContent?.trim());
    expect(names).toEqual(['angular', 'testing']);
    (el.querySelectorAll('[role=option]')[1] as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['rxjs', 'testing']);
    expect(document.activeElement).toBe(input);
  });

  it('moves the active suggestion with arrows and picks it with Enter', () => {
    const { fixture, el, input, type, key } = setup();
    type('a');
    expect(input.getAttribute('aria-activedescendant')).toBeNull();
    key('ArrowDown');
    expect(input.getAttribute('aria-activedescendant')).toBe(
      el.querySelectorAll('[role=option]')[0].id,
    );
    key('ArrowDown');
    key('ArrowDown');
    expect(el.querySelectorAll('[role=option]')[2].classList).toContain('active');
    key('ArrowUp');
    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['testing']);
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('starts from the last suggestion when ArrowUp is the first arrow pressed', () => {
    const { el, type, key } = setup();
    type('a');
    key('ArrowUp');
    expect(el.querySelectorAll('[role=option]')[2].classList).toContain('active');
  });

  it('commits typed text that is a prefix of a suggestion unless an arrow chose the suggestion', () => {
    const suggestions = [{ id: '1', name: 'javascript' }];
    const { fixture, el, type, key, tags } = setup({ suggestions });
    type('Java');
    expect(el.querySelector('[role=option]')).not.toBeNull();
    expect(key('Enter').defaultPrevented).toBe(true);
    expect(fixture.componentInstance.value()).toEqual(['Java']);
    expect(tags()).toEqual(['Java']);

    type('jav');
    key('ArrowDown');
    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['Java', 'javascript']);
  });

  it('never points aria-activedescendant at a suggestion that is gone', () => {
    const { fixture, el, input, type, key } = setup();
    type('a');
    key('ArrowDown');
    key('ArrowDown');
    key('ArrowDown');
    expect(input.getAttribute('aria-activedescendant')).toBe(
      el.querySelectorAll('[role=option]')[2].id,
    );
    fixture.componentRef.setInput('suggestions', [SUGGESTIONS[0]]);
    fixture.detectChanges();
    const id = input.getAttribute('aria-activedescendant');
    expect(id).toBe(el.querySelector('[role=option]')!.id);
    expect(document.getElementById(id!)).not.toBeNull();
  });

  it('opens with ArrowDown and closes with Escape without touching the tags', () => {
    const { fixture, el, key } = setup({ value: ['x'] });
    key('ArrowDown');
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
    key('Escape');
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(fixture.componentInstance.value()).toEqual(['x']);
  });

  it('does not swallow Escape when no list is visible so a parent modal can close', () => {
    const { key } = setup({ suggestions: [] });
    const event = key('Escape');
    expect(event.defaultPrevented).toBe(false);
  });

  it('marks only the active suggestion as aria-selected', () => {
    const { el, type, key } = setup();
    type('a');
    const selectedStates = () =>
      Array.from(el.querySelectorAll('[role=option]')).map(o => o.getAttribute('aria-selected'));
    expect(selectedStates()).toEqual(['false', 'false', 'false']);
    key('ArrowDown');
    key('ArrowDown');
    expect(selectedStates()).toEqual(['false', 'true', 'false']);
  });

  it('removes a tag from its button, announces it and keeps the focus in the field', () => {
    const { fixture, el, input, tags, status } = setup({ value: ['a', 'b'] });
    const remove = el.querySelectorAll<HTMLButtonElement>('.tag-remove');
    expect(remove[1].getAttribute('aria-label')).toBe('Quitar etiqueta: b');
    remove[0].click();
    fixture.detectChanges();
    expect(tags()).toEqual(['b']);
    expect(fixture.componentInstance.value()).toEqual(['b']);
    expect(status()).toContain('Etiqueta quitada: a');
    expect(document.activeElement).toBe(input);
  });

  it('removes the last tag with Backspace only when the field is empty', () => {
    const { fixture, type, key } = setup({ suggestions: [], value: ['a', 'b'] });
    type('x');
    expect(key('Backspace').defaultPrevented).toBe(false);
    expect(fixture.componentInstance.value()).toEqual(['a', 'b']);
    type('');
    key('Backspace');
    expect(fixture.componentInstance.value()).toEqual(['a']);
  });

  it('stops at maxTags, announces the limit and shows the counter', () => {
    const { fixture, el, type, key, status } = setup({
      suggestions: [],
      maxTags: 2,
      value: ['a', 'b'],
    });
    type('c');
    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['a', 'b']);
    expect(status()).toContain('Máximo de etiquetas alcanzado');
    expect(el.querySelector('.counter')?.textContent?.trim()).toBe('2/2');
  });

  it('keeps the typed draft when a suggestion is picked at the limit', () => {
    const { fixture, input, type, status } = setup({ maxTags: 1, value: ['a'] });
    type('ang');
    fixture.componentInstance.pick(SUGGESTIONS[0]);
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['a']);
    expect(input.value).toBe('ang');
    expect(status()).toContain('Máximo de etiquetas alcanzado');
  });

  it('shows a loading note and marks the list busy', () => {
    const { el, type } = setup({ loading: true, suggestions: [] });
    type('a');
    expect(el.querySelector('.loading')?.textContent).toContain('Cargando sugerencias');
    expect(el.querySelector('[role=status]')?.textContent).toContain('Cargando sugerencias');
  });

  it('does nothing when disabled', () => {
    const { fixture, el, input } = setup({ disabled: true, value: ['a'] });
    expect(input.disabled).toBe(true);
    expect((el.querySelector('.tag-remove') as HTMLButtonElement).disabled).toBe(true);
    fixture.componentInstance.remove(0);
    expect(fixture.componentInstance.value()).toEqual(['a']);
  });

  it('points aria-controls only at a listbox that is in the DOM', () => {
    const { fixture, input, type } = setup({ loading: true, suggestions: [] });
    type('a');
    // Loading with nothing to list: the popup shows a note but there is no listbox yet.
    expect(input.getAttribute('aria-expanded')).toBe('true');
    expect(input.getAttribute('aria-controls')).toBeNull();
    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('suggestions', SUGGESTIONS);
    fixture.detectChanges();
    const id = input.getAttribute('aria-controls');
    expect(id).toBeTruthy();
    expect(document.getElementById(id!)?.getAttribute('role')).toBe('listbox');
  });

  it('does not let suggestions that arrive later be picked by Enter after a closed ArrowDown', () => {
    const { fixture, input, type, key } = setup({ loading: true, suggestions: [] });
    type('re');
    key('Escape'); // closes the list while the request is still in flight
    expect(input.getAttribute('aria-expanded')).toBe('false');
    key('ArrowDown'); // opens it again with nothing to highlight
    expect(fixture.componentInstance.activeIndex()).toBe(-1);
    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('suggestions', SUGGESTIONS);
    fixture.detectChanges();
    expect(input.getAttribute('aria-activedescendant')).toBeNull();
    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['re']);
  });

  it('closes the list when focus leaves the component', () => {
    const { fixture, el, type } = setup();
    type('a');
    const spy = vi.fn();
    el.addEventListener('focusout', spy);
    el.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: document.body }));
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('keeps activeIndex at -1 on arrow keys while loading with no suggestions and focuses input on chip click', () => {
    const { fixture, el, input, type, key } = setup({
      loading: true,
      suggestions: [],
      value: ['angular'],
    });
    type('a');
    key('ArrowDown');
    key('ArrowUp');
    expect(fixture.componentInstance.activeIndex()).toBe(-1);
    input.blur();
    (el.querySelector('.tag-text') as HTMLElement).click();
    fixture.detectChanges();
    expect(document.activeElement).toBe(input);
  });

  it('supports custom separators such as Enter only to allow commas in tags', () => {
    const { fixture, input, type, key, tags } = setup({ separators: ['Enter'], suggestions: [] });
    type('foo(a, b)');
    expect(input.value).toBe('foo(a, b)');
    expect(fixture.componentInstance.value()).toEqual([]);

    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['foo(a, b)']);
    expect(tags()).toEqual(['foo(a, b)']);
    expect(input.value).toBe('');
  });

  it('keeps commas in tags when separators only has Enter', () => {
    const { fixture, input, type, key } = setup({ separators: ['Enter'], suggestions: [] });
    type('sum(1, 2)');
    expect(input.value).toBe('sum(1, 2)');
    expect(fixture.componentInstance.value()).toEqual([]);

    key('Enter');
    expect(fixture.componentInstance.value()).toEqual(['sum(1, 2)']);
  });

  it('renders a visible Add button when addLabel is provided and commits on click', () => {
    const { fixture, el, input, type, tags } = setup({ addLabel: 'Agregar', suggestions: [] });
    const addBtn = el.querySelector('.tag-add-btn') as HTMLButtonElement;
    expect(addBtn).toBeTruthy();
    expect(addBtn.textContent?.trim()).toBe('Agregar');
    expect(addBtn.disabled).toBe(true);

    type('my-tag');
    expect(addBtn.disabled).toBe(false);

    addBtn.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.value()).toEqual(['my-tag']);
    expect(tags()).toEqual(['my-tag']);
    expect(input.value).toBe('');
    expect(addBtn.disabled).toBe(true);
    expect(document.activeElement).toBe(input);
  });

  it('applies is-mono class to host and tag box when mono input is true', () => {
    const { el } = setup({ mono: true });
    expect(el.classList.contains('is-mono')).toBe(true);
    expect(el.querySelector('.tpi-tag-box')?.classList.contains('is-mono')).toBe(true);
  });
  describe('separators review fixes', () => {
    it('does not block the form submit on Enter when Enter is not a separator', () => {
      const { type, key, fixture } = setup({ separators: [','] });
      type('draft');
      const event = key('Enter');
      expect(event.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.value()).toEqual([]);
    });

    it('treats multi-character separators as key names, not regex substrings', () => {
      const { type, key, fixture } = setup({ separators: ['Tab', 'Enter'] });
      type('Table');
      expect(fixture.componentInstance.value()).toEqual([]);
      const event = key('Tab');
      expect(event.defaultPrevented).toBe(true);
      expect(fixture.componentInstance.value()).toEqual(['Table']);
    });

    it('escapes regex characters of single-character separators', () => {
      const { type, fixture } = setup({ separators: ['.'] });
      type('abc');
      expect(fixture.componentInstance.value()).toEqual([]);
      type('a.');
      expect(fixture.componentInstance.value()).toEqual(['a']);
    });
  });
});
