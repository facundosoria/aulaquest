import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCoinDelta } from './coin-delta';

describe('GenericCoinDelta', () => {
  function render(amount: number): HTMLElement {
    const fixture = TestBed.createComponent(GenericCoinDelta);
    fixture.componentRef.setInput('amount', amount);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('should show gains with a plus sign and the positive class', () => {
    const el = render(20);
    expect(el.textContent).toContain('+20 monedas');
    expect(el.classList).toContain('tpi-pos');
    expect(el.classList).not.toContain('tpi-neg');
  });

  it('should show spends with a true minus and the negative class', () => {
    const el = render(-350);
    expect(el.textContent).toContain('−350 monedas');
    expect(el.classList).toContain('tpi-neg');
  });

  it('should show zero without a sign', () => {
    const el = render(0);
    expect(el.textContent).toContain('0 monedas');
    expect(el.textContent).not.toContain('+');
  });
});
