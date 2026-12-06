import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { SKIP_ERROR_TOAST } from '../../http';
import { caseConverterInterceptor } from '../../interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../services/token-store.service';
import { DEFAULT_SYSTEM_SETTINGS } from './system-settings.models';
import { SystemSettingsService } from './system-settings.service';

const URL = '/api/backoffice/system-settings';

describe('SystemSettingsService', () => {
  let service: SystemSettingsService;
  let httpMock: HttpTestingController;
  const isAuthenticated = signal(true);
  const organizationId = signal<string | null>('org-1');

  beforeEach(() => {
    isAuthenticated.set(true);
    organizationId.set('org-1');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: TokenStoreService, useValue: { isAuthenticated, organizationId } },
      ],
    });
    service = TestBed.inject(SystemSettingsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  const settle = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

  const flushList = async (body: object[]): Promise<void> => {
    TestBed.tick();
    httpMock.expectOne(URL).flush(body);
    await settle();
  };

  it('answers the defaults before the settings arrive', async () => {
    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
    expect(service.isLoaded()).toBe(false);
    await flushList([]);
  });

  it('drops the settings of organization A and fetches the ones of B when the scope changes', async () => {
    await flushList([{ key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 }]);
    expect(service.settings().dateTimeFormat).toBe('yyyy-MM-dd');

    organizationId.set('org-2');
    TestBed.tick();

    expect(service.isLoaded()).toBe(false);
    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
    await flushList([{ key: 'SYS-03', value: 'dd.MM.yyyy', version: 1 }]);
    expect(service.settings().dateTimeFormat).toBe('dd.MM.yyyy');
  });

  it('does not ask for the settings while signed out', () => {
    isAuthenticated.set(false);
    TestBed.tick();

    httpMock.expectNone(URL);
    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
  });

  it('does not ask for the settings from a platform account, which has no organization', () => {
    organizationId.set(null);
    TestBed.tick();

    httpMock.expectNone(URL);
    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
  });

  it('types the snake_case list the backend returns', async () => {
    await flushList([
      { key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 },
      { key: 'SYS-05', value: { min_days: 3, default_days: 15, max_days: 60 }, version: 1 },
    ]);

    expect(service.isLoaded()).toBe(true);
    expect(service.isLoading()).toBe(false);
    expect(service.hasLoadError()).toBe(false);
    expect(service.settings().dateTimeFormat).toBe('yyyy-MM-dd');
    expect(service.settings().reportLimits).toEqual({ minDays: 3, defaultDays: 15, maxDays: 60 });
    expect(service.settings().language).toBe('es');
  });

  it('goes back to the defaults after a logout', async () => {
    await flushList([{ key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 }]);
    expect(service.settings().dateTimeFormat).toBe('yyyy-MM-dd');

    isAuthenticated.set(false);
    TestBed.tick();

    expect(service.isLoaded()).toBe(false);
    expect(service.entries()).toEqual([]);
    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
  });

  it('keeps the defaults when the request fails', async () => {
    TestBed.tick();
    expect(service.isLoading()).toBe(true);
    const request = httpMock.expectOne(URL);
    // A background read: the person did not ask for it, so a failure is not toasted.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(service.settings()).toEqual(DEFAULT_SYSTEM_SETTINGS);
    expect(service.isLoaded()).toBe(false);
    expect(service.hasLoadError()).toBe(true);
  });

  it('PUTs the value in snake_case and applies the answer right away', async () => {
    await flushList([
      { key: 'SYS-05', value: { min_days: 7, default_days: 30, max_days: 180 }, version: 1 },
    ]);

    let version = 0;
    service
      .update('SYS-05', { minDays: 7, defaultDays: 14, maxDays: 180 })
      .subscribe(setting => (version = setting.version));

    const request = httpMock.expectOne(`${URL}/SYS-05`);
    expect(request.request.method).toBe('PUT');
    // The settings page shows a failure next to its field: no global toast or banner.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      value: { min_days: 7, default_days: 14, max_days: 180 },
    });
    request.flush({
      key: 'SYS-05',
      value: { min_days: 7, default_days: 14, max_days: 180 },
      version: 2,
    });

    expect(version).toBe(2);
    expect(service.settings().reportLimits.defaultDays).toBe(14);
    expect(service.entries().find(entry => entry.key === 'SYS-05')?.version).toBe(2);
  });

  it('drops an answer older than the version already applied', async () => {
    await flushList([{ key: 'SYS-03', value: 'dd/MM/yyyy HH:mm', version: 1 }]);

    service.update('SYS-03', 'yyyy-MM-dd').subscribe();
    service.update('SYS-03', 'dd-MM-yyyy').subscribe();
    const [first, second] = httpMock.match(`${URL}/SYS-03`);

    second.flush({ key: 'SYS-03', value: 'dd-MM-yyyy', version: 3 });
    first.flush({ key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 });

    expect(service.settings().dateTimeFormat).toBe('dd-MM-yyyy');
    expect(service.entries().find(entry => entry.key === 'SYS-03')?.version).toBe(3);
  });

  it('leaves the settings untouched when the PUT is rejected', async () => {
    await flushList([{ key: 'SYS-03', value: 'dd/MM/yyyy HH:mm', version: 1 }]);

    let status = 0;
    service
      .update('SYS-03', 'not a pattern %')
      .subscribe({ error: (error: HttpErrorResponse) => (status = error.status) });
    httpMock
      .expectOne(`${URL}/SYS-03`)
      .flush({ message: 'Formato inválido' }, { status: 400, statusText: 'Bad Request' });

    expect(status).toBe(400);
    expect(service.settings().dateTimeFormat).toBe('dd/MM/yyyy HH:mm');
  });

  it('fetches the whole list again when an update lands after a failed load', async () => {
    TestBed.tick();
    httpMock.expectOne(URL).flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    service.update('SYS-03', 'yyyy-MM-dd').subscribe();
    httpMock.expectOne(`${URL}/SYS-03`).flush({ key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 });
    await flushList([
      { key: 'SYS-01', value: 'en', version: 1 },
      { key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 },
    ]);

    expect(service.isLoaded()).toBe(true);
    expect(service.entries().length).toBe(2);
    expect(service.settings().language).toBe('en');
  });

  it('keeps the whole list when an update lands while it is still loading', async () => {
    TestBed.tick();
    const load = httpMock.expectOne(URL);

    service.update('SYS-03', 'yyyy-MM-dd').subscribe();
    httpMock.expectOne(`${URL}/SYS-03`).flush({ key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 });
    TestBed.tick();

    const list = [
      { key: 'SYS-01', value: 'en', version: 1 },
      { key: 'SYS-03', value: 'yyyy-MM-dd', version: 2 },
    ];
    if (load.cancelled) {
      httpMock.expectOne(URL).flush(list);
    } else {
      load.flush(list);
    }
    await settle();

    expect(service.entries().length).toBe(2);
    expect(service.settings().language).toBe('en');
  });
});
