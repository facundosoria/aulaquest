import { TestBed } from '@angular/core/testing';

import { Observable, Subject, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CsvImportResult } from './csv-import.models';
import { ManualEnrollmentRequest, ManualEnrollmentResult } from './roster-upload.models';
import { RosterUploadFacade } from './roster-upload.facade';
import { RosterUploadError, RosterUploadService } from './roster-upload.service';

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

class UploadServiceStub {
  manual: Observable<ManualEnrollmentResult> = of(manualResult());
  csv: Observable<CsvImportResult> = of(csvResult());
  lastCohortId = '';
  lastManualEmail = '';
  lastFile: File | null = null;

  enrollManually(
    cohortId: string,
    payload: ManualEnrollmentRequest,
  ): Observable<ManualEnrollmentResult> {
    this.lastCohortId = cohortId;
    this.lastManualEmail = payload.institutionalEmail;
    return this.manual;
  }

  importCsv(cohortId: string, file: File): Observable<CsvImportResult> {
    this.lastCohortId = cohortId;
    this.lastFile = file;
    return this.csv;
  }
}

describe('RosterUploadFacade', () => {
  let facade: RosterUploadFacade;
  let upload: UploadServiceStub;

  beforeEach(() => {
    upload = new UploadServiceStub();
    TestBed.configureTestingModule({
      providers: [
        RosterUploadFacade,
        provideSpanishI18n(),
        { provide: RosterUploadService, useValue: upload },
      ],
    });
    facade = TestBed.inject(RosterUploadFacade);
  });

  it('starts idle on both channels', () => {
    expect(facade.manualError()).toBe('');
    expect(facade.csvError()).toBe('');
    expect(facade.manualResult()).toBeNull();
    expect(facade.csvSummary()).toBeNull();
  });

  it('enrolls a student and reports the outcome the page refreshes with', () => {
    const outcomes: unknown[] = [];

    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe(outcome => {
      outcomes.push(outcome);
    });

    expect(upload.lastCohortId).toBe('cohort-1');
    expect(upload.lastManualEmail).toBe('usuario71@example.com');
    expect(facade.manualResult()).toEqual(manualResult());
    expect(facade.manualSuccess()).toContain('usuario71@example.com');
    expect(facade.isManualSubmitting()).toBe(false);
    expect(outcomes).toEqual([
      { channel: 'MANUAL', email: 'usuario71@example.com', result: manualResult() },
    ]);
  });

  it('explains a duplicate as one, since nothing was written', () => {
    upload.manual = of(manualResult({ addedCount: 0, duplicateCount: 1 }));

    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe();

    expect(facade.manualSuccess()).toContain('ya estaba en el padrón');
  });

  it('keeps the message the service picked when the manual request fails', () => {
    upload.manual = throwError(() => new RosterUploadError('No tenés permiso para hacer esto.'));
    let outcome: unknown = 'pending';

    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe(value => {
      outcome = value;
    });

    expect(facade.manualError()).toBe('No tenés permiso para hacer esto.');
    expect(outcome).toBeNull();
    expect(facade.isManualSubmitting()).toBe(false);
  });

  it('never shows the text of an unexpected error on the manual request', () => {
    upload.manual = throwError(() => new Error('Http failure response for /api/course: 500'));

    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe();

    expect(facade.manualError()).toBe(
      'No pudimos agregar a esta persona. Revisá el correo y volvé a intentarlo.',
    );
  });

  it('imports a CSV file and publishes the summary', () => {
    const file = new File(['x'], 'padron.csv', { type: 'text/csv' });
    const outcomes: unknown[] = [];

    facade.importCsv('cohort-1', file).subscribe(outcome => outcomes.push(outcome));

    expect(upload.lastFile).toBe(file);
    expect(facade.csvSummary()).toEqual(csvResult());
    expect(facade.csvSuccess()).toContain('3 alumnos');
    expect(outcomes).toEqual([{ channel: 'CSV', result: csvResult() }]);
  });

  it('explains a failed import and clears the summary', () => {
    upload.csv = throwError(() => new RosterUploadError('El servicio no está respondiendo bien.'));

    facade.importCsv('cohort-1', new File(['x'], 'padron.csv')).subscribe();

    expect(facade.csvError()).toBe('El servicio no está respondiendo bien.');
    expect(facade.csvSummary()).toBeNull();

    facade.clearCsvSummary();
    expect(facade.csvSummary()).toBeNull();
  });

  it('never shows the text of an unexpected error on the import', () => {
    upload.csv = throwError(() => new Error('500 Internal Server Error'));

    facade.importCsv('cohort-1', new File(['x'], 'padron.csv')).subscribe();

    expect(facade.csvError()).toBe(
      'Ocurrió un error al procesar el archivo de alumnos. Revisá las columnas requeridas y volvé a cargarlo.',
    );
  });

  it('clears only the CSV feedback, leaving the manual result untouched', () => {
    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe();
    upload.csv = throwError(() => new RosterUploadError('El servicio no está respondiendo bien.'));
    facade.importCsv('cohort-1', new File(['x'], 'padron.csv')).subscribe();

    expect(facade.csvError()).not.toBe('');

    facade.clearCsvMessages();

    expect(facade.csvError()).toBe('');
    expect(facade.csvSuccess()).toBe('');
    expect(facade.csvSummary()).toBeNull();
    expect(facade.manualSuccess()).toContain('usuario71@example.com');
    expect(facade.manualResult()).toEqual(manualResult());
  });

  it('ignores the answer of a request the page cancelled when the modal closed', () => {
    const response = new Subject<CsvImportResult>();
    upload.csv = response.asObservable();
    const outcomes: unknown[] = [];

    facade.importCsv('cohort-1', new File(['x'], 'padron.csv')).subscribe(outcome => {
      outcomes.push(outcome);
    });
    facade.reset();
    response.next(csvResult());
    response.complete();

    expect(facade.csvSummary()).toBeNull();
    expect(facade.csvSuccess()).toBe('');
    expect(facade.isCsvSubmitting()).toBe(false);
    expect(outcomes).toEqual([null]);
  });

  it('ignores the answer of a manual request the page cancelled when the modal closed', () => {
    const response = new Subject<ManualEnrollmentResult>();
    upload.manual = response.asObservable();
    const outcomes: unknown[] = [];

    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe(outcome => {
      outcomes.push(outcome);
    });
    facade.reset();
    response.next(manualResult());
    response.complete();

    expect(facade.manualResult()).toBeNull();
    expect(facade.manualSuccess()).toBe('');
    expect(facade.isManualSubmitting()).toBe(false);
    expect(outcomes).toEqual([null]);
  });

  it('returns both channels to idle so a reopened modal starts clean', () => {
    facade.enrollManually('cohort-1', 'usuario71@example.com').subscribe();
    facade.importCsv('cohort-1', new File(['x'], 'padron.csv')).subscribe();

    facade.reset();

    expect(facade.manualSuccess()).toBe('');
    expect(facade.manualResult()).toBeNull();
    expect(facade.csvSuccess()).toBe('');
    expect(facade.csvSummary()).toBeNull();
  });
});
