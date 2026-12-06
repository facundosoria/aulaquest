import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericBadge, GenericEmptyState, GenericSelect, GenericTable } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { CohortParticipant } from '../../data-access/cohort-participant.models';
import { ParticipantGroupsMenuComponent } from '../participant-groups-menu/participant-groups-menu.component';
import { ParticipantRowActionsComponent } from '../participant-row-actions/participant-row-actions.component';
import { CohortParticipantsTableComponent } from './cohort-participants-table.component';

describe('CohortParticipantsTableComponent', () => {
  let fixture: ComponentFixture<CohortParticipantsTableComponent>;
  let component: CohortParticipantsTableComponent;
  let element: HTMLElement;

  const mockGroups: CohortGroup[] = [
    { id: 'grp-1', name: 'Comisión 2K1', courseCohortId: 'cohort-100' },
    { id: 'grp-2', name: 'Comisión 2K2', courseCohortId: 'cohort-100' },
  ];

  const mockParticipants: CohortParticipant[] = [
    {
      id: 'p-1',
      userId: 'u-1',
      fullName: 'Martín Palermo',
      email: 'usuario96@example.com',
      role: 'PROFESSOR',
      status: 'ACTIVE',
      groupName: null,
      groups: [],
      lastConnectionDatetime: new Date(Date.now() - 1000 * 60 * 5).toISOString(), // 5 min ago
    },
    {
      id: 'p-2',
      userId: 'u-2',
      firstName: 'Juan',
      lastName: 'Riquelme',
      studentNumber: '89100',
      email: 'usuario97@example.com',
      role: 'STUDENT',
      status: 'VALIDATED',
      groupName: 'Comisión 2K1',
      groups: [mockGroups[0]],
      lastConnectionDatetime: new Date(Date.now() - 1000 * 60 * 60 * 2).toISOString(), // 2 hours ago
    },
    {
      id: 'p-3',
      userId: 'u-3',
      fullName: 'Carlos Bianchi',
      email: 'usuario98@example.com',
      role: 'GESTOR',
      status: 'PENDING',
      groupName: null,
      groups: [],
      lastConnectionDatetime: null,
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CohortParticipantsTableComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortParticipantsTableComponent);
    component = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  /** Row menus (⋮) of the table, one per rendered row with actions, in row order. */
  function rowActions(): ParticipantRowActionsComponent[] {
    return fixture.debugElement
      .queryAll(By.directive(ParticipantRowActionsComponent))
      .map(debug => debug.componentInstance as ParticipantRowActionsComponent);
  }

  /** Body rows of the kit table, in display order. */
  function bodyRows(): HTMLTableRowElement[] {
    return Array.from(element.querySelectorAll<HTMLTableRowElement>('generic-table tbody tr'));
  }

  /** Display names of the body rows, in display order. */
  function rowNames(): string[] {
    return bodyRows().map(row => row.querySelector('.user-fullname')?.textContent?.trim() ?? '');
  }

  /** Picks "Editar participante" in the row menu of the given row, as a user would. */
  function editRow(index: number): void {
    rowActions()[index].onSelect({ id: 'edit', label: '' });
    fixture.detectChanges();
  }

  it('renders generic-empty-state when participants array is empty', () => {
    fixture.componentRef.setInput('participants', []);
    fixture.detectChanges();

    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).not.toBeNull();
    expect(element.querySelector('generic-table')).toBeNull();
    expect(element.querySelector('generic-pagination')).toBeNull();
  });

  it('renders table rows for each participant', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.detectChanges();

    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).toBeNull();

    expect(fixture.debugElement.query(By.directive(GenericTable))).not.toBeNull();
    expect(bodyRows().length).toBe(3);
    // The kit names the table with its caption.
    expect(element.querySelector('generic-table caption')?.textContent?.trim()).toBe(
      'Nómina de participantes',
    );
  });

  it('renders table columns in expected order without id, userId or legajo columns', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    const headers = Array.from(element.querySelectorAll('thead th')).map(
      th => th.textContent?.trim() ?? '',
    );
    expect(headers).toEqual([
      'Participante',
      'Rol',
      'Grupo',
      'Estado',
      'Última actividad',
      'Acciones',
    ]);
    // The headers do not sort: the page's "Ordenar por" select is the only sort control.
    expect(element.querySelectorAll('thead th button').length).toBe(0);
    expect(element.querySelectorAll('thead th[aria-sort]').length).toBe(0);
    const table = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;
    expect(table.columns().some(column => column.sortable)).toBe(false);

    const tableText = element.querySelector('table')?.textContent ?? '';
    expect(tableText).not.toContain('Legajo');
    expect(tableText).not.toContain('89100'); // studentNumber should not be displayed
    expect(tableText).not.toContain('u-1'); // userId should not be displayed
    expect(tableText).not.toContain('p-1'); // internal id should not be displayed
  });

  it('renders participant names, emails and connection times', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.detectChanges();

    // The email sits under the name, in the same column.
    const firstNameCell = bodyRows()[0].querySelector('.name-cell');
    expect(firstNameCell?.textContent).toContain('Martín Palermo');
    expect(firstNameCell?.querySelector('.email-text')?.textContent).toContain(
      'usuario96@example.com',
    );

    const text = element.textContent ?? '';
    expect(text).toContain('Martín Palermo');
    expect(text).toContain('usuario96@example.com');
    expect(text).toContain('Juan Riquelme');
    expect(text).toContain('usuario97@example.com');
    expect(text).toContain('Comisión 2K1');
    expect(text).toContain('Hace 5 minutos');
    expect(text).toContain('Hace 2 horas');
  });

  it('renders appropriate badges for status and role', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.detectChanges();

    const badges = fixture.debugElement.queryAll(By.directive(GenericBadge));
    expect(badges.length).toBeGreaterThan(0);

    const text = element.textContent ?? '';
    expect(text).toContain('Profesor');
    expect(text).toContain('Estudiante');
    expect(text).toContain('Activo');
    expect(text).toContain('Pendiente');
  });

  it('renders a single row menu per row in the actions column when canEdit is true', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    // One menu per row, in the last (actions) cell of that row.
    for (const row of bodyRows()) {
      const lastCell = row.lastElementChild;
      expect(lastCell?.querySelectorAll('app-participant-row-actions').length).toBe(1);
      expect(lastCell?.querySelectorAll('generic-dropdown').length).toBe(1);
    }
    expect(element.querySelectorAll('app-participant-row-actions').length).toBe(3);
    expect(
      rowActions()[0]
        .items()
        .map(item => item.id),
    ).toEqual(['edit', 'withdraw']);
    expect(rowActions()[0].items()[0].label).toBe('Editar participante');

    // Ensure no row menus exist in the role or group cells
    expect(element.querySelectorAll('.role-cell app-participant-row-actions').length).toBe(0);
    expect(element.querySelectorAll('.group-cell app-participant-row-actions').length).toBe(0);
  });

  it('picking "Editar participante" enters edit mode and enables the role select for all, but the groups menu ONLY for students', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('availableGroups', mockGroups);
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    // 1. Row 0: Martín Palermo (PROFESSOR)
    editRow(0);

    expect(component.activeEditId()).toBe(mockParticipants[0].id);
    expect(element.querySelector('.role-cell generic-select')).not.toBeNull();
    // Professors must NOT be assigned to groups
    expect(element.querySelector('.group-cell app-participant-groups-menu')).toBeNull();
    // The kit marks the edited row as the current one.
    expect(bodyRows()[0].getAttribute('aria-current')).not.toBeNull();

    // The open row offers to close the edit
    expect(rowActions()[0].items()[0].label).toBe('Cerrar edición');

    // 2. Row 1: Juan Riquelme (STUDENT)
    editRow(1);

    expect(component.activeEditId()).toBe(mockParticipants[1].id);
    // One row is edited at a time.
    expect(element.querySelectorAll('.role-cell generic-select').length).toBe(1);
    expect(bodyRows()[1].querySelector('.role-cell generic-select')).not.toBeNull();
    // Students CAN be assigned to groups
    expect(element.querySelector('.group-cell app-participant-groups-menu')).not.toBeNull();
  });

  it('drops the edited mark when the edited participant turns inactive', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();
    editRow(1);
    expect(bodyRows()[1].getAttribute('aria-current')).not.toBeNull();

    // Withdrawn while its edit was open: it can no longer be edited, so nothing marks it.
    fixture.componentRef.setInput(
      'participants',
      mockParticipants.map((participant, index) =>
        index === 1 ? { ...participant, status: 'INACTIVE' } : participant,
      ),
    );
    fixture.detectChanges();

    expect(component.editingRowKey()).toBeNull();
    expect(bodyRows().some(row => row.hasAttribute('aria-current'))).toBe(false);
  });

  it('offers the assignable roles in a select and emits changeRole when one is picked', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('currentUserRole', 'GESTOR');
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    let emittedRoleChange: { participant: CohortParticipant; newRole: string } | undefined;
    component.changeRole.subscribe(e => (emittedRoleChange = e));

    // 1. Edit row 0 from its menu
    editRow(0);

    // 2. The role cell holds a select with the current role and the four assignable roles
    const roleSelect = fixture.debugElement.query(By.directive(GenericSelect));
    const select = roleSelect.componentInstance as GenericSelect;
    expect(select.value()).toBe('PROFESSOR');
    expect(select.disabled()).toBe(false);
    expect(select.ariaLabel()).toBe('Seleccionar rol de Martín Palermo');
    expect(select.options().map(option => option.label)).toEqual([
      'Estudiante',
      'Profesor de solo lectura',
      'Profesor Titular/Adjunto',
      'Gestor',
    ]);

    // 3. Picking the current role again changes nothing
    roleSelect.triggerEventHandler('valueChange', 'PROFESSOR');
    expect(emittedRoleChange).toBeUndefined();

    // 4. Select "Estudiante"
    roleSelect.triggerEventHandler('valueChange', 'STUDENT');
    fixture.detectChanges();

    expect(emittedRoleChange).toEqual({
      participant: mockParticipants[0],
      newRole: 'STUDENT',
    });
  });

  it('shows a role above the current user as a disabled option, and the select disabled', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    // A professor edits the row of a gestor (row 2)
    fixture.componentRef.setInput('currentUserRole', 'PROFESSOR');
    fixture.componentRef.setInput('currentUserId', 'different-user');
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    editRow(2);

    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(select.value()).toBe('GESTOR');
    expect(select.options()[0]).toEqual({ value: 'GESTOR', label: 'Gestor', disabled: true });
    expect(select.disabled()).toBe(true);
  });

  it('hands the groups menu the groups of the student and emits toggleGroup when one is toggled', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('availableGroups', mockGroups);
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    let emittedToggle:
      { participant: CohortParticipant; group: CohortGroup; selected: boolean } | undefined;
    component.toggleGroup.subscribe(e => (emittedToggle = e));

    // 1. Edit row 1 (Student Riquelme, currently has Comisión 2K1) from its menu
    editRow(1);

    // 2. The groups menu gets every cohort group and the one the student is in
    const menuDebug = fixture.debugElement.query(By.directive(ParticipantGroupsMenuComponent));
    const menu = menuDebug.componentInstance as ParticipantGroupsMenuComponent;
    expect(menu.groups()).toEqual(mockGroups);
    expect(menu.memberOf()).toEqual([mockGroups[0]]);
    expect(menu.participantName()).toBe('Juan Riquelme');

    // 3. Toggle the second group to add it
    menuDebug.triggerEventHandler('groupToggle', mockGroups[1]);
    fixture.detectChanges();

    expect(emittedToggle).toEqual({
      participant: mockParticipants[1],
      group: mockGroups[1],
      selected: true,
    });
  });

  it('hides row menus and actions column when canEdit is false', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('canEdit', false);
    fixture.detectChanges();

    expect(rowActions().length).toBe(0);
    expect(element.querySelector('generic-dropdown')).toBeNull();
    expect(element.querySelector('th[data-col="actions"]')).toBeNull();
  });

  it('renders generic-pagination and emits pageChange', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('page', 0);
    fixture.componentRef.setInput('totalPages', 3);
    fixture.componentRef.setInput('total', 30);
    fixture.componentRef.setInput('pageSize', 10);
    fixture.detectChanges();

    let emittedPage = -1;
    component.pageChange.subscribe(p => (emittedPage = p));

    const paginationEl = element.querySelector('generic-pagination');
    expect(paginationEl).not.toBeNull();

    const nextBtn = element.querySelector<HTMLButtonElement>(
      'button[aria-label="Página siguiente"]',
    );
    expect(nextBtn).not.toBeNull();
    nextBtn?.click();

    expect(emittedPage).toBe(1);
  });

  it('offers "Dar de baja" in the row menu and emits deactivate output', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.componentRef.setInput('currentUserRole', 'PROFESSOR');
    fixture.componentRef.setInput('currentUserId', 'different-user');
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    let emittedParticipant: CohortParticipant | undefined;
    component.deactivate.subscribe(p => (emittedParticipant = p));

    // Row 1 (Student Riquelme)
    const withdrawItem = rowActions()[1]
      .items()
      .find(item => item.id === 'withdraw');
    expect(withdrawItem).toBeDefined();
    expect(withdrawItem?.label).toBe('Dar de baja');
    expect(withdrawItem?.disabled).toBe(false);

    rowActions()[1].onSelect({ id: 'withdraw', label: 'Dar de baja' });
    fixture.detectChanges();

    expect(emittedParticipant).toEqual(mockParticipants[1]);
  });

  it('disables "Dar de baja" if the participant outranks the current user hierarchically', () => {
    fixture.componentRef.setInput('participants', mockParticipants);
    // Professor attempting to edit a Gestor
    fixture.componentRef.setInput('currentUserRole', 'PROFESSOR');
    fixture.componentRef.setInput('currentUserId', 'different-user');
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    // The Gestor
    const withdrawItem = rowActions()[2]
      .items()
      .find(item => item.id === 'withdraw');
    expect(withdrawItem).toBeDefined();
    expect(withdrawItem?.disabled).toBe(true);
  });

  it('mutes an inactive participant and disables modifications', () => {
    const inactiveParticipant: CohortParticipant = {
      id: 'p-inact',
      userId: 'u-inact',
      fullName: 'Lucas Viatri',
      email: 'usuario99@example.com',
      role: 'STUDENT',
      status: 'INACTIVE',
    };

    fixture.componentRef.setInput('participants', [inactiveParticipant]);
    fixture.componentRef.setInput('currentUserRole', 'PROFESSOR');
    fixture.componentRef.setInput('currentUserId', 'prof-user');
    fixture.componentRef.setInput('canEdit', true);
    fixture.detectChanges();

    expect(element.querySelector('.name-cell')?.classList.contains('is-inactive')).toBe(true);

    // The row menu offers no edit for an inactive participant, only reactivation when the
    // user can manage them
    expect(
      rowActions()[0]
        .items()
        .map(item => item.id),
    ).toEqual(['reactivate']);

    let reactivated: CohortParticipant | undefined;
    component.reactivate.subscribe(p => (reactivated = p));
    rowActions()[0].onSelect({ id: 'reactivate', label: '' });
    expect(reactivated).toEqual(inactiveParticipant);

    // Calling toggleEditRow directly is also prevented
    component.toggleEditRow(inactiveParticipant);
    expect(component.activeEditId()).toBeNull();
  });

  it('shows the rows in the order the page sorted them', () => {
    // A plain sort by name would put Bianchi first: the table keeps the page's order.
    fixture.componentRef.setInput('participants', mockParticipants);
    fixture.detectChanges();
    expect(rowNames()).toEqual(['Martín Palermo', 'Juan Riquelme', 'Carlos Bianchi']);

    fixture.componentRef.setInput('participants', [...mockParticipants].reverse());
    fixture.detectChanges();
    expect(rowNames()).toEqual(['Carlos Bianchi', 'Juan Riquelme', 'Martín Palermo']);
  });

  describe('progress of a student', () => {
    const offersProgress = (): boolean[] => rowActions().map(row => row.canViewProgress());

    it('offers nothing until the page enables it', () => {
      fixture.componentRef.setInput('participants', mockParticipants);
      fixture.componentRef.setInput('canEdit', true);
      fixture.detectChanges();

      expect(offersProgress()).toEqual([false, false, false]);
    });

    it('offers it on the student rows only, not on professors or managers', () => {
      fixture.componentRef.setInput('participants', mockParticipants);
      fixture.componentRef.setInput('canEdit', true);
      fixture.componentRef.setInput('showProgress', true);
      fixture.detectChanges();

      // mockParticipants: professor, student, manager.
      expect(offersProgress()).toEqual([false, true, false]);
    });

    it('does not offer it for a student without a user id', () => {
      fixture.componentRef.setInput('participants', [{ ...mockParticipants[1], userId: '' }]);
      fixture.componentRef.setInput('showProgress', true);
      fixture.detectChanges();

      expect(offersProgress()).toEqual([false]);
    });

    it('keeps the actions column for someone who may read but not edit', () => {
      fixture.componentRef.setInput('participants', mockParticipants);
      fixture.componentRef.setInput('canEdit', false);
      fixture.componentRef.setInput('showProgress', true);
      fixture.detectChanges();

      expect(element.querySelector('th[data-col="actions"]')).not.toBeNull();
      expect(
        rowActions()[1]
          .items()
          .map(item => item.id),
      ).toEqual(['progress']);
      expect(rowActions()[0].items()).toEqual([]);
    });

    it('still hides the actions column when there is nothing to edit or read', () => {
      fixture.componentRef.setInput('participants', mockParticipants);
      fixture.componentRef.setInput('canEdit', false);
      fixture.detectChanges();

      expect(element.querySelector('th[data-col="actions"]')).toBeNull();
      expect(rowActions().length).toBe(0);
    });

    it('tells the page which student was picked', () => {
      fixture.componentRef.setInput('participants', mockParticipants);
      fixture.componentRef.setInput('showProgress', true);
      fixture.detectChanges();
      const opened: CohortParticipant[] = [];
      component.viewProgress.subscribe(participant => opened.push(participant));

      rowActions()[1].onSelect({ id: 'progress', label: '' });

      expect(opened).toEqual([mockParticipants[1]]);
    });
  });
});
