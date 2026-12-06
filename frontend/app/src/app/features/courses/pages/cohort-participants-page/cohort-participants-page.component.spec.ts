import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { Signal, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import {
  GenericConfirmModal,
  GenericEmptyState,
  GenericModal,
  GenericSearchField,
  GenericSelect,
  GenericTextarea,
  ToastService,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../core/services/export.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import {
  AssignParticipantGroupRequest,
  ChangeParticipantRoleRequest,
  ChangeParticipantStatusRequest,
  CohortParticipant,
  CohortParticipantPageResponse,
  CohortParticipantsQuery,
  UpdateCohortProfessorStatusRequest,
} from '../../data-access/cohort-participant.models';
import {
  CohortParticipantsService,
  IncompleteParticipantsReadError,
} from '../../data-access/cohort-participants.service';
import { CoursesService } from '../../data-access/courses.service';
import { CsvImportResult } from '../../data-access/csv-import.models';
import { CsvImportService } from '../../data-access/csv-import.service';
import { EnrollmentResponse } from '../../data-access/enrollment.models';
import {
  ManualEnrollmentRequest,
  ManualEnrollmentResult,
} from '../../data-access/roster-upload.models';
import { RosterUploadService } from '../../data-access/roster-upload.service';
import { InvitationCodeModalComponent } from '../../ui/invitation-code-modal/invitation-code-modal.component';
import { CohortParticipantsPageComponent } from './cohort-participants-page.component';

interface FakeCohortContextFacade {
  cohort: () => {
    id: string;
    name: string;
    courseBaseName: string;
    professorId?: string;
    invitationCode?: string;
  };
  membership: Signal<unknown>;
  canManageParticipants: Signal<boolean>;
  isStudent: WritableSignal<boolean>;
  isRegeneratingCode: Signal<boolean>;
  regenerateCodeError: Signal<string>;
  isSavingCode: Signal<boolean>;
  saveCodeError: Signal<string>;
  regenerateInvitationCode: ReturnType<typeof vi.fn>;
  setInvitationCode: ReturnType<typeof vi.fn>;
  clearSaveCodeError: ReturnType<typeof vi.fn>;
  notifyParticipantsChanged?: ReturnType<typeof vi.fn>;
}

class MockCohortGroupsService {
  readonly groupsData = signal<CohortGroup[]>([
    { id: 'g-1', name: 'Grupo Alpha', courseCohortId: 'cohort-100' },
    { id: 'g-2', name: 'Grupo Beta', courseCohortId: 'cohort-100' },
  ]);

  lastAdded?: { cohortId: string; participantId: string; cohortGroupId: string };
  lastRemoved?: { cohortId: string; participantId: string; cohortGroupId: string };

  listGroups(_cohortId: () => string | undefined): HttpResourceRef<CohortGroup[] | undefined> {
    return {
      value: this.groupsData,
      hasValue: () => this.groupsData() !== undefined,
      isLoading: signal(false),
      error: signal(null),
      status: () => 'resolved',
      reload: () => true,
    } as unknown as HttpResourceRef<CohortGroup[] | undefined>;
  }

  addStudentToGroup(
    cohortId: string,
    participantId: string,
    cohortGroupId: string,
  ): Observable<CohortParticipant> {
    this.lastAdded = { cohortId, participantId, cohortGroupId };
    return of({ id: participantId } as CohortParticipant);
  }

  removeStudentFromGroup(
    cohortId: string,
    participantId: string,
    cohortGroupId: string,
  ): Observable<CohortParticipant> {
    this.lastRemoved = { cohortId, participantId, cohortGroupId };
    return of({ id: participantId } as CohortParticipant);
  }
}

class MockCoursesService {
  exportCalled = false;
  lastApproved?: { id: string; reason: string };
  lastRejected?: { id: string; reason: string };
  lastWithdrawn?: { id: string; reason: string };
  failWithdraw = false;

  withdrawEnrollment(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    this.lastWithdrawn = { id: enrollmentId, reason };
    if (this.failWithdraw) {
      return throwError(() => new Error('Error al dar de baja'));
    }
    return of({
      id: enrollmentId,
      courseCohortId: 'cohort-100',
      studentId: 'stud-1',
      status: 'REJECTED',
      enrollmentType: 'REGULAR',
      active: false,
      createdAt: '2026-03-01T10:00:00Z',
    });
  }

  exportCohortRosterCsv(_cohortId: string): Observable<Blob> {
    this.exportCalled = true;
    return of(new Blob(['studentNumber,email\n12345,usuario80@example.com'], { type: 'text/csv' }));
  }

  approveEnrollmentException(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    this.lastApproved = { id: enrollmentId, reason };
    return of({
      id: enrollmentId,
      courseCohortId: 'cohort-100',
      studentId: 'stud-1',
      status: 'VALIDATED',
      enrollmentType: 'REGULAR',
      active: true,
      createdAt: '2026-03-01T10:00:00Z',
    });
  }

  rejectEnrollment(enrollmentId: string, reason: string): Observable<EnrollmentResponse> {
    this.lastRejected = { id: enrollmentId, reason };
    return of({
      id: enrollmentId,
      courseCohortId: 'cohort-100',
      studentId: 'stud-1',
      status: 'REJECTED',
      enrollmentType: 'REGULAR',
      active: false,
      createdAt: '2026-03-01T10:00:00Z',
    });
  }

  lastReactivated?: string;
  failReactivate = false;
  reactivateEnrollment(enrollmentId: string): Observable<EnrollmentResponse> {
    this.lastReactivated = enrollmentId;
    if (this.failReactivate) {
      return throwError(() => new Error('Error al volver a activar'));
    }
    return of({
      id: enrollmentId,
      courseCohortId: 'cohort-100',
      studentId: 'stud-1',
      status: 'VALIDATED',
      enrollmentType: 'REGULAR',
      active: true,
      createdAt: '2026-03-01T10:00:00Z',
    });
  }
}

class MockCsvImportService {
  downloadTemplateCalled = false;
  lastImportedFile?: File;

  downloadTemplate(_cohortId: string): Observable<Blob> {
    this.downloadTemplateCalled = true;
    return of(new Blob(['studentNumber,email'], { type: 'text/csv' }));
  }

  importRoster(_cohortId: string, file: File): Observable<CsvImportResult> {
    this.lastImportedFile = file;
    return of({
      processedCount: 10,
      addedCount: 8,
      duplicateCount: 2,
      duplicatesCount: 2,
      rejectedCount: 0,
      errors: [],
    });
  }
}

class MockRosterUploadService {
  lastManualEmail = '';
  lastImportedFile?: File;

  enrollManually(
    _cohortId: string,
    payload: ManualEnrollmentRequest,
  ): Observable<ManualEnrollmentResult> {
    this.lastManualEmail = payload.institutionalEmail;
    return of({
      processedCount: 1,
      addedCount: 1,
      duplicateCount: 0,
      rejectedCount: 0,
      errors: [],
    });
  }

  importCsv(_cohortId: string, file: File): Observable<CsvImportResult> {
    this.lastImportedFile = file;
    return of({
      processedCount: 10,
      addedCount: 8,
      duplicateCount: 2,
      duplicatesCount: 2,
      rejectedCount: 0,
      errors: [],
    });
  }
}

class MockCohortParticipantsService {
  readonly mockData = signal<CohortParticipantPageResponse>({
    content: [
      {
        id: 'part-1',
        userId: 'u-1',
        fullName: 'Román Riquelme',
        email: 'usuario70@example.com',
        role: 'STUDENT',
        status: 'VALIDATED',
        groupId: 'g-1',
        groupName: 'Grupo Alpha',
        lastConnectionDatetime: '2026-03-15T12:00:00Z',
        enrolledDatetime: '2026-03-01T08:00:00Z',
      },
      {
        id: 'part-2',
        userId: 'u-2',
        fullName: 'Mario Santos',
        email: 'usuario81@example.com',
        role: 'PROFESSOR',
        status: 'ACTIVE',
        groupId: null,
        groupName: null,
        lastConnectionDatetime: null,
        enrolledDatetime: '2026-03-05T10:00:00Z',
      },
    ],
    page: 0,
    size: 10,
    pageSize: 10,
    total: 2,
    totalElements: 2,
    totalPages: 1,
  });

  readonly loading = signal(false);
  readonly hasValue = signal(true);
  readonly error = signal<unknown>(null);
  reloaded = false;

  /** The page Courses is asked for: read lazily, like the real resource does. */
  private request?: {
    query: () => CohortParticipantsQuery | undefined;
    page: () => number;
    size: () => number;
  };

  /** Rows Courses answers to the export; the page rows when unset. */
  exportRows?: CohortParticipant[];
  failExport = false;
  incompleteExport = false;
  lastExportQuery?: CohortParticipantsQuery;

  sentQuery(): CohortParticipantsQuery | undefined {
    return this.request?.query();
  }

  sentPage(): number | undefined {
    return this.request?.page();
  }

  getCohortParticipantsPageResource(
    query: () => CohortParticipantsQuery | undefined,
    page: () => number,
    size: () => number,
  ): HttpResourceRef<CohortParticipantPageResponse | undefined> {
    this.request = { query, page, size };
    return {
      value: this.mockData,
      hasValue: this.hasValue,
      isLoading: this.loading,
      error: this.error,
      status: () => (this.loading() ? 'loading' : this.error() ? 'error' : 'resolved'),
      reload: () => {
        this.reloaded = true;
        return true;
      },
    } as unknown as HttpResourceRef<CohortParticipantPageResponse | undefined>;
  }

  readCohortParticipants(query: CohortParticipantsQuery): Observable<CohortParticipant[]> {
    this.lastExportQuery = query;
    if (this.incompleteExport) {
      return throwError(() => new IncompleteParticipantsReadError(1, 2));
    }
    if (this.failExport) {
      return throwError(() => new HttpErrorResponse({ status: 503 }));
    }
    return of(this.exportRows ?? this.mockData().content);
  }

  lastRoleCall?: { cohortId: string; participantId: string; req: ChangeParticipantRoleRequest };
  lastGroupCall?: { cohortId: string; participantId: string; req: AssignParticipantGroupRequest };
  failRole = false;

  changeParticipantRole(
    cohortId: string,
    participantId: string,
    req: ChangeParticipantRoleRequest,
  ): Observable<CohortParticipant> {
    this.lastRoleCall = { cohortId, participantId, req };
    if (this.failRole) {
      return throwError(() => new Error('Error al modificar rol'));
    }
    return of({ id: 'part-1', role: 'PROFESSOR' } as CohortParticipant);
  }

  assignParticipantGroup(
    cohortId: string,
    participantId: string,
    req: AssignParticipantGroupRequest,
  ): Observable<CohortParticipant> {
    this.lastGroupCall = { cohortId, participantId, req };
    return of({ id: 'part-1', groupId: 'g-2' } as CohortParticipant);
  }

  lastStatusCall?: {
    cohortId: string;
    participantId: string;
    req: ChangeParticipantStatusRequest;
  };
  failStatus = false;

  changeParticipantStatus(
    cohortId: string,
    participantId: string,
    req: ChangeParticipantStatusRequest,
  ): Observable<CohortParticipant> {
    this.lastStatusCall = { cohortId, participantId, req };
    if (this.failStatus) {
      return throwError(() => new Error('Error al modificar estado'));
    }
    return of({ id: participantId, status: req.status } as CohortParticipant);
  }

  lastProfessorStatusCall?: {
    cohortId: string;
    professorId: string;
    req: UpdateCohortProfessorStatusRequest;
  };

  updateProfessorStatus(
    cohortId: string,
    professorId: string,
    req: UpdateCohortProfessorStatusRequest,
  ): Observable<CohortParticipant> {
    this.lastProfessorStatusCall = { cohortId, professorId, req };
    return of({
      id: professorId,
      status: req.active ? 'ACTIVE' : 'WITHDRAWN',
    } as CohortParticipant);
  }
}

class MockToastService {
  /** The app toast service reads the kit's list of toasts when it is created. */
  readonly toasts = signal<readonly unknown[]>([]);
  lastMessage = '';
  show(message: string): string {
    this.lastMessage = message;
    return 'toast-1';
  }
}

describe('CohortParticipantsPageComponent', () => {
  let fixture: ComponentFixture<CohortParticipantsPageComponent>;
  let component: CohortParticipantsPageComponent;
  let participantsService: MockCohortParticipantsService;
  let cohortGroupsService: MockCohortGroupsService;
  let coursesService: MockCoursesService;
  let csvImportService: MockCsvImportService;
  let toastService: MockToastService;
  let facadeStub: FakeCohortContextFacade;
  let savedBlobs: { blob: Blob; filename: string }[] = [];

  beforeEach(async () => {
    participantsService = new MockCohortParticipantsService();
    coursesService = new MockCoursesService();
    csvImportService = new MockCsvImportService();
    toastService = new MockToastService();
    savedBlobs = [];
    facadeStub = {
      cohort: (): {
        id: string;
        name: string;
        courseBaseName: string;
        professorId?: string;
        invitationCode?: string;
      } => ({
        id: 'cohort-100',
        name: 'Cohorte 2026',
        courseBaseName: 'Programación III',
        professorId: 'prof-1',
        invitationCode: 'JOIN-2026',
      }),
      membership: signal(null),
      canManageParticipants: signal(true),
      isStudent: signal(false),
      isRegeneratingCode: signal(false),
      regenerateCodeError: signal(''),
      isSavingCode: signal(false),
      saveCodeError: signal(''),
      regenerateInvitationCode: vi.fn(),
      setInvitationCode: vi.fn(),
      clearSaveCodeError: vi.fn(),
      notifyParticipantsChanged: vi.fn(),
    };
    const mockBlobSaver = (blob: Blob, filename: string): void => {
      savedBlobs.push({ blob, filename });
    };

    cohortGroupsService = new MockCohortGroupsService();
    await TestBed.configureTestingModule({
      imports: [CohortParticipantsPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CohortParticipantsService, useValue: participantsService },
        { provide: CohortGroupsService, useValue: cohortGroupsService },
        { provide: CoursesService, useValue: coursesService },
        { provide: CsvImportService, useValue: csvImportService },
        { provide: RosterUploadService, useValue: new MockRosterUploadService() },
        { provide: ExportService, useValue: { saveBlob: mockBlobSaver } },
        { provide: ToastService, useValue: toastService },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: of(convertToParamMap({ cohortId: 'cohort-100' })),
            snapshot: {
              paramMap: convertToParamMap({ cohortId: 'cohort-100' }),
            },
            parent: {
              paramMap: of(convertToParamMap({ cohortId: 'cohort-100' })),
              snapshot: { paramMap: convertToParamMap({ cohortId: 'cohort-100' }) },
            },
          },
        },
        {
          provide: CohortContextFacade,
          useValue: facadeStub,
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortParticipantsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders page header and subtitle', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-course-tab-header generic-title')?.textContent).toContain(
      'Participantes',
    );
  });

  it('explains the participants and the invitation code next to their headings', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const labels = [
      ...compiled.querySelectorAll(
        '.tab-header-title-row app-help-hint button, .title-row app-help-hint button',
      ),
    ].map(button => button.getAttribute('aria-label'));

    expect(labels).toEqual(['Ayuda: Participantes', 'Ayuda: Código de invitación']);
    expect(compiled.querySelector('h2 app-help-hint')).toBeNull();
  });

  it('resolves effective cohort ID from route/facade', () => {
    expect(component.effectiveCohortId()).toBe('cohort-100');
  });

  describe('progress of a student', () => {
    const student = { id: 'membership-1', userId: 'user-1', role: 'STUDENT' } as CohortParticipant;

    it('opens it by the user id of the student, not by the id of the membership', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.openProgress(student);

      expect(navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-100', 'students', 'user-1', 'progress'],
        { queryParams: {} },
      );
    });

    it('does nothing for a participant without a user id', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.openProgress({ ...student, userId: '' });

      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('invitation code panel', () => {
    it('shows the cohort invitation code with writer actions', () => {
      const section = (fixture.nativeElement as HTMLElement).querySelector('.invitation-section');
      expect(section).not.toBeNull();
      expect(section?.textContent).toContain('JOIN-2026');
      expect(section?.querySelector('generic-dropdown')).not.toBeNull();
      expect(section?.textContent).toContain('Administrar');
      expect(component.codeMenuItems().map(item => item.label)).toEqual([
        'Personalizar código',
        'Regenerar código',
      ]);
    });

    it('hides the code actions for a read-only member', () => {
      (facadeStub.canManageParticipants as WritableSignal<boolean>).set(false);
      fixture.detectChanges();

      const section = (fixture.nativeElement as HTMLElement).querySelector('.invitation-section');
      expect(section?.textContent).toContain('JOIN-2026');
      expect(section?.querySelector('generic-dropdown')).toBeNull();
    });

    it('opens the custom code modal from the "Administrar" menu', () => {
      component.onCodeAction({ id: 'customize', label: 'Personalizar código' });
      fixture.detectChanges();

      expect(component.isCodeModalOpen()).toBe(true);
      expect(fixture.debugElement.query(By.directive(InvitationCodeModalComponent))).not.toBeNull();
    });

    it('asks for a destructive confirmation before regenerating the code', () => {
      component.onCodeAction({ id: 'regenerate', label: 'Regenerar código' });
      fixture.detectChanges();

      expect(component.regenerateConfirmOpen()).toBe(true);
      expect(facadeStub.regenerateInvitationCode).not.toHaveBeenCalled();
      const confirm = fixture.debugElement.query(By.directive(GenericConfirmModal));
      expect(confirm).not.toBeNull();
      expect((confirm.componentInstance as GenericConfirmModal).destructive()).toBe(true);

      component.confirmRegenerateCode();
      fixture.detectChanges();

      expect(component.regenerateConfirmOpen()).toBe(false);
      expect(facadeStub.regenerateInvitationCode).toHaveBeenCalledTimes(1);
    });

    it('hides the invitation panel for students', () => {
      facadeStub.isStudent.set(true);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.invitation-section'),
      ).toBeNull();
    });

    it('regenerates the invitation code through the facade', () => {
      component.regenerateInvitationCode();

      expect(facadeStub.regenerateInvitationCode).toHaveBeenCalledTimes(1);
    });

    it('opens the custom code modal and closes it after a successful save', () => {
      component.openCodeModal();
      fixture.detectChanges();

      expect(component.isCodeModalOpen()).toBe(true);
      expect(facadeStub.clearSaveCodeError).toHaveBeenCalledTimes(1);
      expect(fixture.debugElement.query(By.directive(InvitationCodeModalComponent))).not.toBeNull();

      component.saveInvitationCode('NEW-CODE');
      expect(facadeStub.setInvitationCode).toHaveBeenCalledTimes(1);
      expect(facadeStub.setInvitationCode.mock.calls[0][0]).toBe('NEW-CODE');

      const onSaved = facadeStub.setInvitationCode.mock.calls[0][1] as () => void;
      expect(typeof onSaved).toBe('function');
      onSaved();
      expect(component.isCodeModalOpen()).toBe(false);
    });
  });

  describe('CSV export', () => {
    it('opens the column picker instead of downloading the roster of emails', () => {
      component.exportCsv();
      fixture.detectChanges();

      expect(component.isExportModalOpen()).toBe(true);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-participants-export-modal'),
      ).not.toBeNull();
      expect(coursesService.exportCalled).toBe(false);
      expect(savedBlobs).toEqual([]);
    });

    it('saves the participants it shows with the chosen columns, named after the course', async () => {
      component.exportCsv();
      component.exportParticipants(['fullName', 'email', 'role', 'groups', 'status']);

      expect(savedBlobs.map(saved => saved.filename)).toEqual([
        'participantes-programacion-iii.csv',
      ]);
      const lines = (await savedBlobs[0].blob.text()).replace('\uFEFF', '').split('\r\n');
      expect(lines[0]).toBe('Nombre completo;Email;Rol;Grupos;Estado');
      expect(lines).toContain('Román Riquelme;usuario70@example.com;Estudiante;Grupo Alpha;Activo');
      expect(lines).toContain('Mario Santos;usuario81@example.com;Profesor;;Activo');
      expect(component.isExportModalOpen()).toBe(false);
      expect(coursesService.exportCalled).toBe(false);
    });

    it('reads every page of the current filters and order from Courses, not only the one shown', async () => {
      component.roleFilter.set('STUDENT');
      component.sortBy.set('NEWEST_CONNECTION');
      participantsService.exportRows = [
        participantsService.mockData().content[0],
        { ...participantsService.mockData().content[0], id: 'part-9', fullName: 'Otra Página' },
      ];

      component.exportParticipants(['fullName']);

      const exported = participantsService.lastExportQuery;
      expect([exported?.cohortId, exported?.role, exported?.sort]).toEqual([
        'cohort-100',
        'STUDENT',
        'NEWEST_CONNECTION',
      ]);
      const lines = (await savedBlobs[0].blob.text()).replace('\uFEFF', '').split('\r\n');
      expect(lines.filter(Boolean)).toEqual(['Nombre completo', 'Román Riquelme', 'Otra Página']);
      expect(component.isExporting()).toBe(false);
    });

    it('tells a failed export once, in a toast, and saves nothing', () => {
      participantsService.failExport = true;

      component.exportParticipants(['fullName']);

      expect(savedBlobs).toEqual([]);
      expect(toastService.lastMessage).toBeTruthy();
      expect(component.isExporting()).toBe(false);
    });

    it('tells an export cut by a list that changed meanwhile, and saves nothing', () => {
      participantsService.incompleteExport = true;

      component.exportParticipants(['fullName']);

      expect(savedBlobs).toEqual([]);
      expect(toastService.lastMessage).toContain('La lista cambió mientras se exportaba');
      expect(component.isExporting()).toBe(false);
    });

    it('does not save a file without columns', () => {
      component.exportParticipants([]);

      expect(savedBlobs).toEqual([]);
    });

    it('closes the column picker without saving when it is cancelled', () => {
      component.exportCsv();
      component.closeExportModal();

      expect(component.isExportModalOpen()).toBe(false);
      expect(savedBlobs).toEqual([]);
    });
  });

  it('displays students and professors from participants endpoint', () => {
    const element = fixture.nativeElement as HTMLElement;
    const text = element.textContent ?? '';

    // Student from participants API
    expect(text).toContain('Román Riquelme');
    expect(text).toContain('usuario70@example.com');

    // Professor from participants API
    expect(text).toContain('Mario Santos');
    expect(text).toContain('usuario81@example.com');

    expect(component.combinedParticipants().length).toBe(2);
  });

  it('handles empty participants list gracefully', () => {
    participantsService.mockData.set({
      content: [],
      page: 0,
      size: 10,
      pageSize: 10,
      total: 0,
      totalElements: 0,
      totalPages: 0,
    });
    fixture.detectChanges();

    const participants = component.combinedParticipants();
    expect(participants.length).toBe(0);
  });

  it('sends the search to Courses once typing pauses, from the first page', () => {
    vi.useFakeTimers();
    try {
      component.page.set(2);
      const search = fixture.debugElement.query(By.directive(GenericSearchField));
      expect(search).not.toBeNull();
      (search.componentInstance as GenericSearchField).value.set('Riquelme');
      fixture.detectChanges();

      expect(component.searchTerm()).toBe('Riquelme');
      expect(participantsService.sentQuery()?.search).toBe('');

      vi.advanceTimersByTime(300);

      expect(participantsService.sentQuery()?.search).toBe('Riquelme');
      expect(component.page()).toBe(0);
    } finally {
      vi.useRealTimers();
    }
  });

  it('labels the import and export actions of the toolbar', () => {
    const toolbar = (fixture.nativeElement as HTMLElement).querySelector('.toolbar-actions');
    expect(toolbar?.textContent).toContain('Importar');
    expect(toolbar?.textContent).toContain('Exportar');
  });

  it('clears the CSV feedback when the import modal reports a new file', () => {
    component.isImportModalOpen.set(true);
    component.upload.csvSuccess.set('Se procesaron 10 filas.');
    component.upload.csvError.set('El servicio no está respondiendo bien.');
    fixture.detectChanges();

    fixture.debugElement
      .query(By.css('app-roster-upload-modal'))
      .triggerEventHandler('fileChanged', undefined);

    expect(component.upload.csvSuccess()).toBe('');
    expect(component.upload.csvError()).toBe('');
    expect(component.upload.csvSummary()).toBeNull();
  });

  it('resets the upload state when the import modal is cancelled', () => {
    component.isImportModalOpen.set(true);
    component.upload.manualSuccess.set('usuario71@example.com se agregó al padrón.');
    fixture.detectChanges();

    fixture.debugElement
      .query(By.css('app-roster-upload-modal'))
      .triggerEventHandler('cancelled', undefined);
    fixture.detectChanges();

    expect(component.isImportModalOpen()).toBe(false);
    expect(component.upload.manualSuccess()).toBe('');
  });

  it('offers sort, role, group and status selects with translated options', () => {
    // The selects live in the filters panel, rendered in an overlay only while it is open.
    expect(document.body.querySelectorAll('.filters-panel generic-select').length).toBe(0);

    component.filtersOpen.set(true);
    fixture.detectChanges();

    expect(document.body.querySelectorAll('.filters-panel generic-select').length).toBe(4);
    expect(component.roleFilterOptions()[0].label).toBe('Todos los roles');
    expect(component.groupFilterOptions().map(option => option.value)).toContain('UNASSIGNED');
    expect(component.sortSelectOptions()[1].label).toBe('Más recientes');
  });

  it('sends the role and group filters to Courses and clears them', () => {
    const sentGroup = (): unknown[] => [
      participantsService.sentQuery()?.groupId,
      participantsService.sentQuery()?.withoutGroup,
    ];
    component.selectRole('PROFESSOR');
    fixture.detectChanges();
    expect(component.roleFilter()).toBe('PROFESSOR');
    expect(component.activeFiltersCount()).toBe(1);
    expect(participantsService.sentQuery()?.role).toBe('PROFESSOR');

    // Groups are picked by id: two groups may share a name.
    expect(component.groupFilterOptions().map(option => option.value)).toEqual([
      '',
      'UNASSIGNED',
      'g-1',
      'g-2',
    ]);
    component.selectGroup('g-1');
    fixture.detectChanges();
    expect(component.activeFiltersCount()).toBe(2);
    expect(sentGroup()).toEqual(['g-1', false]);

    component.selectGroup('UNASSIGNED');
    expect(sentGroup()).toEqual([null, true]);

    component.clearAllFilters();
    fixture.detectChanges();
    expect(component.roleFilter()).toBe('');
    expect(component.groupFilter()).toBe('');
    expect(component.activeFiltersCount()).toBe(0);
    expect(participantsService.sentQuery()?.role).toBe('');
    expect(sentGroup()).toEqual([null, false]);
  });

  it('asks Courses for the order picked, by name when none is', () => {
    expect(participantsService.sentQuery()?.sort).toBe('NAME');

    component.sortBy.set('NEWEST_CONNECTION');
    expect(participantsService.sentQuery()?.sort).toBe('NEWEST_CONNECTION');

    component.sortBy.set('OLDEST_CONNECTION');
    expect(participantsService.sentQuery()?.sort).toBe('OLDEST_CONNECTION');
  });

  it('applies the picked sort option and resets the page', () => {
    component.page.set(2);
    component.selectSort('NEWEST_CONNECTION');
    expect(component.sortBy()).toBe('NEWEST_CONNECTION');
    expect(component.page()).toBe(0);

    component.selectSort('anything-else');
    expect(component.sortBy()).toBe('DEFAULT');
  });

  it('orders the list by the sort select, the only sort control, and clears it', () => {
    // The table headers do not sort.
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        'app-cohort-participants-table thead th button',
      ).length,
    ).toBe(0);

    component.filtersOpen.set(true);
    fixture.detectChanges();
    const sortSelect = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .find(select => (select.componentInstance as GenericSelect).label() === 'Ordenar por');
    expect(sortSelect).toBeDefined();

    sortSelect!.triggerEventHandler('valueChange', 'NEWEST_CONNECTION');
    fixture.detectChanges();
    expect(participantsService.sentQuery()?.sort).toBe('NEWEST_CONNECTION');

    sortSelect!.triggerEventHandler('valueChange', 'OLDEST_CONNECTION');
    fixture.detectChanges();
    expect(participantsService.sentQuery()?.sort).toBe('OLDEST_CONNECTION');

    // "Limpiar filtros" also resets the sort to its default.
    component.clearAllFilters();
    expect(component.sortBy()).toBe('DEFAULT');
    expect(participantsService.sentQuery()?.sort).toBe('NAME');
  });

  it('renders the loading skeleton when participantsResource is loading (CA-4)', () => {
    participantsService.hasValue.set(false);
    participantsService.loading.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const loading = host.querySelector<HTMLElement>('.loading-skeleton');
    expect(loading).not.toBeNull();
    expect(loading?.querySelector('generic-skeleton')).not.toBeNull();
    expect(loading?.querySelector('[aria-busy]')).toBeNull();
    expect(host.querySelector('[role="status"].tpi-sr-only')?.textContent).toContain(
      'Cargando nómina de participantes...',
    );
  });

  it('keeps the loading status region mounted, empties it once loaded, and stays silent on reload with visible rows (CA-4)', () => {
    const initialRows = participantsService.mockData();
    participantsService.hasValue.set(false);
    participantsService.loading.set(true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const status = host.querySelector<HTMLElement>('[role="status"].tpi-sr-only');
    expect(status?.textContent?.trim()).not.toBe('');

    participantsService.mockData.set(initialRows);
    participantsService.hasValue.set(true);
    participantsService.loading.set(false);
    fixture.detectChanges();

    expect(host.querySelector('[role="status"].tpi-sr-only')).toBe(status);
    expect(status?.textContent?.trim()).toBe('');
    expect(host.querySelector('.loading-skeleton')).toBeNull();

    // Reload while rows are already visible: do not announce loading or hide the table
    participantsService.loading.set(true);
    fixture.detectChanges();

    expect(host.querySelector('[role="status"].tpi-sr-only')).toBe(status);
    expect(status?.textContent?.trim()).toBe('');
    expect(host.querySelector('.loading-skeleton')).toBeNull();
    expect(host.querySelector('app-cohort-participants-table')).not.toBeNull();
  });

  it('renders GenericEmptyState when participants query fails (CA-4)', () => {
    participantsService.mockData.set({
      content: [],
      page: 0,
      size: 10,
      pageSize: 10,
      total: 0,
      totalElements: 0,
      totalPages: 0,
    });
    participantsService.error.set(new Error('Network failure'));
    fixture.detectChanges();

    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).not.toBeNull();
    const element = emptyState.nativeElement as HTMLElement;
    expect(element.textContent).toContain('No se pudieron cargar los participantes');
  });

  it('displays GenericEmptyState indicating no registered participants for empty cohort (BDD Escenario 3)', () => {
    participantsService.mockData.set({
      content: [],
      page: 0,
      size: 10,
      pageSize: 10,
      total: 0,
      totalElements: 0,
      totalPages: 0,
    });
    fixture.detectChanges();

    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).not.toBeNull();
    const element = emptyState.nativeElement as HTMLElement;
    expect(element.textContent).toContain('No hay participantes');
    expect(element.textContent).toContain('No hay participantes registrados en este curso.');
  });

  it('takes the totals of the filtered set from Courses and shows only the page it answered', () => {
    const items: CohortParticipant[] = Array.from({ length: 3 }, (_, i) => ({
      id: `page-${i}`,
      userId: `pu-${i}`,
      fullName: `Participante ${i}`,
      email: `page${i}@utn.edu.ar`,
      role: 'STUDENT',
      status: 'VALIDATED',
      groupId: null,
      groupName: null,
      lastConnectionDatetime: null,
      enrolledDatetime: '2026-03-01T08:00:00Z',
    }));
    participantsService.mockData.set({
      content: items,
      page: 0,
      size: 3,
      pageSize: 3,
      total: 300,
      totalElements: 300,
      totalPages: 100,
    });
    fixture.detectChanges();

    expect(component.totalElements()).toBe(300);
    expect(component.totalPages()).toBe(100);
    expect(component.paginatedParticipants().length).toBe(3);
    expect(component.viewTabs()[0].count).toBe(300);
  });

  it('moves back to the last page that has rows when the page asked for ran out of them', () => {
    component.page.set(4);
    participantsService.mockData.set({
      content: [],
      page: 4,
      size: 10,
      pageSize: 10,
      total: 15,
      totalElements: 15,
      totalPages: 2,
    });
    fixture.detectChanges();

    expect(component.page()).toBe(1);
  });

  it('asks Courses for the page picked (CA-2 / CA-3)', () => {
    const items: CohortParticipant[] = Array.from({ length: 20 }, (_, i) => ({
      id: `part-${i}`,
      userId: `u-${i}`,
      fullName: `Participante ${i}`,
      email: `part${i}@utn.edu.ar`,
      role: 'STUDENT',
      status: 'VALIDATED',
      groupId: null,
      groupName: null,
      lastConnectionDatetime: null,
      enrolledDatetime: '2026-03-01T08:00:00Z',
    }));

    participantsService.mockData.set({
      content: items,
      page: 0,
      size: 20,
      pageSize: 20,
      total: 25,
      totalElements: 25,
      totalPages: 2,
    });
    fixture.detectChanges();

    expect(component.totalPages()).toBe(2);
    expect(participantsService.sentPage()).toBe(0);
    expect(component.paginatedParticipants().length).toBe(20);
    expect(component.paginatedParticipants()[0].fullName).toBe('Participante 0');

    component.onPageChange(1);
    fixture.detectChanges();

    expect(component.page()).toBe(1);
    expect(participantsService.sentPage()).toBe(1);
  });

  it('renders a cohort response with 5 participants (3 students, 1 professor, 1 observer) in the table (Handoff cohorte 7926fe83)', () => {
    const fiveParticipants: CohortParticipant[] = [
      {
        id: 'std-1',
        userId: 'usr-1',
        firstName: 'Juan',
        lastName: 'Pérez',
        fullName: 'Juan Pérez',
        email: 'usuario82@example.com',
        role: 'STUDENT',
        status: 'VALIDATED',
        groupId: 'grp-alpha',
        groupName: 'Grupo Alpha',
        lastConnectionDatetime: '2026-03-20T10:00:00Z',
        enrolledDatetime: '2026-03-01T08:00:00Z',
      },
      {
        id: 'std-2',
        userId: 'usr-2',
        firstName: 'María',
        lastName: 'Gómez',
        fullName: 'María Gómez',
        email: 'usuario83@example.com',
        role: 'STUDENT',
        status: 'VALIDATED',
        groupId: 'grp-beta',
        groupName: 'Grupo Beta',
        lastConnectionDatetime: '2026-03-21T15:30:00Z',
        enrolledDatetime: '2026-03-02T09:00:00Z',
      },
      {
        id: 'std-3',
        userId: 'usr-3',
        firstName: 'Carlos',
        lastName: 'López',
        fullName: 'Carlos López',
        email: 'usuario84@example.com',
        role: 'STUDENT',
        status: 'VALIDATED',
        groupId: null,
        groupName: null,
        lastConnectionDatetime: null,
        enrolledDatetime: '2026-03-03T11:00:00Z',
      },
      {
        id: 'prof-1',
        userId: 'usr-4',
        firstName: 'Alberto',
        lastName: 'Profesor',
        fullName: 'Alberto Profesor',
        email: 'usuario85@example.com',
        role: 'PROFESSOR',
        status: 'ACTIVE',
        groupId: null,
        groupName: null,
        lastConnectionDatetime: '2026-03-22T08:00:00Z',
        enrolledDatetime: '2026-02-15T08:00:00Z',
      },
      {
        id: 'prof-2',
        userId: 'usr-5',
        firstName: 'Lucía',
        lastName: 'Observadora',
        fullName: 'Lucía Observadora',
        email: 'usuario86@example.com',
        role: 'PROFESSOR_READ_ONLY',
        status: 'ACTIVE',
        groupId: null,
        groupName: null,
        lastConnectionDatetime: '2026-03-22T09:00:00Z',
        enrolledDatetime: '2026-02-16T08:00:00Z',
      },
    ];

    participantsService.mockData.set({
      content: fiveParticipants,
      page: 0,
      size: 100,
      pageSize: 100,
      total: 5,
      totalElements: 5,
      totalPages: 1,
    });
    fixture.detectChanges();

    expect(component.combinedParticipants().length).toBe(5);
    expect(component.paginatedParticipants().length).toBe(5);

    const compiled = fixture.nativeElement as HTMLElement;
    const rows = compiled.querySelectorAll('app-cohort-participants-table generic-table tbody tr');
    expect(rows.length).toBe(5);
    expect(compiled.textContent).toContain('Juan Pérez');
    expect(compiled.textContent).toContain('María Gómez');
    expect(compiled.textContent).toContain('Carlos López');
    expect(compiled.textContent).toContain('Alberto Profesor');
    expect(compiled.textContent).toContain('Lucía Observadora');
  });

  it('differentiates an authentication error (401) from an empty cohort response', () => {
    // 1. Authentication failure (401 Unauthorized)
    participantsService.mockData.set({
      content: [],
      page: 0,
      size: 10,
      pageSize: 10,
      total: 0,
      totalElements: 0,
      totalPages: 0,
    });
    participantsService.error.set(new HttpErrorResponse({ status: 401 }));
    fixture.detectChanges();

    expect(component.hasError()).toBe(true);
    expect(component.errorTitle()).toBe('Acceso no autorizado');
    expect(component.errorMessage()).toContain('Tu sesión expiró o no estás autenticado');

    // A failed load is an error state with a retry, not an empty state.
    const errorState = fixture.debugElement.query(By.css('app-error-state'));
    expect(errorState).not.toBeNull();
    expect((errorState.nativeElement as HTMLElement).textContent).toContain('Acceso no autorizado');

    // 2. Clear error -> legitimate empty cohort response (200 with 0 elements)
    participantsService.error.set(null);
    fixture.detectChanges();

    expect(component.hasError()).toBe(false);
    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).not.toBeNull();
    const emptyEl = emptyState.nativeElement as HTMLElement;
    expect(emptyEl.textContent).toContain('No hay participantes');
    expect(emptyEl.textContent).toContain('No hay participantes registrados en este curso.');
  });

  it('reevaluates effectiveCohortId when cohortId input or facade resolves asynchronously', () => {
    expect(component.effectiveCohortId()).toBe('cohort-100');

    fixture.componentRef.setInput('cohortId', '7926fe83-ab14-40b7-b146-63724c7f1586');
    fixture.detectChanges();

    expect(component.effectiveCohortId()).toBe('7926fe83-ab14-40b7-b146-63724c7f1586');
  });

  it('updates participant role directly via onDirectRoleChange', () => {
    const participant = component.combinedParticipants()[0];

    component.onDirectRoleChange({
      participant,
      newRole: 'PROFESSOR',
    });

    expect(participantsService.lastRoleCall).toEqual({
      cohortId: 'cohort-100',
      participantId: 'part-1',
      req: { newRole: 'PROFESSOR' },
    });
    expect(toastService.lastMessage).toContain('Rol actualizado correctamente');
    expect(participantsService.reloaded).toBe(true);
  });

  it('lets a professor change the role of another professor', () => {
    expect(component.currentUserRole()).toBe('PROFESSOR');
    const otherProfessor = component
      .combinedParticipants()
      .find(participant => participant.role === 'PROFESSOR');
    expect(otherProfessor).toBeDefined();

    component.onDirectRoleChange({
      participant: otherProfessor!,
      newRole: 'PROFESSOR_READ_ONLY',
    });

    expect(participantsService.lastRoleCall).toEqual({
      cohortId: 'cohort-100',
      participantId: otherProfessor!.id,
      req: { newRole: 'PROFESSOR_READ_ONLY' },
    });
  });

  it('toggles participant group membership using onToggleParticipantGroup', () => {
    const student = component.combinedParticipants()[0];
    const group = cohortGroupsService.groupsData()[1]; // Grupo Beta

    // 1. Add student to group Beta
    component.onToggleParticipantGroup({
      participant: student,
      group,
      selected: true,
    });

    expect(cohortGroupsService.lastAdded).toEqual({
      cohortId: 'cohort-100',
      participantId: student.id,
      cohortGroupId: group.id,
    });
    expect(toastService.lastMessage).toContain('Se agregó al grupo Grupo Beta');

    // 2. Remove student from group Alpha
    const groupAlpha = cohortGroupsService.groupsData()[0];
    component.onToggleParticipantGroup({
      participant: student,
      group: groupAlpha,
      selected: false,
    });

    expect(cohortGroupsService.lastRemoved).toEqual({
      cohortId: 'cohort-100',
      participantId: student.id,
      cohortGroupId: groupAlpha.id,
    });
    expect(toastService.lastMessage).toContain('Se quitó del grupo Grupo Alpha');
  });

  describe('picking a group of a participant from the table menu', () => {
    const dialog = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector(
        'generic-confirm-modal [role="alertdialog"]',
      );

    it('adds to the group at once, without asking', () => {
      const student = component.combinedParticipants()[0];
      const beta = cohortGroupsService.groupsData()[1];

      component.requestParticipantGroupChange({
        participant: student,
        group: beta,
        selected: true,
      });

      expect(dialog()).toBeNull();
      expect(cohortGroupsService.lastAdded?.cohortGroupId).toBe(beta.id);
    });

    it('asks before taking the student out of a group, and removes only on confirm', () => {
      const student = component.combinedParticipants()[0];
      const alpha = cohortGroupsService.groupsData()[0];

      component.requestParticipantGroupChange({
        participant: student,
        group: alpha,
        selected: false,
      });
      fixture.detectChanges();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Quitar del grupo');
      expect(dialog()!.textContent).toContain(alpha.name);
      expect(cohortGroupsService.lastRemoved).toBeFalsy();

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(cohortGroupsService.lastRemoved?.cohortGroupId).toBe(alpha.id);
      expect(dialog()).toBeNull();
    });

    it('keeps the student in the group when the removal is cancelled', () => {
      const student = component.combinedParticipants()[0];
      const alpha = cohortGroupsService.groupsData()[0];

      component.requestParticipantGroupChange({
        participant: student,
        group: alpha,
        selected: false,
      });
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(cohortGroupsService.lastRemoved).toBeFalsy();
      expect(dialog()).toBeNull();
    });
  });

  it('does not add a student to a group they already belong to', () => {
    const student1 = component.combinedParticipants()[0]; // already in Grupo Alpha (g-1)
    const addSpy = vi.spyOn(cohortGroupsService, 'addStudentToGroup');

    const groupAlpha = cohortGroupsService.groupsData()[0]; // Grupo Alpha (g-1)

    component.onToggleParticipantGroup({
      participant: student1,
      group: groupAlpha,
      selected: true,
    });

    // Student is already in Grupo Alpha, so addStudentToGroup should not be called
    expect(addSpy).not.toHaveBeenCalled();
  });

  it('preserves and displays backend error message when onDirectRoleChange fails', () => {
    const student = component.combinedParticipants()[0];
    vi.spyOn(participantsService, 'changeParticipantRole').mockReturnValue(
      throwError(() => ({ status: 403, error: { message: 'Hierarchy violation' } })),
    );

    component.onDirectRoleChange({
      participant: student,
      newRole: 'GESTOR',
    });

    expect(toastService.lastMessage).toBeTruthy();
  });

  describe('Status filtering and deactivation flows', () => {
    it('asks Courses for the active and pending participants until the inactive ones are asked for', () => {
      const statuses = (): readonly string[] | undefined =>
        participantsService.sentQuery()?.statuses;

      expect(statuses()).toEqual(['PENDING', 'VALIDATED', 'ACTIVE']);

      component.page.set(3);
      component.selectStatus('PENDING');
      expect(statuses()).toEqual(['PENDING']);
      expect(component.page()).toBe(0);

      component.selectStatus('ACTIVE');
      expect(statuses()).toEqual(['VALIDATED', 'ACTIVE']);

      component.selectStatus('INACTIVE');
      expect(statuses()).toEqual(['WITHDRAWN']);

      component.clearAllFilters();
      expect(component.statusFilter()).toBe('');
      expect(statuses()).toEqual(['PENDING', 'VALIDATED', 'ACTIVE']);
    });

    it('offers the pending participants as a status filter', () => {
      expect(component.statusFilterOptions().map(option => option.value)).toEqual([
        '',
        'ACTIVE',
        'PENDING',
        'INACTIVE',
      ]);
      expect(component.statusFilterOptions().map(option => option.label)).toEqual([
        'Activos y pendientes',
        'Activos',
        'Pendientes',
        'Inactivos',
      ]);
    });

    it('opens and closes status confirmation modal', () => {
      const student = participantsService.mockData().content[0];
      component.openStatusModal(student);

      expect(component.statusModalParticipant()).toBe(student);
      expect(component.statusWithdrawReason()).toBe('');
      expect(component.statusReasonTouched()).toBe(false);

      component.closeStatusModal();
      expect(component.statusModalParticipant()).toBeNull();
      expect(component.statusWithdrawReason()).toBe('');
    });

    it('validates mandatory reason before confirming deactivation', () => {
      const student = participantsService.mockData().content[0];
      component.openStatusModal(student);

      // Empty reason
      component.statusWithdrawReason.set('   ');
      component.confirmStatusChange();

      expect(component.statusReasonTouched()).toBe(true);
      expect(coursesService.lastWithdrawn).toBeUndefined();
      expect(component.statusModalParticipant()).not.toBeNull();
      // The textarea names the missing reason; the error callout stays for failed requests.
      expect(component.statusModalError()).toBe('');
    });

    it('successfully confirms deactivation (dar de baja) calling withdrawEnrollment and updates status with toast', () => {
      const student = participantsService.mockData().content[0];
      component.openStatusModal(student);
      component.statusWithdrawReason.set('Baja por inasistencia prolongada');

      component.confirmStatusChange();

      expect(coursesService.lastWithdrawn).toEqual({
        id: student.id,
        reason: 'Baja por inasistencia prolongada',
      });
      expect(toastService.lastMessage).toContain('Participante dado de baja correctamente');
      expect(component.statusModalParticipant()).toBeNull();
      expect(participantsService.reloaded).toBe(true);
    });

    it('withdraws a professor through the professor assignment, not the enrollment', () => {
      const professor = participantsService.mockData().content[1];
      component.openStatusModal(professor);
      component.statusWithdrawReason.set('Cambio de comisión');

      component.confirmStatusChange();

      expect(coursesService.lastWithdrawn).toBeUndefined();
      expect(participantsService.lastProfessorStatusCall?.professorId).toBe(professor.id);
      expect(participantsService.lastProfessorStatusCall?.req).toEqual({
        active: false,
        reason: 'Cambio de comisión',
      });
      expect(component.statusModalParticipant()).toBeNull();
    });

    it('reactivates a professor through the professor assignment', () => {
      const professor = participantsService.mockData().content[1];
      component.openReactivateModal(professor);

      component.confirmReactivation();

      expect(coursesService.lastReactivated).toBeUndefined();
      expect(participantsService.lastProfessorStatusCall?.professorId).toBe(professor.id);
      expect(participantsService.lastProfessorStatusCall?.req).toEqual({ active: true });
    });

    it('displays error in modal callout on withdrawEnrollment failure', () => {
      coursesService.failWithdraw = true;
      const student = participantsService.mockData().content[0];
      component.openStatusModal(student);
      component.statusWithdrawReason.set('Motivo válido');

      component.confirmStatusChange();

      // One channel: the modal explains it, no toast on top.
      expect(component.statusModalError()).toContain('Sigue en el curso');
      expect(toastService.lastMessage).toBe('');
      expect(component.statusModalParticipant()).not.toBeNull();
    });

    it('opens and closes reactivate confirmation modal via GenericConfirmModal handlers', () => {
      const student = participantsService.mockData().content[0];
      component.openReactivateModal(student);

      expect(component.reactivateModalParticipant()).toBe(student);
      expect(component.isSubmittingReactivation()).toBe(false);

      component.closeReactivateModal();
      expect(component.reactivateModalParticipant()).toBeNull();
    });

    it('successfully confirms reactivation calling reactivateEnrollment and reloads resource', () => {
      const student = participantsService.mockData().content[0];
      component.openReactivateModal(student);

      component.confirmReactivation();

      expect(coursesService.lastReactivated).toBe(student.id);
      expect(toastService.lastMessage).toContain('Participante vuelto a activar correctamente');
      expect(component.reactivateModalParticipant()).toBeNull();
      expect(component.isSubmittingReactivation()).toBe(false);
      expect(participantsService.reloaded).toBe(true);
    });

    it('performs rollback on reactivation failure and toasts the reason once', () => {
      coursesService.failReactivate = true;
      const student = participantsService.mockData().content[0];
      component.openReactivateModal(student);

      component.confirmReactivation();

      expect(component.isSubmittingReactivation()).toBe(false);
      expect(component.localStatusOverrides().has(student.id)).toBe(false);
      expect(toastService.lastMessage).not.toBe('');
    });

    it('keeps the reactivate confirmation open and locked while the server answers', () => {
      const student = participantsService.mockData().content[0];
      component.openReactivateModal(student);
      fixture.detectChanges();

      const confirm = fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;
      // Confirming does not close the dialog by itself: the page closes it on success.
      expect(confirm.closeOnConfirm()).toBe(false);
      expect(confirm.destructive()).toBe(false);
      expect(confirm.confirmDisabled()).toBe(false);

      component.isSubmittingReactivation.set(true);
      fixture.detectChanges();
      expect(confirm.confirmDisabled()).toBe(true);
      expect(confirm.cancelDisabled()).toBe(true);
      expect(confirm.open()).toBe(true);
      component.isSubmittingReactivation.set(false);
    });

    it('stays open after a failed reactivation so the person can retry or cancel', () => {
      coursesService.failReactivate = true;
      const student = participantsService.mockData().content[0];
      component.openReactivateModal(student);
      fixture.detectChanges();

      const confirm = fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;
      // The kit's own confirm button: it emits `confirmed`, which reactivates.
      confirm.confirm();
      fixture.detectChanges();

      expect(coursesService.lastReactivated).toBe(student.id);
      expect(component.reactivateModalParticipant()).toBe(student);
      expect(confirm.open()).toBe(true);
    });

    it('withdraws in a small modal without a legacy tone and shows the missing reason on the field', () => {
      const student = participantsService.mockData().content[0];
      component.openStatusModal(student);
      fixture.detectChanges();

      const modal = fixture.debugElement.query(By.directive(GenericModal))
        .componentInstance as GenericModal;
      expect(modal.size()).toBe('sm');
      expect(modal.tone()).not.toBe('danger');

      const textarea = (): GenericTextarea =>
        fixture.debugElement.query(By.directive(GenericTextarea))
          .componentInstance as GenericTextarea;
      expect(textarea().error()).toBe('');

      component.statusWithdrawReason.set('   ');
      component.confirmStatusChange();
      fixture.detectChanges();

      expect(textarea().error()).toBe('El motivo de la baja es obligatorio.');
      expect(document.body.querySelector('.reason-error-msg')).toBeNull();
    });

    it('displays non-blocking reload error warning with retry button when reloading fails with existing data', () => {
      // With participants present and status error
      participantsService.error.set(new Error('Network error on reload'));
      fixture.detectChanges();

      expect(component.hasReloadError()).toBe(true);
      expect(component.hasError()).toBe(false);
      // The retry sits in the callout's action slot, as a ghost button.
      const retry = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-callout generic-button[action]',
      );
      expect(retry?.textContent?.trim()).toBe('Reintentar');

      // Trigger reload from warning
      participantsService.reloaded = false;
      component.reloadParticipants();
      expect(participantsService.reloaded).toBe(true);
    });

    it('deduplicates participants sharing the same userId or email and maintains single row', () => {
      participantsService.mockData.set({
        content: [
          {
            id: 'p-active',
            userId: 'u-dup-1',
            firstName: 'Ana',
            lastName: 'Gomez',
            email: 'usuario14@example.com',
            role: 'STUDENT',
            status: 'ACTIVE',
            groups: [{ id: 'g-1', courseCohortId: 'c1', name: 'Grupo A' }],
          },
          {
            id: 'p-withdrawn',
            userId: 'u-dup-1',
            firstName: 'Ana',
            lastName: 'Gomez',
            email: 'usuario14@example.com',
            role: 'STUDENT',
            status: 'WITHDRAWN',
            groups: [],
          },
        ],
        page: 0,
        size: 10,
        pageSize: 10,
        total: 2,
        totalElements: 2,
        totalPages: 1,
      });
      fixture.detectChanges();

      const combined = component.combinedParticipants();
      expect(combined.length).toBe(1);
      expect(combined[0].userId).toBe('u-dup-1');
      // When inactive record exists, it consolidates as inactive
      expect(combined[0].status).toBe('WITHDRAWN');
    });

    it('clears and prevents groups for non-student roles', () => {
      const professor: CohortParticipant = {
        id: 'prof-1',
        userId: 'u-prof-1',
        firstName: 'Carlos',
        lastName: 'Docente',
        email: 'usuario87@example.com',
        role: 'PROFESSOR',
        status: 'ACTIVE',
        groups: [{ id: 'g-1', courseCohortId: 'c1', name: 'Grupo A' }],
      };

      participantsService.mockData.set({
        content: [professor],
        page: 0,
        size: 10,
        pageSize: 10,
        total: 1,
        totalElements: 1,
        totalPages: 1,
      });
      fixture.detectChanges();

      // Combined list strips groups from non-students
      expect(component.combinedParticipants()[0].groups).toEqual([]);

      // Calling onToggleParticipantGroup has no effect on non-students
      component.onToggleParticipantGroup({
        participant: component.combinedParticipants()[0],
        group: { id: 'g-1', courseCohortId: 'c1', name: 'Grupo A' },
        selected: true,
      });
      expect(component.combinedParticipants()[0].groups).toEqual([]);
    });
  });
});
