import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CsvImportResult } from '../../data-access/csv-import.models';
import { CsvImportSummaryComponent } from './csv-import-summary.component';

const cleanResult: CsvImportResult = {
  processedCount: 10,
  addedCount: 10,
  duplicateCount: 0,
  rejectedCount: 0,
  errors: [],
};

const mixedResult: CsvImportResult = {
  processedCount: 12,
  addedCount: 8,
  duplicateCount: 2,
  rejectedCount: 2,
  errors: [
    { rowNumber: 3, message: 'The student appears more than once in the CSV' },
    { rowNumber: 7, message: 'Unexpected parser failure' },
  ],
};

const duplicatesOnlyResult: CsvImportResult = {
  processedCount: 6,
  addedCount: 4,
  duplicateCount: 2,
  rejectedCount: 0,
  errors: [],
};

const rejectedOnlyResult: CsvImportResult = {
  processedCount: 5,
  addedCount: 4,
  duplicateCount: 0,
  rejectedCount: 1,
  errors: [{ rowNumber: 9, message: 'dirección faltante' }],
};

describe('CsvImportSummaryComponent', () => {
  let fixture: ComponentFixture<CsvImportSummaryComponent>;
  let component: CsvImportSummaryComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CsvImportSummaryComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CsvImportSummaryComponent);
    component = fixture.componentInstance;
  });

  function renderWith(result: CsvImportResult): void {
    fixture.componentRef.setInput('result', result);
    component.open.set(true);
    fixture.detectChanges();
  }

  function textOf(selector: string): string[] {
    const nodes = fixture.debugElement.queryAll(By.css(selector));
    return nodes.map(node => (node.nativeElement as HTMLElement).textContent ?? '');
  }

  function textContentOf(selector: string): string {
    const node = fixture.debugElement.query(By.css(selector));
    return (node.nativeElement as HTMLElement).textContent ?? '';
  }

  it('renders the four processing metrics with their counts', () => {
    renderWith(mixedResult);

    const stats = textOf('generic-stat');
    expect(stats.length).toBe(4);
    expect(stats[0]).toContain('Procesados');
    expect(stats[0]).toContain('12');
    expect(stats[1]).toContain('Agregados');
    expect(stats[1]).toContain('8');
    expect(stats[2]).toContain('Duplicados');
    expect(stats[2]).toContain('2');
    expect(stats[3]).toContain('Rechazados');
    expect(stats[3]).toContain('2');
  });

  it('explains the metrics and the skipped rows next to each heading, not inside it', () => {
    renderWith(mixedResult);
    const host = fixture.nativeElement as HTMLElement;
    const labels = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
    ).map(button => button.getAttribute('aria-label'));

    expect(labels).toEqual(['Ayuda: Métricas', 'Ayuda: Filas omitidas']);
    expect(host.querySelector('h3 app-help-hint')).toBeNull();
  });

  it('only explains the metrics when no row was skipped', () => {
    renderWith(cleanResult);
    const labels = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'app-help-hint button[aria-haspopup]',
      ),
    ).map(button => button.getAttribute('aria-label'));

    expect(labels).toEqual(['Ayuda: Métricas']);
  });

  it('lists every rejected row with its row number and cause', () => {
    renderWith(mixedResult);

    const items = textOf('ol.rejected-list li');
    expect(items.length).toBe(2);
    expect(items[0]).toContain('Fila 3');
    // The backend text is English and has no code: each row shows a translated cause.
    expect(items[0]).toContain('El estudiante aparece más de una vez en el archivo.');
    expect(items[1]).toContain('Fila 7');
    expect(items[1]).toContain('La fila no se pudo cargar.');
    expect(items.join(' ')).not.toContain('Unexpected parser failure');
  });

  it('hides the rejected list when there are no errors', () => {
    renderWith(cleanResult);

    expect(fixture.debugElement.query(By.css('.rejected-list'))).toBeNull();
  });

  it('stays quiet for a clean import and warns when rows were affected', () => {
    renderWith(cleanResult);
    expect(fixture.debugElement.query(By.css('generic-callout'))).toBeNull();

    renderWith(mixedResult);
    expect(fixture.debugElement.query(By.css('generic-callout'))).not.toBeNull();
    const text = textContentOf('generic-callout');
    expect(text).toContain('Hubo filas rechazadas');
    expect(text).toContain('2 rechazada(s)');
    expect(text).toContain('2 duplicada(s)');
  });

  it('uses a gold warning for duplicates without rejections', () => {
    renderWith(duplicatesOnlyResult);

    const text = textContentOf('generic-callout');
    expect(text).toContain('Se detectaron filas duplicadas');
    expect(text).toContain('2 duplicada(s)');
    expect(text).not.toContain('rechazada(s)');
  });

  it('describes a report that only contains rejected rows', () => {
    renderWith(rejectedOnlyResult);

    const text = textContentOf('generic-callout');
    expect(text).toContain('1 rechazada(s)');
    expect(text).not.toContain('duplicada(s)');
  });

  it('closes the modal through the Cerrar button and notifies the host', () => {
    const closedSpy = vi.fn();
    component.closed.subscribe(closedSpy);

    renderWith(mixedResult);
    expect(component.open()).toBe(true);

    const button = fixture.debugElement.query(By.css('.summary-actions button'));
    expect(button).not.toBeNull();
    (button.nativeElement as HTMLElement).click();
    fixture.detectChanges();

    expect(component.open()).toBe(false);
    expect(closedSpy).toHaveBeenCalledTimes(1);
  });

  it('forwards modal events to the open model and the closed output', () => {
    const closedSpy = vi.fn();
    component.closed.subscribe(closedSpy);
    component.open.set(true);
    renderWith(cleanResult);

    const modal = fixture.debugElement.query(By.css('generic-modal'));
    modal.triggerEventHandler('openChange', false);
    expect(component.open()).toBe(false);

    modal.triggerEventHandler('closed', undefined);
    expect(closedSpy).toHaveBeenCalledTimes(1);
  });
});
