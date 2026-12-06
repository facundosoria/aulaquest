import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import {
  MultiInviteProfessorRequest,
  ProfessorCandidate,
} from '../../data-access/professor-assignment.models';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ProfessorAssignmentModalComponent } from './professor-assignment-modal.component';

const CANDIDATES: ProfessorCandidate[] = [
  {
    id: 'prof-001',
    fullName: 'María González',
    role: 'teacher',
  },
  {
    id: 'stu-001',
    fullName: 'Sofía López',
    role: 'student',
  },
];

describe('ProfessorAssignmentModalComponent', () => {
  let component: ProfessorAssignmentModalComponent;
  let fixture: ComponentFixture<ProfessorAssignmentModalComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [ProfessorAssignmentModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(ProfessorAssignmentModalComponent);
    fixture.componentRef.setInput('candidates', CANDIDATES);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('maps candidates to sortable table rows (name, role label, estado)', () => {
    expect(component.candidateRows()).toEqual([
      {
        id: 'prof-001',
        nombre: 'María González',
        rol: 'Docente',
        estado: 'Disponible',
      },
      {
        id: 'stu-001',
        nombre: 'Sofía López',
        rol: 'Estudiante',
        estado: 'Disponible',
      },
    ]);
  });

  it('lists already assigned candidates first and blocks their selection', () => {
    let emitted: MultiInviteProfessorRequest | undefined;
    component.submitted.subscribe(value => (emitted = value));
    fixture.componentRef.setInput('assignedIds', ['stu-001']);
    fixture.detectChanges();

    const rows = component.candidateRows();
    expect(rows[0]['id']).toBe('stu-001');
    expect(rows[0]['estado']).toBe('Asignado');
    expect(rows[1]['id']).toBe('prof-001');
    expect(rows[1]['estado']).toBe('Disponible');

    component.onCandidateRowClick(rows[0]);
    component.submit(new Event('submit') as SubmitEvent);

    expect(component.selectedUserId()).toBe('');
    expect(component.assignedNotice()).toContain('Sofía López');
    expect(emitted).toBeUndefined();
  });

  it('filters the candidates by role from chips over the table, not from a column filter', () => {
    expect(component.candidateColumns().some(column => column.filterable)).toBe(false);
    expect(component.candidateRoleOptions()).toEqual([
      { value: 'teacher', label: 'Docente' },
      { value: 'student', label: 'Estudiante' },
    ]);

    component.roleFilter.set(['student']);

    expect(component.candidateRows().map(row => row['id'])).toEqual(['stu-001']);
  });

  it('names the candidates table for screen readers', () => {
    const caption = (fixture.nativeElement as HTMLElement).querySelector('generic-table caption');
    expect(caption?.textContent?.trim()).toBe('Asignar profesor');
  });

  it('renders a name search box inside the generic table', () => {
    const search = fixture.debugElement.query(By.css('generic-table input[type="search"]'));
    expect(search).toBeTruthy();
    expect(search.attributes['placeholder']).toBe('Buscar por nombre...');
  });

  it('selects the clicked user and shows the selection message', () => {
    const rows = fixture.debugElement.queryAll(By.css('generic-table tbody tr'));
    expect(rows.length).toBe(2);

    (rows[1].nativeElement as HTMLElement).click();
    fixture.detectChanges();

    expect(component.selectedUserId()).toBe('stu-001');
    expect(component.selectedUserName()).toBe('Sofía López');
    expect(component.assignedNotice()).toBe('');

    const message = fixture.debugElement.query(By.css('p.selected')).nativeElement as HTMLElement;
    expect(message.textContent).toContain('Usuario seleccionado: Sofía López');
  });

  it('does not emit an assignment without a selected user', () => {
    let emitted = false;
    component.submitted.subscribe(() => (emitted = true));

    component.submit(new Event('submit') as SubmitEvent);

    expect(emitted).toBe(false);
    expect(component.selectionError()).toBe('Debés seleccionar un usuario.');
    fixture.detectChanges();
    const alert = (fixture.nativeElement as HTMLElement).querySelector('p.selected.error');
    expect(alert?.getAttribute('role')).toBe('alert');
    expect(alert?.textContent?.trim()).toBe('Debés seleccionar un usuario.');
  });

  it('emits a write professor assignment for the selected user', () => {
    let payload: MultiInviteProfessorRequest | undefined;
    component.submitted.subscribe(value => (payload = value));
    component.onCandidateRowClick(component.candidateRows()[0]);

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload).toEqual({ professorIds: ['prof-001'], rol: 'PROFESSOR' });
  });

  it('emits a read-only assignment when the rol changes', () => {
    let payload: MultiInviteProfessorRequest | undefined;
    component.submitted.subscribe(value => (payload = value));
    component.onCandidateRowClick(component.candidateRows()[0]);
    component.onRolChange('PROFESSOR_READ_ONLY');

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload).toEqual({ professorIds: ['prof-001'], rol: 'PROFESSOR_READ_ONLY' });
  });

  it('allows assigning multiple candidates simultaneously', () => {
    let payload: MultiInviteProfessorRequest | undefined;
    component.submitted.subscribe(value => (payload = value));
    component.onCandidateRowClick(component.candidateRows()[0]);
    component.onCandidateRowClick(component.candidateRows()[1]);

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload).toEqual({ professorIds: ['prof-001', 'stu-001'], rol: 'PROFESSOR' });
  });

  it('initializes selection from selectedIds input for safe retry workflows', () => {
    fixture.componentRef.setInput('selectedIds', ['stu-001']);
    fixture.detectChanges();

    expect(component.selectedUserIds().has('stu-001')).toBe(true);
    expect(component.selectedCount()).toBe(1);
    expect(component.selectedUserName()).toBe('Sofía López');
  });
});
