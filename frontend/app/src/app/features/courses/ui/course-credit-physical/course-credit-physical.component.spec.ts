import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import wire from '../../testing/credits/professor-summary.json';
import type { ProfessorCreditSummary } from '../../data-access/course-ai-credit.models';
import { CourseCreditPhysicalComponent } from './course-credit-physical.component';

describe('CourseCreditPhysicalComponent', () => {
  it('shows incomplete evidence, institutional costs and dynamic domains without deriving student charges', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCreditPhysicalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const data = transformKeys(wire, snakeToCamel) as ProfessorCreditSummary;
    const fixture = TestBed.createComponent(CourseCreditPhysicalComponent);
    fixture.componentRef.setInput('report', data.physical);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('US$ 0,0601');
    expect(text).toContain('incompleto');
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        ':scope > section > generic-section-card',
      ),
    ).toHaveLength(1);
    expect(text).toContain('Evaluador Práctico');
    expect(text).toContain('Moderador del chat');
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('generic-table')).toHaveLength(
      1,
    );
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-chart')).toBeNull();
    fixture.componentRef.setInput('breakdown', 'periods');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-chart')).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('generic-table')).toHaveLength(
      1,
    );
    expect(fixture.componentInstance.chart()[0].value).toBe(1521);
    fixture.componentRef.setInput('breakdown', 'domains');
    fixture.detectChanges();
    expect(text).not.toContain('courseAiCredits.');
    data.physical.domains[0].key = 'future-domain';
    data.physical.domains[1].key = null;
    fixture.componentRef.setInput('report', { ...data.physical });
    fixture.detectChanges();
    // Same labels as AI consumption: a new domain is "Otro dominio", none is unattributed.
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Otro dominio');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Sin funcionalidad informada',
    );
    fixture.componentRef.setInput('report', { ...data.physical, timeseries: [], domains: [] });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Sin actividad registrada',
    );
  });
});
