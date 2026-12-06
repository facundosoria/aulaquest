import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { TimeseriesTableComponent, TimeseriesTableRow } from './timeseries-table.component';

function row(overrides: Partial<TimeseriesTableRow> = {}): TimeseriesTableRow {
  return {
    key: '2026-09-28',
    period: '28/09',
    status: 'Cerrado',
    cost: 'US$ 1,8000',
    calls: '150',
    average: 'US$ 0,0120',
    tokensIn: '70.000',
    tokensOut: '24.000',
    ...overrides,
  };
}

describe('TimeseriesTableComponent', () => {
  let fixture: ComponentFixture<TimeseriesTableComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const cells = (selector: string): string[] =>
    Array.from(host().querySelectorAll(selector)).map(cell => cell.textContent?.trim() ?? '');

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TimeseriesTableComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TimeseriesTableComponent);
  });

  it('is a real table named by its caption, with a header per column', () => {
    fixture.componentRef.setInput('rows', [row()]);
    fixture.componentRef.setInput('caption', 'Costo por semana');
    fixture.detectChanges();

    expect(host().querySelector('table caption')?.textContent?.trim()).toBe('Costo por semana');
    expect(cells('thead th')).toEqual([
      'Período',
      'Costo exacto',
      'Llamadas',
      'Costo por llamada',
      'Tokens de entrada',
      'Tokens de salida',
      'Estado',
    ]);
    expect(
      Array.from(host().querySelectorAll('thead th')).every(
        th => th.getAttribute('scope') === 'col',
      ),
    ).toBe(true);
  });

  it('shows one row per period with every exact figure and its state in words', () => {
    fixture.componentRef.setInput('rows', [
      row(),
      row({ key: '2026-10-05', period: '05/10', status: 'Parcial', cost: 'US$ 3,2000' }),
    ]);
    fixture.detectChanges();

    const rows = Array.from(host().querySelectorAll('tbody tr')).map(tr =>
      Array.from(tr.querySelectorAll('td')).map(td => td.textContent?.trim()),
    );
    expect(rows).toEqual([
      ['28/09', 'US$ 1,8000', '150', 'US$ 0,0120', '70.000', '24.000', 'Cerrado'],
      ['05/10', 'US$ 3,2000', '150', 'US$ 0,0120', '70.000', '24.000', 'Parcial'],
    ]);
  });

  it('never draws a pager of its own: the page of periods comes already cut', () => {
    fixture.componentRef.setInput(
      'rows',
      Array.from({ length: 12 }, (_, index) => row({ key: `k${index}` })),
    );
    fixture.detectChanges();

    expect(host().querySelectorAll('tbody tr')).toHaveLength(12);
    expect(host().querySelector('generic-pagination')).toBeNull();
  });
});
