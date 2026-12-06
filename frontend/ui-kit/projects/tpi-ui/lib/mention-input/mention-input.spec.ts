import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericMentionInput, GenericMentionOption } from './mention-input';

const OPTIONS: GenericMentionOption[] = [
  { value: 'u1', label: 'Bruno Pérez', meta: 'Alumno' },
  { value: 'u2', label: 'Brenda Díaz', meta: 'Profesora' },
  { value: 'u3', label: 'Bianca Ruiz' },
];

describe('GenericMentionInput', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericMentionInput);
    fixture.componentRef.setInput('label', 'Message');
    fixture.componentRef.setInput('listLabel', 'Channel members');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const field = () => el.querySelector('input, textarea') as HTMLInputElement;
    const queries: (string | null)[] = [];
    const picks: GenericMentionOption[] = [];
    fixture.componentInstance.query.subscribe(q => queries.push(q));
    fixture.componentInstance.picked.subscribe(o => picks.push(o));
    /** Types `text` with the caret at `caret` (default: the end). */
    const type = (text: string, caret = text.length) => {
      field().value = text;
      field().setSelectionRange(caret, caret);
      field().dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    const key = (k: string) => {
      const event = new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true });
      field().dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };
    const rows = () => Array.from(el.querySelectorAll<HTMLElement>('[role=option]'));
    const give = (options: GenericMentionOption[]) => {
      fixture.componentRef.setInput('options', options);
      fixture.detectChanges();
    };
    return { fixture, el, field, queries, picks, type, key, rows, give };
  }

  it('exposes an editable combobox with a named listbox', () => {
    const { el, field, type, give } = setup();
    expect(field().getAttribute('role')).toBe('combobox');
    expect(field().getAttribute('aria-autocomplete')).toBe('list');
    expect(field().getAttribute('aria-expanded')).toBe('false');
    expect(el.querySelector('label')?.getAttribute('for')).toBe(field().id);
    type('hi @br');
    give(OPTIONS);
    expect(field().getAttribute('aria-expanded')).toBe('true');
    const list = document.getElementById(field().getAttribute('aria-controls')!) as HTMLElement;
    expect(list.getAttribute('role')).toBe('listbox');
    expect(list.getAttribute('aria-label')).toBe('Channel members');
    expect(field().getAttribute('aria-activedescendant')).toBe(list.querySelector('li')!.id);
  });

  it('emits the word after the trigger at the caret, and null outside a mention', () => {
    const { type, queries } = setup();
    type('hola');
    type('hola @');
    type('hola @Br');
    type('hola @Bru');
    type('hola @Bru ');
    expect(queries).toEqual(['', 'Br', 'Bru', null]);
  });

  it('only starts a mention after whitespace or at the start', () => {
    const { type, queries } = setup();
    type('mail@host');
    type('@');
    expect(queries).toEqual(['']);
  });

  it('reads the word at the caret, not at the end of the text', () => {
    const { type, queries } = setup();
    type('say @Br and more', 7);
    expect(queries).toEqual(['Br']);
  });

  it('honours a custom trigger', () => {
    const { type, queries } = setup({ trigger: '#' });
    type('@no #ta');
    expect(queries).toEqual(['ta']);
  });

  it('hides the list while there are no matches', () => {
    const { el, type, give, field } = setup();
    type('@zz');
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(field().getAttribute('aria-expanded')).toBe('false');
    give(OPTIONS);
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
  });

  it('renders label and meta and announces the number of suggestions', () => {
    const { el, type, give, rows } = setup();
    type('@b');
    give(OPTIONS);
    expect(rows()[0].querySelector('.option-label')?.textContent).toBe('Bruno Pérez');
    expect(rows()[0].querySelector('.option-meta')?.textContent).toBe('Alumno');
    expect(rows()[2].querySelector('.option-meta')).toBeNull();
    expect(el.querySelector('[role=status]')?.textContent).toContain('3 sugerencias');
  });

  it('clamps aria-activedescendant when the options shrink below the active index', () => {
    const { type, give, key, rows, field } = setup();
    type('@b');
    give(OPTIONS);
    key('ArrowDown');
    key('ArrowDown');
    give(OPTIONS.slice(0, 1));
    expect(field().getAttribute('aria-activedescendant')).toBe(rows()[0].id);
    expect(rows()[0].getAttribute('aria-selected')).toBe('true');
  });

  it('moves the active option with arrows, wrapping, and marks it', () => {
    const { type, give, key, rows, field } = setup();
    type('@b');
    give(OPTIONS);
    expect(rows()[0].getAttribute('aria-selected')).toBe('true');
    key('ArrowDown');
    expect(rows()[1].classList).toContain('active');
    expect(field().getAttribute('aria-activedescendant')).toBe(rows()[1].id);
    key('ArrowUp');
    key('ArrowUp');
    expect(rows()[2].classList).toContain('active');
    key('ArrowDown');
    expect(rows()[0].classList).toContain('active');
  });

  it('picks with Enter, writes "@label " over the word and keeps focus in the field', () => {
    const { fixture, field, type, give, key, picks, queries } = setup();
    field().focus();
    type('hi @Br please', 6);
    give(OPTIONS);
    key('ArrowDown');
    expect(key('Enter').defaultPrevented).toBe(true);
    expect(field().value).toBe('hi @Brenda Díaz please');
    expect(field().selectionStart).toBe('hi @Brenda Díaz '.length);
    expect(fixture.componentInstance.value()).toBe('hi @Brenda Díaz please');
    expect(picks).toEqual([OPTIONS[1]]);
    expect(queries.at(-1)).toBeNull();
    expect(document.activeElement).toBe(field());
  });

  it('replaces the rest of the word when the caret is in the middle of it', () => {
    const { fixture, field, type, give, key } = setup();
    field().focus();
    type('hi @bruno please', 7); // hi @bru|no please
    give(OPTIONS);
    key('Enter');
    expect(field().value).toBe('hi @Bruno Pérez please');
    expect(field().selectionStart).toBe('hi @Bruno Pérez '.length);
    expect(fixture.componentInstance.value()).toBe('hi @Bruno Pérez please');
  });

  it('keeps the punctuation after the word and adds no space before it', () => {
    const { fixture, field, type, give, key } = setup();
    field().focus();
    type('hi @bru, please', 7); // hi @bru|, please
    give(OPTIONS);
    key('Enter');
    expect(field().value).toBe('hi @Bruno Pérez, please');
    expect(field().selectionStart).toBe('hi @Bruno Pérez'.length);
    expect(fixture.componentInstance.value()).toBe('hi @Bruno Pérez, please');
  });

  it('stops the replaced rest of the word at the first punctuation mark', () => {
    const { field, type, give, key } = setup();
    field().focus();
    type('@bruno! ok', 4); // @bru|no! ok
    give(OPTIONS);
    key('Enter');
    expect(field().value).toBe('@Bruno Pérez! ok');
  });

  it('replaces the accented rest of the word as well', () => {
    const { field, type, give, key } = setup();
    field().focus();
    type('@péreZ ok', 3); // @pé|reZ ok
    give(OPTIONS);
    key('Enter');
    expect(field().value).toBe('@Bruno Pérez ok');
  });

  it('adds the trailing space when the word is the last thing in the field', () => {
    const { field, type, give, key } = setup();
    field().focus();
    type('@bru');
    give(OPTIONS);
    key('Enter');
    expect(field().value).toBe('@Bruno Pérez ');
    expect(field().selectionStart).toBe('@Bruno Pérez '.length);
  });

  it('picks with Tab and with the pointer without moving focus', () => {
    const first = setup();
    first.field().focus();
    first.type('@b');
    first.give(OPTIONS);
    expect(first.key('Tab').defaultPrevented).toBe(true);
    expect(first.field().value).toBe('@Bruno Pérez ');

    const second = setup();
    second.field().focus();
    second.type('@b');
    second.give(OPTIONS);
    const down = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    second.rows()[2].dispatchEvent(down);
    expect(down.defaultPrevented).toBe(true);
    second.rows()[2].click();
    second.fixture.detectChanges();
    expect(second.field().value).toBe('@Bianca Ruiz ');
    expect(second.picks).toEqual([OPTIONS[2]]);
    expect(document.activeElement).toBe(second.field());
  });

  it('closes only the list with Escape and reopens it when the word changes', () => {
    const { el, type, give, key, field } = setup();
    type('@b');
    give(OPTIONS);
    const escape = key('Escape');
    expect(escape.defaultPrevented).toBe(true);
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(field().getAttribute('aria-expanded')).toBe('false');
    type('@br');
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
  });

  it('does not intercept keys when the list is closed', () => {
    const { key } = setup();
    expect(key('Enter').defaultPrevented).toBe(false);
    expect(key('Escape').defaultPrevented).toBe(false);
  });

  it('keeps options out of the tab order', () => {
    const { type, give, rows } = setup();
    type('@b');
    give(OPTIONS);
    expect(rows().every(row => row.tabIndex === -1 || !row.hasAttribute('tabindex'))).toBe(true);
  });

  it('supports a multi-line textarea', () => {
    const { el, type, queries } = setup({ multiline: true, rows: 5 });
    const area = el.querySelector('textarea') as HTMLTextAreaElement;
    expect(area.rows).toBe(5);
    expect(area.getAttribute('role')).toBe('combobox');
    type('line one\n@Br');
    expect(queries).toEqual(['Br']);
  });

  it('drops the mention when a vertical key moves the caret to another line', () => {
    const { el, type, queries } = setup({ multiline: true });
    const area = el.querySelector('textarea') as HTMLTextAreaElement;
    const release = (key: string, caret: number) => {
      area.setSelectionRange(caret, caret);
      area.dispatchEvent(new KeyboardEvent('keyup', { key, bubbles: true }));
    };
    type('line one\n@Br');
    expect(queries.at(-1)).toBe('Br');
    release('ArrowUp', 3); // line one, away from the mention
    expect(queries.at(-1)).toBeNull();
    release('ArrowDown', 'line one\n@Br'.length);
    expect(queries.at(-1)).toBe('Br');
    release('PageUp', 0);
    expect(queries.at(-1)).toBeNull();
  });

  it('names the field with ariaLabel when there is no visible label', () => {
    const { field } = setup({ label: '', ariaLabel: 'Write a message' });
    expect(field().getAttribute('aria-label')).toBe('Write a message');
  });

  it('shows nothing when disabled', () => {
    const { el, field, type, give } = setup({ disabled: true });
    expect(field().disabled).toBe(true);
    type('@b');
    give(OPTIONS);
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('closes the list and emits null query when value is cleared programmatically', () => {
    const { fixture, el, type, give, queries } = setup();
    type('hi @br');
    give(OPTIONS);
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
    fixture.componentRef.setInput('value', '');
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(queries.at(-1)).toBeNull();
  });
});
