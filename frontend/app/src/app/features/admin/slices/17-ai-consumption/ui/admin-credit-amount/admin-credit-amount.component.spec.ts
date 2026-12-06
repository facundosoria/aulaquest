import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';

import { AdminCreditAmountComponent } from './admin-credit-amount.component';

describe('AdminCreditAmountComponent', () => {
  it.each([
    ['250000', '250000.000', '250.000'],
    ['9007199254740993', '9007199254740993.000', '9.007.199.254.740.993'],
  ])('shows the rounded credits %s, never three zero decimals', (credits, exactCredits, shown) => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    const fixture = TestBed.createComponent(AdminCreditAmountComponent);
    fixture.componentRef.setInput('label', 'Assigned');
    fixture.componentRef.setInput('amount', { credits, exactCredits, usd: '2.50000000' });
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain(shown);
    expect(text).not.toContain(shown + ',000');
    expect(text).toContain('admin.aiConsumption.credits.amount.usd');
    expect(text).not.toContain('admin.aiConsumption.credits.amount.exact');
  });

  it('adds the exact credits to the hint only when they carry a fraction', () => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    const fixture = TestBed.createComponent(AdminCreditAmountComponent);
    fixture.componentRef.setInput('label', 'Assigned');
    fixture.componentRef.setInput('amount', {
      credits: '100',
      exactCredits: '100.999',
      usd: '0.00100999',
    });
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('100');
    expect(text).toContain('admin.aiConsumption.credits.amount.exact');
  });

  it('keeps an unknown amount distinct from zero', () => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    const fixture = TestBed.createComponent(AdminCreditAmountComponent);
    fixture.componentRef.setInput('label', 'Available');
    fixture.componentRef.setInput('amount', null);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('admin.aiConsumption.credits.amount.unknown');
    expect(text).not.toContain('0,000');
  });
});
