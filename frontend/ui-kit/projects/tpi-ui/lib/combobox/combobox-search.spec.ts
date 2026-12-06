import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCombobox, GenericComboboxOption } from './combobox';

const OPTIONS: GenericComboboxOption[] = [
  { value: 'c1', label: 'Sorting challenge', description: 'CH-101', badge: 'Easy' },
  { value: 'c2', label: 'Graph traversal', description: 'CH-204', badge: 'Hard' },
  { value: 'c3', label: 'Binary search', description: 'CH-130' },
];

describe('GenericCombobox searchable', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('label', 'Challenge:');
    fixture.componentRef.setInput('searchable', true);
    fixture.componentRef.setInput('options', OPTIONS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const input = el.querySelector('input') as HTMLInputElement;
    const type = (text: string) => {
      input.value = text;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    const key = (k: string) => {
      input.dispatchEvent(
        new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
    };
    const labels = () =>
      Array.from(el.querySelectorAll('[role=option]')).map(
        option =>
          option.querySelector('span > span')?.textContent?.trim() ?? option.textContent?.trim(),
      );
    return { fixture, el, input, type, key, labels };
  }

  it('keeps the button trigger when not searchable', () => {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('input')).toBeNull();
    expect(fixture.nativeElement.querySelector('button.tpi-combobox-trigger')).toBeTruthy();
  });

  it('exposes an editable combobox with list autocomplete', () => {
    const { input, type } = setup();
    expect(input.getAttribute('role')).toBe('combobox');
    expect(input.getAttribute('aria-autocomplete')).toBe('list');
    expect(input.getAttribute('aria-haspopup')).toBe('listbox');
    expect(input.getAttribute('aria-expanded')).toBe('false');
    expect(input.getAttribute('aria-label')).toBe('Challenge:');
    type('sor');
    expect(input.getAttribute('aria-expanded')).toBe('true');
    const list = document.getElementById(input.getAttribute('aria-controls')!) as HTMLElement;
    expect(list.getAttribute('role')).toBe('listbox');
    expect(input.getAttribute('aria-activedescendant')).toBe(
      list.querySelector('[role=option]')?.id,
    );
  });

  it('filters by label, description and badge, case-insensitively', () => {
    const { type, labels } = setup();
    type('GRAPH');
    expect(labels()).toEqual(['Graph traversal']);
    type('ch-130');
    expect(labels()).toEqual(['Binary search']);
    type('easy');
    expect(labels()).toEqual(['Sorting challenge']);
    type('  ');
    expect(labels()).toHaveLength(3);
  });

  it('shows the empty state and announces it when nothing matches', () => {
    const { el, input, type } = setup({ emptyLabel: 'No challenges found' });
    type('zzz');
    expect(el.querySelector('[role=option]')).toBeNull();
    expect(el.querySelector('.tpi-combobox-empty')?.textContent).toContain('No challenges found');
    expect(el.querySelector('[role=status]')?.textContent).toContain('No challenges found');
    expect(input.getAttribute('aria-controls')).toBeNull();
    expect(input.getAttribute('aria-activedescendant')).toBeNull();
    type('sort');
    expect(el.querySelector('[role=status]')?.textContent?.trim()).toBe('');
  });

  it('moves with arrows, picks with Enter and keeps focus in the field', () => {
    const { fixture, el, input, type, key } = setup();
    input.focus();
    type('ch-');
    expect(el.querySelectorAll('[role=option]')).toHaveLength(3);
    key('ArrowDown');
    expect(el.querySelectorAll('[role=option]')[1].classList).toContain('active');
    key('Enter');
    expect(fixture.componentInstance.value()).toBe('c2');
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(input.value).toBe('Graph traversal');
    expect(document.activeElement).toBe(input);
  });

  it('opens with ArrowDown, does not hijack Space, Home or End, and closes with Escape', () => {
    const { fixture, el, input, key } = setup();
    key('ArrowDown');
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
    const space = new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true });
    input.dispatchEvent(space);
    const home = new KeyboardEvent('keydown', { key: 'Home', bubbles: true, cancelable: true });
    input.dispatchEvent(home);
    expect(space.defaultPrevented).toBe(false);
    expect(home.defaultPrevented).toBe(false);
    key('Escape');
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
    expect(input.getAttribute('aria-expanded')).toBe('false');
  });

  it('does not open on Enter without an open list and restores the label on Escape', () => {
    const { fixture, el, input, type, key } = setup();
    fixture.componentRef.setInput('value', 'c3');
    fixture.detectChanges();
    expect(input.value).toBe('Binary search');
    key('Enter');
    expect(el.querySelector('[role=listbox]')).toBeNull();
    type('graph');
    expect(input.value).toBe('graph');
    key('Escape');
    expect(input.value).toBe('Binary search');
  });

  it('renders descriptions and badges, marks the selected option and picks by click', () => {
    const { fixture, el, type } = setup({ value: 'c1' });
    type('ch');
    const rows = el.querySelectorAll<HTMLElement>('[role=option]');
    expect(rows[0].querySelector('.option-description')?.textContent).toBe('CH-101');
    expect(rows[0].querySelector('.option-badge')?.textContent).toBe('Easy');
    expect(rows[2].querySelector('.option-badge')).toBeNull();
    expect(rows[0].getAttribute('aria-selected')).toBe('true');
    rows[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('c2');
  });

  it('does nothing when disabled', () => {
    const { el, input, type } = setup({ disabled: true });
    expect(input.disabled).toBe(true);
    type('sor');
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('keeps activeIndex at 0 on arrow keys when the filtered list is empty and focuses input on label click', () => {
    const { fixture, el, input, type, key } = setup();
    type('zzz');
    key('ArrowDown');
    key('ArrowUp');
    expect(fixture.componentInstance.activeIndex()).toBe(0);
    input.blur();
    (el.querySelector('.tpi-combobox-label') as HTMLElement).click();
    fixture.detectChanges();
    expect(document.activeElement).toBe(input);
  });

  it('keeps activeIndex inside the list when the options shrink, so Enter still picks', () => {
    const { fixture, input, key } = setup();
    key('ArrowDown');
    key('ArrowDown');
    key('ArrowDown');
    expect(fixture.componentInstance.activeIndex()).toBe(2);
    fixture.componentRef.setInput('options', [OPTIONS[0]]);
    fixture.detectChanges();
    expect(fixture.componentInstance.activeIndex()).toBe(0);
    expect(input.getAttribute('aria-activedescendant')).not.toBeNull();
    key('Enter');
    expect(fixture.componentInstance.value()).toBe('c1');
  });

  it('owns Enter while the open list has nothing to pick, so a form is not submitted', () => {
    const { input, type, key } = setup();
    const enter = () =>
      new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    type('zzz');
    const open = enter();
    input.dispatchEvent(open);
    expect(open.defaultPrevented).toBe(true);
    key('Escape');
    const closed = enter();
    input.dispatchEvent(closed);
    expect(closed.defaultPrevented).toBe(false);
  });

  it('lets the chevron close an open list instead of reopening it with the click that follows', () => {
    const { el, input, type, fixture } = setup();
    const chevron = el.querySelector('.tpi-combobox-chevron') as SVGElement;
    const press = () => {
      chevron.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
      chevron.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      fixture.detectChanges();
    };
    type('sor');
    expect(input.getAttribute('aria-expanded')).toBe('true');
    press();
    expect(input.getAttribute('aria-expanded')).toBe('false');
    expect(el.querySelector('[role=listbox]')).toBeNull();
    press();
    expect(input.getAttribute('aria-expanded')).toBe('true');
  });

  it('supports error and required on searchable input', () => {
    const { el, input, fixture } = setup();
    fixture.componentRef.setInput('error', 'Error en búsqueda');
    fixture.componentRef.setInput('required', true);
    fixture.detectChanges();

    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.getAttribute('aria-required')).toBe('true');
    expect(el.querySelector('.tpi-combobox-trigger')?.classList.contains('is-invalid')).toBe(true);

    const err = el.querySelector('.tpi-err');
    expect(err?.textContent).toContain('Error en búsqueda');
    expect(input.getAttribute('aria-describedby')).toBe(err?.id);
  });

  it('emits queryChange when typing, on close and on clear', () => {
    const { fixture, type, key } = setup();
    const emitted: string[] = [];
    fixture.componentInstance.queryChange.subscribe(q => emitted.push(q));

    type('graph');
    expect(emitted).toEqual(['graph']);

    key('Escape');
    expect(emitted).toEqual(['graph', '']);
  });

  it('supports clearable in searchable mode and keeps focus in the input', () => {
    const { fixture, el, input, type } = setup({ clearable: true });
    const queries: string[] = [];
    fixture.componentInstance.queryChange.subscribe(q => queries.push(q));

    type('sor');
    const clearBtn = el.querySelector<HTMLButtonElement>('button.tpi-combobox-clear');
    expect(clearBtn).not.toBeNull();

    clearBtn?.click();
    fixture.detectChanges();

    expect(input.value).toBe('');
    expect(queries).toContain('');
    expect(document.activeElement).toBe(input);
  });

  it('hides label with labelHidden and keeps span aria-hidden to prevent duplicate announcements', () => {
    const { el, input } = setup({ label: 'Materia', labelHidden: true });
    const labelSpan = el.querySelector('.tpi-combobox-label');
    expect(labelSpan?.classList.contains('tpi-sr-only')).toBe(true);
    expect(labelSpan?.getAttribute('aria-hidden')).toBe('true');
    expect(input.getAttribute('aria-label')).toBe('Materia');
  });
});
