import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCombobox } from './combobox';

const OPTIONS = [
  { value: '', label: 'Todos' },
  { value: 'manager', label: 'Gestor' },
  { value: 'teacher', label: 'Profesor' },
];

describe('GenericCombobox', () => {
  function setup() {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('label', 'Permiso:');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const trigger = el.querySelector('button') as HTMLButtonElement;
    const key = (k: string) => {
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true }));
      fixture.detectChanges();
    };
    return { fixture, el, trigger, key };
  }

  it('should show the label prefix and the selected text', () => {
    const { fixture, el } = setup();
    fixture.componentRef.setInput('value', 'manager');
    fixture.detectChanges();
    expect(el.querySelector('.tpi-combobox-label')?.textContent).toBe('Permiso:');
    expect(el.querySelector('.tpi-combobox-selected-text')?.textContent).toBe('Gestor');
  });

  it('should open on click and pick an option', () => {
    const { fixture, el, trigger } = setup();
    trigger.click();
    fixture.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    (el.querySelectorAll('[role=option]')[2] as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('teacher');
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('should move with arrows, pick with Enter and close with Escape', () => {
    const { fixture, el, key } = setup();
    key('ArrowDown');
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
    key('ArrowDown');
    key('Enter');
    expect(fixture.componentInstance.value()).toBe('manager');
    key('ArrowDown');
    key('Escape');
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('should keep aria-activedescendant on an option that still exists when the options shrink', () => {
    const { fixture, el, trigger, key } = setup();
    key('ArrowDown');
    key('ArrowDown');
    key('ArrowDown');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(
      el.querySelectorAll('[role=option]')[2].id,
    );
    fixture.componentRef.setInput('options', [OPTIONS[0]]);
    fixture.detectChanges();
    const remaining = el.querySelectorAll('[role=option]');
    expect(remaining).toHaveLength(1);
    expect(trigger.getAttribute('aria-activedescendant')).toBe(remaining[0].id);
  });

  it('should not open while disabled', () => {
    const { fixture, el, trigger } = setup();
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(trigger.disabled).toBe(true);
    trigger.click();
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('applies full width only when requested', () => {
    const { fixture, el } = setup();
    expect(el.querySelector('.tpi-full-width')).toBeNull();
    fixture.componentRef.setInput('fullWidth', true);
    fixture.detectChanges();
    expect(el.querySelector('.tpi-full-width')).not.toBeNull();
  });

  it('retains trigger focus through option mousedown so click can select', () => {
    const { fixture, el, trigger } = setup();
    trigger.focus();
    trigger.click();
    fixture.detectChanges();
    const option = el.querySelectorAll<HTMLElement>('[role="option"]')[2];
    const down = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    option.dispatchEvent(down);
    // jsdom does not implement the browser's mousedown default focus movement.
    if (!down.defaultPrevented) {
      trigger.dispatchEvent(
        new FocusEvent('focusout', { bubbles: true, relatedTarget: document.body }),
      );
      fixture.detectChanges();
    }
    expect(down.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(trigger);
    expect(option.isConnected).toBe(true);
    option.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('teacher');
    expect(el.querySelector('[role="listbox"]')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('preserves the public outside-click handler without permanent listeners', () => {
    const { fixture, el, trigger } = setup();
    trigger.click();
    fixture.detectChanges();
    const inside = new MouseEvent('custom-click');
    trigger.dispatchEvent(inside);
    fixture.componentInstance.onDocumentClick(inside);
    fixture.detectChanges();
    expect(el.querySelector('[role="listbox"]')).not.toBeNull();
    const outside = new MouseEvent('custom-click');
    document.body.dispatchEvent(outside);
    fixture.componentInstance.onDocumentClick(outside);
    fixture.detectChanges();
    expect(el.querySelector('[role="listbox"]')).toBeNull();
  });

  it('wires active scrolling, focusout dismissal and document cleanup', () => {
    const { fixture, el, trigger, key } = setup();
    const remove = vi.spyOn(document, 'removeEventListener');
    trigger.click();
    fixture.detectChanges();
    const option = el.querySelectorAll<HTMLElement>('[role="option"]')[2];
    const scroll = vi.fn();
    option.scrollIntoView = scroll;
    key('End');
    expect(scroll).toHaveBeenCalledWith({ block: 'nearest' });
    trigger.dispatchEvent(
      new FocusEvent('focusout', { bubbles: true, relatedTarget: document.body }),
    );
    fixture.detectChanges();
    expect(el.querySelector('[role="listbox"]')).toBeNull();
    expect(remove.mock.calls.some(([name]) => name === 'click')).toBe(true);
    trigger.click();
    fixture.detectChanges();
    remove.mockClear();
    fixture.destroy();
    expect(remove.mock.calls.some(([name]) => name === 'click')).toBe(true);
    remove.mockRestore();
  });

  it('should close on outside click', () => {
    const { fixture, el, trigger } = setup();
    trigger.click();
    fixture.detectChanges();
    document.body.click();
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  describe('field states and accessibility', () => {
    it('wires error with aria-invalid and aria-describedby', () => {
      const { fixture, el, trigger } = setup();
      fixture.componentRef.setInput('error', 'Selección obligatoria');
      fixture.detectChanges();

      expect(trigger.getAttribute('aria-invalid')).toBe('true');
      expect(trigger.classList.contains('is-invalid')).toBe(true);

      const errEl = el.querySelector('.tpi-err');
      expect(errEl).not.toBeNull();
      expect(errEl?.textContent).toContain('Selección obligatoria');
      expect(trigger.getAttribute('aria-describedby')).toBe(errEl?.id);
    });

    it('shows hint and switches to disabledHint when disabled', () => {
      const { fixture, el, trigger } = setup();
      fixture.componentRef.setInput('hint', 'Elige un rol');
      fixture.componentRef.setInput('disabledHint', 'Sin permisos para cambiar rol');
      fixture.detectChanges();

      const hintEl = el.querySelector('.tpi-hint');
      expect(hintEl?.textContent).toContain('Elige un rol');
      expect(trigger.getAttribute('aria-describedby')).toBe(hintEl?.id);

      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      expect(el.querySelector('.tpi-hint')?.textContent).toContain('Sin permisos para cambiar rol');
    });

    it('combines error and hint in aria-describedby with error first', () => {
      const { fixture, el, trigger } = setup();
      fixture.componentRef.setInput('hint', 'Ayuda');
      fixture.componentRef.setInput('error', 'Error');
      fixture.detectChanges();

      const errId = el.querySelector('.tpi-err')?.id;
      const hintId = el.querySelector('.tpi-hint')?.id;
      expect(trigger.getAttribute('aria-describedby')).toBe(`${errId} ${hintId}`);
    });

    it('renders required state with mark and aria-required', () => {
      const { fixture, el, trigger } = setup();
      fixture.componentRef.setInput('required', true);
      fixture.detectChanges();

      expect(trigger.getAttribute('aria-required')).toBe('true');
      const label = el.querySelector('.tpi-combobox-label');
      expect(label?.classList.contains('tpi-req')).toBe(true);
    });

    it('hides visible label with labelHidden while keeping accessible name', () => {
      const { fixture, el, trigger } = setup();
      fixture.componentRef.setInput('labelHidden', true);
      fixture.detectChanges();

      const label = el.querySelector('.tpi-combobox-label');
      expect(label?.classList.contains('tpi-sr-only')).toBe(true);
      expect(trigger.getAttribute('aria-label')).toBe('Permiso:');
    });

    it('supports clearable in button mode, clears selection and stops propagation', () => {
      const { fixture, el } = setup();
      fixture.componentRef.setInput('clearable', true);
      fixture.componentRef.setInput('clearLabel', 'Borrar selección');
      fixture.componentRef.setInput('value', 'manager');
      fixture.detectChanges();

      const clearBtn = el.querySelector<HTMLButtonElement>('button.tpi-combobox-clear');
      expect(clearBtn).not.toBeNull();
      expect(clearBtn?.getAttribute('aria-label')).toBe('Borrar selección');

      clearBtn?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.value()).toBe('');
      // Did not open dropdown
      expect(el.querySelector('[role="listbox"]')).toBeNull();
      // Clear button is hidden when value is empty
      expect(el.querySelector('button.tpi-combobox-clear')).toBeNull();
    });
  });
  describe('clear emissions', () => {
    it('does not emit search or query changes when the query is already empty', () => {
      const { fixture } = setup();
      fixture.componentRef.setInput('searchable', true);
      fixture.componentRef.setInput('clearable', true);
      fixture.detectChanges();
      const search: string[] = [];
      const query: string[] = [];
      fixture.componentInstance.searchChange.subscribe(v => search.push(v));
      fixture.componentInstance.queryChange.subscribe(v => query.push(v));
      fixture.componentInstance.clear();
      expect(search).toEqual([]);
      expect(query).toEqual([]);
      fixture.componentInstance.query.set('abc');
      fixture.componentInstance.clear();
      expect(search).toEqual(['']);
      expect(query).toEqual(['']);
    });
  });
});
