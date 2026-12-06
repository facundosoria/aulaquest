import { describe, it, expect, beforeEach } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CourseBaseResponse,
  CreateCourseBaseRequest,
  UpdateCourseBaseRequest,
} from '../../data-access/course-base.models';
import { CourseBaseFormModalComponent } from './course-base-form-modal.component';

describe('CourseBaseFormModalComponent', () => {
  let component: CourseBaseFormModalComponent;
  let fixture: ComponentFixture<CourseBaseFormModalComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CourseBaseFormModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseBaseFormModalComponent);
    fixture.componentRef.setInput('institutionId', 'institution-1');
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('does not submit an empty name', () => {
    let emitted = false;
    component.submitted.subscribe(() => (emitted = true));

    component.submit(new Event('submit') as SubmitEvent);

    expect(emitted).toBe(false);
    expect(component.nameError()).toBe('El nombre es obligatorio.');
  });

  it('accepts descriptions of exactly 150 and 1500 characters', () => {
    let emitted = false;
    component.submitted.subscribe(() => (emitted = true));
    component.name.set('Programación IV');
    component.shortDescription.set('a'.repeat(150));
    component.longDescription.set('a'.repeat(1500));

    component.submit(new Event('submit') as SubmitEvent);

    expect(emitted).toBe(true);
  });

  it('emits a trimmed payload with its internal institution id', () => {
    let payload: CreateCourseBaseRequest | undefined;
    component.submitted.subscribe(value => (payload = value));
    component.name.set('  Programación IV  ');
    component.shortDescription.set('  Resumen anual  ');
    component.longDescription.set('  Curso anual completo  ');

    component.submit(new Event('submit') as SubmitEvent);

    expect(payload).toEqual({
      institutionId: 'institution-1',
      name: 'Programación IV',
      shortDescription: 'Resumen anual',
      longDescription: 'Curso anual completo',
    });
  });

  it('names the subject in its title and button while creating', () => {
    const drawer = document.body.textContent ?? '';

    expect(drawer).toContain('Crear materia');
    expect(drawer).not.toContain('Crear curso');
  });

  it('rejects a short name longer than 10 characters', () => {
    let emitted = false;
    component.submitted.subscribe(() => (emitted = true));
    component.name.set('Programación IV');
    component.shortName.set('a'.repeat(11));

    component.submit(new Event('submit') as SubmitEvent);

    expect(emitted).toBe(false);
    expect(component.shortNameError()).toBe('El nombre corto puede tener hasta 10 caracteres.');
  });

  describe('editing a subject', () => {
    const subject: CourseBaseResponse = {
      id: 'piv',
      institutionId: 'institution-1',
      shortName: 'PIV',
      name: 'Programación IV',
      shortDescription: 'Desarrollo web',
      longDescription: 'Angular y Spring',
      createdAt: '2026-03-01T00:00:00Z',
      active: true,
    };

    beforeEach(() => {
      fixture.componentRef.setInput('courseBase', subject);
      fixture.detectChanges();
    });

    it('starts from the subject and says it is an edition', () => {
      expect(component.editing()).toBe(true);
      expect(component.shortName()).toBe('PIV');
      expect(component.name()).toBe('Programación IV');
      expect(component.shortDescription()).toBe('Desarrollo web');
      expect(component.longDescription()).toBe('Angular y Spring');
      const drawer = document.body.textContent ?? '';
      expect(drawer).toContain('Editar materia');
      expect(drawer).toContain('Los cambios se ven en todos los cursos de «Programación IV».');
      expect(drawer).toContain('Guardar cambios');
    });

    it('emits every field trimmed, without the institution, and never creates', () => {
      let created = false;
      let payload: UpdateCourseBaseRequest | undefined;
      component.submitted.subscribe(() => (created = true));
      component.updated.subscribe(value => (payload = value));
      component.name.set('  Programación 4  ');

      component.submit(new Event('submit') as SubmitEvent);

      expect(created).toBe(false);
      expect(payload).toEqual({
        shortName: 'PIV',
        name: 'Programación 4',
        shortDescription: 'Desarrollo web',
        longDescription: 'Angular y Spring',
      });
    });

    it('sends an emptied optional text as empty, so the backend clears it', () => {
      let payload: UpdateCourseBaseRequest | undefined;
      component.updated.subscribe(value => (payload = value));
      component.shortName.set('   ');
      component.shortDescription.set('');

      component.submit(new Event('submit') as SubmitEvent);

      expect(payload?.shortName).toBe('');
      expect(payload?.shortDescription).toBe('');
    });

    it('still requires the name', () => {
      let emitted = false;
      component.updated.subscribe(() => (emitted = true));
      component.name.set('  ');

      component.submit(new Event('submit') as SubmitEvent);

      expect(emitted).toBe(false);
      expect(component.nameError()).toBe('El nombre es obligatorio.');
    });

    it('shows the saving label and the edition error title', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.componentRef.setInput('requestError', 'Ya existe una materia activa con ese nombre.');
      fixture.detectChanges();

      const drawer = document.body.textContent ?? '';
      expect(drawer).toContain('Guardando...');
      expect(drawer).toContain('No se pudo guardar la materia');
      expect(drawer).toContain('Ya existe una materia activa con ese nombre.');
    });
  });

  it('shows error when required name is empty on submit', () => {
    component.name.set('');
    component.submit(new Event('submit') as SubmitEvent);
    expect(component.nameError()).toBe('El nombre es obligatorio.');
  });

  it('shows error when name exceeds max length or shortName exceeds max length', () => {
    component.name.set('a'.repeat(46));
    component.submit(new Event('submit') as SubmitEvent);
    expect(component.nameError()).toBeTruthy();

    component.name.set('Programación IV');
    component.shortName.set('a'.repeat(11));
    component.submit(new Event('submit') as SubmitEvent);
    expect(component.shortNameError()).toBeTruthy();
  });
});
