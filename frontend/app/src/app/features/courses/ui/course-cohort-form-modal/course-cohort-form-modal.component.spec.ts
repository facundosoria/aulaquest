import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseBaseResponse } from '../../data-access/course-base.models';
import { addDaysIso, addMonthsIso } from '../../data-access/cohort-dates';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import { COURSE_JSON_IMPORT_ENABLED } from '../../data-access/course-import/course-import.flag';
import type { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import type { CourseImportDocument } from '../../data-access/course-import/course-import.schema';
import {
  CloneCourseCohortRequest,
  CourseCohortItem,
  CreateCourseCohortRequest,
} from '../../data-access/course-cohort.models';
import {
  CloneCourseContentSelection,
  CourseCohortFormModalComponent,
  ProfessorOption,
} from './course-cohort-form-modal.component';
import type { Roadmap } from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { TheoryItemSummary } from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';

class MockAuthService {
  readonly currentUser = signal<{
    id: string;
    email: string;
    firstName: string;
    lastName: string;
    role: string;
  } | null>(null);
}

const MOCK_COURSE_BASES: CourseBaseResponse[] = [
  {
    id: 'course-base-1',
    institutionId: 'institution-1',
    name: 'Programación IV',
    createdAt: '2026-09-20T00:00:00Z',
  },
  {
    id: 'course-base-2',
    institutionId: 'institution-1',
    name: 'Bases de Datos',
    createdAt: '2026-09-20T00:00:00Z',
  },
];

const MOCK_EXISTING_COHORTS: CourseCohortItem[] = [
  {
    id: 'cohort-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-01',
    professorRole: 'GESTOR',
  },
];

const MOCK_PROFESSORS: ProfessorOption[] = [
  { id: 'prof-1', name: 'Prof. Casamayor', email: 'usuario91@example.com' },
  { id: 'prof-2', name: 'Prof. Martín González', email: 'usuario100@example.com' },
];

const MOCK_CLONE_ROADMAP: Roadmap = {
  courseCohortId: 'cohort-1',
  name: 'Programación IV',
  connections: [],
  sections: [
    {
      id: 'section-1',
      name: 'Unidad 1',
      xpThreshold: 0,
      order: 1,
      activities: [
        {
          id: 'material-node-1',
          name: 'Apunte inicial',
          type: 'theory',
          isMandatory: true,
          contentId: 'material-1',
          positionX: 0,
          positionY: 0,
        },
        {
          id: 'challenge-node-1',
          name: 'Desafío inicial',
          type: 'practical-challenge',
          isMandatory: true,
          challengeId: 'challenge-1',
          positionX: 1,
          positionY: 1,
        },
      ],
    },
  ],
};

const MOCK_QUESTIONS: TheoryItemSummary[] = [1, 2].map(itemId => ({
  itemId,
  itemVersionId: itemId + 10,
  versionNumber: 1,
  statement: `Question ${itemId}`,
  type: 'TRUE_FALSE',
  authorId: 'professor-1',
  totalVersions: 1,
  createdAt: '2026-11-01T00:00:00Z',
  usedInContents: 0,
}));

describe('CourseCohortFormModalComponent', () => {
  let component: CourseCohortFormModalComponent;
  let fixture: ComponentFixture<CourseCohortFormModalComponent>;
  let authMock: MockAuthService;

  beforeEach(async () => {
    authMock = new MockAuthService();
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: AuthService, useValue: authMock }],
      imports: [CourseCohortFormModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseCohortFormModalComponent);
    fixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    fixture.componentRef.setInput('professors', MOCK_PROFESSORS);
    fixture.componentRef.setInput('existingCohorts', MOCK_EXISTING_COHORTS);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  /** The text field of the searchable picker with that label. */
  function picker(label: string): HTMLInputElement | null {
    const field = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-searchable-select'),
    ).find(select => select.querySelector('label')?.textContent?.trim() === label);
    return field?.querySelector<HTMLInputElement>('input[role="combobox"]') ?? null;
  }

  function typeIn(field: HTMLInputElement | null, text: string): void {
    if (!field) throw new Error('picker not found');
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function options(): HTMLElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('[role="option"]'),
    );
  }

  function optionTexts(): string[] {
    return options().map(option => option.textContent?.replace(/\s+/g, ' ').trim() ?? '');
  }

  function pickOption(label: string): void {
    options()
      .find(option => option.textContent?.trim().startsWith(label))
      ?.click();
    fixture.detectChanges();
  }

  /** The native control inside the kit label (checkbox or radio) that reads that text. */
  function labelledControl(text: string): HTMLInputElement | null {
    const label = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('label')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    return label?.querySelector('input') ?? null;
  }

  it('starts a new cohort tomorrow (one day after today), four months long, with classes from 08:00 to 14:00', () => {
    const tomorrowIso = addDaysIso(component.todayIso, 1);
    expect(component.startDate()).toBe(tomorrowIso);
    expect(component.endDate()).toBe(addMonthsIso(tomorrowIso, 4));
    expect(component.startTime()).toBe('08:00');
    expect(component.endTime()).toBe('14:00');
  });

  it('shows question-copy progress while a cohort clone is being submitted', () => {
    component.setCreationMode('CLONE');
    fixture.componentRef.setInput('submitting', true);
    fixture.componentRef.setInput('cloneQuestionsProgress', { completed: 2, total: 5 });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-progress')).not.toBeNull();
    expect(host.textContent).toContain('Copiando preguntas: 2 de 5');
  });

  it('opens the enrollment of a new cohort today and leaves its deadline empty (no limit)', () => {
    expect(component.enrollmentStartDate()).toBe(component.todayIso);
    expect(component.enrollmentDeadline()).toBe('');
  });

  it('starts a clone opened from a specific cohort on the usual new-cohort dates', () => {
    const cloneFixture = TestBed.createComponent(CourseCohortFormModalComponent);
    cloneFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    cloneFixture.componentRef.setInput('existingCohorts', MOCK_EXISTING_COHORTS);
    cloneFixture.componentRef.setInput('cloneOriginCohort', MOCK_EXISTING_COHORTS[0]);
    cloneFixture.detectChanges();
    const clone = cloneFixture.componentInstance;

    const tomorrowIso = addDaysIso(clone.todayIso, 1);
    expect(clone.creationMode()).toBe('CLONE');
    expect(clone.startDate()).toBe(tomorrowIso);
    expect(clone.endDate()).toBe(addMonthsIso(tomorrowIso, 4));
    expect(clone.startDateError()).toBe('');
    expect(clone.endDateError()).toBe('');
  });

  it('keeps the saved dates of a cohort being edited, an empty enrollment start included', () => {
    const editFixture = TestBed.createComponent(CourseCohortFormModalComponent);
    editFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    editFixture.componentRef.setInput('initialCohort', {
      ...MOCK_EXISTING_COHORTS[0],
      startDate: '2027-03-01',
      endDate: '2027-07-01',
      settings: { enrollmentDeadline: '2027-03-15' },
    } satisfies CourseCohortItem);
    editFixture.detectChanges();
    const edit = editFixture.componentInstance;

    expect(edit.startDate()).toBe('2027-03-01');
    expect(edit.endDate()).toBe('2027-07-01');
    expect(edit.enrollmentStartDate()).toBe('');
    expect(edit.enrollmentDeadline()).toBe('2027-03-15');
  });

  it('hides the new subject action unless the parent allows it', () => {
    const findAction = (): HTMLButtonElement | undefined =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.includes('Agregar materia'));

    expect(findAction()).toBeUndefined();

    fixture.componentRef.setInput('canCreateCourseBase', true);
    fixture.detectChanges();
    const requested = vi.fn();
    component.createCourseBaseRequested.subscribe(requested);
    findAction()?.click();

    expect(requested).toHaveBeenCalledTimes(1);
  });

  it('says which options failed to load and lets the user ask for them again', () => {
    const host = fixture.nativeElement as HTMLElement;
    const findRetry = (): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-callout button')).find(
        button => button.textContent?.trim() === 'Reintentar',
      );

    expect(findRetry()).toBeUndefined();

    fixture.componentRef.setInput('loadError', 'La lista de docentes no se pudo cargar.');
    fixture.detectChanges();
    const retried = vi.fn();
    component.loadRetried.subscribe(retried);
    findRetry()?.click();

    expect(host.textContent).toContain('No pudimos cargar algunas opciones');
    expect(host.textContent).toContain('La lista de docentes no se pudo cargar.');
    expect(retried).toHaveBeenCalledTimes(1);
  });

  it('picks the subject the parent created from the form', () => {
    const created: CourseBaseResponse = {
      id: 'course-base-new',
      institutionId: 'institution-1',
      name: 'Redes',
      createdAt: '2026-10-23T00:00:00Z',
    };
    fixture.componentRef.setInput('courseBases', [...MOCK_COURSE_BASES, created]);
    fixture.componentRef.setInput('initialCourseBaseId', created.id);
    fixture.detectChanges();

    expect(component.courseBaseId()).toBe(created.id);
    expect(component.selectedCourseName()).toBe('Redes');
  });

  it('says when the subject given by the parent is not one that can be picked, and does not go on', () => {
    fixture.componentRef.setInput('initialCourseBaseId', 'course-base-inactive');
    fixture.detectChanges();

    expect(component.courseBaseIdError()).toBe(
      'La materia elegida no está disponible. Elegí otra.',
    );
    expect(component.isStep0Valid()).toBe(false);
  });

  it('finds a subject by its id in the subject picker', () => {
    typeIn(picker('Materia *'), 'course-base-2');

    expect(optionTexts()).toEqual(['Bases de Datos']);
  });

  it('filters the subjects by what is typed in the subject picker, ignoring accents', () => {
    typeIn(picker('Materia *'), 'datos');

    expect(optionTexts()).toEqual(['Bases de Datos']);

    typeIn(picker('Materia *'), 'programacion');
    pickOption('Programación IV');

    expect(component.courseBaseId()).toBe('course-base-1');
  });

  it('adds a professor found by email from the staff picker and leaves it empty for the next one', () => {
    typeIn(picker('Cuerpo Docente Asignado'), 'mgonzalez');

    expect(optionTexts()).toEqual(['Prof. Martín González usuario100@example.com']);

    pickOption('Prof. Martín González');

    expect(component.assignedProfessors().map(p => p.id)).toEqual(['prof-2']);
    expect(picker('Cuerpo Docente Asignado')?.value).toBe('');
    typeIn(picker('Cuerpo Docente Asignado'), 'prof');
    expect(optionTexts()).toEqual(['Prof. Casamayor usuario91@example.com']);
  });

  /** A button of a kit segmented control (the creation mode, the modality) by its text. */
  function segmentButton(text: string): HTMLButtonElement | undefined {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'generic-segmented button',
      ),
    ).find(button => button.textContent?.trim() === text);
  }

  it('picks the modality from its segmented control', () => {
    component.currentStep.set(1);
    fixture.detectChanges();

    segmentButton('Híbrida')?.click();
    fixture.detectChanges();

    expect(component.modality()).toBe('HYBRID');
    expect(component.modalityLabel()).toBe('Híbrida');
  });

  it('keeps the mode and the modality as they were while the form is being sent', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const clone = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-segmented button'),
    ).find(button => button.textContent?.trim() === 'Clonar curso existente');

    clone?.click();
    fixture.detectChanges();
    expect(clone?.disabled).toBe(true);
    expect(component.creationMode()).toBe('NEW');

    component.currentStep.set(1);
    fixture.detectChanges();
    const before = component.modality();
    segmentButton('Híbrida')?.click();
    fixture.detectChanges();
    expect(segmentButton('Híbrida')?.disabled).toBe(true);
    expect(component.modality()).toBe(before);
  });

  it('switches to cloning from the mode control and inherits only the settings checked', () => {
    const host = fixture.nativeElement as HTMLElement;
    const segment = (text: string): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-segmented button')).find(
        button => button.textContent?.trim() === text,
      );

    segment('Clonar curso existente')?.click();
    fixture.detectChanges();
    expect(component.creationMode()).toBe('CLONE');
    expect(segment('Clonar curso existente')?.getAttribute('aria-pressed')).toBe('true');

    // Choosing them by hand starts from none.
    segment('Elegir manualmente')?.click();
    fixture.detectChanges();
    expect(labelledControl('Modalidad')?.checked).toBe(false);

    labelledControl('Modalidad')?.click();
    labelledControl('Heredar secciones')?.click();
    fixture.detectChanges();

    expect(component.settingsInheritanceMode()).toBe('CUSTOM');
    expect(component.inheritModality()).toBe(true);
    expect(component.inheritSchedule()).toBe(false);
    expect(component.inheritSections()).toBe(false);
    expect(component.inheritProfessors()).toBe(true);
  });

  it('picks the only subject once, and a subject the user cleared stays cleared', () => {
    fixture.componentRef.setInput('courseBases', [MOCK_COURSE_BASES[0]]);
    fixture.detectChanges();
    expect(component.courseBaseId()).toBe(MOCK_COURSE_BASES[0].id);

    component.courseBaseId.set('');
    // The form reads its inputs again (a new list from the page, say).
    fixture.componentRef.setInput('courseBases', [{ ...MOCK_COURSE_BASES[0] }]);
    fixture.detectChanges();

    expect(component.courseBaseId()).toBe('');
  });

  it('lists the course bases in alphabetical order', () => {
    fixture.componentRef.setInput('courseBases', [
      ...MOCK_COURSE_BASES,
      { ...MOCK_COURSE_BASES[0], id: 'course-base-3', name: 'álgebra' },
    ]);

    expect(component.courseBaseOptions().map(option => option.label)).toEqual([
      'álgebra',
      'Bases de Datos',
      'Programación IV',
    ]);
  });

  it('shows the year of the start date only in the git organization example', () => {
    component.startDate.set('2028-03-01');
    fixture.detectChanges();

    const placeholders = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[placeholder]'),
    ).map(input => input.getAttribute('placeholder'));
    expect(placeholders).toContain('Ej. PROGRAMACION');
    expect(placeholders).toContain('Ej. organizacion-2028');
  });

  it('limits the course name to 50 characters and shows how many are used', () => {
    component.startDate.set('2028-03-01');
    component.displayName.set('PIV-2028');
    fixture.detectChanges();

    const nameInput = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[placeholder="Ej. PROGRAMACION"]',
    );
    const count = nameInput?.closest('generic-input')?.nextElementSibling?.querySelector('.count');
    expect(nameInput?.maxLength).toBe(50);
    expect(count?.textContent).toContain('8/50');
  });

  it('keeps the course base chosen to create a course after trying the clone mode', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[1].id);

    component.setCreationMode('CLONE');
    expect(component.courseBaseId()).toBe('');

    component.setCreationMode('NEW');
    expect(component.courseBaseId()).toBe('course-base-2');
    expect(component.selectedCourseName()).toBe('Bases de Datos');
  });

  it('starts clone mode with an empty origin so the user chooses the cohort', () => {
    component.setCreationMode('CLONE');

    expect(component.selectedOriginCohortId()).toBe('');
    expect(component.originCohortSearch()).toBe('');
    expect(component.filteredOriginCohorts()).toEqual(MOCK_EXISTING_COHORTS);
  });

  it('shows every origin after a selection and filters by name when typing', () => {
    const other = {
      ...MOCK_EXISTING_COHORTS[0],
      id: 'cohort-2',
      courseBaseName: 'Bases de Datos',
    };
    fixture.componentRef.setInput('existingCohorts', [...MOCK_EXISTING_COHORTS, other]);
    fixture.detectChanges();
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);

    expect(component.filteredOriginCohorts().map(cohort => cohort.id)).toEqual([
      'cohort-1',
      'cohort-2',
    ]);

    component.onOriginCohortSearchChange('Bases');
    expect(component.selectedOriginCohortId()).toBe('');
    expect(component.filteredOriginCohorts().map(cohort => cohort.id)).toEqual(['cohort-2']);
  });

  it('selects all source sections, materials, and challenges by default', () => {
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.detectChanges();

    expect(component.selectedCloneSectionIds()).toEqual(new Set(['section-1']));
    expect(component.selectedCloneMaterialIds()).toEqual(new Set(['material-1']));
    expect(component.selectedCloneActivityIds()).toEqual(new Set(['challenge-node-1']));
  });

  it('lists the source question bank and allows selecting any subset independently', () => {
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    fixture.componentRef.setInput('originQuestions', MOCK_QUESTIONS);
    component.isCloneQuestionsDisclosureOpen.set(true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Question 1');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Question 2');
    expect(component.selectedCloneQuestionIds()).toEqual(new Set([1, 2]));

    component.setCloneQuestionSelected(2, false);
    expect(component.selectedCloneQuestionIds()).toEqual(new Set([1]));
    component.clearCloneQuestionsSelection();
    expect(component.selectedCloneQuestionIds()).toEqual(new Set());
    component.selectAllCloneQuestions();
    expect(component.selectedCloneQuestionIds()).toEqual(new Set([1, 2]));
  });

  it('allows cloning without questions when the source question bank failed to load', () => {
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.cohortName.set('Programación IV - copia');
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.currentStep.set(1);
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.componentRef.setInput('originQuestions', MOCK_QUESTIONS);
    fixture.detectChanges();
    fixture.componentRef.setInput('originQuestionsError', 'No se pudo cargar el banco.');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const submit = host.querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(submit?.disabled).toBe(false);

    // The warning lives in the first step, next to the question picker it replaces.
    component.currentStep.set(0);
    fixture.detectChanges();
    expect(host.textContent).toContain('Podés continuar sin copiar preguntas.');
    component.currentStep.set(1);
    fixture.detectChanges();

    let submittedSelection: CloneCourseContentSelection | undefined;
    component.cloneSubmitted.subscribe(event => (submittedSelection = event.selection));
    component.submit(new Event('submit') as SubmitEvent);

    expect(submittedSelection?.questionIds).toEqual([]);
  });

  it('keeps the footer submit button inside the form so clicking it submits', () => {
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.cohortName.set('Programación IV - copia');
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.currentStep.set(1);
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.componentRef.setInput('originQuestions', MOCK_QUESTIONS);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const submitButton = host.querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(submitButton).not.toBeNull();
    // The drawer lives in the top layer (popover), so the button stays a descendant of the form.
    expect(submitButton?.form).toBe(host.querySelector('form.cohort-form'));

    let submitted = false;
    component.cloneSubmitted.subscribe(() => (submitted = true));
    submitButton?.click();

    expect(submitted).toBe(true);
  });

  it('filters and paginates source questions without changing selections on other pages', () => {
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    const questions = Array.from({ length: 8 }, (_, index) => ({
      ...MOCK_QUESTIONS[0],
      itemId: index + 1,
      statement: `Question ${index + 1}`,
      type: index === 7 ? ('OPEN_ANSWER' as const) : ('TRUE_FALSE' as const),
    }));
    fixture.componentRef.setInput('originQuestions', questions);
    fixture.detectChanges();

    expect(component.pagedCloneQuestions().map(question => question.itemId)).toEqual([
      1, 2, 3, 4, 5, 6,
    ]);
    component.cloneQuestionPage.set(1);
    expect(component.pagedCloneQuestions().map(question => question.itemId)).toEqual([7, 8]);

    component.onCloneQuestionPageSizeChange(12);
    expect(component.cloneQuestionPageSize()).toBe(12);
    expect(component.cloneQuestionPage()).toBe(0);

    component.setCloneQuestionSelected(8, false);
    component.setCloneQuestionType('TRUE_FALSE');
    expect(component.cloneQuestionPage()).toBe(0);
    expect(component.filteredCloneQuestions().length).toBe(7);
    expect(component.selectedCloneQuestionIds()).toEqual(new Set([1, 2, 3, 4, 5, 6, 7]));

    component.setCloneQuestionSearch('question 3');
    expect(component.filteredCloneQuestions().map(question => question.itemId)).toEqual([3]);
    expect(component.selectedCloneQuestionIds()).toEqual(new Set([1, 2, 3, 4, 5, 6, 7]));
  });

  it('shows a reading node with linked material even when the content list is empty', () => {
    component.setCreationMode('CLONE');
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Apunte inicial');
    const section = component.cloneSections()[0];
    expect(section).toBeDefined();
    if (!section) return;
    component.setCloneMaterialSelected(section, 'material-1', false);

    expect(component.selectedCloneMaterialIds()).toEqual(new Set());
  });

  it('allows clearing the default selection and selecting one challenge only', () => {
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.detectChanges();
    component.clearCloneContentSelection();
    const section = component.cloneSections()[0];
    expect(section).toBeDefined();
    if (!section) return;
    component.setCloneActivitySelected(section, 'challenge-node-1', true);

    expect(component.selectedCloneSectionIds()).toEqual(new Set(['section-1']));
    expect(component.selectedCloneMaterialIds()).toEqual(new Set());
    expect(component.selectedCloneActivityIds()).toEqual(new Set(['challenge-node-1']));
  });

  it('keeps the origin selected when cloning was opened from a specific cohort', () => {
    fixture.componentRef.setInput('cloneOriginCohort', MOCK_EXISTING_COHORTS[0]);
    fixture.detectChanges();

    expect(component.creationMode()).toBe('CLONE');
    expect(component.selectedOriginCohortId()).toBe('cohort-1');
    expect(component.originCohortSearch()).toBe('');
  });

  it('leaves the course base empty again when none was chosen before cloning', () => {
    component.setCreationMode('CLONE');
    component.setCreationMode('NEW');

    expect(component.courseBaseId()).toBe('');
    expect(component.selectedCourseName()).toBe('');
  });

  it('shows the picked course base in the subject picker', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    fixture.detectChanges();

    expect(component.courseBaseId()).toBe('course-base-1');
    expect(picker('Materia *')?.value).toBe('Programación IV');
  });

  it('adds and removes assigned professors in multi-select', () => {
    component.addProfessor(MOCK_PROFESSORS[0]);
    component.addProfessor(MOCK_PROFESSORS[1]);
    expect(component.assignedProfessors().length).toBe(2);
    expect(component.assignedProfessorsNames()).toBe('Prof. Casamayor, Prof. Martín González');

    component.removeProfessor('prof-1');
    expect(component.assignedProfessors().length).toBe(1);
    expect(component.assignedProfessors()[0].id).toBe('prof-2');
  });

  it('navigates stepper forward when step validation passes', () => {
    expect(component.currentStep()).toBe(0);
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);

    component.nextStep();
    expect(component.currentStep()).toBe(1);

    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');

    // A new course has two steps: the last one stays where it is.
    component.nextStep();
    expect(component.currentStep()).toBe(1);
  });

  it('holds the period step valid only while its capacity and enrollment are right', () => {
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    expect(component.isStep1Valid()).toBe(true);

    component.maxStudents.set('999');
    expect(component.isStep1Valid()).toBe(false);

    component.maxStudents.set('40');
    component.enrollmentDeadline.set('2027-08-31');
    expect(component.isStep1Valid()).toBe(false);

    component.enrollmentDeadline.set('2027-04-15');
    expect(component.isStep1Valid()).toBe(true);
  });

  it('opens the enrollment section when its deadline has an error, and again after it is folded', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.currentStep.set(1);
    expect(component.enrollmentOpen()).toBe(false);

    component.enrollmentDeadline.set('2027-08-31');
    fixture.detectChanges();
    expect(component.enrollmentOpen()).toBe(true);

    // The person folds it: the error is still there, so the blocked "next" must show it again.
    component.enrollmentOpen.set(false);
    component.nextStep();

    expect(component.currentStep()).toBe(1);
    expect(component.enrollmentOpen()).toBe(true);
  });

  it('sends the user back to the period step when the capacity is wrong at the submit', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.maxStudents.set('999');
    const submitted = vi.fn();
    component.submitted.subscribe(submitted);

    component.submit(new Event('submit') as SubmitEvent);

    expect(submitted).not.toHaveBeenCalled();
    expect(component.currentStep()).toBe(1);
  });

  describe('class days', () => {
    function submitWithDays(days: string[]): CreateCourseCohortRequest | undefined {
      let payload: CreateCourseCohortRequest | undefined;
      component.submitted.subscribe(value => (payload = value));
      component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
      component.startDate.set('2027-04-01');
      component.endDate.set('2027-07-31');
      component.classDays.set(days);
      component.submit(new Event('submit') as SubmitEvent);
      return payload;
    }

    it('sends the days in week order inside the settings', () => {
      expect(submitWithDays(['THURSDAY', 'TUESDAY'])?.settings?.['classDays']).toEqual([
        'TUESDAY',
        'THURSDAY',
      ]);
    });

    it('leaves the key out when no day is chosen', () => {
      expect(Object.keys(submitWithDays([])?.settings ?? {})).not.toContain('classDays');
    });

    it('offers Monday to Saturday as chips and tells the chosen ones in the summary', () => {
      component.currentStep.set(1);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const chips = (): HTMLButtonElement[] =>
        Array.from(host.querySelectorAll<HTMLButtonElement>('generic-filter-chips button'));

      expect(chips().map(chip => chip.textContent?.trim())).toEqual([
        'Lu',
        'Ma',
        'Mi',
        'Ju',
        'Vi',
        'Sá',
      ]);

      chips()[3].click();
      chips()[1].click();
      fixture.detectChanges();

      expect(component.classDays()).toEqual(['THURSDAY', 'TUESDAY']);
      expect(component.summaryLines()[1]).toContain('Ma, Ju');
    });

    it('ignores a stored Sunday when editing, so it is never shown or sent back', () => {
      const editFixture = TestBed.createComponent(CourseCohortFormModalComponent);
      editFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
      editFixture.componentRef.setInput('initialCohort', {
        ...MOCK_EXISTING_COHORTS[0],
        startDate: '2027-03-01',
        endDate: '2027-07-01',
        settings: { classDays: ['SUNDAY', 'TUESDAY'] },
      } satisfies CourseCohortItem);
      editFixture.detectChanges();
      const edit = editFixture.componentInstance;
      let payload: CreateCourseCohortRequest | undefined;
      edit.submitted.subscribe(value => (payload = value));

      expect(edit.classDays()).toEqual(['TUESDAY']);
      edit.submit(new Event('submit') as SubmitEvent);

      expect(payload?.settings?.['classDays']).toEqual(['TUESDAY']);
    });

    it('loads the days of a cohort being edited and sends an empty list when all are cleared', () => {
      const editFixture = TestBed.createComponent(CourseCohortFormModalComponent);
      editFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
      editFixture.componentRef.setInput('initialCohort', {
        ...MOCK_EXISTING_COHORTS[0],
        startDate: '2027-03-01',
        endDate: '2027-07-01',
        settings: { classDays: ['WEDNESDAY', 'MONDAY'] },
      } satisfies CourseCohortItem);
      editFixture.detectChanges();
      const edit = editFixture.componentInstance;
      let payload: CreateCourseCohortRequest | undefined;
      edit.submitted.subscribe(value => (payload = value));

      expect(edit.classDays()).toEqual(['MONDAY', 'WEDNESDAY']);

      edit.classDays.set([]);
      edit.submit(new Event('submit') as SubmitEvent);

      expect(payload?.settings?.['classDays']).toEqual([]);
    });
  });

  it('blocks nextStep when required course base is missing in step 0', () => {
    component.courseBaseId.set('');
    component.nextStep();
    expect(component.currentStep()).toBe(0);
    expect(component.courseBaseIdError()).toBe('Tenés que seleccionar una materia.');
  });

  it('shows immediate error when startDate is set before today', () => {
    component.startDate.set('2020-01-01');
    expect(component.startDateError()).toBe('La fecha de inicio no puede ser anterior a hoy.');
  });

  it('says the field errors in one polite region, not one alert per field', () => {
    component.startDate.set('2020-01-01');
    component.endDate.set('2019-01-01');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[role="alert"]')).toBeNull();
    const summary = host.querySelector('p.visually-hidden[role="status"]');
    expect(summary?.textContent).toContain('La fecha de inicio no puede ser anterior a hoy.');
    expect(summary?.textContent).toContain(component.endDateError());
  });

  it('blocks nextStep and direct jump to step 2 when dates are invalid in step 1', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.currentStep.set(1);
    component.startDate.set('2020-01-01');
    component.endDate.set('2027-07-31');

    component.nextStep();
    expect(component.currentStep()).toBe(1);
    expect(component.startDateError()).toBe('La fecha de inicio no puede ser anterior a hoy.');

    // Attempting direct jump to step 2 via stepper
    component.onStepClick(2);
    expect(component.currentStep()).toBe(1);
  });

  it('rejects when startDate is after endDate', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.currentStep.set(1);
    component.startDate.set('2027-08-01');
    component.endDate.set('2027-04-01');

    component.nextStep();
    expect(component.endDateError()).toBe(
      'La fecha de fin debe ser posterior a la fecha de inicio.',
    );
  });

  describe('dates typed as dd/mm/yyyy', () => {
    it('shows the ISO dates as dd/mm/yyyy', () => {
      component.startDate.set('2027-03-15');
      expect(component.startDateText()).toBe('15/03/2027');
    });

    it('fills the end date four months after the start', () => {
      component.onStartDateText('15/03/2027');
      expect(component.startDate()).toBe('2027-03-15');
      expect(component.endDate()).toBe('2027-07-15');
      expect(component.endDateText()).toBe('15/07/2027');
    });

    it('moves the suggested end date when the start changes again', () => {
      component.onStartDateText('15/03/2027');
      component.onStartDateText('01/04/2027');
      expect(component.endDate()).toBe('2027-08-01');
    });

    it('keeps an end date the teacher typed', () => {
      component.onStartDateText('15/03/2027');
      component.onEndDateText('30/11/2027');
      component.onStartDateText('01/04/2027');
      expect(component.endDate()).toBe('2027-11-30');
    });

    it('keeps partial typing without an error until the date is complete', () => {
      component.onStartDateText('15/0');
      expect(component.startDateText()).toBe('15/0');
      expect(component.startDateError()).toBe('');

      component.onStartDateText('31/02/2027');
      expect(component.startDateError()).toBe(
        'Escribí la fecha como dd/mm/aaaa, por ejemplo 15/03/2027.',
      );
    });

    it('blocks step 1 while a date text is not a valid date', () => {
      component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
      component.currentStep.set(1);
      component.onStartDateText('15/03/2027');
      component.onEndDateText('15/09/20');

      component.nextStep();
      expect(component.currentStep()).toBe(1);
      expect(component.endDateError()).toBe(
        'Escribí la fecha como dd/mm/aaaa, por ejemplo 15/03/2027.',
      );
    });
  });

  it('titles the visibility switch above it and keeps an accessible name on the switch', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const group = host.querySelector('[role="group"][aria-labelledby="visible-to-students-label"]');
    expect(host.querySelector('#visible-to-students-label')?.textContent?.trim()).toBe(
      'Visibilidad',
    );
    const switchInput = group?.querySelector('input[role="switch"]');
    expect(switchInput?.closest('label')?.textContent?.trim()).toBe('Alumnos');
  });

  it('maps the visible-to-students switch to the course visibility', () => {
    component.onVisibleToStudentsChange(true);
    expect(component.visibility()).toBe('PUBLIC');
    component.onVisibleToStudentsChange(false);
    expect(component.visibility()).toBe('PRIVATE');
  });

  it('emits complete payload when form is submitted on final step', () => {
    let payload: CreateCourseCohortRequest | undefined;
    component.submitted.subscribe(value => (payload = value));

    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.addProfessor(MOCK_PROFESSORS[0]);
    component.addProfessor(MOCK_PROFESSORS[1]);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.modality.set('HYBRID');
    component.startTime.set('18:30');
    component.endTime.set('22:30');
    component.classroom.set('Aula 304');
    component.maxStudents.set('45');
    component.enrollmentDeadline.set('2027-04-15');

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload).toEqual({
      courseBaseId: 'course-base-1',
      startDate: '2027-04-01',
      endDate: '2027-07-31',
      professorId: 'prof-1',
      professorIds: ['prof-1', 'prof-2'],
      professors: [
        { professorId: 'prof-1', role: 'PROFESSOR' },
        { professorId: 'prof-2', role: 'PROFESSOR' },
      ],
      settings: {
        modality: 'HYBRID',
        displayName: 'Programación IV-2027',
        startTime: '18:30',
        endTime: '22:30',
        classroom: 'Aula 304',
        maxStudents: 45,
        enrollmentStartDate: component.todayIso,
        enrollmentDeadline: '2027-04-15',
        professors: [
          {
            id: 'prof-1',
            name: 'Prof. Casamayor',
            email: 'usuario91@example.com',
            role: 'PROFESSOR',
          },
          {
            id: 'prof-2',
            name: 'Prof. Martín González',
            email: 'usuario100@example.com',
            role: 'PROFESSOR',
          },
        ],
        visibility: 'PRIVATE',
      },
      aiEnabled: true,
    });
  });

  it('suggests MATERIA-AÑO as the course name and lets the user replace it', () => {
    let payload: CreateCourseCohortRequest | undefined;
    component.submitted.subscribe(value => (payload = value));

    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    expect(component.suggestedDisplayName()).toBe('Programación IV-2027');

    component.displayName.set('PROG4-2027-INTENSIVO');
    component.submit(new Event('submit') as SubmitEvent);

    expect(payload?.settings?.['displayName']).toBe('PROG4-2027-INTENSIVO');
  });

  it('explains the suggested name in a hint instead of the placeholder', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Si lo dejás vacío, se usa Programación IV-2027.');
  });

  it('shows a taken name on the name field and goes back to the first step', () => {
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.currentStep.set(2);

    fixture.componentRef.setInput('nameConflict', true);
    fixture.detectChanges();

    expect(component.currentStep()).toBe(0);
    expect(component.nameConflictError()).toBe(
      'Ya existe un curso con ese nombre. Elegí otro nombre.',
    );

    component.displayName.set('PROG4-2027-B');
    expect(component.nameConflictError()).toBe('');
  });

  it('keeps the clone name on MATERIA-AÑO of the start date until the user edits it', () => {
    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.startDate.set('2027-04-01');
    fixture.detectChanges();
    expect(component.cohortName()).toBe('Programación IV-2027');

    component.startDate.set('2028-04-01');
    fixture.detectChanges();
    expect(component.cohortName()).toBe('Programación IV-2028');

    component.cohortName.set('PROG4-INTENSIVO');
    component.startDate.set('2029-04-01');
    fixture.detectChanges();
    expect(component.cohortName()).toBe('PROG4-INTENSIVO');
  });

  describe('descriptions', () => {
    const englishBase: CourseBaseResponse = {
      id: 'course-base-3',
      institutionId: 'institution-1',
      name: 'Inglés',
      shortDescription: 'Inglés técnico',
      longDescription: 'Lectura de textos técnicos',
      createdAt: '2026-09-20T00:00:00Z',
    };
    const frenchBase: CourseBaseResponse = {
      ...englishBase,
      id: 'course-base-4',
      name: 'Francés',
      shortDescription: 'Francés inicial',
      longDescription: 'Comprensión oral',
    };

    function chooseBase(base: CourseBaseResponse): void {
      const others = [englishBase, frenchBase].filter(other => other.id !== base.id);
      fixture.componentRef.setInput('courseBases', [...MOCK_COURSE_BASES, ...others, base]);
      component.courseBaseId.set(base.id);
      fixture.detectChanges();
    }

    it('cuts descriptions of an older course base to the cohort limits', () => {
      chooseBase({
        ...englishBase,
        shortDescription: 'a'.repeat(200),
        longDescription: 'b'.repeat(1600),
      });

      expect(component.description()).toBe('a'.repeat(150));
      expect(component.longDescription()).toBe('b'.repeat(1500));
    });

    it('starts with the descriptions of the chosen course base', () => {
      chooseBase(englishBase);

      expect(component.description()).toBe('Inglés técnico');
      expect(component.longDescription()).toBe('Lectura de textos técnicos');
    });

    it('replaces untouched descriptions when the course base changes and keeps edited ones', () => {
      chooseBase(englishBase);
      component.longDescription.set('Mi propia descripción larga');
      chooseBase(frenchBase);

      expect(component.description()).toBe('Francés inicial');
      expect(component.longDescription()).toBe('Mi propia descripción larga');
    });

    it('sends the long description', () => {
      let payload: CreateCourseCohortRequest | undefined;
      component.submitted.subscribe(value => (payload = value));
      chooseBase(englishBase);
      component.startDate.set('2027-04-01');
      component.endDate.set('2027-07-31');

      component.submit(new Event('submit') as SubmitEvent);

      expect(payload?.settings?.['shortDescription']).toBe('Inglés técnico');
      expect(payload?.settings?.['longDescription']).toBe('Lectura de textos técnicos');
    });
  });

  it('sends the description as the short description', () => {
    let payload: CreateCourseCohortRequest | undefined;
    component.submitted.subscribe(value => (payload = value));

    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.description.set('  Inglés para ingeniería  ');
    component.submit(new Event('submit') as SubmitEvent);

    expect(payload?.settings?.['shortDescription']).toBe('Inglés para ingeniería');
    expect(payload?.settings?.['description']).toBe('Inglés para ingeniería');
  });

  it('sends the AI choice made in the last step', () => {
    let payload: CreateCourseCohortRequest | undefined;
    component.submitted.subscribe(value => (payload = value));

    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.aiEnabled.set(false);

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload?.aiEnabled).toBe(false);
  });

  it('validates maxStudents rejects 0, negative, and decimal values', () => {
    component.maxStudents.set('0');
    expect(component.maxStudentsError()).toBe('El cupo debe ser un número entero mayor a 0.');

    component.maxStudents.set('-1');
    expect(component.maxStudentsError()).toBe('El cupo debe ser un número entero mayor a 0.');

    component.maxStudents.set('10.5');
    expect(component.maxStudentsError()).toBe('El cupo debe ser un número entero mayor a 0.');

    component.maxStudents.set('351');
    expect(component.maxStudentsError()).toBe('Ingresá un número entero entre 1 y 350.');

    component.maxStudents.set('50');
    expect(component.maxStudentsError()).toBe('');

    component.maxStudents.set('');
    expect(component.maxStudentsError()).toBe('');
  });

  it('emits cancelled event on cancel or back at step 0', () => {
    let cancelled = false;
    component.cancelled.subscribe(() => (cancelled = true));
    component.currentStep.set(0);
    component.onCancelOrBack();

    expect(cancelled).toBe(true);
  });

  it('steps back when onCancelOrBack is called on step 1 or 2', () => {
    component.currentStep.set(2);
    component.onCancelOrBack();
    expect(component.currentStep()).toBe(1);

    component.onCancelOrBack();
    expect(component.currentStep()).toBe(0);
  });

  it('assigns the Gestor who creates the course from the first step', () => {
    authMock.currentUser.set({
      id: 'gestor-1',
      email: 'usuario4@example.com',
      firstName: 'Ana',
      lastName: 'Gestora',
      role: 'GESTOR',
    });
    fixture.detectChanges();

    expect(component.assignedProfessors()).toEqual([
      { id: 'gestor-1', name: 'Ana Gestora', email: 'usuario4@example.com', role: 'Gestor' },
    ]);
  });

  it('keeps the Gestor as GESTOR when cloning a course', () => {
    let clonePayload: { originCohortId: string; payload: CloneCourseCohortRequest } | undefined;
    component.cloneSubmitted.subscribe(value => (clonePayload = value));
    authMock.currentUser.set({
      id: 'gestor-1',
      email: 'usuario4@example.com',
      firstName: 'Ana',
      lastName: 'Gestora',
      role: 'GESTOR',
    });
    fixture.detectChanges();
    component.addProfessor(MOCK_PROFESSORS[0]);

    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.cohortName.set('2026 - Programación IV Comisión B');
    component.nextStep();
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    component.submit(new Event('submit') as SubmitEvent);

    expect(clonePayload?.payload.professors).toEqual([
      { professorId: 'gestor-1', role: 'GESTOR' },
      { professorId: 'prof-1', role: 'PROFESSOR' },
    ]);
  });

  it('handles clone mode with 2 visible options (ALL and CUSTOM) and submits clone payload with tags and visibility', () => {
    let clonePayload:
      | {
          originCohortId: string;
          payload: CloneCourseCohortRequest;
          selection?: {
            sectionIds: readonly string[];
            materialIds: readonly string[];
            activityIds: readonly string[];
            questionIds: readonly number[];
          };
        }
      | undefined;
    component.cloneSubmitted.subscribe(value => (clonePayload = value));

    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.cohortName.set('2026 - Programación IV Comisión B');

    expect(component.settingsInheritanceMode()).toBe('ALL');
    expect(component.inheritSettings()).toBe(true);

    // Switch to CUSTOM visible option
    component.setSettingsInheritanceMode('CUSTOM');
    expect(component.settingsInheritanceMode()).toBe('CUSTOM');
    expect(component.inheritSettings()).toBe(false);

    // Customize settings including tags and visibility
    component.setSettingInheritance('tags', true);
    component.setSettingInheritance('visibility', false);
    component.setSettingInheritance('color', true);

    expect(component.inheritTags()).toBe(true);
    expect(component.inheritVisibility()).toBe(false);
    expect(component.inheritColor()).toBe(true);

    component.nextStep();
    expect(component.currentStep()).toBe(1);

    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');
    fixture.componentRef.setInput('originRoadmap', MOCK_CLONE_ROADMAP);
    fixture.componentRef.setInput('originQuestions', MOCK_QUESTIONS);
    fixture.detectChanges();
    component.setCloneQuestionSelected(2, false);

    component.submit(new Event('submit') as SubmitEvent);

    expect(clonePayload).toEqual({
      originCohortId: 'cohort-1',
      payload: {
        startDate: '2027-04-01',
        endDate: '2027-07-31',
        name: '2026 - Programación IV Comisión B',
        inheritSettings: false,
        inheritModality: false,
        inheritSchedule: false,
        inheritCapacity: false,
        inheritDescription: false,
        inheritColor: true,
        inheritTags: true,
        inheritVisibility: false,
        inheritProfessors: true,
        inheritSections: true,
        inheritMaterials: true,
        inheritRestrictions: true,
      },
      selection: {
        sectionIds: ['section-1'],
        materialIds: ['material-1'],
        activityIds: ['challenge-node-1'],
        questionIds: [1],
      },
    });
  });

  it('clears and rejects material cloning when section cloning is not selected', () => {
    component.setCreationMode('CLONE');
    component.setInheritSections(false);

    expect(component.inheritSections()).toBe(false);
    expect(component.inheritMaterials()).toBe(false);

    component.setInheritMaterials(true);

    expect(component.inheritMaterials()).toBe(false);
  });

  it('includes gitOrganization in payload when creating a cohort', () => {
    let payload: CreateCourseCohortRequest | undefined;
    component.submitted.subscribe(value => (payload = value));

    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.gitOrganization.set('utn-frc-piv-2026');
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload?.organization).toBe('utn-frc-piv-2026');
    expect(payload?.settings?.['gitOrganization']).toBe('utn-frc-piv-2026');
  });

  it('includes gitOrganization in payload when cloning a cohort', () => {
    let clonePayload: { originCohortId: string; payload: CloneCourseCohortRequest } | undefined;
    component.cloneSubmitted.subscribe(value => (clonePayload = value));

    component.setCreationMode('CLONE');
    component.selectOriginCohort(MOCK_EXISTING_COHORTS[0]);
    component.cohortName.set('2026 - Programación IV Comisión Clonada');
    component.gitOrganization.set('utn-frc-piv-2026-cloned');
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');

    component.submit(new Event('submit') as SubmitEvent);

    expect(clonePayload?.payload.organization).toBe('utn-frc-piv-2026-cloned');
    expect(clonePayload?.payload.gitOrganization).toBe('utn-frc-piv-2026-cloned');
  });

  it('auto-assigns the logged-in user when opening as a professor (role teacher) for a new cohort', () => {
    authMock.currentUser.set({
      id: 'prof-user-1',
      email: 'usuario20@example.com',
      firstName: 'Juan',
      lastName: 'Pérez',
      role: 'teacher',
    });

    const profFixture = TestBed.createComponent(CourseCohortFormModalComponent);
    profFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    profFixture.componentRef.setInput('professors', MOCK_PROFESSORS);
    profFixture.detectChanges();

    const profComp = profFixture.componentInstance;
    expect(profComp.assignedProfessors().length).toBe(1);
    expect(profComp.assignedProfessors()[0].id).toBe('prof-user-1');
    expect(profComp.assignedProfessors()[0].name).toBe('Juan Pérez');
    expect(profComp.canAddSelf()).toBe(false);

    let submittedPayload: CreateCourseCohortRequest | undefined;
    profComp.submitted.subscribe(p => (submittedPayload = p));
    profComp.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    profComp.startDate.set('2027-04-01');
    profComp.endDate.set('2027-07-31');
    profComp.submit(new Event('submit') as SubmitEvent);

    expect(submittedPayload?.professorId).toBe('prof-user-1');
    expect(submittedPayload?.professorIds).toEqual(['prof-user-1']);
  });

  it('auto-assigns teacher after initial null user loads', () => {
    authMock.currentUser.set(null);

    const delayedFixture = TestBed.createComponent(CourseCohortFormModalComponent);
    delayedFixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    delayedFixture.componentRef.setInput('professors', MOCK_PROFESSORS);
    delayedFixture.detectChanges();

    const delayedComp = delayedFixture.componentInstance;
    expect(delayedComp.assignedProfessors().length).toBe(0);

    // Later the user session finishes loading
    authMock.currentUser.set({
      id: 'prof-user-delayed',
      email: 'usuario101@example.com',
      firstName: 'María',
      lastName: 'Gómez',
      role: 'teacher',
    });
    delayedFixture.detectChanges();

    expect(delayedComp.assignedProfessors().length).toBe(1);
    expect(delayedComp.assignedProfessors()[0].id).toBe('prof-user-delayed');
    expect(delayedComp.assignedProfessors()[0].name).toBe('María Gómez');
  });
});

/** A document for a new course: subject "Programación IV" (one match in MOCK_COURSE_BASES). */
const IMPORTED_DOCUMENT: CourseImportDocument = {
  format: 'tpi.course-create/v1',
  subject: { name: 'Programación IV' },
  cohort: {
    displayName: 'Cohorte 2027',
    shortDescription: 'Desarrollo web',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    modality: 'PRESENTIAL',
    startTime: '19:00',
    endTime: '22:00',
    maxStudents: 30,
    tags: ['web', 'angular'],
    visibility: 'PUBLIC',
    aiEnabled: false,
    professors: ['usuario91@example.com', 'usuario102@example.com'],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      sections: [
        {
          ref: 's1',
          name: 'Componentes',
          isVisible: true,
          materials: [{ ref: 'm1', type: 'LINK', title: 'Guía', url: 'https://angular.dev' }],
          quizzes: [],
          pendingFiles: [{ name: 'guia.pdf' }],
        },
      ],
      challenges: [],
    },
  ],
};

describe('CourseCohortFormModalComponent: course import', () => {
  let fixture: ComponentFixture<CourseCohortFormModalComponent>;
  let component: CourseCohortFormModalComponent;
  let dryRun: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    dryRun = vi.fn(() => of({ valid: true, violations: [] }));
    await TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AuthService, useValue: { currentUser: signal(null) } },
        { provide: CourseImportApi, useValue: { create: dryRun } },
        { provide: COURSE_JSON_IMPORT_ENABLED, useValue: true },
      ],
      imports: [CourseCohortFormModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseCohortFormModalComponent);
    fixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    fixture.componentRef.setInput('professors', MOCK_PROFESSORS);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Walks the wizard forward to the last step, the way a teacher does. */
  function goToLastStep(): void {
    component.nextStep();
    component.nextStep();
    component.nextStep();
    fixture.detectChanges();
  }

  it('fills the form from the document and does not create anything', () => {
    const submitted = vi.fn();
    const submittedImport = vi.fn();
    component.submitted.subscribe(submitted);
    component.importSubmitted.subscribe(submittedImport);

    component.onImportApply(IMPORTED_DOCUMENT);

    expect(component.displayName()).toBe('Cohorte 2027');
    expect(component.description()).toBe('Desarrollo web');
    expect(component.courseBaseId()).toBe('course-base-1');
    expect(component.assignedProfessors().map(prof => prof.id)).toEqual(['prof-1']);
    expect(component.tags()).toBe('web, angular');
    expect(component.visibility()).toBe('PUBLIC');
    expect(component.startDate()).toBe('2027-03-01');
    expect(component.endDate()).toBe('2027-07-15');
    expect(component.modality()).toBe('PRESENTIAL');
    expect(component.maxStudents()).toBe('30');
    expect(component.importedDocument()).toBe(IMPORTED_DOCUMENT);
    expect(submitted).not.toHaveBeenCalled();
    expect(submittedImport).not.toHaveBeenCalled();
  });

  it('drops the class days picked before the import, since the document carries none', () => {
    component.classDays.set(['MONDAY', 'WEDNESDAY']);

    component.onImportApply(IMPORTED_DOCUMENT);

    expect(component.classDays()).toEqual([]);
  });

  it('lists the professors without an account and the subject choice in the summary', () => {
    component.onImportApply(IMPORTED_DOCUMENT);
    fixture.detectChanges();

    expect(host().textContent).toContain('usuario102@example.com');
    expect(host().textContent).toContain('Se completaron');
  });

  it('leaves the subject empty and lists the candidates when several subjects match', () => {
    fixture.componentRef.setInput('courseBases', [
      { id: 'a', institutionId: 'i', name: 'Programación IV', createdAt: '2026-09-20T00:00:00Z' },
      { id: 'b', institutionId: 'i', name: 'programacion iv', createdAt: '2026-09-20T00:00:00Z' },
    ]);

    component.onImportApply(IMPORTED_DOCUMENT);
    fixture.detectChanges();

    expect(component.courseBaseId()).toBe('');
    expect(component.importSubjectNotice()).toBe('multiple');
    expect(component.importSubjectCandidates()).toBe('Programación IV, programacion iv');
    expect(host().textContent).toContain('Hay varias materias');
  });

  it('creates an unknown subject with the course when the user may create subjects', () => {
    fixture.componentRef.setInput('canCreateCourseBase', true);
    component.onImportApply({
      ...IMPORTED_DOCUMENT,
      subject: { name: 'Redes' },
    });
    fixture.detectChanges();

    expect(component.importSubjectNotice()).toBe('create');
    expect(component.courseImportSubject()).toEqual({ create: { name: 'Redes' } });
    expect(host().textContent).toContain('Se creará la materia «Redes»');
  });

  it('asks the user to pick a subject when an unknown one cannot be created', () => {
    component.onImportApply({ ...IMPORTED_DOCUMENT, subject: { name: 'Redes' } });
    fixture.detectChanges();

    expect(component.importSubjectNotice()).toBe('missing');
    expect(component.courseImportSubject()).toBeNull();
    expect(host().textContent).toContain('No existe la materia «Redes»');
  });

  it('shows the content step only once a document is imported', () => {
    expect(component.steps().map(step => step.id)).not.toContain('content');

    component.onImportApply(IMPORTED_DOCUMENT);

    expect(component.steps().map(step => step.id)).toEqual(['basics', 'schedule', 'content']);
  });

  it('asks the server to check the document on entering the content step, without creating', () => {
    component.onImportApply(IMPORTED_DOCUMENT);

    component.nextStep();
    expect(dryRun).not.toHaveBeenCalled();
    component.nextStep();
    fixture.detectChanges();

    expect(dryRun).toHaveBeenCalledTimes(1);
    const [request, options] = dryRun.mock.calls[0] as [
      {
        importId: string;
        payload: { subject: unknown; units: { ref: string }[] };
      },
      { dryRun: boolean },
    ];
    expect(options).toEqual({ dryRun: true });
    expect(request.importId).toMatch(/^[0-9a-f-]{36}$/);
    expect(request.payload.subject).toEqual({ id: 'course-base-1' });
    expect(request.payload.units.map(unit => unit.ref)).toEqual(
      IMPORTED_DOCUMENT.units.map(unit => unit.ref),
    );
    expect(component.importCheck().status).toBe('valid');
    expect(host().textContent).toContain('Validado con el servidor');
  });

  it('says it is validating while the server has not answered', () => {
    dryRun.mockReturnValue(new Subject<{ valid: boolean; violations: [] }>().asObservable());
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(component.importCheck().status).toBe('checking');
    expect(host().textContent).toContain('Validando con el servidor');
    const submit = host().querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(submit?.disabled).toBe(true);
  });

  it('shows a warning and still lets the teacher continue when the server fails transiently', () => {
    dryRun.mockReturnValue(throwError(() => ({ status: 503 })));
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(component.importCheck().status).toBe('unavailable');
    expect(component.importBlocked()).toBe(false);
    expect(host().textContent).toContain('No se pudo validar con el servidor');
    expect(host().textContent).toContain('Reintentar');
    const submit = host().querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(submit?.disabled).toBe(false);
  });

  for (const [reason, status] of [
    ['notFound', 404],
    ['forbidden', 403],
  ] as const) {
    it(`blocks the creation when the dry run is ${reason} (status ${status})`, () => {
      dryRun.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
      const submittedImport = vi.fn();
      component.importSubmitted.subscribe(submittedImport);
      component.onImportApply(IMPORTED_DOCUMENT);
      goToLastStep();

      expect(component.importCheck()).toEqual({ status: 'unavailable', reason });
      expect(component.importBlocked()).toBe(true);
      expect(host().textContent).toContain('No se puede crear el curso desde esta importación');
      expect(host().textContent).toContain('Reintentar');
      const submit = host().querySelector<HTMLButtonElement>('button[type="submit"]');
      expect(submit?.disabled).toBe(true);
      component.submit(new Event('submit') as SubmitEvent);
      expect(submittedImport).not.toHaveBeenCalled();
    });
  }

  it('keeps submit enabled for a network failure, which is transient', () => {
    dryRun.mockReturnValue(throwError(() => ({ status: 0 })));
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(component.importCheck()).toEqual({ status: 'unavailable', reason: 'network' });
    expect(component.importBlocked()).toBe(false);
    const submit = host().querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(submit?.disabled).toBe(false);
  });

  it('shows the parameters of a violation in its text: the limit, the bounds and the minimum', () => {
    dryRun.mockReturnValue(
      of({
        valid: false,
        violations: [
          { path: 'units', code: 'COURSE_IMPORT_LIMIT_EXCEEDED', params: { max: 50 } },
          {
            path: 'cohort.maxStudents',
            code: 'COURSE_IMPORT_OUT_OF_RANGE',
            params: { min: 1, max: 500 },
          },
          { path: 'cohort.classroom', code: 'COURSE_IMPORT_OUT_OF_RANGE', params: { min: 3 } },
          { path: 'units[0].ref', code: 'COURSE_IMPORT_TOO_SHORT', params: { min: 5 } },
        ],
      }),
    );
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain('El máximo es 50.');
    expect(host().textContent).toContain('El valor debe estar entre 1 y 500.');
    expect(host().textContent).toContain('El valor debe ser como mínimo 3.');
    expect(host().textContent).toContain(
      'El texto es demasiado corto; el mínimo es de 5 caracteres.',
    );
    expect(host().textContent).not.toContain('{{');
  });

  it('falls back to the generic text when a violation carries no params for its text', () => {
    dryRun.mockReturnValue(
      of({ valid: false, violations: [{ path: 'units', code: 'COURSE_IMPORT_LIMIT_EXCEEDED' }] }),
    );
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain('El servidor rechazó este dato.');
    expect(host().textContent).not.toContain('{{');
  });

  it('names the server path in the teacher keys of the document, keeping array indices', () => {
    dryRun.mockReturnValue(
      of({
        valid: false,
        violations: [
          { path: 'payload.cohort.start_date', code: 'COURSE_IMPORT_INVALID_DATE' },
          { path: 'payload.cohort.max_students', code: 'COURSE_IMPORT_REQUIRED' },
          { path: 'units[0].unknown_thing', code: 'COURSE_IMPORT_REQUIRED' },
        ],
      }),
    );
    component.importKeyLanguages.set({ '': 'es', cohort: 'es' });
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    const paths = Array.from(host().querySelectorAll('.import-issue-path')).map(
      el => el.textContent,
    );
    expect(paths).toEqual([
      'cursada.fechaInicio',
      'cursada.cupoMaximo',
      'unidades[0].unknown_thing',
    ]);
  });

  it('shows the server message as a detail of the generic code only', () => {
    dryRun.mockReturnValue(
      of({
        valid: false,
        violations: [
          { path: 'units[0].ref', code: 'COURSE_IMPORT_INVALID', message: 'unit ref is taken' },
          { path: 'units[0].ref', code: 'COURSE_IMPORT_INVALID_REF', message: 'bad ref' },
        ],
      }),
    );
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain('El documento no es válido para crear el curso.');
    const details = Array.from(host().querySelectorAll('.import-issue-detail')).map(el =>
      el.textContent?.trim(),
    );
    expect(details).toEqual(['Detalle del servidor: unit ref is taken']);
  });

  it('names the related field of a DATE_ORDER violation in the teacher keys, and the start before today', () => {
    dryRun.mockReturnValue(
      of({
        valid: false,
        violations: [
          {
            path: 'payload.cohort.end_date',
            code: 'COURSE_IMPORT_DATE_ORDER',
            params: { field: 'start_date' },
          },
          { path: 'payload.cohort.start_date', code: 'COURSE_IMPORT_DATE_IN_PAST' },
        ],
      }),
    );
    component.importKeyLanguages.set({ '': 'es', cohort: 'es' });
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain(
      'La fecha u hora está en un orden incorrecto respecto de cursada.fechaInicio.',
    );
    expect(host().textContent).toContain('La fecha de inicio no puede ser anterior a hoy.');
    expect(host().textContent).not.toContain('{{');
  });

  it('lists the problems the server found and blocks the creation', () => {
    dryRun.mockReturnValue(
      of({ valid: false, violations: [{ path: 'cohort.maxStudents', code: 'REQUIRED' }] }),
    );
    const submitted = vi.fn();
    const submittedImport = vi.fn();
    component.submitted.subscribe(submitted);
    component.importSubmitted.subscribe(submittedImport);
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain('cohort.maxStudents');
    expect(host().textContent).toContain('Falta un campo obligatorio.');
    component.submit(new Event('submit') as SubmitEvent);
    expect(submittedImport).not.toHaveBeenCalled();
    expect(submitted).not.toHaveBeenCalled();
  });

  it('reads the backend codes without their prefix, then the code dictionary, then the generic text', () => {
    dryRun.mockReturnValue(
      of({
        valid: false,
        violations: [
          { path: 'units[0].ref', code: 'COURSE_IMPORT_INVALID_REF' },
          { path: 'subject', code: 'COURSE_IMPORT_STEPS_INCOMPLETE' },
          { path: 'units', code: 'COURSE_IMPORT_SOMETHING_NEW' },
        ],
      }),
    );
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    expect(host().textContent).toContain('La referencia solo admite letras');
    expect(host().textContent).toContain('Todavía quedan pasos sin resolver');
    expect(host().textContent).toContain('El servidor rechazó este dato.');
  });

  it('emits importSubmitted with the document, the subject and the cohort payload', () => {
    const submitted = vi.fn();
    const submittedImport = vi.fn();
    component.submitted.subscribe(submitted);
    component.importSubmitted.subscribe(submittedImport);
    component.onImportApply(IMPORTED_DOCUMENT);
    goToLastStep();

    component.submit(new Event('submit') as SubmitEvent);

    expect(submittedImport).toHaveBeenCalledTimes(1);
    const [payload] = submittedImport.mock.calls[0] as [
      { document: CourseImportDocument; subject: unknown; cohort: CreateCourseCohortRequest },
    ];
    expect(payload.document).toBe(IMPORTED_DOCUMENT);
    expect(payload.subject).toEqual({ id: 'course-base-1' });
    expect(payload.cohort.courseBaseId).toBe('course-base-1');
    expect(payload.cohort.startDate).toBe('2027-03-01');
    expect(payload.cohort.endDate).toBe('2027-07-15');
    expect(payload.cohort.aiEnabled).toBe(false);
    expect(payload.cohort.professorId).toBe('prof-1');
    const settings = payload.cohort.settings ?? {};
    expect(settings['displayName']).toBe('Cohorte 2027');
    expect(settings['modality']).toBe('PRESENTIAL');
    expect(settings['visibility']).toBe('PUBLIC');
    expect(settings['maxStudents']).toBe(30);
    expect(submitted).not.toHaveBeenCalled();
  });

  describe('the publication switch of the review', () => {
    const WITH_CHALLENGE: CourseImportDocument = {
      ...IMPORTED_DOCUMENT,
      units: [
        {
          ...IMPORTED_DOCUMENT.units[0],
          challenges: [
            {
              ref: 'd1',
              type: 'THEORETICAL',
              title: 'Teorico',
              difficulty: 'BASIC',
              retries: 1,
              approvalThreshold: 60,
              questions: [{ ref: 'q1', type: 'TRUE_FALSE', statement: 'Es?', answer: true }],
            },
          ],
        },
      ],
    };

    it('is on by default, shown when the document has challenges, and travels with the submission', () => {
      const submittedImport = vi.fn();
      component.importSubmitted.subscribe(submittedImport);
      component.onImportApply(WITH_CHALLENGE);
      goToLastStep();

      expect(host().textContent).toContain('Publicar los desafíos al importar');
      expect(component.publishImportedChallenges()).toBe(true);
      component.submit(new Event('submit') as SubmitEvent);
      expect((submittedImport.mock.calls[0] as [CourseImportSubmission])[0].publishChallenges).toBe(
        true,
      );
    });

    it('sends false when the teacher turns it off', () => {
      const submittedImport = vi.fn();
      component.importSubmitted.subscribe(submittedImport);
      component.onImportApply(WITH_CHALLENGE);
      goToLastStep();
      component.publishImportedChallenges.set(false);

      component.submit(new Event('submit') as SubmitEvent);
      expect((submittedImport.mock.calls[0] as [CourseImportSubmission])[0].publishChallenges).toBe(
        false,
      );
    });

    it('is not offered when the document has no challenges', () => {
      component.onImportApply(IMPORTED_DOCUMENT);
      goToLastStep();
      expect(host().textContent).not.toContain('Publicar los desafíos al importar');
    });
  });

  it('sends the document subject to create when no existing subject was picked', () => {
    fixture.componentRef.setInput('canCreateCourseBase', true);
    const submittedImport = vi.fn();
    component.importSubmitted.subscribe(submittedImport);
    component.onImportApply({ ...IMPORTED_DOCUMENT, subject: { name: 'Redes' } });
    goToLastStep();

    component.submit(new Event('submit') as SubmitEvent);

    const [payload] = submittedImport.mock.calls[0] as [CourseImportSubmission];
    expect(payload.subject).toEqual({ create: { name: 'Redes' } });
    expect(payload.cohort.courseBaseId).toBe('');
  });

  it('lets a subject picked by the user win over the one the import would create', () => {
    fixture.componentRef.setInput('canCreateCourseBase', true);
    const submittedImport = vi.fn();
    component.importSubmitted.subscribe(submittedImport);
    component.onImportApply({ ...IMPORTED_DOCUMENT, subject: { name: 'Redes' } });
    component.courseBaseId.set('course-base-2');
    goToLastStep();

    component.submit(new Event('submit') as SubmitEvent);

    const [payload] = submittedImport.mock.calls[0] as [CourseImportSubmission];
    expect(payload.subject).toEqual({ id: 'course-base-2' });
  });

  it('removes the import: the content step goes away and the form is no longer an import', () => {
    component.onImportApply(IMPORTED_DOCUMENT);
    component.clearImport();

    expect(component.importedDocument()).toBeNull();
    expect(component.steps().map(step => step.id)).not.toContain('content');
  });

  it('still emits submitted for a new course typed by hand', () => {
    const submitted = vi.fn();
    const submittedImport = vi.fn();
    component.submitted.subscribe(submitted);
    component.importSubmitted.subscribe(submittedImport);
    component.courseBaseId.set(MOCK_COURSE_BASES[0].id);
    component.startDate.set('2027-04-01');
    component.endDate.set('2027-07-31');

    component.submit(new Event('submit') as SubmitEvent);

    expect(submitted).toHaveBeenCalledTimes(1);
    expect(submittedImport).not.toHaveBeenCalled();
    expect(dryRun).not.toHaveBeenCalled();
  });

  it('shows the import option in the mode selector and renders the import entry in IMPORT mode', () => {
    const segment = (text: string): HTMLButtonElement | undefined =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('generic-segmented button')).find(
        button => button.textContent?.trim() === text,
      );

    expect(segment('Importar JSON')).toBeDefined();

    component.setCreationMode('IMPORT');
    fixture.detectChanges();
    expect(host().querySelector('#openCourseImport')).not.toBeNull();

    component.setCreationMode('CLONE');
    fixture.detectChanges();
    expect(host().querySelector('#openCourseImport')).toBeNull();
  });
});

describe('CourseCohortFormModalComponent: course import switched off', () => {
  it('offers no import entry', async () => {
    await TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AuthService, useValue: { currentUser: signal(null) } },
        { provide: COURSE_JSON_IMPORT_ENABLED, useValue: false },
      ],
      imports: [CourseCohortFormModalComponent],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseCohortFormModalComponent);
    fixture.componentRef.setInput('courseBases', MOCK_COURSE_BASES);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('#openCourseImport')).toBeNull();
  });
});
