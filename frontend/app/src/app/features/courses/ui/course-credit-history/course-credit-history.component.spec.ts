import { describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import movements from '../../testing/credits/professor-history.json';
import wire from '../../testing/credits/professor-reservations.json';
import type { ProfessorCreditHistory } from '../../data-access/course-ai-credit.models';
import { CourseCreditHistoryComponent } from './course-credit-history.component';

describe('CourseCreditHistoryComponent', () => {
  it('separates reservations from debits, preserves unknown releases and shows credits without USD', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditHistoryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseCreditHistoryComponent);
    const data = transformKeys(wire, snakeToCamel) as ProfessorCreditHistory;
    fixture.componentRef.setInput('items', data.items);
    fixture.componentRef.setInput('view', 'RESERVATIONS');
    fixture.componentRef.setInput('asOf', data.asOf);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Reserva sin cargo contabilizado');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-tabs')).toBeNull();
    expect(text).toContain('Saldo apartado');
    expect(text).not.toContain('Créditos descontados');
    // The professor reads credits; the USD of each entry stays in the consumption reports.
    expect(text).not.toMatch(/US\$|USD/);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-section-card'),
    ).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sin datos');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No se reconstruye');
    fixture.componentInstance.mode.set('cards');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.entries > li > generic-card'),
    ).toHaveLength(data.items.length);
  });
  it('shows the posted movements in credits only and flags a late one as attention', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditHistoryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseCreditHistoryComponent);
    const data = transformKeys(movements, snakeToCamel) as ProfessorCreditHistory;
    fixture.componentRef.setInput('items', data.items);
    fixture.componentRef.setInput('asOf', data.asOf);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('1.000');
    expect(host.textContent).not.toMatch(/US\$|USD/);
    const late = host.querySelector('generic-badge[tone="gold"]');
    expect(late?.getAttribute('appearance')).toBe('soft');
    expect(late?.getAttribute('size')).toBe('sm');
  });
  it('names the feature of each AI use and none for a top-up, which comes from no AI call', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditHistoryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseCreditHistoryComponent);
    const [base] = (transformKeys(movements, snakeToCamel) as ProfessorCreditHistory).items;
    fixture.componentRef.setInput('items', [
      { ...base, id: 'use', kind: 'CONSUMPTION', domain: 'tutor' },
      { ...base, id: 'unreported', kind: 'CONSUMPTION', domain: 'unattributed' },
      { ...base, id: 'top-up', kind: 'TOP_UP', domain: null },
    ]);
    fixture.detectChanges();
    const entries = [...(fixture.nativeElement as HTMLElement).querySelectorAll('article')].map(
      entry => entry.textContent ?? '',
    );
    expect(entries[0]).toContain('Tutor');
    expect(entries[1]).toContain('Sin funcionalidad informada');
    expect(entries[2]).toContain('Recarga');
    expect(entries[2]).not.toContain('Sin funcionalidad informada');
  });
  it('allows continuing an empty page, emits the next action and hides retries for denied access', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditHistoryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseCreditHistoryComponent);
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('nextCursor', 'opaque');
    fixture.detectChanges();
    const more = vi.fn();
    fixture.componentInstance.more.subscribe(more);
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      node => node.textContent?.includes('Ver más'),
    );
    expect(button).toBeDefined();
    button!.click();
    expect(more).toHaveBeenCalledOnce();
    fixture.componentRef.setInput(
      'error',
      new HttpErrorResponse({ status: 403, error: { detail: 'PRIVATE' } }),
    );
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('No tenés permiso para hacer esto.');
    expect(text).not.toContain('PRIVATE');
    expect(text).not.toContain('Reintentar');
  });
});
