import { signal } from '@angular/core';
import type { CourseRoadmap } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.models';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroup, CohortParticipant } from '../../data-access/cohort-groups.models';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { CohortGroupsPageComponent } from './cohort-groups-page.component';

describe('CohortGroupsPageComponent', () => {
  let fixture: ComponentFixture<CohortGroupsPageComponent>;
  let component: CohortGroupsPageComponent;
  let serviceMock: {
    listGroups: ReturnType<typeof vi.fn>;
    listStudents: ReturnType<typeof vi.fn>;
    createGroup: ReturnType<typeof vi.fn>;
    updateGroup: ReturnType<typeof vi.fn>;
    deleteGroup: ReturnType<typeof vi.fn>;
    addStudentToGroup: ReturnType<typeof vi.fn>;
    removeStudentFromGroup: ReturnType<typeof vi.fn>;
    moveStudentToGroup: ReturnType<typeof vi.fn>;
  };
  let facadeMock: {
    cohort: ReturnType<typeof vi.fn>;
    canManageGroups: ReturnType<typeof vi.fn>;
  };
  let roadmapsResource: {
    value: ReturnType<typeof signal<CourseRoadmap[]>>;
    hasValue: () => boolean;
    reload: ReturnType<typeof vi.fn>;
  };

  const alfa: CohortGroup = { id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' };
  const beta: CohortGroup = { id: 'group-2', courseCohortId: 'cohort-1', name: 'Grupo Beta' };
  const gamma: CohortGroup = { id: 'group-3', courseCohortId: 'cohort-1', name: 'Grupo Gamma' };
  const groupsValue = signal<CohortGroup[]>([]);

  beforeEach(async () => {
    groupsValue.set([alfa, beta]);
    serviceMock = {
      listGroups: vi.fn().mockReturnValue({
        value: () => groupsValue(),
        hasValue: () => groupsValue() !== undefined,
        isLoading: () => false,
        error: () => null,
        reload: vi.fn(),
      }),
      listStudents: vi.fn().mockReturnValue({
        value: () => ({ content: [], totalElements: 0, totalPages: 0 }),
        hasValue: () => true,
        isLoading: () => false,
        error: () => null,
        reload: vi.fn(),
      }),
      createGroup: vi
        .fn()
        .mockReturnValue(of({ id: 'group-3', courseCohortId: 'cohort-1', name: 'Grupo Gamma' })),
      updateGroup: vi
        .fn()
        .mockReturnValue(
          of({ id: 'group-1', courseCohortId: 'cohort-1', name: 'Alfa Renombrado' }),
        ),
      deleteGroup: vi.fn().mockReturnValue(of(undefined)),
      addStudentToGroup: vi.fn().mockReturnValue(of({})),
      removeStudentFromGroup: vi.fn().mockReturnValue(of({})),
      moveStudentToGroup: vi.fn().mockReturnValue(of({})),
    };

    facadeMock = {
      cohort: vi.fn().mockReturnValue({ id: 'cohort-1' }),
      canManageGroups: vi.fn().mockReturnValue(true),
    };
    roadmapsResource = {
      value: signal<CourseRoadmap[]>([
        {
          roadmapId: 'roadmap-1',
          courseId: 'cohort-1',
          name: 'Principal',
          isPrimary: true,
          progressScope: 'COURSE',
          archived: false,
          createdAt: '',
          visibleToAll: true,
        },
      ]),
      hasValue: (): boolean => true,
      reload: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [CohortGroupsPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CohortGroupsService, useValue: serviceMock },
        { provide: CohortContextFacade, useValue: facadeMock },
        {
          provide: CourseRoadmapsService,
          useValue: { listResource: vi.fn(() => roadmapsResource) },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortGroupsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders groups and selects first group by default', () => {
    expect(component.groups().length).toBe(2);
    expect(component.selectedGroupId()).toBe('group-1');
  });

  it('lists the groups in the side navigator and marks the selected one', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const items = [
      ...compiled.querySelectorAll<HTMLButtonElement>('app-cohort-groups-navigator li button'),
    ];

    expect(items.map(item => item.querySelector('.group-name')?.textContent?.trim())).toEqual([
      'Grupo Alfa',
      'Grupo Beta',
    ]);
    expect(items.map(item => item.getAttribute('aria-current'))).toEqual(['true', null]);
    expect(compiled.querySelector('app-cohort-group-members-manager h3')?.textContent).toContain(
      'Grupo Alfa',
    );
  });

  it('selects a group from the sidebar and only updates the workspace', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    component.setSearch('ada');
    fixture.detectChanges();
    const beta = [
      ...compiled.querySelectorAll<HTMLButtonElement>('app-cohort-groups-navigator li button'),
    ].find(item => item.textContent?.includes('Grupo Beta'))!;

    beta.click();
    fixture.detectChanges();

    expect(component.selectedGroupId()).toBe('group-2');
    expect(component.search()).toBe('');
    expect(beta.getAttribute('aria-current')).toBe('true');
    expect(compiled.querySelectorAll('app-cohort-groups-navigator li').length).toBe(2);
    expect(compiled.querySelector('app-cohort-group-members-manager h3')?.textContent).toContain(
      'Grupo Beta',
    );
  });

  it('drops the applied search too when another group is selected', () => {
    vi.useFakeTimers();
    try {
      component.setSearch('ada');
      vi.advanceTimersByTime(300);
      expect(component.appliedSearch()).toBe('ada');

      component.selectGroup('group-2');

      expect(component.search()).toBe('');
      expect(component.appliedSearch()).toBe('');
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not apply a pending search to the group selected after typing', () => {
    vi.useFakeTimers();
    try {
      component.setSearch('ada');
      component.selectGroup('group-2');

      vi.advanceTimersByTime(500);

      expect(component.appliedSearch()).toBe('');
    } finally {
      vi.useRealTimers();
    }
  });

  it('writes nothing when the move of students from another commission is cancelled', () => {
    serviceMock.listStudents.mockReturnValue({
      value: () => ({
        content: [
          {
            id: 'p-new',
            fullName: 'Ada Nueva',
            email: 'ada@x.com',
            status: 'VALIDATED',
            groups: [],
          },
          {
            id: 'p-moved',
            fullName: 'Grace Movida',
            email: 'grace@x.com',
            status: 'VALIDATED',
            groups: [beta],
          },
        ],
        totalElements: 2,
        totalPages: 1,
      }),
      hasValue: () => true,
      isLoading: () => false,
      error: () => null,
      reload: vi.fn(),
    });
    fixture = TestBed.createComponent(CohortGroupsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    component.addParticipants(['p-new', 'p-moved']);
    expect(component.moveConfirmOpen()).toBe(true);
    expect(serviceMock.addStudentToGroup).not.toHaveBeenCalled();

    component.cancelPendingMove();

    expect(serviceMock.addStudentToGroup).not.toHaveBeenCalled();
  });

  it('keeps the selected group when the groups reload and it still exists', () => {
    component.selectGroup('group-2');
    fixture.detectChanges();

    groupsValue.set([gamma, beta, alfa]);
    fixture.detectChanges();
    expect(component.selectedGroupId()).toBe('group-2');

    groupsValue.set([gamma, alfa]);
    fixture.detectChanges();
    expect(component.selectedGroupId()).toBe('group-3');
  });

  it('counts the members of each group but lists only the names, without counters', () => {
    serviceMock.listStudents.mockReturnValue({
      hasValue: () => true,
      value: () => ({
        content: [
          {
            id: 'enrollment-1',
            fullName: 'Ada Lovelace',
            status: 'VALIDATED',
            groups: [{ id: 'group-2', courseCohortId: 'cohort-1', name: 'Grupo Beta' }],
          },
        ],
        totalElements: 1,
        totalPages: 1,
      }),
      isLoading: () => false,
      error: () => null,
      reload: vi.fn(),
    });
    fixture = TestBed.createComponent(CohortGroupsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    expect(component.groupMemberCounts()).toEqual(
      new Map([
        ['group-1', 0],
        ['group-2', 1],
      ]),
    );
    const counts = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll(
        'app-cohort-groups-navigator .group-count [aria-hidden="true"]',
      ),
    ].map(count => count.textContent?.trim());
    // The list stays a plain list of names; the counts still serve the rest of the page.
    expect(counts).toEqual([]);
  });

  it('opens the delete confirmation from the group actions menu', () => {
    const group = { id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' };

    component.onGroupMenuSelect(group, { id: 'delete', label: 'Eliminar grupo' });

    expect(component.deletingGroup()).toEqual(group);
  });

  describe('when the course is a draft', () => {
    beforeEach(() => {
      facadeMock.cohort.mockReturnValue({ id: 'cohort-1', status: 'DRAFT' });
      fixture = TestBed.createComponent(CohortGroupsPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    });

    it('disables creating a group and says it waits for the activation', () => {
      const compiled = fixture.nativeElement as HTMLElement;
      const create = [
        ...compiled.querySelectorAll<HTMLButtonElement>('generic-button button'),
      ].find(button => button.textContent?.includes('Crear grupo'));

      expect(create?.disabled).toBe(true);
      expect(compiled.querySelector('generic-callout')?.textContent).toContain(
        'Vas a poder crear grupos cuando actives el curso desde Configuración.',
      );
    });

    it('does not open the create modal', () => {
      component.openCreateModal();

      expect(component.isCreateModalOpen()).toBe(false);
    });
  });

  it('lets an active course create groups without the draft notice', () => {
    const compiled = fixture.nativeElement as HTMLElement;

    expect(component.isDraft()).toBe(false);
    expect(compiled.textContent).not.toContain('El curso está en borrador');
  });

  it('opens and closes create group modal', () => {
    expect(component.isCreateModalOpen()).toBe(false);
    component.openCreateModal();
    expect(component.isCreateModalOpen()).toBe(true);
    component.closeCreateModal();
    expect(component.isCreateModalOpen()).toBe(false);
  });

  it('creates group and reloads groups resource', () => {
    component.createGroup('Grupo Gamma');
    expect(serviceMock.createGroup).toHaveBeenCalledWith('cohort-1', { name: 'Grupo Gamma' });
    expect(component.isCreateModalOpen()).toBe(false);
  });

  it('opens roadmap assignment only after creating a later group when roadmaps exist', () => {
    component.createGroup('Grupo Gamma');
    expect(component.roadmapAssignmentGroup()?.id).toBe('group-3');
    expect(component.previousGroups().map(group => group.id)).toEqual(['group-1', 'group-2']);
  });

  it('does not open roadmap assignment for the first group or when no roadmap exists', () => {
    groupsValue.set([]);
    component.createGroup('Grupo Gamma');
    expect(component.roadmapAssignmentGroup()).toBeNull();
    groupsValue.set([alfa]);
    roadmapsResource.value.set([]);
    component.createGroup('Grupo Gamma');
    expect(component.roadmapAssignmentGroup()).toBeNull();
  });

  it('opens edit modal and updates group name', () => {
    const group = { id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' };
    component.openEditModal(group);
    expect(component.editingGroup()).toEqual(group);

    component.updateGroup('Alfa Renombrado');
    expect(serviceMock.updateGroup).toHaveBeenCalledWith('cohort-1', 'group-1', {
      name: 'Alfa Renombrado',
    });
    expect(component.editingGroup()).toBeNull();
  });

  it('explains the groups next to the page title, not inside it', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const labels = [...compiled.querySelectorAll('.tab-header-title-row app-help-hint button')].map(
      button => button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Grupos']);
    expect(compiled.querySelector('h2 app-help-hint')).toBeNull();
  });

  it('says why a group used by an access restriction cannot be deleted', () => {
    serviceMock.deleteGroup.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { message: 'Cannot delete group because it is referenced by a restriction' },
          }),
      ),
    );
    component.openDeleteModal({ id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' });

    component.confirmDeleteGroup();

    expect(component.deleteError()).toBe(
      'No se puede eliminar el grupo porque una restricción de acceso lo usa. Quitalo de esa restricción y volvé a intentar.',
    );
  });

  it('does not delete a group that still has students', () => {
    serviceMock.listStudents.mockReturnValue({
      hasValue: () => true,
      value: () => ({
        content: [
          {
            id: 'enrollment-1',
            fullName: 'Ada Lovelace',
            status: 'VALIDATED',
            groups: [{ id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' }],
          },
        ],
        totalElements: 1,
        totalPages: 1,
      }),
      isLoading: () => false,
      error: () => null,
      reload: vi.fn(),
    });
    fixture = TestBed.createComponent(CohortGroupsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    component.openDeleteModal(alfa);
    component.confirmDeleteGroup();

    expect(component.deleteError()).toBe(
      'Este grupo tiene 1 alumno(s) asignado(s). Antes de eliminarlo, movelos a otro grupo.',
    );
    expect(serviceMock.deleteGroup).not.toHaveBeenCalled();
  });

  it('opens delete modal and confirms deletion of group', () => {
    const group = { id: 'group-1', courseCohortId: 'cohort-1', name: 'Grupo Alfa' };
    component.openDeleteModal(group);
    expect(component.deletingGroup()).toEqual(group);

    component.confirmDeleteGroup();
    expect(serviceMock.deleteGroup).toHaveBeenCalledWith('cohort-1', 'group-1');
    expect(component.deletingGroup()).toBeNull();
  });
  /** Renders the page again with the given students loaded for the selected group. */
  function renderWithStudents(students: CohortParticipant[]): void {
    serviceMock.listStudents.mockReturnValue({
      hasValue: () => true,
      value: () => ({ content: students, totalElements: students.length, totalPages: 2 }),
      isLoading: () => false,
      error: () => null,
      reload: vi.fn(),
    });
    fixture = TestBed.createComponent(CohortGroupsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  const httpError = (status: number): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: { message: 'raw backend text' } });

  describe('memberships', () => {
    const ada: CohortParticipant = {
      id: 'enrollment-ada',
      fullName: 'Ada Lovelace',
      status: 'VALIDATED',
      groups: [beta],
    };
    const grace: CohortParticipant = {
      id: 'enrollment-grace',
      fullName: 'Grace Hopper',
      status: 'VALIDATED',
      groups: [],
    };
    let toast: ToastService;

    beforeEach(() => {
      toast = TestBed.inject(ToastService);
      vi.spyOn(toast, 'success');
      vi.spyOn(toast, 'error');
      serviceMock.addStudentToGroup.mockImplementation((_cohort: string, id: string) =>
        of({ id, fullName: id, status: 'VALIDATED', groups: [alfa] }),
      );
      serviceMock.moveStudentToGroup.mockImplementation((_cohort: string, id: string) =>
        of({ id, fullName: id, status: 'VALIDATED', groups: [alfa] }),
      );
      serviceMock.removeStudentFromGroup.mockImplementation((_cohort: string, id: string) =>
        of({ id, fullName: id, status: 'VALIDATED', groups: [] }),
      );
      renderWithStudents([ada, grace]);
    });

    it('adds students without a group straight away and reports how many changed', () => {
      component.addParticipants(['enrollment-grace']);

      expect(serviceMock.addStudentToGroup).toHaveBeenCalledWith(
        'cohort-1',
        'enrollment-grace',
        'group-1',
      );
      expect(component.moveConfirmOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('Se actualizaron 1 estudiante de Grupo Alfa.');
      expect(component.participants().find(p => p.id === 'enrollment-grace')?.groups).toEqual([
        alfa,
      ]);
    });

    it('asks before moving a student that already belongs to another group', () => {
      component.addParticipants(['enrollment-ada', 'enrollment-grace']);

      expect(serviceMock.addStudentToGroup).not.toHaveBeenCalled();
      expect(component.moveConfirmOpen()).toBe(true);
      expect(component.moveConfirmMessage()).toBe(
        '“Ada Lovelace” (comisión “Grupo Beta”) ya pertenece a otra comisión. ' +
          '¿Querés moverlo a “Grupo Alfa”? La XP que ya ganó se mantiene.',
      );
    });

    it('moves the student from the other group and adds the rest once confirmed', () => {
      component.addParticipants(['enrollment-ada', 'enrollment-grace']);

      component.confirmPendingMove();

      expect(serviceMock.moveStudentToGroup).toHaveBeenCalledWith(
        'cohort-1',
        'enrollment-ada',
        'group-1',
      );
      expect(serviceMock.addStudentToGroup).toHaveBeenCalledWith(
        'cohort-1',
        'enrollment-grace',
        'group-1',
      );
      expect(component.pendingMembershipMove()).toBeNull();
      expect(toast.success).toHaveBeenCalledWith('Se actualizaron 2 estudiantes de Grupo Alfa.');
    });

    it('writes nothing when the move is cancelled, not even the students without a group', () => {
      component.addParticipants(['enrollment-ada', 'enrollment-grace']);

      component.cancelPendingMove();

      expect(serviceMock.moveStudentToGroup).not.toHaveBeenCalled();
      expect(serviceMock.addStudentToGroup).not.toHaveBeenCalled();
    });

    it('does nothing when the only student asked for is cancelled', () => {
      component.addParticipants(['enrollment-ada']);

      component.cancelPendingMove();

      expect(serviceMock.moveStudentToGroup).not.toHaveBeenCalled();
      expect(serviceMock.addStudentToGroup).not.toHaveBeenCalled();
    });

    it('removes students from the selected group', () => {
      component.removeParticipants(['enrollment-ada']);

      expect(serviceMock.removeStudentFromGroup).toHaveBeenCalledWith(
        'cohort-1',
        'enrollment-ada',
        'group-1',
      );
      expect(toast.success).toHaveBeenCalledWith('Se actualizaron 1 estudiante de Grupo Alfa.');
    });

    it('keeps the students that changed and reports the failure of the rest in one toast', () => {
      serviceMock.removeStudentFromGroup.mockImplementation((_cohort: string, id: string) =>
        id === 'enrollment-ada'
          ? throwError(() => httpError(403))
          : of({ id, fullName: id, status: 'VALIDATED', groups: [] }),
      );

      component.removeParticipants(['enrollment-ada', 'enrollment-grace']);

      expect(toast.success).toHaveBeenCalledWith('Se actualizaron 1 estudiante de Grupo Alfa.');
      expect(toast.error).toHaveBeenCalledTimes(1);
      expect(toast.error).toHaveBeenCalledWith(
        'No tenés permisos para administrar grupos en este curso.',
      );
      expect(component.isMutatingMembership()).toBe(false);
    });

    it('does not change memberships without write access', () => {
      facadeMock.canManageGroups.mockReturnValue(false);
      renderWithStudents([ada, grace]);

      component.removeParticipants(['enrollment-grace']);

      expect(serviceMock.removeStudentFromGroup).not.toHaveBeenCalled();
    });
  });

  describe('errors of the group form', () => {
    it('shows a taken name under the field when creating', () => {
      serviceMock.createGroup.mockReturnValue(throwError(() => httpError(409)));
      component.openCreateModal();

      component.createGroup('Grupo Alfa');

      expect(component.nameError()).toBe('Ya existe un grupo activo con ese nombre.');
      expect(component.createError()).toBe('');
      expect(component.isCreateModalOpen()).toBe(true);
      expect(component.isCreatingGroup()).toBe(false);
    });

    it('shows any other failure above the form, never the backend text', () => {
      serviceMock.createGroup.mockReturnValue(throwError(() => httpError(403)));

      component.createGroup('Grupo Gamma');

      expect(component.createError()).toBe(
        'No tenés permisos para administrar grupos en este curso.',
      );
      expect(component.nameError()).toBe('');
    });

    it('explains a group that no longer exists when renaming it', () => {
      serviceMock.updateGroup.mockReturnValue(throwError(() => httpError(404)));
      component.openEditModal(alfa);

      component.updateGroup('Alfa Renombrado');

      expect(component.editError()).toBe(
        'El curso, el grupo o el estudiante ya no está disponible.',
      );
      expect(component.editingGroup()).toEqual(alfa);
    });

    it('keeps the edit modal open while the rename is saving', () => {
      component.openEditModal(alfa);
      component.isEditingGroup.set(true);

      component.closeEditModal();

      expect(component.editingGroup()).toEqual(alfa);
    });
  });

  it('moves only to pages that exist', () => {
    renderWithStudents([]);

    component.goToPage(1);
    expect(component.page()).toBe(1);
    component.goToPage(2);
    component.goToPage(-1);
    expect(component.page()).toBe(1);
  });

  it('reloads the roadmaps only when the assignment was saved', () => {
    component.closeRoadmapAssignment(false);
    expect(roadmapsResource.reload).not.toHaveBeenCalled();

    component.closeRoadmapAssignment(true);
    expect(roadmapsResource.reload).toHaveBeenCalledTimes(1);
    expect(component.roadmapAssignmentGroup()).toBeNull();
  });
});
