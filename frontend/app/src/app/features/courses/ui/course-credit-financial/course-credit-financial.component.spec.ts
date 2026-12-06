import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import wire from '../../testing/credits/professor-summary.json';
import type { ProfessorCreditSummary } from '../../data-access/course-ai-credit.models';
import { CourseCreditFinancialComponent } from './course-credit-financial.component';

describe('CourseCreditFinancialComponent', () => {
  it('renders the backend credits without USD, adding top-ups or reconstructing charges', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditFinancialComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const data = transformKeys(wire, snakeToCamel) as ProfessorCreditSummary;
    const fixture = TestBed.createComponent(CourseCreditFinancialComponent);
    fixture.componentRef.setInput('balance', data.financial.balance);
    fixture.componentRef.setInput('totals', data.financial.recordedTotals);
    fixture.componentRef.setInput('quality', data.financial.financialQuality);
    fixture.componentRef.setInput('aggregate', true);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('42.000');
    const exactPanel = (fixture.nativeElement as HTMLElement).querySelector('generic-section-card');
    expect(exactPanel?.textContent).toContain('42.000,000');
    const host = fixture.nativeElement as HTMLElement;
    const tabs = host.querySelectorAll<HTMLElement>('[role="tab"]');
    const panels = host.querySelectorAll<HTMLElement>('[role="tabpanel"]');
    expect(panels[0].hidden).toBe(false);
    expect(panels[1].hidden).toBe(true);
    tabs[0].focus();
    tabs[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(tabs[1].getAttribute('aria-selected')).toBe('true');
    expect(panels[0].hidden).toBe(true);
    expect(panels[1].hidden).toBe(false);
    expect(text).not.toMatch(/US\$|USD/);
    expect(text).toContain('no garantiza');
    const next = {
      ...data.financial.balance,
      debt: { credits: '1', exactCredits: '0.001', usd: '0.00000001' },
      commitmentShortfall: { credits: '2', exactCredits: '0.002', usd: '0.00000002' },
    };
    fixture.componentRef.setInput('balance', next);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Deuda');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toMatch(/US\$|USD/);
  });
});
