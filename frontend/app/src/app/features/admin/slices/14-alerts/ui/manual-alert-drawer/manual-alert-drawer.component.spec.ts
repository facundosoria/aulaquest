import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseStudent, ManualAlertRequest } from '../../data-access/alerts.models';
import { ManualAlertDrawerComponent } from './manual-alert-drawer.component';

describe('ManualAlertDrawerComponent', () => {
  let component: ManualAlertDrawerComponent;
  let fixture: ComponentFixture<ManualAlertDrawerComponent>;
  let sent: ManualAlertRequest[];

  const STUDENTS: CourseStudent[] = [
    { id: 'stu-1', name: 'Ana Paz' },
    { id: 'stu-2', name: 'Bruno Díaz' },
  ];
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ManualAlertDrawerComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ManualAlertDrawerComponent);
    component = fixture.componentInstance;
    sent = [];
    component.submitted.subscribe(request => sent.push(request));
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  function footerButton(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll<HTMLButtonElement>('[footer] button')).find(
      button => button.textContent?.trim() === label,
    );
  }

  function fillValidAlert(): void {
    component.title.set('  Recuperatorio  ');
    component.message.set('  Es el lunes a las 18.  ');
    component.setCourse('c-1');
  }

  it('open_showsTheDrawerWithTheTitleHintThatStudentsOnlyGetTheMessage', () => {
    // GIVEN / WHEN: opened in beforeEach

    // THEN
    expect(root().querySelector('generic-drawer')).not.toBeNull();
    expect(root().textContent).toContain('Nueva alerta');
    expect(root().textContent).toContain('Los alumnos no lo ven: reciben solo el mensaje.');
  });

  it('closed_rendersNothing', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();

    // THEN
    expect(root().querySelector('generic-drawer')).toBeNull();
  });

  it('submit_emptyForm_showsEveryErrorAndSendsNothing', () => {
    // GIVEN / WHEN
    footerButton('Enviar alerta')?.click();
    fixture.detectChanges();

    // THEN
    expect(sent).toEqual([]);
    expect(component.titleError()).toBe('Escribí un título.');
    expect(component.messageError()).toBe('Escribí el mensaje para los alumnos.');
    expect(component.courseError()).toBe('Elegí un curso.');
    expect(component.studentsError()).toBe('');
  });

  it('submit_wholeCourse_sendsTheTrimmedAlertWithoutStudentIds', () => {
    // GIVEN
    fillValidAlert();

    // WHEN
    component.submit();

    // THEN
    expect(sent).toEqual([
      {
        courseId: 'c-1',
        title: 'Recuperatorio',
        message: 'Es el lunes a las 18.',
        recipients: 'ALL_COURSE',
      },
    ]);
  });

  it('submit_chosenStudentsWithNoneTicked_asksForOne', () => {
    // GIVEN
    fillValidAlert();
    component.setRecipients('SELECTED');
    fixture.componentRef.setInput('students', STUDENTS);

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    expect(sent).toEqual([]);
    expect(root().querySelector('.students-error')?.textContent?.trim()).toBe(
      'Elegí al menos un alumno.',
    );
  });

  it('submit_chosenStudents_sendsOnlyTheTickedOnesListedByName', () => {
    // GIVEN
    fillValidAlert();
    component.setRecipients('SELECTED');
    fixture.componentRef.setInput('students', STUDENTS);
    fixture.detectChanges();

    // WHEN
    component.toggleStudent('stu-2', true);
    component.toggleStudent('stu-1', true);
    component.toggleStudent('stu-1', false);
    fixture.detectChanges();
    component.submit();

    // THEN: names on screen, ids only in the request
    const labels = Array.from(root().querySelectorAll('generic-checkbox'), box =>
      box.textContent?.trim(),
    );
    expect(labels.join(' ')).toContain('Ana Paz');
    expect(labels.join(' ')).not.toContain('stu-1');
    expect(root().textContent).toContain('Alumnos elegidos: 1');
    expect(sent[0].studentIds).toEqual(['stu-2']);
    expect(sent[0].recipients).toBe('SELECTED');
  });

  it('setCourse_otherCourse_dropsTheChosenStudentsAndAsksForItsStudents', () => {
    // GIVEN
    const courses: string[] = [];
    component.courseChange.subscribe(course => courses.push(course));
    component.setCourse('c-1');
    component.toggleStudent('stu-1', true);

    // WHEN
    component.setCourse('c-2');

    // THEN
    expect(courses).toEqual(['c-1', 'c-2']);
    expect(component.selected().size).toBe(0);
  });

  it('chosenStudents_whileLoadingOrWithoutCourseOrEmpty_explainsWhy', () => {
    // GIVEN
    component.setRecipients('SELECTED');
    fixture.detectChanges();
    expect(root().textContent).toContain('Elegí un curso para ver sus alumnos.');

    // WHEN
    component.setCourse('c-1');
    fixture.componentRef.setInput('loadingStudents', true);
    fixture.detectChanges();

    // THEN
    expect(root().querySelector('[role="status"]')?.textContent?.trim()).toBe(
      'Cargando los alumnos del curso…',
    );
    fixture.componentRef.setInput('loadingStudents', false);
    fixture.detectChanges();
    expect(root().textContent).toContain('Este curso no tiene alumnos inscriptos.');
  });

  it('chosenStudents_whenLoadingFails_showsRetryInsteadOfEmptyState', () => {
    // GIVEN
    const retry = vi.fn();
    component.retryStudents.subscribe(retry);
    component.setCourse('c-1');
    component.setRecipients('SELECTED');
    fixture.componentRef.setInput('studentsLoadFailed', true);
    fixture.detectChanges();

    // WHEN
    const retryButton = Array.from(
      root().querySelectorAll<HTMLButtonElement>('generic-button button'),
    ).find(button => button.textContent?.trim() === 'Reintentar');
    retryButton?.click();

    // THEN
    expect(root().textContent).toContain('No pudimos cargar los alumnos del curso. Reintentá.');
    expect(root().textContent).not.toContain('Este curso no tiene alumnos inscriptos.');
    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('sending_disablesBothButtonsAndIgnoresAnotherSubmit', () => {
    // GIVEN
    fillValidAlert();
    fixture.componentRef.setInput('sending', true);
    fixture.detectChanges();

    // WHEN
    component.submit();

    // THEN
    expect(sent).toEqual([]);
    expect(footerButton('Enviando…')?.disabled).toBe(true);
    expect(footerButton('Cancelar')?.disabled).toBe(true);
  });

  it('error_isShownInsideTheDrawer', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('error', 'No podés enviar alertas a ese curso.');
    fixture.detectChanges();

    // THEN
    expect(root().querySelector('generic-callout')?.textContent).toContain(
      'No podés enviar alertas a ese curso.',
    );
  });

  it('cancel_emitsClosed', () => {
    // GIVEN
    const closed = vi.fn();
    component.closed.subscribe(closed);

    // WHEN
    footerButton('Cancelar')?.click();

    // THEN
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('reopening_startsAnEmptyAlert', () => {
    // GIVEN
    fillValidAlert();
    component.setRecipients('SELECTED');
    component.submit();
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    // THEN
    expect(component.title()).toBe('');
    expect(component.courseId()).toBe('');
    expect(component.recipients()).toBe('ALL_COURSE');
    expect(component.showErrors()).toBe(false);
  });
});
