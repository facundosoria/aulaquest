import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CsvImportResult } from './csv-import.models';
import { MANUAL_DUPLICATE_MESSAGE, ManualEnrollmentResult } from './roster-upload.models';
import { RosterUploadService } from './roster-upload.service';

/**
 * Pins the roster upload wire contract with the real caseConverterInterceptor:
 * the manual body leaves as `institutional_email`, the CSV endpoint receives
 * multipart form data and every response is normalized into camelCase
 * counters, including an empty (204) body.
 */
describe('roster upload wire contract (snake_case)', () => {
  let controller: HttpTestingController;
  let service: RosterUploadService;

  const cohortId = 'cohort-1';
  const csvEndpoint = '/api/course/course-cohorts/cohort-1/student-template';
  const manualEndpoint = '/api/course/course-cohorts/cohort-1/student-roster/entries';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RosterUploadService);
  });

  afterEach(() => controller.verify());

  it('sends the manual enrollment as an institutional_email body', () => {
    let result: ManualEnrollmentResult | undefined;
    service.enrollManually(cohortId, { institutionalEmail: 'usuario36@example.com' }).subscribe(value => {
      result = value;
    });

    const req = controller.expectOne(manualEndpoint);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ institutional_email: 'usuario36@example.com' });

    // The endpoint answers 201 with the created StudentRosterEntry.
    req.flush(
      { id: 'entry-1', student_number: '40510', institutional_email: 'usuario36@example.com' },
      { status: 201, statusText: 'Created' },
    );

    expect(result).toEqual({
      processedCount: 1,
      addedCount: 1,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  });

  it('posts the CSV as multipart and normalizes the snake_case summary', () => {
    const file = new File(['institutional_email\n'], 'padron.csv', { type: 'text/csv' });
    let result: CsvImportResult | undefined;
    service.importCsv(cohortId, file).subscribe(value => (result = value));

    const req = controller.expectOne(csvEndpoint);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toBeInstanceOf(FormData);
    expect((req.request.body as FormData).get('file')).toBeInstanceOf(File);

    req.flush({
      processed_count: 3,
      added_count: 2,
      duplicate_count: 1,
      rejected_count: 0,
      errors: [{ row_number: 4, field: 'institutional_email', message: 'duplicado' }],
    });

    expect(result).toEqual({
      processedCount: 3,
      addedCount: 2,
      duplicateCount: 1,
      rejectedCount: 0,
      errors: [{ rowNumber: 4, field: 'institutional_email', message: 'duplicado' }],
    });
  });

  it('turns a 204 empty CSV body into a zeroed summary', () => {
    let result: CsvImportResult | undefined;
    service.importCsv(cohortId, new File(['x'], 'p.csv')).subscribe(value => (result = value));

    const req = controller.expectOne(csvEndpoint);
    req.flush(null, { status: 204, statusText: 'No Content' });

    expect(result).toEqual({
      processedCount: 0,
      addedCount: 0,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  });

  it('maps the 400 duplicate answer into a zero-addition result', () => {
    let result: ManualEnrollmentResult | undefined;
    service.enrollManually(cohortId, { institutionalEmail: 'usuario36@example.com' }).subscribe(value => {
      result = value;
    });

    const req = controller.expectOne(manualEndpoint);
    req.flush(
      { code: 'BAD_REQUEST', message: MANUAL_DUPLICATE_MESSAGE, status: 400 },
      { status: 400, statusText: 'Bad Request' },
    );

    expect(result?.addedCount).toBe(0);
    expect(result?.duplicateCount).toBe(1);
    expect(result?.errors).toEqual([]);
  });

  it('maps a 403 to a permission message the professor can act on', () => {
    let message = '';
    service.enrollManually(cohortId, { institutionalEmail: 'usuario36@example.com' }).subscribe({
      error: (error: Error) => (message = error.message),
    });

    controller.expectOne(manualEndpoint).flush(null, { status: 403, statusText: 'Forbidden' });

    expect(message).toBe(
      'No tenés permiso para hacer esto. Si creés que es un error, consultalo con un docente o un administrador.',
    );
  });

  it('maps a 5xx on the CSV channel to a retryable availability message', () => {
    let message = '';
    service.importCsv(cohortId, new File(['x'], 'p.csv')).subscribe({
      error: (error: Error) => (message = error.message),
    });

    controller
      .expectOne(csvEndpoint)
      .flush('boom', { status: 503, statusText: 'Service Unavailable' });

    expect(message).toBe(
      'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.',
    );
  });
});
