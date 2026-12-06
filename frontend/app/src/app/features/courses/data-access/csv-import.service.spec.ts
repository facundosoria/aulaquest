import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CsvImportService } from './csv-import.service';

class HttpGenericServiceStub {
  postEndpoint = '';
  postBody: unknown;
  postOptions: RequestOptions | undefined;
  postResponse: Observable<unknown> = of({});

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.postEndpoint = endpoint;
    this.postBody = body;
    this.postOptions = options;
    return this.postResponse as Observable<T>;
  }
}

describe('CsvImportService', () => {
  let service: CsvImportService;
  let httpService: HttpGenericServiceStub;
  const cohortId = 'cohort-123';

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: HttpGenericService, useValue: httpService }],
    });
    service = TestBed.inject(CsvImportService);
  });

  describe('addRosterEntry', () => {
    it('posts the email as an object for the interceptor to convert', () => {
      service.addRosterEntry(cohortId, 'usuario25@example.com').subscribe();

      expect(httpService.postEndpoint).toBe(
        '/course/course-cohorts/cohort-123/student-roster/entries',
      );
      expect(httpService.postBody).toEqual({ institutionalEmail: 'usuario25@example.com' });
      // The screen shows a rejected entry next to the form.
      expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('rejects with error when cohortId is missing', () => {
      let errorMessage = '';
      service.addRosterEntry('', 'usuario25@example.com').subscribe({
        error: (err: Error) => (errorMessage = err.message),
      });

      expect(errorMessage).toBe('Falta el identificador del curso.');
    });
  });
});
