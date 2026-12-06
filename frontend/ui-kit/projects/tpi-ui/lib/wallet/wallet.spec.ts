import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericWallet } from './wallet';

describe('GenericWallet', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    const fixture = TestBed.createComponent(GenericWallet);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('should show the amount with the default unit and the kit chip class', () => {
    const el = render({ amount: 1240 });
    expect(el.classList).toContain('tpi-wallet');
    expect(el.textContent).toContain('1240 monedas');
    expect(el.querySelector('generic-item-icon')).not.toBeNull();
  });

  it('should show a formatted string and a custom unit', () => {
    expect(render({ amount: '1.240', unit: 'puntos' }).textContent).toContain('1.240 puntos');
  });

  it.each([
    undefined,
    0,
    '0',
    '0.00',
    '0,00',
    '0.000,00',
    '0,000.00',
    '0 000,00',
    Number.NaN,
    Number.POSITIVE_INFINITY,
    '',
  ])('hides an absent or zero reserve: %s', reservedAmount => {
    const el = render({ amount: 0, reservedAmount });
    expect(el.querySelector('.reserved')).toBeNull();
    expect(el.textContent).toContain('0 monedas');
  });

  it('distinguishes both balances with visible, localizable terms', () => {
    const el = render({
      amount: '1.240',
      reservedAmount: '2.500',
      availableLabel: 'available',
      reservedLabel: 'reserved',
      unit: 'points',
    });
    expect(el.textContent).toContain('1.240 points available');
    expect(el.querySelector('.reserved')?.textContent).toContain('2.500 points reserved');
  });
});
