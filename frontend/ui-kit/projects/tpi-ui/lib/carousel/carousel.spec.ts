import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCarousel } from './carousel';

describe('GenericCarousel', () => {
  const OPTIONS = [
    { value: 'easy', label: 'Easy' },
    { value: 'medium', label: 'Medium' },
    { value: 'hard', label: 'Hard', disabled: true },
    { value: 'expert', label: 'Expert' },
  ];

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCarousel);
    fixture.componentRef.setInput('label', 'Difficulty');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.componentRef.setInput('value', 'easy');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const list = el.querySelector<HTMLElement>('[role="listbox"]')!;
    const key = (name: string) => {
      list.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true }));
      fixture.detectChanges();
    };
    const options = () => Array.from(el.querySelectorAll<HTMLElement>('[role="option"]'));
    const arrow = (side: 'prev' | 'next') => el.querySelector<HTMLButtonElement>(`.arrow.${side}`)!;
    return {
      fixture,
      el,
      list,
      key,
      options,
      arrow,
      value: () => fixture.componentInstance.value(),
    };
  }

  describe('semantics', () => {
    it('should expose a labelled listbox with selectable options', () => {
      const { list, options } = setup({ value: 'medium' });
      expect(list.getAttribute('aria-label')).toBe('Difficulty');
      expect(list.getAttribute('tabindex')).toBe('0');
      expect(options().map(o => o.getAttribute('aria-selected'))).toEqual([
        'false',
        'true',
        'false',
        'false',
      ]);
      expect(list.getAttribute('aria-activedescendant')).toBe(options()[1].id);
      expect(options()[2].getAttribute('aria-disabled')).toBe('true');
    });

    it('should give every option a unique id, also across instances', () => {
      const ids = [...setup().options(), ...setup().options()].map(o => o.id);
      expect(new Set(ids).size).toBe(ids.length);
    });

    it('should not set an active descendant without a valid value', () => {
      expect(setup({ value: 'nope' }).list.hasAttribute('aria-activedescendant')).toBe(false);
    });

    it('should keep the arrows as named buttons outside the tab order', () => {
      const { arrow } = setup({ previousLabel: 'Anterior', nextLabel: 'Siguiente' });
      expect(arrow('prev').getAttribute('aria-label')).toBe('Anterior');
      expect(arrow('next').getAttribute('aria-label')).toBe('Siguiente');
      expect(arrow('prev').tabIndex).toBe(-1);
      expect(arrow('next').tabIndex).toBe(-1);
    });
  });

  describe('keyboard', () => {
    it('should move with ArrowRight and ArrowLeft, skipping disabled options', () => {
      const { key, value } = setup();
      key('ArrowRight');
      expect(value()).toBe('medium');
      key('ArrowRight');
      expect(value()).toBe('expert');
      key('ArrowLeft');
      expect(value()).toBe('medium');
    });

    it('should jump with Home and End to the first and last enabled option', () => {
      const { key, value } = setup({ value: 'medium' });
      key('End');
      expect(value()).toBe('expert');
      key('Home');
      expect(value()).toBe('easy');
    });

    it('should prevent the default of handled keys only', () => {
      const { list } = setup();
      const handled = new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true });
      const ignored = new KeyboardEvent('keydown', { key: 'a', cancelable: true });
      list.dispatchEvent(handled);
      list.dispatchEvent(ignored);
      expect(handled.defaultPrevented).toBe(true);
      expect(ignored.defaultPrevented).toBe(false);
    });

    it('should do nothing when disabled and leave the list out of the tab order', () => {
      const { key, value, list } = setup({ disabled: true });
      key('ArrowRight');
      expect(value()).toBe('easy');
      expect(list.hasAttribute('tabindex')).toBe(false);
      expect(list.getAttribute('aria-disabled')).toBe('true');
    });

    it('should start from the first or last option when nothing is selected', () => {
      const first = setup({ value: '' });
      first.key('ArrowRight');
      expect(first.value()).toBe('easy');
      const last = setup({ value: '' });
      last.key('ArrowLeft');
      expect(last.value()).toBe('expert');
    });
  });

  describe('loop', () => {
    it('should wrap around by default', () => {
      const { key, value } = setup({ value: 'expert' });
      key('ArrowRight');
      expect(value()).toBe('easy');
      key('ArrowLeft');
      expect(value()).toBe('expert');
    });

    it('should stop at the ends and disable the arrows without loop', () => {
      const { key, value, arrow, fixture } = setup({ loop: false });
      expect(arrow('prev').disabled).toBe(true);
      key('ArrowLeft');
      expect(value()).toBe('easy');
      key('End');
      fixture.detectChanges();
      expect(arrow('next').disabled).toBe(true);
      key('ArrowRight');
      expect(value()).toBe('expert');
    });

    it('should not move with a single option', () => {
      const { key, value } = setup({ options: [{ value: 'only', label: 'Only' }], value: 'only' });
      key('ArrowRight');
      expect(value()).toBe('only');
    });

    it('should handle an empty list', () => {
      const { key, options } = setup({ options: [], value: '' });
      key('ArrowRight');
      key('End');
      expect(options()).toHaveLength(0);
    });
  });

  describe('pointer shortcuts', () => {
    it('should select an option on click, unless it is disabled', () => {
      const { options, value, fixture } = setup();
      options()[3].click();
      expect(value()).toBe('expert');
      options()[2].click();
      fixture.detectChanges();
      expect(value()).toBe('expert');
    });

    it('should not react to clicks when disabled', () => {
      const { options, value } = setup({ disabled: true });
      options()[1].click();
      expect(value()).toBe('easy');
    });

    it('should move with the arrow buttons', () => {
      const { arrow, value, fixture } = setup();
      arrow('next').click();
      fixture.detectChanges();
      expect(value()).toBe('medium');
      arrow('prev').click();
      fixture.detectChanges();
      expect(value()).toBe('easy');
    });

    it('should move with a horizontal wheel and ignore a vertical one while unfocused', () => {
      const { list, value } = setup();
      const vertical = new WheelEvent('wheel', { deltaY: 100, cancelable: true });
      list.dispatchEvent(vertical);
      expect(value()).toBe('easy');
      expect(vertical.defaultPrevented).toBe(false);
      const horizontal = new WheelEvent('wheel', { deltaX: 100, cancelable: true });
      list.dispatchEvent(horizontal);
      expect(value()).toBe('medium');
      expect(horizontal.defaultPrevented).toBe(true);
    });

    it('should drive the value with a vertical wheel while focused', () => {
      const { list, value } = setup();
      list.focus();
      list.dispatchEvent(new WheelEvent('wheel', { deltaY: 100, cancelable: true }));
      expect(value()).toBe('medium');
    });

    it('should take one step per wheel flick', () => {
      const { list, value } = setup();
      for (let i = 0; i < 3; i++) {
        list.dispatchEvent(new WheelEvent('wheel', { deltaX: 100, cancelable: true }));
      }
      expect(value()).toBe('medium');
    });

    function drag(list: HTMLElement, from: number, to: number) {
      const at = (type: string, x: number) =>
        list.dispatchEvent(new MouseEvent(type, { clientX: x, bubbles: true }));
      at('pointerdown', from);
      at('pointermove', to);
      at('pointerup', to);
    }

    it('should step by a drag to the left and to the right', () => {
      const { list, value, fixture } = setup({ value: 'medium' });
      drag(list, 200, 160);
      fixture.detectChanges();
      expect(value()).toBe('expert');
      drag(list, 100, 140);
      fixture.detectChanges();
      expect(value()).toBe('medium');
    });

    it('should ignore a tiny movement and not treat it as a drag', () => {
      const { list, value } = setup();
      drag(list, 100, 102);
      expect(value()).toBe('easy');
    });

    it('should not select the option under the pointer after a drag', () => {
      vi.useFakeTimers();
      const { list, options, value, fixture } = setup();
      drag(list, 200, 100);
      fixture.detectChanges();
      const after = value();
      options()[0].click();
      expect(value()).toBe(after);
      vi.runAllTimers();
      vi.useRealTimers();
    });

    it('should drop a cancelled drag without moving', () => {
      const { list, value } = setup();
      list.dispatchEvent(new MouseEvent('pointerdown', { clientX: 200, bubbles: true }));
      list.dispatchEvent(new MouseEvent('pointermove', { clientX: 100, bubbles: true }));
      list.dispatchEvent(new Event('pointercancel'));
      list.dispatchEvent(new MouseEvent('pointerup', { clientX: 100, bubbles: true }));
      expect(value()).toBe('easy');
    });
  });
});
