import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { TimeseriesSummaryComponent } from './timeseries-summary.component';

describe('TimeseriesSummaryComponent', () => {
  let fixture: ComponentFixture<TimeseriesSummaryComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [TimeseriesSummaryComponent] });
    fixture = TestBed.createComponent(TimeseriesSummaryComponent);
    fixture.componentRef.setInput('label', 'Totales del rango');
    fixture.componentRef.setInput('items', [
      { key: 'cost', label: 'Costo total', value: 'US$ 5,00', hint: '+25 % frente a …' },
      { key: 'calls', label: 'Llamadas', value: '412', hint: 'En 2 períodos' },
    ]);
    fixture.detectChanges();
  });

  it('shows each figure with its label, value and hint, in order', () => {
    const items = Array.from(host().querySelectorAll('li')).map(li => li.textContent ?? '');
    expect(items).toHaveLength(2);
    expect(items[0]).toContain('Costo total');
    expect(items[0]).toContain('US$ 5,00');
    expect(items[0]).toContain('+25 % frente a');
    expect(items[1]).toContain('412');
  });

  it('names the list of figures', () => {
    expect(host().querySelector('ul')?.getAttribute('aria-label')).toBe('Totales del rango');
  });
});
