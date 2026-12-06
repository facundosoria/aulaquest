import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericChipSelect, GenericChipSelectOption } from './chip-select';

const OPTIONS: GenericChipSelectOption[] = [
  { value: 'forest', label: 'Forest', icon: 'star' },
  { value: 'snow', label: 'Snow', disabled: true },
  { value: 'lava', label: 'Lava', icon: 'fire' },
];

function setup(inputs: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(GenericChipSelect);
  fixture.componentRef.setInput('ariaLabel', 'Biome');
  fixture.componentRef.setInput('options', OPTIONS);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  const host = fixture.nativeElement as HTMLElement;
  const trigger = host.querySelector('button') as HTMLButtonElement;
  const key = (k: string) => {
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true }));
    fixture.detectChanges();
  };
  const options = () => Array.from(host.querySelectorAll<HTMLElement>('[role="option"]'));
  return { fixture, host, trigger, key, options };
}

describe('GenericChipSelect', () => {
  afterEach(() => vi.useRealTimers());

  it('renders the selected label, chevron, and the placeholder for an unmatched value', () => {
    const { host, fixture } = setup({ value: 'lava' });
    expect(host.querySelector('.tpi-chip-select-label')?.textContent?.trim()).toBe('Lava');
    expect(host.querySelectorAll('generic-icon.tpi-chip-select-chevron')).toHaveLength(1);
    fixture.componentRef.setInput('value', 'nope');
    fixture.componentRef.setInput('placeholder', 'Pick');
    fixture.detectChanges();
    expect(host.querySelector('.tpi-chip-select-label')?.textContent?.trim()).toBe('Pick');
  });

  it('renders the leading icon of the selected option', () => {
    const { host, fixture } = setup({ value: 'forest' });
    expect(host.querySelector('generic-icon.tpi-chip-select-icon')).not.toBeNull();
    fixture.componentRef.setInput('value', 'snow');
    fixture.detectChanges();
    expect(host.querySelector('generic-icon.tpi-chip-select-icon')).toBeNull();
  });

  it('exposes combobox and option aria attributes', () => {
    const { trigger, fixture, options } = setup({ value: 'forest' });
    expect(trigger.getAttribute('role')).toBe('combobox');
    expect(trigger.getAttribute('aria-label')).toBe('Biome');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    trigger.click();
    fixture.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    expect(trigger.getAttribute('aria-controls')).toBe(
      (fixture.nativeElement as HTMLElement).querySelector('[role="listbox"]')?.id,
    );
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[0].id);
    expect(options().map(o => o.getAttribute('aria-selected'))).toEqual(['true', 'false', 'false']);
    expect(options()[1].getAttribute('aria-disabled')).toBe('true');
  });

  it('selects an option on click and closes', () => {
    const { fixture, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    options()[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('lava');
    expect(options()).toHaveLength(0);
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('ignores clicks on disabled options', () => {
    const { fixture, trigger, options } = setup({ value: 'forest' });
    trigger.click();
    fixture.detectChanges();
    options()[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('forest');
    expect(options()).toHaveLength(3);
  });

  it('navigates with the keyboard and skips disabled options', () => {
    const { fixture, trigger, key, options } = setup({ value: 'forest' });
    key('ArrowDown');
    expect(options()).toHaveLength(3);
    key('ArrowDown');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[2].id);
    key('ArrowDown');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[0].id);
    key('End');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[2].id);
    key('Home');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[0].id);
    key('ArrowUp');
    key('Enter');
    expect(fixture.componentInstance.value()).toBe('lava');
    expect(options()).toHaveLength(0);
  });

  it('resets the typeahead buffer after 700ms (fake timers)', () => {
    vi.useFakeTimers();
    const { trigger, key, options } = setup({ value: 'forest' });
    key(' ');
    key('l');
    key('a');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[2].id);
    vi.advanceTimersByTime(800);
    key('f');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[0].id);
  });

  it('supports Space to open, typeahead, and Escape without changing the value', () => {
    vi.useFakeTimers();
    const { fixture, trigger, key, options } = setup({ value: 'forest' });
    key(' ');
    expect(options()).toHaveLength(3);
    key('l');
    expect(trigger.getAttribute('aria-activedescendant')).toBe(options()[2].id);
    key('Escape');
    expect(options()).toHaveLength(0);
    expect(fixture.componentInstance.value()).toBe('forest');
  });

  it('does not open when disabled', () => {
    const { fixture, trigger, key, options } = setup({ disabled: true });
    expect(trigger.disabled).toBe(true);
    key('ArrowDown');
    trigger.click();
    fixture.detectChanges();
    expect(options()).toHaveLength(0);
  });

  it('closes when the component is disabled while open', () => {
    const { fixture, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(options()).toHaveLength(0);
  });

  it('closes on an outside pointerdown but not on an inside one', () => {
    const { fixture, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    options()[0].dispatchEvent(new Event('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    expect(options()).toHaveLength(3);
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    expect(options()).toHaveLength(0);
  });

  it('closes when focus leaves the component', () => {
    const { fixture, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: null }));
    fixture.detectChanges();
    expect(options()).toHaveLength(0);
  });

  it('applies size and tone classes', () => {
    const { trigger } = setup({ size: 'md', tone: 'success' });
    expect(trigger.classList.contains('tpi-chip-select-md')).toBe(true);
    expect(trigger.classList.contains('tpi-chip-select-success')).toBe(true);
  });

  it('supports two-way binding through the value model', () => {
    @Component({
      imports: [GenericChipSelect],
      template: `<generic-chip-select ariaLabel="Biome" [options]="options" [(value)]="value" />`,
    })
    class Host {
      readonly options = OPTIONS;
      readonly value = signal('forest');
    }
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tpi-chip-select-label')?.textContent?.trim()).toBe('Forest');
    (el.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    (el.querySelectorAll('[role="option"]')[2] as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('lava');
    fixture.componentInstance.value.set('forest');
    fixture.detectChanges();
    expect(el.querySelector('.tpi-chip-select-label')?.textContent?.trim()).toBe('Forest');
  });

  describe('popup placement', () => {
    function place(rect: Partial<DOMRect>, size: { w: number; h: number }) {
      const fixture = TestBed.createComponent(GenericChipSelect);
      fixture.componentRef.setInput('ariaLabel', 'Biome');
      fixture.componentRef.setInput('options', OPTIONS);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const trigger = host.querySelector('button') as HTMLButtonElement;
      vi.spyOn(trigger, 'getBoundingClientRect').mockReturnValue({
        top: 0,
        left: 0,
        right: 0,
        bottom: 0,
        width: 40,
        height: 20,
        x: 0,
        y: 0,
        toJSON: () => ({}),
        ...rect,
      } as DOMRect);
      vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(600);
      vi.spyOn(document.documentElement, 'clientWidth', 'get').mockReturnValue(800);
      vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(size.w);
      vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(size.h);
      trigger.click();
      fixture.detectChanges();
      fixture.detectChanges();
      const list = host.querySelector('[role="listbox"]') as HTMLElement;
      return { list, fixture, host };
    }

    afterEach(() => vi.restoreAllMocks());

    it('flips above when there is no room below', () => {
      const { list } = place({ top: 560, bottom: 580, left: 10, right: 50 }, { w: 120, h: 100 });
      expect(list.style.top).toBe('456px');
    });

    it('clamps horizontally inside the viewport', () => {
      const { list } = place({ top: 10, bottom: 30, left: 780, right: 820 }, { w: 120, h: 100 });
      expect(list.style.left).toBe('676px');
      expect(list.style.top).toBe('34px');
    });

    it('is relative to a transformed ancestor, which becomes the fixed containing block', () => {
      const wrapper = document.createElement('div');
      wrapper.style.transform = 'translate(0, 0)';
      document.body.append(wrapper);
      vi.spyOn(wrapper, 'getBoundingClientRect').mockReturnValue({ top: 100, left: 50 } as DOMRect);
      const fixture = TestBed.createComponent(GenericChipSelect);
      wrapper.append(fixture.nativeElement);
      fixture.componentRef.setInput('ariaLabel', 'Biome');
      fixture.componentRef.setInput('options', OPTIONS);
      fixture.detectChanges();
      const trigger = (fixture.nativeElement as HTMLElement).querySelector('button')!;
      vi.spyOn(trigger, 'getBoundingClientRect').mockReturnValue({
        top: 110,
        bottom: 130,
        left: 60,
        width: 40,
      } as DOMRect);
      trigger.click();
      fixture.detectChanges();
      const list = (fixture.nativeElement as HTMLElement).querySelector(
        '[role="listbox"]',
      ) as HTMLElement;
      expect(list.style.top).toBe('34px');
      expect(list.style.left).toBe('10px');
      wrapper.remove();
    });
  });

  it('renders a configurable empty text', () => {
    const { fixture, trigger, host } = setup({ options: [] });
    trigger.click();
    fixture.detectChanges();
    expect(host.querySelector('.tpi-chip-select-empty')?.textContent?.trim()).toBe(
      'No hay opciones disponibles',
    );
    fixture.componentRef.setInput('emptyText', 'Sin opciones');
    fixture.detectChanges();
    expect(host.querySelector('.tpi-chip-select-empty')?.textContent?.trim()).toBe('Sin opciones');
  });
});
