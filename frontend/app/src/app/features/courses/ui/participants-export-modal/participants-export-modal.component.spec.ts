import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PARTICIPANT_CSV_COLUMNS, ParticipantCsvColumn } from '../../data-access/participants-csv';
import { ParticipantsExportModalComponent } from './participants-export-modal.component';

describe('ParticipantsExportModalComponent', () => {
  let fixture: ComponentFixture<ParticipantsExportModalComponent>;
  let exported: ParticipantCsvColumn[][];
  let cancelled: number;

  /** The modal renders in an overlay, outside the host element. */
  function page(): HTMLElement {
    return document.body;
  }

  function checkboxes(): HTMLInputElement[] {
    return Array.from(
      page().querySelectorAll<HTMLInputElement>('generic-checkbox input[type="checkbox"]'),
    );
  }

  function button(text: string): HTMLButtonElement {
    return Array.from(page().querySelectorAll<HTMLButtonElement>('generic-button button')).find(
      candidate => candidate.textContent?.trim() === text,
    )!;
  }

  function submit(): void {
    page()
      .querySelector('form.export-form')!
      .dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ParticipantsExportModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ParticipantsExportModalComponent);
    fixture.componentRef.setInput('count', 18);
    exported = [];
    cancelled = 0;
    fixture.componentInstance.exported.subscribe(columns => exported.push(columns));
    fixture.componentInstance.cancelled.subscribe(() => cancelled++);
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  it('says how many participants the file will hold', () => {
    expect(page().textContent).toContain(
      'Se exportan los 18 participantes que ves con los filtros actuales.',
    );
  });

  it('offers one checkbox per column, all of them checked', () => {
    expect(checkboxes().length).toBe(PARTICIPANT_CSV_COLUMNS.length);
    expect(checkboxes().every(checkbox => checkbox.checked)).toBe(true);
    expect(page().textContent).toContain('Legajo');
    expect(page().textContent).toContain('Última conexión');
  });

  it('exports every column by default, in the order of the file', () => {
    submit();

    expect(exported).toEqual([[...PARTICIPANT_CSV_COLUMNS]]);
  });

  it('exports only the columns left checked, still in the order of the file', () => {
    checkboxes()[1].click();
    checkboxes()[0].click();
    fixture.detectChanges();

    submit();

    expect(exported).toEqual([PARTICIPANT_CSV_COLUMNS.slice(2)]);
  });

  it('clears every column and blocks the export until one is chosen again', () => {
    button('Quitar todas').click();
    fixture.detectChanges();

    expect(checkboxes().some(checkbox => checkbox.checked)).toBe(false);
    expect(button('Exportar CSV').disabled).toBe(true);
    expect(page().textContent).toContain('Elegí al menos una columna para exportar.');

    submit();
    expect(exported).toEqual([]);

    checkboxes()[3].click();
    fixture.detectChanges();
    expect(button('Exportar CSV').disabled).toBe(false);
    submit();
    expect(exported).toEqual([['role']]);
  });

  it('checks every column again with "Seleccionar todas"', () => {
    button('Quitar todas').click();
    button('Seleccionar todas').click();
    fixture.detectChanges();

    expect(checkboxes().every(checkbox => checkbox.checked)).toBe(true);
  });

  it('closes without exporting when it is cancelled', () => {
    button('Cancelar').click();
    fixture.detectChanges();

    expect(cancelled).toBe(1);
    expect(exported).toEqual([]);
  });
});

describe('ParticipantsExportModalComponent close button', () => {
  it('is named with the text of the app, not the Spanish default of the kit', async () => {
    await TestBed.configureTestingModule({
      imports: [ParticipantsExportModalComponent],
      providers: [provideFakeI18n({ 'common.actions.close': 'Close-X' })],
    }).compileComponents();
    const fixture = TestBed.createComponent(ParticipantsExportModalComponent);
    fixture.componentRef.setInput('count', 3);
    fixture.detectChanges();

    expect(document.body.querySelector('[aria-label="Close-X"]')).not.toBeNull();
    expect(document.body.querySelector('[aria-label="Cerrar"]')).toBeNull();
    fixture.destroy();
  });
});
