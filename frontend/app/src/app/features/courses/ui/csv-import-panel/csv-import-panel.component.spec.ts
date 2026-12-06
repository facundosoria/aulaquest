import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CSV_MAX_SIZE_BYTES } from '../../data-access/csv-import.models';
import {
  CsvImportPanelComponent,
  isCsvFile,
  isInstitutionalEmail,
  isWithinSizeLimit,
} from './csv-import-panel.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

function csvFile(name = 'padron.csv'): File {
  return new File(['nombre,email\n'], name, { type: 'text/csv' });
}

describe('CsvImportPanel validators', () => {
  it('isCsvFile accepts case-insensitive .csv extensions', () => {
    expect(isCsvFile(csvFile('padron.csv'))).toBe(true);
    expect(isCsvFile(csvFile('PADRON.CSV'))).toBe(true);
    expect(isCsvFile(csvFile('padron.txt'))).toBe(false);
    expect(isCsvFile(csvFile('padron.xlsx'))).toBe(false);
  });

  it('isWithinSizeLimit rejects files above the accepted threshold', () => {
    const tooBig = new File([new Uint8Array(CSV_MAX_SIZE_BYTES + 1)], 'big.csv');
    expect(isWithinSizeLimit(csvFile())).toBe(true);
    expect(isWithinSizeLimit(tooBig)).toBe(false);
  });

  it('isInstitutionalEmail accepts a basic address shape', () => {
    expect(isInstitutionalEmail('usuario25@example.com')).toBe(true);
    expect(isInstitutionalEmail('usuario103@example.com')).toBe(true);
    expect(isInstitutionalEmail('ana')).toBe(false);
    expect(isInstitutionalEmail('ana@frc')).toBe(false);
    expect(isInstitutionalEmail('')).toBe(false);
  });
});

describe('CsvImportPanelComponent', () => {
  let component: CsvImportPanelComponent;
  let fixture: ComponentFixture<CsvImportPanelComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CsvImportPanelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CsvImportPanelComponent);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('stages a valid CSV file on selection', () => {
    const file = csvFile();
    component.onFilesSelected([file]);

    expect(component.selectedFile()).toBe(file);
    expect(component.selectionError()).toBe('');
  });

  it('rejects a non-CSV file on selection', () => {
    const file = csvFile('padron.xlsx');
    component.onFilesSelected([file]);

    expect(component.selectedFile()).toBeNull();
    expect(component.selectionError()).toContain('.csv');
  });

  it('rejects an oversized file on selection', () => {
    const file = new File([new Uint8Array(CSV_MAX_SIZE_BYTES + 1)], 'padron.csv');
    component.onFilesSelected([file]);

    expect(component.selectedFile()).toBeNull();
    expect(component.selectionError()).toContain('5 MB');
  });

  it('accepts a file exactly at the maximum size', () => {
    const file = new File([new Uint8Array(CSV_MAX_SIZE_BYTES)], 'padron.csv', {
      type: 'text/csv',
    });
    component.onFilesSelected([file]);

    expect(component.selectedFile()).toBe(file);
    expect(component.selectionError()).toBe('');
  });

  it('clears the staged selection', () => {
    component.onFilesSelected([csvFile()]);
    component.clearSelection();

    expect(component.selectedFile()).toBeNull();
  });

  it('emits the uploadFile event only when a valid file is confirmed', () => {
    let emitted: File | undefined;
    component.uploadFile.subscribe(file => (emitted = file));

    component.submitFile();
    expect(emitted).toBeUndefined();

    const file = csvFile();
    component.onFilesSelected([file]);
    component.submitFile();
    expect(emitted).toBe(file);
  });

  it('does not emit while an upload is already in flight', () => {
    fixture.componentRef.setInput('submitting', true);
    let emitted: File | undefined;
    component.uploadFile.subscribe(file => (emitted = file));

    component.onFilesSelected([csvFile()]);
    component.submitFile();

    expect(emitted).toBeUndefined();
  });

  it('emits the downloadTemplate event on request', () => {
    let emitted = false;
    component.downloadTemplate.subscribe(() => (emitted = true));

    component.requestDownload();
    expect(emitted).toBe(true);
  });

  it('does not request a template download while busy', () => {
    fixture.componentRef.setInput('submitting', true);
    let emitted = false;
    component.downloadTemplate.subscribe(() => (emitted = true));

    component.requestDownload();
    expect(emitted).toBe(false);
  });

  it('renders a staged file with a keyboard-operable send button', () => {
    const file = csvFile('padron.csv');
    component.onFilesSelected([file]);
    fixture.detectChanges();

    const stagedText: string =
      (fixture.debugElement.nativeElement as HTMLElement).textContent ?? '';
    expect(stagedText).toContain('padron.csv');
    expect(stagedText).toContain('Enviar padrón');

    const sendButton = Array.from(
      (fixture.debugElement.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(button => button.textContent?.includes('Enviar padrón'));
    expect(sendButton?.type).toBe('button');
  });

  it('disables the download button while submitting', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    const button = Array.from(
      (fixture.debugElement.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(el => el.textContent?.includes('Descarg'));
    expect(button).toBeDefined();
    expect(button?.hasAttribute('disabled')).toBe(true);
  });

  it('shows error and success callouts driven by its inputs', () => {
    fixture.componentRef.setInput('errorMessage', 'Backend caído');
    fixture.componentRef.setInput('successMessage', 'Se importaron 2 estudiantes');
    fixture.detectChanges();

    const text: string = (fixture.debugElement.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Backend caído');
    expect(text).toContain('Se importaron 2 estudiantes');
  });

  describe('single email entry', () => {
    it('emits the trimmed email when it is valid', () => {
      let emitted: string | undefined;
      component.addEmail.subscribe(email => (emitted = email));

      component.onSingleEmailChange('  usuario25@example.com  ');
      component.submitSingleEmail();

      expect(emitted).toBe('usuario25@example.com');
      expect(component.singleEmailError()).toBe('');
    });

    it('rejects an empty or malformed email without emitting', () => {
      let emitted: string | undefined;
      component.addEmail.subscribe(email => (emitted = email));

      component.submitSingleEmail();
      expect(component.singleEmailError()).toBe('Ingresá el email institucional.');

      component.onSingleEmailChange('ana');
      component.submitSingleEmail();
      expect(component.singleEmailError()).toBe('Ingresá un email válido.');
      expect(emitted).toBeUndefined();
    });

    it('clears the local error as soon as the user types again', () => {
      component.submitSingleEmail();
      component.onSingleEmailChange('a');

      expect(component.singleEmailError()).toBe('');
    });

    it('does not emit while the addition or an upload is in flight', () => {
      fixture.componentRef.setInput('addingEmail', true);
      let emitted: string | undefined;
      component.addEmail.subscribe(email => (emitted = email));

      component.onSingleEmailChange('usuario25@example.com');
      component.submitSingleEmail();

      expect(emitted).toBeUndefined();
    });

    it('renders the single-entry form and its template hint', () => {
      const text: string = (fixture.debugElement.nativeElement as HTMLElement).textContent ?? '';

      expect(text).toContain('Alta de un mail suelto');
      expect(text).toContain('institutional_email');
    });

    it('describes the one-column template and the legacy four-column one', () => {
      const text: string = (fixture.debugElement.nativeElement as HTMLElement).textContent ?? '';

      expect(text).toContain('plantilla nueva solo necesita la columna');
      expect(text).toContain('el backend también acepta la planilla anterior de cuatro columnas');
      expect(text).toContain('student_number,institutional_email,first_name,last_name');
    });
  });
});
