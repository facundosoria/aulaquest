import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStat } from './stat';

describe('GenericStat item artwork', () => {
  it('renders AI credits with decorative token artwork at the existing stat size', () => {
    const fixture = TestBed.createComponent(GenericStat);
    fixture.componentRef.setInput('label', 'AI credits');
    fixture.componentRef.setInput('value', 12);
    fixture.componentRef.setInput('itemKind', 'ai-token');
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('generic-item-icon svg');
    expect(svg.querySelectorAll(':scope > path')).toHaveLength(5);
    expect(svg.getAttribute('width')).toBe('24');
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(fixture.nativeElement.textContent).toContain('AI credits');
    expect(fixture.nativeElement.textContent).toContain('12');
  });

  it('keeps label, zero value and suffix accessible alongside decorative tiered art', () => {
    const fixture = TestBed.createComponent(GenericStat);
    for (const [key, value] of Object.entries({
      label: 'Lives',
      value: 0,
      of: '/ 5',
      itemKind: 'heart',
      itemTier: 3,
      icon: 'home',
      layout: 'inline',
    })) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Lives');
    expect(el.textContent).toContain('0');
    expect(el.textContent).toContain('/ 5');
    expect(el.querySelector('generic-item-icon svg')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('generic-icon')).toBeNull();
    expect(el.querySelector('.tpi-stat-inline')).not.toBeNull();
  });

  it('preserves generic icons and toggle behavior', () => {
    const fixture = TestBed.createComponent(GenericStat);
    fixture.componentRef.setInput('icon', 'home');
    fixture.componentRef.setInput('pressable', true);
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(fixture.nativeElement.querySelector('generic-icon')).not.toBeNull();
    button.click();
    fixture.detectChanges();
    expect(button.getAttribute('aria-pressed')).toBe('true');
  });
});

describe('GenericStat presentation inputs', () => {
  const setup = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericStat);
    fixture.componentRef.setInput('label', 'Alumnos');
    fixture.componentRef.setInput('value', 128);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    return { strip: el.querySelector('.tpi-stat-strip') as HTMLElement, el };
  };

  it('keeps the boxed strip, the regular value and the gold bar by default', () => {
    const { strip } = setup({ bar: 40 });
    expect(strip.classList).not.toContain('is-plain');
    expect(strip.classList).not.toContain('is-display');
    expect(strip.classList).not.toContain('bar-accent');
  });

  it('drops border, fill and padding with the plain appearance', () => {
    const { strip } = setup({ appearance: 'plain' });
    expect(strip.classList).toContain('is-plain');
    const style = getComputedStyle(strip);
    expect(style.borderTopWidth === '0px' || style.borderTopStyle === 'none').toBe(true);
    expect(getComputedStyle(strip.firstElementChild!).paddingTop).toBe('0px');
  });

  it('cancels the global strip margin from kit.css', () => {
    const kitRule = document.createElement('style');
    kitRule.textContent = '.tpi-stat-strip { margin-bottom: 28px; }';
    document.head.append(kitRule);
    try {
      const { strip } = setup({ appearance: 'plain' });
      expect(getComputedStyle(strip).marginBottom).toBe('0px');
    } finally {
      kitRule.remove();
    }
  });

  it('draws the value at the display size', () => {
    const { strip, el } = setup({ size: 'display' });
    expect(strip.classList).toContain('is-display');
    expect(el.querySelector('.tpi-v')?.textContent).toContain('128');
  });

  it('fills the bar with the accent instead of gold, keeping it decorative', () => {
    const { strip, el } = setup({ bar: 40, barTone: 'accent' });
    expect(strip.classList).toContain('bar-accent');
    expect(el.querySelector('.tpi-bar')?.getAttribute('aria-hidden')).toBe('true');
  });
});
