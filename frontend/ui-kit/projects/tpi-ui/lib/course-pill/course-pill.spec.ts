import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCoursePill } from './course-pill';

describe('GenericCoursePill', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCoursePill);
    fixture.componentRef.setInput('courseName', 'Programación 5');
    fixture.componentRef.setInput('level', 6);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector('button') as HTMLButtonElement;
    return { fixture, root, button };
  }

  it('reads the whole chip in a single accessible name', () => {
    const { button } = setup({ lives: 2, coins: 120 });
    expect(button.getAttribute('aria-label')).toBe(
      '6 Programación 5: nivel 6, 2 vidas, 120 monedas, cambiar de curso',
    );
  });

  it('shows the level, the name, the lives and the coins', () => {
    const { root } = setup({ lives: 2, coins: 1200 });
    expect(root.querySelector('.level')?.textContent?.trim()).toBe('6');
    expect(root.querySelector('.name')?.textContent?.trim()).toBe('Programación 5');
    expect(root.querySelector('.lives')?.textContent?.trim()).toBe('2');
    expect(root.querySelector('.coins')?.textContent?.trim()).toBe('1.200');
  });

  it('starts the accessible name with the visible text in its visible order', () => {
    const { root, button } = setup({ lives: 2 });
    const visible = `${root.querySelector('.level')?.textContent?.trim()} ${root
      .querySelector('.name')
      ?.textContent?.trim()}`;
    expect(button.getAttribute('aria-label')?.startsWith(visible)).toBe(true);
  });

  it('keeps the full course name in the accessible name', () => {
    const long = 'Introducción a la Programación Orientada a Objetos';
    const { button } = setup({ courseName: long });
    expect(button.getAttribute('aria-label')).toContain(long);
    expect(button.querySelector('.name')?.getAttribute('title')).toBe(long);
  });

  it('hides each block and its separator when the value is null', () => {
    const { root, button } = setup();
    expect(root.querySelector('.lives')).toBeNull();
    expect(root.querySelector('.coins')).toBeNull();
    expect(button.getAttribute('aria-label')).toBe('6 Programación 5: nivel 6, cambiar de curso');
  });

  it('greys the heart when there are no lives left and still shows the 0', () => {
    const { root, button } = setup({ lives: 0 });
    const lives = root.querySelector('.lives') as HTMLElement;
    expect(lives.classList).toContain('empty');
    expect(lives.textContent?.trim()).toBe('0');
    expect(button.getAttribute('aria-label')).toContain('0 vidas');
  });

  it('uses the singular for one life and one coin', () => {
    const { button } = setup({ lives: 1, coins: 1 });
    expect(button.getAttribute('aria-label')).toContain('1 vida, 1 moneda');
  });

  it('reflects expanded and links the menu it controls', () => {
    const { fixture, button } = setup();
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(button.hasAttribute('aria-controls')).toBe(false);
    fixture.componentRef.setInput('expanded', true);
    fixture.componentRef.setInput('controls', 'course-menu');
    fixture.detectChanges();
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(button.getAttribute('aria-controls')).toBe('course-menu');
  });

  it('emits menuToggle when activated', () => {
    const { fixture, button } = setup();
    let toggles = 0;
    fixture.componentInstance.menuToggle.subscribe(() => toggles++);
    button.click();
    expect(toggles).toBe(1);
  });

  it('hides the visible parts from assistive technology', () => {
    const { root } = setup({ lives: 2, coins: 120 });
    for (const part of root.querySelectorAll('button > *')) {
      expect(part.getAttribute('aria-hidden')).toBe('true');
    }
  });

  it('accepts text overrides', () => {
    const { button } = setup({
      lives: 3,
      labels: { level: 'level', lives: (n: number) => `${n} lives`, switchCourse: 'switch course' },
    });
    expect(button.getAttribute('aria-label')).toBe(
      '6 Programación 5: level 6, 3 lives, switch course',
    );
  });

  it('shows only the course name when there is no level, lives or coins (a professor)', () => {
    const { root, button } = setup({ level: null });
    expect(root.querySelector('.level')).toBeNull();
    expect(root.querySelector('.name')?.textContent?.trim()).toBe('Programación 5');
    expect(button.getAttribute('aria-label')).toBe('Programación 5: cambiar de curso');
  });

  it('treats an undefined level as hidden, like lives and coins', () => {
    const { root } = setup({ level: undefined });
    expect(root.querySelector('.level')).toBeNull();
  });

  it('reads lives and coins without a level', () => {
    const { button } = setup({ level: null, lives: 2, coins: 120 });
    expect(button.getAttribute('aria-label')).toBe(
      'Programación 5: 2 vidas, 120 monedas, cambiar de curso',
    );
  });

  it('shows a numeric level as given, as before', () => {
    const { root } = setup({ level: 12 });
    expect(root.querySelector('.level')?.textContent?.trim()).toBe('12');
  });

  it('starts the accessible name with the visible text without a level too', () => {
    const { root, button } = setup({ level: null, lives: 2 });
    const visible = root.querySelector('.name')?.textContent?.trim() ?? '';
    expect(root.querySelector('.level')).toBeNull();
    expect(button.getAttribute('aria-label')?.startsWith(`${visible}:`)).toBe(true);
  });

  it('treats undefined lives and coins as hidden instead of crashing', () => {
    const { root, button } = setup({ lives: undefined, coins: undefined });
    expect(root.querySelector('.lives')).toBeNull();
    expect(root.querySelector('.coins')).toBeNull();
    expect(button.getAttribute('aria-label')).toBe('6 Programación 5: nivel 6, cambiar de curso');
  });

  it('clamps negative and fractional counts to whole numbers', () => {
    const { root, button } = setup({ lives: -1, coins: 120.7 });
    expect(root.querySelector('.lives')?.textContent?.trim()).toBe('0');
    expect(root.querySelector('.coins')?.textContent?.trim()).toBe('120');
    expect(button.getAttribute('aria-label')).toContain('0 vidas, 120 monedas');
  });

  it('keeps the default text when an override is undefined', () => {
    const { button } = setup({
      lives: 2,
      labels: { lives: undefined, switchCourse: 'switch course' },
    });
    expect(button.getAttribute('aria-label')).toBe(
      '6 Programación 5: nivel 6, 2 vidas, switch course',
    );
  });

  it('hides a non-finite count', () => {
    const { root } = setup({ lives: Number.NaN, coins: Number.POSITIVE_INFINITY });
    expect(root.querySelector('.lives')).toBeNull();
    expect(root.querySelector('.coins')).toBeNull();
  });

  it('falls back to the default texts when labels is null', () => {
    const { button } = setup({ labels: null });
    expect(button.getAttribute('aria-label')).toBe('6 Programación 5: nivel 6, cambiar de curso');
  });

  it.each([
    [9_999, '9.999'],
    [10_000, '10K'],
    [12_345, '12,3K'],
    [1_700_000, '1,7M'],
    [1_000_000_000, '1B'],
  ])('abbreviates %i as %s with compactCoins while announcing the exact count', (coins, text) => {
    const { root, button } = setup({ coins, compactCoins: true });
    expect(root.querySelector('.coins')?.textContent?.trim()).toBe(text);
    expect(button.getAttribute('aria-label')).toContain(`${coins} monedas`);
  });

  it('uses the configured locale decimal separator for compactCoins', () => {
    const { root } = setup({ coins: 12_345, compactCoins: true, locale: 'en-US' });
    expect(root.querySelector('.coins')?.textContent?.trim()).toBe('12.3K');
  });

  it('keeps the grouped number when compactCoins is off', () => {
    const { root } = setup({ coins: 12_345 });
    expect(root.querySelector('.coins')?.textContent?.trim()).toBe('12.345');
  });
});
