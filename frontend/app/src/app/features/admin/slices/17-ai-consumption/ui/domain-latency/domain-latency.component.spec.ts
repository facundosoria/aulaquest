import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { DomainLatencyComponent } from './domain-latency.component';

describe('DomainLatencyComponent', () => {
  it('domainLatency_twoDomains_showsP50AndP95OnOneScaleInOneRowPerDomain', () => {
    // GIVEN
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(DomainLatencyComponent);
    fixture.componentRef.setInput('latency', [
      { domain: 'tutor', calls: 40, p50: 900, p95: 2600 },
      { domain: 'open_answer_grader', calls: 8, p50: 1500, p95: 4100 },
    ]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('h2')?.textContent?.trim()).toBe('Latencia por dominio (p50 / p95)');
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    const heads = [...host.querySelectorAll('.head [role="columnheader"]')].map(item =>
      item.textContent?.trim(),
    );
    expect(heads).toEqual(['Dominio', 'Llamadas', 'p50 (ms)', 'p95 (ms)']);
    const rows = [...host.querySelectorAll('.row:not(.head)')].map(row => row.textContent ?? '');
    expect(rows[0]).toContain('Tutor');
    expect(rows[1]).toContain('Evaluador Teórico');
    expect(rows[1]).toContain('4.100');
  });
});
