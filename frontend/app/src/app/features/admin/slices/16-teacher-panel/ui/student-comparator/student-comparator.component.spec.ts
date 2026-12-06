import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { FakeI18nPort, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n';
import { GenericProgress } from '@2026-p4-fe/ui';
import { StudentRowView } from '../../data-access/teacher-panel.view';
import { TeacherPanelStudentComparatorComponent } from './student-comparator.component';

describe('TeacherPanelStudentComparatorComponent', () => {
  let fixture: ComponentFixture<TeacherPanelStudentComparatorComponent>;
  let component: TeacherPanelStudentComparatorComponent;

  const mockStudent = (
    id: string,
    name: string,
    overrides: Partial<StudentRowView> = {},
  ): StudentRowView => ({
    studentId: id,
    courseId: 'C-1',
    name,
    listName: name,
    sortName: name,
    email: `${id}@example.com`,
    hasAccount: true,
    legajo: `L-${id}`,
    riskWords: 'Riesgo bajo',
    riskRank: 2,
    riskTone: 'success',
    progressTone: 'success',
    factorList: [],
    evolution: {
      trend: 'SAME',
      words: 'Sin cambios',
      symbol: '=',
      from: null,
      to: 'Riesgo bajo',
    },
    computedAt: '2026-10-20 12:00',
    lastActivity: '2026-10-20 12:00',
    attempts: 5,
    passed: 4,
    passedText: '4 aprobados',
    progressMax: 5,
    failed: 1,
    failedText: '1 fallido',
    livesExhausted: 0,
    livesExhaustedText: '0 veces',
    level: 2,
    currentXp: 400,
    levelXp: 500,
    lives: 5,
    maxLives: 5,
    livesSource: 'COHORT',
    coins: 100,
    actions: [
      {
        id: `act-${id}-1`,
        action: 'Aprobó 4 desafíos',
        category: 'challenge',
        badgeTone: 'success',
        timestamp: '2026-10-20 12:00',
      },
    ],
    ...overrides,
  });

  const studentsList: StudentRowView[] = [
    mockStudent('stu-1', 'Ana Pérez', { level: 3, currentXp: 350, coins: 150 }),
    mockStudent('stu-2', 'Carlos López', { level: 1, currentXp: 100, coins: 50 }),
    mockStudent('stu-3', 'Beatriz Gómez', { level: 2, currentXp: 200, coins: 80 }),
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelStudentComparatorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(TeacherPanelStudentComparatorComponent);
    component = fixture.componentInstance;
  });

  it('should create the comparator component', () => {
    // GIVEN - fixture initialized
    // THEN
    expect(component).toBeTruthy();
  });

  it('comparator_whenOpenIsFalse_drawerIsClosed', () => {
    // GIVEN
    fixture.componentRef.setInput('open', false);
    fixture.componentRef.setInput('students', studentsList);
    fixture.detectChanges();

    // THEN
    const drawer = fixture.debugElement.query(By.css('[role="dialog"]'));
    expect(drawer).toBeNull();
  });

  it('comparator_studentsWithoutAccountData_areNumberedInTheSelectsNeverShownByTheirId', () => {
    // GIVEN two students the users directory does not know, and one it does
    const ghostA = '0776184b-80eb-4727-b626-ad50de2c057b';
    const ghostB = 'b6c0e3b7-b776-41a0-9ea9-d12681b0cfe9';
    const unknown = { hasAccount: false, email: '', legajo: '—' };
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', [
      mockStudent(ghostA, 'Alumno sin datos de cuenta', unknown),
      mockStudent('stu-1', 'Ana Pérez'),
      mockStudent(ghostB, 'Alumno sin datos de cuenta', unknown),
    ]);
    fixture.detectChanges();

    // THEN the selects tell them apart by a number, and no text carries an id
    expect(component.optionsForA().map(option => option.label)).toEqual([
      'Alumno sin datos de cuenta (1)',
      'Ana Pérez (L-stu-1)',
      'Alumno sin datos de cuenta (2)',
    ]);
    const shown = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(shown).not.toContain(ghostA.slice(0, 8));
    expect(shown).not.toContain(ghostB.slice(0, 8));
    // THEN the first student, with neither email nor legajo, shows no line; the second shows both
    expect(fixture.debugElement.queryAll(By.css('.student-info .muted')).length).toBe(2);
  });

  it('comparator_professorWithoutLegajos_showsTheNamesWithNoLegajoOrDash', () => {
    // GIVEN: the users directory keeps email and legajo from a PROFESSOR
    const forProfessor = { email: '', legajo: '—' };
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', [
      mockStudent('stu-1', 'Ana Pérez', forProfessor),
      mockStudent('stu-2', 'Bruno Díaz', forProfessor),
    ]);
    fixture.detectChanges();

    // THEN: the names alone, never "(—)" nor a "Leg. —" line
    expect(component.optionsForA().map(option => option.label)).toEqual([
      'Ana Pérez',
      'Bruno Díaz',
    ]);
    expect(fixture.debugElement.queryAll(By.css('.student-info .muted')).length).toBe(0);
  });

  it('comparator_whenOpenWithStudents_autoSelectsFirstTwoStudentsAndRendersComparison', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', studentsList);
    fixture.detectChanges();

    // THEN
    expect(component.selectedStudentAId()).toBe('stu-1');
    expect(component.selectedStudentBId()).toBe('stu-2');
    expect(component.studentA()?.name).toBe('Ana Pérez');
    expect(component.studentB()?.name).toBe('Carlos López');

    const columns = fixture.debugElement.queryAll(By.css('.student-column'));
    expect(columns.length).toBe(2);

    const names = fixture.debugElement.queryAll(By.css('.student-name'));
    expect((names[0].nativeElement as HTMLElement).textContent?.trim()).toBe('Ana Pérez');
    expect((names[1].nativeElement as HTMLElement).textContent?.trim()).toBe('Carlos López');
  });

  it('comparator_whenInitialStudentIdProvided_setsAsStudentA', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', studentsList);
    fixture.componentRef.setInput('initialStudentId', 'stu-3');
    fixture.detectChanges();

    // THEN
    expect(component.selectedStudentAId()).toBe('stu-3');
    expect(component.studentA()?.name).toBe('Beatriz Gómez');
    expect(component.selectedStudentBId()).toBe('stu-1');
  });

  it('comparator_whenSwapButtonClicked_invertsSelectedStudents', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', studentsList);
    fixture.detectChanges();

    expect(component.selectedStudentAId()).toBe('stu-1');
    expect(component.selectedStudentBId()).toBe('stu-2');

    // WHEN
    component.swapStudents();
    fixture.detectChanges();

    // THEN
    expect(component.selectedStudentAId()).toBe('stu-2');
    expect(component.selectedStudentBId()).toBe('stu-1');
    expect(component.studentA()?.name).toBe('Carlos López');
    expect(component.studentB()?.name).toBe('Ana Pérez');
  });

  it('comparator_whenSelectingNewStudent_updatesViewModel', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', studentsList);
    fixture.detectChanges();

    // WHEN
    component.onStudentAChange('stu-3');
    fixture.detectChanges();

    // THEN
    expect(component.selectedStudentAId()).toBe('stu-3');
    expect(component.studentA()?.name).toBe('Beatriz Gómez');
  });

  it('comparator_whenFewerThanTwoStudents_showsEmptyMessage', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', [mockStudent('stu-solo', 'Solo')]);
    fixture.detectChanges();

    // THEN
    const empty = fixture.debugElement.query(By.css('.empty-comparator'));
    expect(empty).not.toBeNull();
    expect((empty.nativeElement as HTMLElement).textContent).toContain('Selecciona dos alumnos');
  });

  it('comparator_whenDrawerClosed_emitsClosedEvent', () => {
    // GIVEN
    let emitted = false;
    component.closed.subscribe(() => (emitted = true));
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('students', studentsList);
    fixture.detectChanges();

    // WHEN
    component.closed.emit();

    // THEN
    expect(emitted).toBe(true);
  });

  it('comparator_whenEnglishLocaleActive_rendersLocalizedAttemptsPassedRatio', () => {
    // GIVEN
    TestBed.resetTestingModule();
    const fakeEn = new FakeI18nPort({
      'admin.teacherPanel.attemptsPassedRatio': '{{ passed }} of {{ total }} attempts passed',
      'admin.teacherPanel.comparator.title': 'Student Comparator',
      'admin.teacherPanel.comparator.subtitle': 'Compare students',
      'admin.teacherPanel.comparator.closeLabel': 'Close comparator',
      'admin.teacherPanel.comparator.selectAriaLabel': 'Select students',
      'admin.teacherPanel.comparator.firstStudent': 'First student',
      'admin.teacherPanel.comparator.secondStudent': 'Second student',
      'admin.teacherPanel.comparator.swapStudents': 'Swap students',
      'admin.teacherPanel.comparator.studentAData': 'First student data',
      'admin.teacherPanel.comparator.studentBData': 'Second student data',
      'admin.teacherPanel.comparator.legajoPrefix': 'File ID: ',
      'admin.teacherPanel.comparator.gamification': 'Gamification',
      'admin.teacherPanel.comparator.academicPerformance': 'Academic Performance',
      'admin.teacherPanel.comparator.recentActions': 'Activity summary',
      'admin.teacherPanel.comparator.noRecentActions': 'No recent actions.',
      'admin.teacherPanel.comparator.attempts': 'attempts',
      'admin.teacherPanel.comparator.livesExhaustedPrefix': 'Exhausted lives: ',
    });
    TestBed.configureTestingModule({
      imports: [TeacherPanelStudentComparatorComponent],
      providers: [{ provide: I18nPort, useValue: fakeEn }],
    });
    const enFixture = TestBed.createComponent(TeacherPanelStudentComparatorComponent);
    enFixture.componentRef.setInput('open', true);
    enFixture.componentRef.setInput('students', [
      mockStudent('stu-1', 'Ana', {
        passed: 1,
        attempts: 3,
        passedText: '1 passed',
        failedText: '2 failed',
      }),
      mockStudent('stu-2', 'Carlos', {
        passed: 4,
        attempts: 5,
        passedText: '4 passed',
        failedText: '1 failed',
      }),
    ]);

    // WHEN
    enFixture.detectChanges();

    // THEN
    const progressLabels = enFixture.debugElement
      .queryAll(By.directive(GenericProgress))
      .map(el => (el.componentInstance as GenericProgress).label());
    expect(progressLabels).toContain('1 of 3 attempts passed');
    expect(progressLabels).toContain('4 of 5 attempts passed');
  });
});
