import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import wire from '../../../../features/courses/testing/credits/student-summary.json';
import { StudentCreditSummary } from '../../data-access/ai-credit.models';
import { CreditTokenUsageComponent } from './credit-token-usage.component';

describe('CreditTokenUsageComponent', () => {
  it('shows the known subtotal explicitly as incomplete and preserves a real zero as complete', () => {
    TestBed.configureTestingModule({
      imports: [CreditTokenUsageComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(CreditTokenUsageComponent);
    const usage = (transformKeys(wire, snakeToCamel) as StudentCreditSummary).physicalUsage;
    fixture.componentRef.setInput('usage', usage);
    fixture.componentRef.setInput('title', 'Tokens de asistencia');
    fixture.detectChanges();
    let text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('1.500');
    expect(text).toContain('Subtotal conocido · incompleto');
    fixture.componentRef.setInput('usage', { ...usage, tokensTotal: 0 });
    fixture.detectChanges();
    text =
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-stat')[2].textContent ?? '';
    expect(text).toContain('0');
    expect(text).toContain('Total informado');
    expect(text).not.toContain('incompleto');
  });

  it('keeps the detailed wording by default and offers a plain one on request', () => {
    TestBed.configureTestingModule({
      imports: [CreditTokenUsageComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(CreditTokenUsageComponent);
    const usage = (transformKeys(wire, snakeToCamel) as StudentCreditSummary).physicalUsage;
    fixture.componentRef.setInput('usage', usage);
    fixture.componentRef.setInput('title', 'Tu uso de IA');
    fixture.detectChanges();
    let text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Solicitudes registradas');
    expect(text).toContain('Tokens de entrada');
    expect(text).toContain('Período informado: 2026-10-01 al 2026-10-23 (UTC).');
    fixture.componentRef.setInput('simple', true);
    fixture.detectChanges();
    text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).not.toContain('Solicitudes registradas');
    expect(text).toContain('Del 01/10/2026 al 23/10/2026');
    expect(text).toContain('Lo que enviaste');
    expect(text).toContain('Lo que respondió la IA');
    expect(text).not.toContain('Total informado');
    expect(text).toContain('Subtotal conocido · incompleto');
  });
});
