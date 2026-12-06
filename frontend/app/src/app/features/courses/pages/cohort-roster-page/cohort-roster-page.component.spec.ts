import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../core/models/problem-details.model';
import { ExportService } from '../../../../core/services/export.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CoursesService } from '../../data-access/courses.service';
import { RosterFacade } from '../../data-access/roster.facade';
import { RosterStudent } from '../../data-access/roster.models';
import { CsvImportResult } from '../../data-access/csv-import.models';
import {
  ManualEnrollmentRequest,
  ManualEnrollmentResult,
} from '../../data-access/roster-upload.models';
import { RosterUploadService } from '../../data-access/roster-upload.service';
import { CohortRosterPageComponent } from './cohort-roster-page.component';
import { ToastService } from '../../../../core/services/toast.service';

/** The `ApiError` the auth interceptor builds for this answer. */
function interceptedProblem(problem: ProblemDetails): ApiError {
  return new ApiError(problem, problemSlug(problem));
}

const UNTYPED_PROBLEM: ProblemDetails = {
  type: 'about:blank',
  title: 'Internal Server Error',
  status: 500,
  detail: 'Course Cohort cohort-101 roster query failed',
  instance: '/course/course-cohorts/cohort-101/student-roster',
  requestId: 'req-1',
};

const FORBIDDEN_PROBLEM: ProblemDetails = {
  type: 'https://tpi.utn.frc/errors/access-denied',
  title: 'Forbidden',
  status: 403,
  detail: 'User 42 is not a member of cohort cohort-101',
  instance: '/course/course-cohorts/cohort-101/student-roster',
  requestId: 'req-2',
  code: 'FORBIDDEN',
};

class CoursesServiceStub {
  blobResponse: Observable<Blob> = of(
    new Blob(['legajo,nombre,apellido,email\r\n1,Ana,Acuña,usuario36@example.com'], {
      type: 'text/csv',
    }),
  );

  exportCohortRosterCsv(_cohortId: string): Observable<Blob> {
    return this.blobResponse;
  }
}

class CohortContextFacadeStub {
  readonly canWrite = signal(true);
}

class RosterUploadServiceStub {
  lastCohortId = '';
  lastManualEmail = '';
  lastImportedFile: File | null = null;

  enrollManually(
    cohortId: string,
    payload: ManualEnrollmentRequest,
  ): Observable<ManualEnrollmentResult> {
    this.lastCohortId = cohortId;
    this.lastManualEmail = payload.institutionalEmail;
    return of({
      processedCount: 1,
      addedCount: 1,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  }

  importCsv(cohortId: string, file: File): Observable<CsvImportResult> {
    this.lastCohortId = cohortId;
    this.lastImportedFile = file;
    return of({
      processedCount: 1,
      addedCount: 1,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  }
}

class RosterFacadeStub {
  readonly students = signal<RosterStudent[]>([
    {
      institutionalEmail: 'usuario74@example.com',
      studentNumber: '11999',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
    {
      institutionalEmail: 'usuario75@example.com',
      studentNumber: '11998',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
  ]);
  readonly searchTerm = signal('');
  readonly page = signal(0);
  readonly pageSize = signal(10);
  readonly totalPages = signal(1);
  readonly totalElements = signal(2);
  readonly isLoading = signal(false);
  readonly isFirstLoad = (): boolean => this.isLoading();
  readonly error = signal<unknown>(undefined);
  readonly isEmpty = signal(false);
  readonly hasActiveSearch = signal(false);

  readonly cohortId = signal('cohort-101');
  reloadCalled = false;

  setCohortId(id: string): void {
    this.cohortId.set(id);
  }

  setSearch(term: string): void {
    this.searchTerm.set(term);
    this.page.set(0);
  }

  goToPage(index: number): void {
    this.page.set(index);
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  reload(): void {
    this.reloadCalled = true;
  }
}

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

describe('CohortRosterPageComponent', () => {
  let component: CohortRosterPageComponent;
  let fixture: ComponentFixture<CohortRosterPageComponent>;
  let compiled: HTMLElement;
  let facade: RosterFacadeStub;
  let cohortFacade: CohortContextFacadeStub;
  let coursesService: CoursesServiceStub;
  let uploadService: RosterUploadServiceStub;
  let saveSpy: ReturnType<typeof vi.fn>;
  let router: Router;

  beforeEach(async () => {
    facade = new RosterFacadeStub();
    cohortFacade = new CohortContextFacadeStub();
    uploadService = new RosterUploadServiceStub();
    coursesService = new CoursesServiceStub();
    saveSpy = vi.fn();

    await TestBed.configureTestingModule({
      imports: [CohortRosterPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RosterFacade, useValue: facade },
        { provide: CohortContextFacade, useValue: cohortFacade },
        { provide: RosterUploadService, useValue: uploadService },
        { provide: CoursesService, useValue: coursesService },
        { provide: ExportService, useValue: { saveBlob: saveSpy } },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(CohortRosterPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'cohort-101');
    fixture.detectChanges();
    compiled = fixture.nativeElement as HTMLElement;
  });

  it('renders the page title and a search control with an accessible label', () => {
    expect(compiled.querySelector('h1')?.textContent).toContain('Padrón del curso');

    const input = fixture.debugElement.query(By.css('generic-input'));
    expect(input).not.toBeNull();
    expect((input.nativeElement as HTMLElement).textContent).toContain('Buscar alumno');
  });

  it('binds the route cohort id into the facade via the effect', () => {
    expect(facade.cohortId()).toBe('cohort-101');
  });

  it('renders the roster table with the current page students', () => {
    const table = fixture.debugElement.query(By.css('app-roster-table'));
    expect(table).not.toBeNull();
    expect(facade.students().length).toBe(2);
  });

  it('delegates real-time search to the facade and resets pagination', () => {
    facade.page.set(2);
    fixture.debugElement.query(By.css('generic-input')).triggerEventHandler('valueChange', '11999');

    expect(facade.searchTerm()).toBe('11999');
    expect(facade.page()).toBe(0);
  });

  it('shows the loading spinner and hides content while fetching', () => {
    facade.isLoading.set(true);
    fixture.detectChanges();

    const stateContainer = compiled.querySelector('.state-container');
    expect(stateContainer?.getAttribute('aria-busy')).toBe('true');
    expect(compiled.querySelector('generic-spinner')).toBeTruthy();
    expect(compiled.querySelector('app-roster-table')).toBeNull();
  });

  it('shows an error callout and retries through the facade', () => {
    facade.isLoading.set(false);
    facade.error.set(new Error('Backend offline'));
    facade.students.set([]);
    fixture.detectChanges();

    const callout = compiled.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('Error al cargar el padrón');
    expect(callout?.textContent).toContain(
      'No pudimos cargar el padrón de alumnos. Por favor, intentá nuevamente en unos minutos.',
    );
    expect(callout?.textContent).not.toContain('Backend offline');

    fixture.debugElement
      .queryAll(By.css('generic-button'))
      .find(btn => (btn.nativeElement as HTMLElement).textContent?.includes('Reintentar'))
      ?.triggerEventHandler('click', undefined);
    fixture.detectChanges();

    expect(facade.reloadCalled).toBe(true);
  });

  it('shows the screen text, never the backend detail, when the roster load fails', () => {
    facade.error.set(interceptedProblem(UNTYPED_PROBLEM));
    facade.students.set([]);
    fixture.detectChanges();

    const callout = compiled.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain(
      'No pudimos cargar el padrón de alumnos. Por favor, intentá nuevamente en unos minutos.',
    );
    expect(callout?.textContent).not.toContain('roster query failed');
    expect(callout?.textContent).not.toContain('Internal Server Error');
  });

  it('shows the agreed text of the error type when the roster load is forbidden', () => {
    facade.error.set(interceptedProblem(FORBIDDEN_PROBLEM));
    facade.students.set([]);
    fixture.detectChanges();

    const callout = compiled.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('No tenés permisos para realizar esta acción.');
    expect(callout?.textContent).not.toContain('not a member');
  });

  it('shows the empty state without results when the roster is empty', () => {
    facade.isEmpty.set(true);
    fixture.detectChanges();

    const emptyState = compiled.querySelector('generic-empty-state');
    expect(emptyState?.textContent).toContain('Padrón sin alumnos');
  });

  it('shows a search-aware empty state when the search returns nothing', () => {
    facade.isEmpty.set(true);
    facade.hasActiveSearch.set(true);
    fixture.detectChanges();

    const emptyState = compiled.querySelector('generic-empty-state');
    expect(emptyState?.textContent).toContain('Sin resultados para la búsqueda');
  });

  it('paginates with the shared pagination bounded by the total pages', () => {
    facade.totalPages.set(3);
    facade.totalElements.set(25);
    fixture.detectChanges();

    expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    const previous = (): HTMLButtonElement =>
      compiled.querySelector<HTMLButtonElement>('button[aria-label="Página anterior"]')!;
    const next = (): HTMLButtonElement =>
      compiled.querySelector<HTMLButtonElement>('button[aria-label="Página siguiente"]')!;
    expect(previous().disabled).toBe(true);

    next().click();
    expect(facade.page()).toBe(1);

    fixture.detectChanges();
    expect(compiled.querySelector('generic-pagination')?.textContent).toContain('de 25');

    previous().click();
    expect(facade.page()).toBe(0);
  });

  it('updates page size and resets page when pageSize changes', () => {
    facade.page.set(2);
    facade.setPageSize(20);
    expect(facade.pageSize()).toBe(20);
    expect(facade.page()).toBe(0);
  });

  it('hides the pagination when there is a single page', () => {
    expect(compiled.querySelector('generic-pagination')).toBeNull();
  });

  it('renders accessible "Importar padrón" and "Exportar" buttons when canWrite is true', () => {
    const toolbar = compiled.querySelector('.roster-toolbar');
    expect(toolbar?.textContent).toContain('Importar padrón');
    expect(toolbar?.textContent).toContain('Exportar');
    expect(toolbar?.textContent).toContain('alumnos en el padrón');

    const toolbarButtons = fixture.debugElement
      .queryAll(By.css('.roster-toolbar generic-button'))
      .map(btn => (btn.nativeElement as HTMLElement).textContent ?? '');
    expect(toolbarButtons.some(text => text.includes('Importar padrón'))).toBe(true);
    expect(toolbarButtons.some(text => text.includes('Exportar'))).toBe(true);
    expect(compiled.querySelector('app-roster-table')).not.toBeNull();
  });

  it('opens the upload popup when "Importar padrón" is clicked without navigating away', () => {
    let navigatedUrl: unknown[] = [];
    router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
      navigatedUrl = [...commands];
      return Promise.resolve(true);
    };

    expect(component.isUploadModalOpen()).toBe(false);

    fixture.debugElement
      .queryAll(By.css('.roster-toolbar generic-button'))
      .find(btn => (btn.nativeElement as HTMLElement).textContent?.includes('Importar padrón'))
      ?.triggerEventHandler('click', undefined);

    expect(component.isUploadModalOpen()).toBe(true);
    // Import happens in the shared popup, so the page must not navigate away.
    expect(navigatedUrl).toEqual([]);
  });

  it('enrolls the email the modal submitted and refreshes the roster', () => {
    component.isUploadModalOpen.set(true);

    component.submitManual('usuario71@example.com');

    expect(uploadService.lastCohortId).toBe('cohort-101');
    expect(uploadService.lastManualEmail).toBe('usuario71@example.com');
    expect(facade.reloadCalled).toBe(true);
    expect(component.isUploadModalOpen()).toBe(false);
    expect(toastMessages().join(' ')).toContain('usuario71@example.com');
  });

  it('imports the file the modal submitted and refreshes the roster', () => {
    const file = new File(['x'], 'padron.csv', { type: 'text/csv' });

    component.submitCsv(file);

    expect(uploadService.lastCohortId).toBe('cohort-101');
    expect(uploadService.lastImportedFile).toBe(file);
    expect(facade.reloadCalled).toBe(true);
  });

  it('clears the CSV feedback when the modal reports a new file', () => {
    component.isUploadModalOpen.set(true);
    component.upload.csvSuccess.set('Se procesaron 4 filas.');
    component.upload.csvError.set('El servicio no está respondiendo bien.');
    fixture.detectChanges();

    fixture.debugElement
      .query(By.css('app-roster-upload-modal'))
      .triggerEventHandler('fileChanged', undefined);

    expect(component.upload.csvSuccess()).toBe('');
    expect(component.upload.csvError()).toBe('');
    expect(component.upload.csvSummary()).toBeNull();
  });

  it('resets the upload state when the modal is cancelled', () => {
    component.isUploadModalOpen.set(true);
    component.upload.manualSuccess.set('usuario71@example.com se agregó al padrón.');
    fixture.detectChanges();

    fixture.debugElement
      .query(By.css('app-roster-upload-modal'))
      .triggerEventHandler('cancelled', undefined);
    fixture.detectChanges();

    expect(component.isUploadModalOpen()).toBe(false);
    expect(component.upload.manualSuccess()).toBe('');
  });

  it('exports the full roster as a CSV file when "Exportar" is clicked', () => {
    fixture.debugElement
      .queryAll(By.css('.roster-toolbar generic-button'))
      .find(btn => (btn.nativeElement as HTMLElement).textContent?.includes('Exportar'))
      ?.triggerEventHandler('click', undefined);
    fixture.detectChanges();

    expect(saveSpy.mock.calls.length).toBe(1);
    const [blob, filename] = saveSpy.mock.calls[0] as [Blob, string];
    expect(filename).toBe('padron-cohort-101.csv');
    expect(blob.type).toContain('text/csv');
  });

  it('toasts a failed CSV export once', () => {
    coursesService.blobResponse = throwError(() => new Error('Backend offline'));

    component.exportRoster();
    fixture.detectChanges();

    expect(saveSpy).not.toHaveBeenCalled();
    // A one-off action: one toast.
    const toast = toastMessages().join(' ');
    expect(toast).toContain('No se pudo exportar el padrón');
  });

  it('hides the import and export buttons when canWrite is false', () => {
    cohortFacade.canWrite.set(false);
    fixture.detectChanges();

    const toolbarButtons = fixture.debugElement
      .queryAll(By.css('.roster-toolbar generic-button'))
      .map(btn => (btn.nativeElement as HTMLElement).textContent ?? '');
    expect(toolbarButtons.some(text => text.includes('Importar padrón'))).toBe(false);
    expect(toolbarButtons.some(text => text.includes('Exportar'))).toBe(false);
  });

  it('shows the screen text, never the backend detail, when the CSV export fails', () => {
    coursesService.blobResponse = throwError(() => interceptedProblem(UNTYPED_PROBLEM));

    component.exportRoster();
    fixture.detectChanges();

    expect(saveSpy).not.toHaveBeenCalled();
    // A one-off action: one toast.
    const toast = toastMessages().join(' ');
    expect(toast).toContain('No se pudo generar el CSV del padrón. Intentalo nuevamente.');
    expect(toast).not.toContain('roster query failed');
  });

  it('shows the agreed text of the error type when the CSV export is forbidden', () => {
    coursesService.blobResponse = throwError(() => interceptedProblem(FORBIDDEN_PROBLEM));

    component.exportRoster();
    fixture.detectChanges();

    expect(saveSpy).not.toHaveBeenCalled();
    // A one-off action: one toast.
    const toast = toastMessages().join(' ');
    expect(toast).toContain('No tenés permisos para realizar esta acción.');
    expect(toast).not.toContain('not a member');
  });
});
