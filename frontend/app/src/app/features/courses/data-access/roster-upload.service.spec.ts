import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService } from '../../../core/http';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

import { CsvImportResult } from './csv-import.models';
import { MANUAL_DUPLICATE_MESSAGE, ManualEnrollmentResult } from './roster-upload.models';
import { RosterUploadError, RosterUploadService } from './roster-upload.service';

const MANUAL_FAILED = 'No pudimos agregar a esta persona. Revisá el correo y volvé a intentarlo.';
const CSV_FAILED =
  'No pudimos importar el archivo CSV. Verificá que las columnas y datos respeten el formato requerido.';

/** Problem Details answer of the course service, as the auth interceptor parses it. */
function problem(status: number, extra: Partial<ProblemDetails> = {}): ProblemDetails {
  return {
    type: 'about:blank',
    title: 'Error',
    status,
    detail: 'Request failed for /course/course-cohorts/c',
    instance: '/course/course-cohorts/c/student-template',
    requestId: 'req-1',
    ...extra,
  };
}

class HttpStub {
  lastPostEndpoint = '';
  lastPostBody: unknown = null;
  postResponse: Observable<unknown> = of({});

  post<T, B>(endpoint: string, body: B): Observable<T> {
    this.lastPostEndpoint = endpoint;
    this.lastPostBody = body;
    return this.postResponse as Observable<T>;
  }
}

/** Capture the rejection so the mapping can be asserted on the message. */
async function messageOf(result: Observable<unknown>): Promise<string> {
  try {
    await new Promise<void>((resolve, reject) =>
      result.subscribe({ next: () => resolve(), error: reject }),
    );
    return '';
  } catch (error) {
    return error instanceof Error ? error.message : String(error);
  }
}

describe('RosterUploadService', () => {
  let service: RosterUploadService;
  let http: HttpStub;

  beforeEach(() => {
    http = new HttpStub();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RosterUploadService,
        { provide: HttpGenericService, useValue: http },
      ],
    });
    service = TestBed.inject(RosterUploadService);
  });

  it('posts the manual enrollment to the cohort student-roster entries', () => {
    service.enrollManually('cohort-1', { institutionalEmail: 'usuario36@example.com' }).subscribe();

    // The listing path (`/students`) is a GET; the enrollment operation lives
    // under `/student-roster/entries`, so posting to the bare path would never
    // reach the service.
    expect(http.lastPostEndpoint).toBe('/course/course-cohorts/cohort-1/student-roster/entries');
    expect(http.lastPostEndpoint).not.toBe('/course/course-cohorts/cohort-1/students');
    expect(http.lastPostBody).toEqual({ institutionalEmail: 'usuario36@example.com' });
  });

  it('escapes the cohort id in the manual endpoint', () => {
    service.enrollManually('a/b', { institutionalEmail: 'usuario36@example.com' }).subscribe();

    expect(http.lastPostEndpoint).toBe('/course/course-cohorts/a%2Fb/student-roster/entries');
  });

  it('fails fast without a cohort id', async () => {
    expect(
      await messageOf(service.enrollManually('', { institutionalEmail: 'usuario36@example.com' })),
    ).toContain('identificador del curso');
    expect(await messageOf(service.importCsv('', new File(['x'], 'p.csv')))).toContain(
      'identificador del curso',
    );
  });

  it('sends the CSV as multipart form data', () => {
    const file = new File(['a,b'], 'padron.csv', { type: 'text/csv' });

    service.importCsv('cohort-1', file).subscribe();

    expect(http.lastPostEndpoint).toBe('/course/course-cohorts/cohort-1/student-template');
    expect(http.lastPostBody).toBeInstanceOf(FormData);
    expect((http.lastPostBody as FormData).get('file')).toBeInstanceOf(File);
  });

  it('uses the shared text of the status when the service sends a code', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(new ApiError(problem(403, { code: 'COURSE_ACCESS_DENIED' }), null)),
    );

    expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'a@b.com' }))).toBe(
      'No tenés permiso para hacer esto. Si creés que es un error, consultalo con un docente o un administrador.',
    );
  });

  it('uses the shared 5xx text when the CSV import hits a server failure', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(new ApiError(problem(503, { code: 'COURSE_UNAVAILABLE' }), null)),
    );

    expect(await messageOf(service.importCsv('c', new File(['x'], 'p.csv')))).toBe(
      'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.',
    );
  });

  it('uses the screen text and never shows the Problem Details detail of a service without code', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(
        new ApiError(problem(422, { detail: 'CSV header "institutional_email" not found' }), null),
      ),
    );

    expect(await messageOf(service.importCsv('c', new File(['x'], 'p.csv')))).toBe(CSV_FAILED);
  });

  it('uses the shared status text, not the body, for an answer that is not Problem Details', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(
        new HttpErrorResponse({
          status: 400,
          statusText: 'Bad Request',
          error: { detail: 'institutional_email must match pattern', message: 'Bad Request' },
        }),
      ),
    );

    expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'a@b.com' }))).toBe(
      'No pudimos procesar lo que enviaste. Revisá los datos e intentá de nuevo.',
    );
  });

  it('uses the shared status text instead of the HTTP status line', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(new HttpErrorResponse({ status: 404, statusText: 'Not Found' })),
    );

    expect(await messageOf(service.importCsv('c', new File(['x'], 'p.csv')))).toBe(
      'No encontramos lo que buscabas. Puede haber sido eliminado o movido; volvé atrás y probá de nuevo.',
    );
  });

  it('never shows the text of a non-HTTP rejection', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(new Error('Http failure response for /api/course: 0 Unknown Error')),
    );

    expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'a@b.com' }))).toBe(
      MANUAL_FAILED,
    );
  });

  it('rejects with a RosterUploadError so screens know the message is safe to show', async () => {
    http.postResponse = new Observable(subscriber =>
      subscriber.error(new HttpErrorResponse({ status: 500, statusText: 'Server Error' })),
    );

    const failure = await new Promise<unknown>(resolve =>
      service.importCsv('c', new File(['x'], 'p.csv')).subscribe({ error: resolve }),
    );

    expect(failure).toBeInstanceOf(RosterUploadError);
  });

  it('normalizes the CSV summary into the counters the UI reads', () => {
    http.postResponse = of({
      processedCount: 2,
      addedCount: 1,
      duplicateCount: 1,
      rejectedCount: 0,
      errors: [{ rowNumber: 4, field: 'institutional_email', message: 'duplicado' }],
    });

    let received: CsvImportResult | undefined;
    service.importCsv('c', new File(['x'], 'p.csv')).subscribe(value => (received = value));

    expect(received).toEqual({
      processedCount: 2,
      addedCount: 1,
      duplicateCount: 1,
      rejectedCount: 0,
      errors: [{ rowNumber: 4, field: 'institutional_email', message: 'duplicado' }],
    });
  });

  it('turns an empty body into a zeroed summary instead of crashing', () => {
    // The backend answers 200, but a stripped payload or a 204 from an
    // intermediary must not blow up `result.processedCount` in the modal.
    http.postResponse = of(undefined);

    let received: CsvImportResult | undefined;
    service.importCsv('c', new File(['x'], 'p.csv')).subscribe(value => (received = value));

    expect(received).toEqual({
      processedCount: 0,
      addedCount: 0,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  });

  it('defaults a partial summary counter to zero', () => {
    http.postResponse = of({ addedCount: 3 });

    let received: CsvImportResult | undefined;
    service.importCsv('c', new File(['x'], 'p.csv')).subscribe(value => (received = value));

    expect(received).toEqual({
      processedCount: 0,
      addedCount: 3,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  });

  describe('manual alta metrics', () => {
    const addedMetrics: ManualEnrollmentResult = {
      processedCount: 1,
      addedCount: 1,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    };

    it('reports one row read and added from the created entry', () => {
      http.postResponse = of({
        id: 'entry-1',
        studentNumber: '12345',
        institutionalEmail: 'usuario44@example.com',
      });

      let received: ManualEnrollmentResult | undefined;
      service
        .enrollManually('c', { institutionalEmail: 'usuario44@example.com' })
        .subscribe(value => (received = value));

      expect(received).toEqual(addedMetrics);
    });

    it('turns the 400 duplicate answer into a zero-addition load instead of a failure', () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: { code: 'BAD_REQUEST', message: MANUAL_DUPLICATE_MESSAGE, status: 400 },
          }),
        ),
      );

      let received: ManualEnrollmentResult | undefined;
      service
        .enrollManually('c', { institutionalEmail: 'usuario44@example.com' })
        .subscribe(value => (received = value));

      expect(received?.addedCount).toBe(0);
      expect(received?.duplicateCount).toBe(1);
      expect(received?.errors).toEqual([]);
    });

    it('recognises a duplicate reported as an RFC 7807 detail', () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: {
              type: 'about:blank',
              title: 'Bad Request',
              status: 400,
              detail: MANUAL_DUPLICATE_MESSAGE,
            },
          }),
        ),
      );

      let received: ManualEnrollmentResult | undefined;
      service
        .enrollManually('c', { institutionalEmail: 'usuario44@example.com' })
        .subscribe(value => (received = value));

      expect(received?.addedCount).toBe(0);
      expect(received?.duplicateCount).toBe(1);
    });

    it('recognises a duplicate by its code, whatever the detail says', () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            error: {
              status: 400,
              code: 'COURSE_STUDENT_ALREADY_ENROLLED',
              params: {},
              detail: 'Any wording the backend chooses',
            },
          }),
        ),
      );

      let received: ManualEnrollmentResult | undefined;
      service
        .enrollManually('c', { institutionalEmail: 'usuario44@example.com' })
        .subscribe(value => (received = value));

      expect(received?.addedCount).toBe(0);
      expect(received?.duplicateCount).toBe(1);
    });

    it('keeps a non-duplicate 400 as a failure', async () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: { code: 'BAD_REQUEST', message: 'institutional_email must be valid' },
          }),
        ),
      );

      expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'x@y.com' }))).toBe(
        'No pudimos procesar lo que enviaste. Revisá los datos e intentá de nuevo.',
      );
    });

    it('falls back to the status text when the 400 body has no message', async () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: { code: 'BAD_REQUEST', status: 400 },
          }),
        ),
      );

      expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'x@y.com' }))).toBe(
        'No pudimos procesar lo que enviaste. Revisá los datos e intentá de nuevo.',
      );
    });

    it('keeps a 400 with a text body as a non-duplicate failure', async () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: 'institutional_email must be valid',
          }),
        ),
      );

      expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'x@y.com' }))).toBe(
        'No pudimos procesar lo que enviaste. Revisá los datos e intentá de nuevo.',
      );
    });

    it('keeps a 400 with a null body as a non-duplicate failure', async () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(
          new HttpErrorResponse({
            status: 400,
            statusText: 'Bad Request',
            error: null,
          }),
        ),
      );

      expect(await messageOf(service.enrollManually('c', { institutionalEmail: 'x@y.com' }))).toBe(
        'No pudimos procesar lo que enviaste. Revisá los datos e intentá de nuevo.',
      );
    });

    it('falls back to the screen copy when the error keeps its server detail', async () => {
      http.postResponse = new Observable(subscriber =>
        subscriber.error(new ApiError(problem(400, { detail: 'email: invalid' }), 'validation')),
      );

      expect(await messageOf(service.importCsv('c', new File(['x'], 'p.csv')))).toBe(
        'No pudimos importar el archivo CSV. Verificá que las columnas y datos respeten el formato requerido.',
      );
    });

    it('reports the alta even when the backend body is empty', () => {
      http.postResponse = of(undefined);

      let received: ManualEnrollmentResult | undefined;
      service
        .enrollManually('c', { institutionalEmail: 'usuario44@example.com' })
        .subscribe(value => (received = value));

      expect(received).toEqual(addedMetrics);
    });
  });
});
