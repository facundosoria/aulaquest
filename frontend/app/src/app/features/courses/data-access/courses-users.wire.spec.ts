import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CoursesService } from './courses.service';

describe('CoursesService · users directory wire contract', () => {
  let service: CoursesService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CoursesService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the /users snake_case directory as camelCase professors', () => {
    let professors: { id: string; name: string }[] | undefined;
    service.getProfessors().subscribe(value => (professors = value));

    const req = http.expectOne(r => r.url === '/api/users');
    expect(req.request.params.get('size')).toBe('100');
    expect(req.request.method).toBe('GET');
    req.flush({
      items: [
        {
          id: 'u-1',
          first_names: 'Ana',
          last_names: 'Paz',
          email: 'usuario14@example.com',
          role: 'PROFESSOR',
          account_status: 'ACTIVE',
        },
        {
          id: 'u-2',
          first_names: 'Beto',
          last_names: 'Gil',
          email: 'usuario34@example.com',
          role: 'PROFESSOR',
          account_status: 'DEACTIVATED',
        },
      ],
      page: 0,
      size: 100,
      total_elements: 2,
      total_pages: 1,
    });

    expect(professors).toEqual([
      { id: 'u-1', name: 'Ana Paz', email: 'usuario14@example.com', role: 'PROFESSOR' },
    ]);
  });
});
