import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CsvImportResult } from '../../data-access/csv-import.models';
import { ManualEnrollmentResult } from '../../data-access/roster-upload.models';
import { RosterUploadModalComponent } from './roster-upload-modal.component';

function manualResult(overrides: Partial<ManualEnrollmentResult> = {}): ManualEnrollmentResult {
  return {
    processedCount: 1,
    addedCount: 1,
    duplicateCount: 0,
    rejectedCount: 0,
    errors: [],
    ...overrides,
  };
}

function csvResult(overrides: Partial<CsvImportResult> = {}): CsvImportResult {
  return {
    processedCount: 4,
    addedCount: 3,
    duplicateCount: 1,
    rejectedCount: 0,
    errors: [],
    ...overrides,
  };
}

function submitEvent(): Event {
  return new Event('submit');
}

function csvFile(name = 'padron.csv', size = 1024): File {
  return new File(['x'.repeat(size)], name, { type: 'text/csv' });
}

/** Cancelable `dragover` as the browser fires it while a file hovers the dropzone. */
function dragOverEvent(): Event {
  return new Event('dragover', { bubbles: true, cancelable: true });
}

/** Cancelable `drop` carrying a file, mirroring the browser's dataTransfer. */
function dropEvent(file: File): Event {
  const event = new Event('drop', { bubbles: true, cancelable: true });
  Object.defineProperty(event, 'dataTransfer', { value: { files: [file] } });
  return event;
}

describe('RosterUploadModalComponent', () => {
  let fixture: ComponentFixture<RosterUploadModalComponent>;
  let component: RosterUploadModalComponent;

  function build(): void {
    TestBed.configureTestingModule({
      imports: [RosterUploadModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(RosterUploadModalComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => build());

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('starts on the CSV channel and offers both tabs with CSV first', () => {
    expect(component.channel()).toBe('CSV');
    expect(component.tabs().map(tab => tab.id)).toEqual(['CSV', 'MANUAL']);
  });

  it('switches channels and ignores an unknown one', () => {
    component.setChannel('MANUAL');
    expect(component.channel()).toBe('MANUAL');

    component.setChannel('OTRO');
    expect(component.channel()).toBe('MANUAL');
  });

  it('rejects a blank or malformed email without emitting a submission', () => {
    const emitted: string[] = [];
    component.manualSubmitted.subscribe(email => emitted.push(email));

    component.setEmail('');
    component.submitManual(submitEvent());
    expect(component.emailError()).toContain('Ingresá el email');

    component.setEmail('no-es-un-email');
    component.submitManual(submitEvent());
    expect(component.emailError()).toContain('formato válido');
    expect(emitted).toEqual([]);
  });

  it('clears the email error as soon as the professor types again', () => {
    component.setEmail('x');
    component.submitManual(submitEvent());
    expect(component.emailError()).not.toBe('');

    component.setEmail('usuario108@example.com');
    expect(component.emailError()).toBe('');
  });

  it('emits the trimmed email and leaves the request to the page', () => {
    const emitted: string[] = [];
    component.manualSubmitted.subscribe(email => emitted.push(email));

    component.setEmail('  usuario71@example.com  ');
    component.submitManual(submitEvent());

    expect(emitted).toEqual(['usuario71@example.com']);
  });

  it('clears the input only once the page reports the manual result', () => {
    component.setEmail('usuario109@example.com');
    component.submitManual(submitEvent());
    expect(component.email()).toBe('usuario109@example.com');

    fixture.componentRef.setInput('manualResult', manualResult());
    fixture.detectChanges();

    expect(component.email()).toBe('');
  });

  it('renders the confirmation the page wrote and the duplicate tone it derived', () => {
    fixture.componentRef.setInput(
      'manualResult',
      manualResult({ addedCount: 0, duplicateCount: 1 }),
    );
    fixture.componentRef.setInput(
      'manualSuccess',
      'usuario109@example.com ya estaba en el padrón del curso, así que no se agregó de nuevo.',
    );
    component.setChannel('MANUAL');
    fixture.detectChanges();

    expect(component.wasManualDuplicate()).toBe(true);
    expect(component.manualCalloutTone()).toBe('gold');
    expect(text()).toContain('El alumno ya estaba en el padrón');
    expect(text()).toContain('ya estaba en el padrón del curso');
  });

  it('shows the row-level errors of the manual result', () => {
    fixture.componentRef.setInput(
      'manualResult',
      manualResult({
        addedCount: 0,
        rejectedCount: 1,
        errors: [{ rowNumber: 1, message: 'The student is already enrolled in the cohort' }],
      }),
    );
    component.setChannel('MANUAL');
    fixture.detectChanges();

    expect(text()).toContain('El estudiante ya está en el curso.');
  });

  it('renders the message the page received when the manual request fails', () => {
    fixture.componentRef.setInput('manualError', 'No tenés permiso para hacer esto.');
    component.setChannel('MANUAL');
    fixture.detectChanges();

    expect(text()).toContain('No tenés permiso para hacer esto.');
  });

  it('refuses to emit a manual submission in a read-only cohort', () => {
    const emitted: string[] = [];
    component.manualSubmitted.subscribe(email => emitted.push(email));

    fixture.componentRef.setInput('readOnly', true);
    component.setChannel('MANUAL');
    fixture.detectChanges();
    component.setEmail('usuario71@example.com');
    component.submitManual(submitEvent());
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(component.manualBlocked()).toBe(true);
    expect(text()).toContain('No tenés permisos de edición en este curso.');
  });

  it('accepts a CSV file and exposes its size', () => {
    component.acceptFile(csvFile('padron.csv', 2048));

    expect(component.selectedFile()?.name).toBe('padron.csv');
    expect(component.fileSizeLabel(component.selectedFile()!)).toBe('2.0 KB');
    expect(component.fileError()).toBe('');
  });

  it('emits fileChanged when a validated CSV file is accepted', () => {
    let emitted = false;
    component.fileChanged.subscribe(() => {
      emitted = true;
    });

    component.acceptFile(csvFile('padron.csv', 2048));

    expect(emitted).toBe(true);
    expect(component.selectedFile()?.name).toBe('padron.csv');
  });

  it('emits fileChanged even for a rejected file, so the page drops stale feedback', () => {
    let emitted = false;
    component.fileChanged.subscribe(() => {
      emitted = true;
    });

    component.acceptFile(new File(['x'], 'padron.txt'));

    expect(emitted).toBe(true);
    expect(component.selectedFile()).toBeNull();
    expect(component.fileError()).toContain('.csv');
  });

  it('marks the dropzone as dragging and cancels the browser default on dragover', () => {
    const dropzone = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.dropzone');

    // dispatchEvent returns false when a cancelable event had preventDefault()
    // called: without it the browser would navigate to the dropped file.
    const notPrevented = dropzone!.dispatchEvent(dragOverEvent());

    expect(notPrevented).toBe(false);
    expect(component.isDragging()).toBe(true);
  });

  it('accepts a CSV file dropped on the visible dropzone', () => {
    const dropzone = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.dropzone');

    const notPrevented = dropzone!.dispatchEvent(dropEvent(csvFile('padron.csv', 2048)));

    expect(notPrevented).toBe(false);
    expect(component.isDragging()).toBe(false);
    expect(component.selectedFile()?.name).toBe('padron.csv');
    expect(component.fileError()).toBe('');
  });

  it('keeps the file input reachable instead of hiding it from the tab order', () => {
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.dropzone input[type="file"]',
    );

    expect(input!.disabled).toBe(false);
  });

  it('rejects a non-CSV file and clears the selection', () => {
    component.acceptFile(new File(['x'], 'padron.txt'));

    expect(component.selectedFile()).toBeNull();
    expect(component.fileError()).toContain('.csv');
  });

  it('rejects a CSV above the size limit', () => {
    component.acceptFile(csvFile('padron.csv', 6 * 1024 * 1024));

    expect(component.selectedFile()).toBeNull();
    expect(component.fileError()).toContain('5 MB');
  });

  it('does not emit the CSV without a selected file', () => {
    const emitted: File[] = [];
    component.csvSubmitted.subscribe(file => emitted.push(file));

    component.submitCsv();

    expect(emitted).toEqual([]);
  });

  it('emits the selected file and leaves the import to the page', () => {
    const emitted: File[] = [];
    component.csvSubmitted.subscribe(file => emitted.push(file));

    component.acceptFile(csvFile());
    component.submitCsv();

    expect(emitted.map(file => file.name)).toEqual(['padron.csv']);
  });

  it('renders the CSV confirmation and summary the page reported', () => {
    fixture.componentRef.setInput('csvSummary', csvResult());
    fixture.detectChanges();

    expect(text()).toContain('Resultado de la importación');
    expect(fixture.debugElement.query(By.css('app-csv-import-summary'))).not.toBeNull();
  });

  it('asks the page to clear the summary when the professor dismisses it', () => {
    let dismissed = 0;
    component.summaryDismissed.subscribe(() => (dismissed += 1));
    fixture.componentRef.setInput('csvSummary', csvResult());
    fixture.detectChanges();

    fixture.debugElement
      .query(By.css('app-csv-import-summary'))
      .triggerEventHandler('closed', undefined);

    expect(dismissed).toBe(1);
  });

  it('renders the message the page received when the CSV import fails', () => {
    fixture.componentRef.setInput('csvError', 'El servicio no está respondiendo bien.');
    fixture.detectChanges();

    expect(text()).toContain('El servicio no está respondiendo bien.');
  });

  it('disables both channels while the page reports a request in flight', () => {
    fixture.componentRef.setInput('manualSubmitting', true);
    fixture.componentRef.setInput('csvSubmitting', true);
    fixture.detectChanges();

    expect(component.isAnySubmitting()).toBe(true);
    expect(text()).toContain('Procesando...');

    component.setChannel('MANUAL');
    fixture.detectChanges();

    expect(text()).toContain('Agregando...');
  });

  it('hides the spinner once the page reports the import finished', () => {
    fixture.componentRef.setInput('csvSubmitting', false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.busy')).toBeNull();
  });
});
