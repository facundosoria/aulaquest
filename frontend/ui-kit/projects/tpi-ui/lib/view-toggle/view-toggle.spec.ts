import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericViewToggle } from './view-toggle';

describe('GenericViewToggle', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericViewToggle);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const buttons: HTMLButtonElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('button'),
    );
    return { fixture, buttons };
  }

  it('should start on cards and mark it as checked', () => {
    const { fixture, buttons } = setup();
    expect(fixture.componentInstance.mode()).toBe('cards');
    expect(buttons.map(b => b.getAttribute('role'))).toEqual(['radio', 'radio']);
    expect(buttons.map(b => b.getAttribute('aria-checked'))).toEqual(['true', 'false']);
  });

  it('should keep a single tab stop on the checked option', () => {
    const { fixture, buttons } = setup();
    expect(buttons.map(b => b.getAttribute('tabindex'))).toEqual(['0', '-1']);
    fixture.componentRef.setInput('mode', 'list');
    fixture.detectChanges();
    expect(buttons.map(b => b.getAttribute('tabindex'))).toEqual(['-1', '0']);
  });

  describe('keyboard', () => {
    function press(button: HTMLButtonElement, key: string, init: KeyboardEventInit = {}) {
      const event = new KeyboardEvent('keydown', {
        key,
        bubbles: true,
        cancelable: true,
        ...init,
      });
      button.dispatchEvent(event);
      return event;
    }

    it.each(['ArrowRight', 'ArrowDown'])('should pick list and focus it on %s', key => {
      const { fixture, buttons } = setup();
      document.body.appendChild(fixture.nativeElement);
      expect(press(buttons[0], key).defaultPrevented).toBe(true);
      expect(fixture.componentInstance.mode()).toBe('list');
      expect(document.activeElement).toBe(buttons[1]);
      fixture.nativeElement.remove();
    });

    it.each(['ArrowLeft', 'ArrowUp'])('should pick cards and focus it on %s', key => {
      const { fixture, buttons } = setup({ mode: 'list' });
      document.body.appendChild(fixture.nativeElement);
      expect(press(buttons[1], key).defaultPrevented).toBe(true);
      expect(fixture.componentInstance.mode()).toBe('cards');
      expect(document.activeElement).toBe(buttons[0]);
      fixture.nativeElement.remove();
    });

    it('should leave other keys and browser shortcuts alone', () => {
      const { fixture, buttons } = setup();
      expect(press(buttons[0], 'Tab').defaultPrevented).toBe(false);
      expect(press(buttons[0], 'ArrowRight', { altKey: true }).defaultPrevented).toBe(false);
      expect(fixture.componentInstance.mode()).toBe('cards');
    });
  });

  it('should switch the mode model on click', () => {
    const { fixture, buttons } = setup();
    buttons[1].click();
    expect(fixture.componentInstance.mode()).toBe('list');
  });

  it('should use the default labels and allow overriding them', () => {
    expect(setup().buttons[0].textContent).toContain('Cards');
    expect(setup({ cardsLabel: 'Tarjetas' }).buttons[0].textContent).toContain('Tarjetas');
  });

  describe('size', () => {
    const group = (inputs: Record<string, unknown>) =>
      setup(inputs).fixture.nativeElement.querySelector('[role="radiogroup"]') as HTMLElement;

    it('should default to the compact toggle, keeping the current render', () => {
      expect(setup().fixture.componentInstance.size()).toBe('compact');
      expect(group({}).classList.contains('tpi-view-toggle-control')).toBe(false);
    });

    it('should mark the toggle as control height when asked', () => {
      expect(group({ size: 'control' }).classList.contains('tpi-view-toggle-control')).toBe(true);
    });

    it('should keep switching modes and the group semantics at control size', () => {
      const { fixture, buttons } = setup({ size: 'control' });
      buttons[1].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.mode()).toBe('list');
      expect(buttons.map(b => b.getAttribute('aria-checked'))).toEqual(['false', 'true']);
      expect(fixture.nativeElement.querySelector('[role="radiogroup"]')).toBeTruthy();
    });
  });

  it('should expose an overridable accessible name on the group', () => {
    const group = (i: Record<string, unknown>) =>
      setup(i)
        .fixture.nativeElement.querySelector('[role="radiogroup"]')
        .getAttribute('aria-label');
    expect(group({})).toBe('Cómo ver la lista');
    expect(group({ groupLabel: 'List layout' })).toBe('List layout');
  });
});
