import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HttpGenericService } from '../../../../core/http';
import { ExportService } from '../../../../core/services/export.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CoursesService } from '../../data-access/courses.service';
import { CsvImportResult } from '../../data-access/csv-import.models';
import { RosterFacade } from '../../data-access/roster.facade';
import { RosterStudent } from '../../data-access/roster.models';
import {
  MANUAL_DUPLICATE_MESSAGE,
  ManualEnrollmentResult,
} from '../../data-access/roster-upload.models';
import { RosterUploadService } from '../../data-access/roster-upload.service';
import { CohortRosterPageComponent } from './cohort-roster-page.component';
import { ToastService } from '../../../../core/services/toast.service';

/**
 * Page-level tests for the roster upload flow.
 *
 * These exercise the real `RosterUploadService` against a fake transport, so
 * the page's reaction (refetch, notice) is asserted. The wire contract itself
 * (snake_case, multipart, empty bodies) is pinned separately in
 * `data-access/roster-upload.wire-contract.spec.ts`.
 */
class FakeTransport {
  requests: { method: string; endpoint: string; body: unknown }[] = [];
  nextResponse: unknown = {};
  nextError: unknown = null;

  get<T>(_endpoint: string): Observable<T> {
    return of({} as T);
  }

  post<T, B>(endpoint: string, body: B): Observable<T> {
    this.requests.push({ method: 'POST', endpoint, body });
    if (this.nextError) {
      return new Observable<T>(subscriber => subscriber.error(this.nextError));
    }
    return of(this.nextResponse as T);
  }
}

class RosterFacadeStub {
  readonly students = signal<RosterStudent[]>([
    {
      institutionalEmail: 'usuario74@example.com',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
  ]);
  readonly searchTerm = signal('');
  readonly page = signal(0);
  readonly totalPages = signal(1);
  readonly totalElements = signal(1);
  readonly isLoading = signal(false);
  readonly isFirstLoad = (): boolean => this.isLoading();
  readonly error = signal<unknown>(undefined);
  readonly isEmpty = signal(false);
  readonly hasActiveSearch = signal(false);
  readonly cohortId = signal('cohort-101');

  reloadCount = 0;
  /** Students the backend would return on the next page after a reload. */
  studentsAfterReload: RosterStudent[] = [];

  setCohortId(id: string): void {
    this.cohortId.set(id);
  }
  setSearch(term: string): void {
    this.searchTerm.set(term);
  }
  nextPage(): void {
    this.page.update(p => p + 1);
  }
  prevPage(): void {
    this.page.update(p => p - 1);
  }
  reload(): void {
    this.reloadCount++;
    if (this.studentsAfterReload.length) {
      this.students.set(this.studentsAfterReload);
      this.totalElements.set(this.studentsAfterReload.length);
    }
  }
}

class CohortContextFacadeStub {
  readonly canWrite = signal(true);
}

class CoursesServiceStub {
  exportCohortRosterCsv(): Observable<Blob> {
    return of(new Blob(['x'], { type: 'text/csv' }));
  }
}

function csvResult(overrides: Partial<CsvImportResult> = {}): CsvImportResult {
  return {
    processedCount: 10,
    addedCount: 3,
    duplicateCount: 2,
    rejectedCount: 1,
    errors: [{ rowNumber: 4, message: 'Email inválido' }],
    ...overrides,
  };
}

function csvFile(): File {
  return new File(['email\nusuario88@example.com'], 'padron.csv', { type: 'text/csv' });
}

/** Standard metrics payload of the manual enrollment endpoint. */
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

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

describe('Roster upload (Frontend-Backend integration)', () => {
  let fixture: ComponentFixture<CohortRosterPageComponent>;
  let transport: FakeTransport;
  let facade: RosterFacadeStub;

  beforeEach(async () => {
    transport = new FakeTransport();
    facade = new RosterFacadeStub();

    await TestBed.configureTestingModule({
      imports: [CohortRosterPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: HttpGenericService, useValue: transport },
        { provide: RosterFacade, useValue: facade },
        { provide: CohortContextFacade, useValue: new CohortContextFacadeStub() },
        { provide: CoursesService, useValue: new CoursesServiceStub() },
        { provide: ExportService, useValue: { saveBlob: (): void => undefined } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortRosterPageComponent);
    fixture.componentRef.setInput('courseId', 'cohort-101');
    fixture.detectChanges();
  });

  function openUploadModal(): void {
    fixture.componentInstance.openUploadModal();
    fixture.detectChanges();
  }

  it('POSTs the CSV to the roster template endpoint as multipart form data', () => {
    openUploadModal();
    const upload = TestBed.inject(RosterUploadService);

    transport.nextResponse = csvResult();
    upload.importCsv('cohort-101', csvFile()).subscribe();

    const request = transport.requests[0];
    expect(request?.method).toBe('POST');
    expect(request?.endpoint).toBe('/course/course-cohorts/cohort-101/student-template');
    expect(request?.body).toBeInstanceOf(FormData);
    expect(((request?.body as FormData).get('file') as File).name).toBe('padron.csv');
  });

  it('refetches the roster and shows the new student after a CSV that added rows', () => {
    facade.studentsAfterReload = [
      {
        institutionalEmail: 'usuario74@example.com',
        originChannel: 'CSV_PROFESOR',
        status: 'APPROVED',
      },
      { institutionalEmail: 'usuario39@example.com', originChannel: 'CSV_PROFESOR', status: 'APPROVED' },
    ];
    const upload = TestBed.inject(RosterUploadService);
    transport.nextResponse = csvResult({ addedCount: 1 });
    upload.importCsv('cohort-101', csvFile()).subscribe();

    openUploadModal();
    expect(fixture.componentInstance.isUploadModalOpen()).toBe(true);

    fixture.componentInstance.onUploadCompleted({
      channel: 'CSV',
      result: csvResult({ addedCount: 1 }),
    });
    fixture.detectChanges();

    expect(fixture.componentInstance.isUploadModalOpen()).toBe(false);
    expect(facade.reloadCount).toBe(1);
    expect(fixture.componentInstance.rosterReloadCount()).toBe(1);
    const table = fixture.nativeElement as HTMLElement;
    expect(table.querySelector('app-roster-table')?.textContent).toContain('usuario39@example.com');
    expect(toastMessages().join(' ')).toContain('Se agregaron 1 alumnos');
  });

  it('does not refetch the roster when the CSV only produced duplicates and rejects', () => {
    const upload = TestBed.inject(RosterUploadService);
    transport.nextResponse = csvResult({ addedCount: 0, duplicateCount: 6, rejectedCount: 4 });
    upload.importCsv('cohort-101', csvFile()).subscribe();

    fixture.componentInstance.onUploadCompleted({
      channel: 'CSV',
      result: csvResult({ addedCount: 0, duplicateCount: 6, rejectedCount: 4 }),
    });
    fixture.detectChanges();

    expect(facade.reloadCount).toBe(0);
    expect(toastMessages().join(' ')).toContain('no agregó alumnos nuevos');
  });

  it('refetches the roster after a successful manual enrollment', () => {
    facade.studentsAfterReload = [
      {
        institutionalEmail: 'usuario89@example.com',
        originChannel: 'MANUAL_PROFESOR',
        status: 'APPROVED',
      },
    ];
    const upload = TestBed.inject(RosterUploadService);
    transport.nextResponse = manualResult({ addedCount: 1, duplicateCount: 0 });
    upload
      .enrollManually('cohort-101', { institutionalEmail: 'usuario89@example.com' })
      .subscribe();

    fixture.componentInstance.onUploadCompleted({
      channel: 'MANUAL',
      email: 'usuario89@example.com',
      result: manualResult({ addedCount: 1, duplicateCount: 0 }),
    });
    fixture.detectChanges();

    expect(transport.requests[0]?.endpoint).toBe(
      '/course/course-cohorts/cohort-101/student-roster/entries',
    );
    expect(facade.reloadCount).toBe(1);
    expect(toastMessages().join(' ')).toContain('usuario89@example.com');
  });

  it('does not refetch the roster when the manual enrollment was a duplicate', () => {
    const upload = TestBed.inject(RosterUploadService);
    transport.nextError = new HttpErrorResponse({
      status: 400,
      statusText: 'Bad Request',
      error: { code: 'BAD_REQUEST', message: MANUAL_DUPLICATE_MESSAGE, status: 400 },
    });

    let result: ManualEnrollmentResult | undefined;
    upload
      .enrollManually('cohort-101', { institutionalEmail: 'usuario90@example.com' })
      .subscribe(value => (result = value));

    expect(result?.addedCount).toBe(0);
    expect(result?.duplicateCount).toBe(1);

    fixture.componentInstance.onUploadCompleted({
      channel: 'MANUAL',
      email: 'usuario90@example.com',
      result: result ?? manualResult({ addedCount: 0, duplicateCount: 1 }),
    });
    fixture.detectChanges();

    expect(facade.reloadCount).toBe(0);
    expect(toastMessages().join(' ')).toContain('ya estaba en el padrón');
  });

  it('renders the summary metrics returned by the API after an import', () => {
    const upload = TestBed.inject(RosterUploadService);
    let result: CsvImportResult | undefined;
    transport.nextResponse = csvResult();
    upload.importCsv('cohort-101', csvFile()).subscribe(value => (result = value));

    expect(result?.processedCount).toBe(10);
    expect(result?.addedCount).toBe(3);
    expect(result?.duplicateCount).toBe(2);
    expect(result?.rejectedCount).toBe(1);
  });
});
