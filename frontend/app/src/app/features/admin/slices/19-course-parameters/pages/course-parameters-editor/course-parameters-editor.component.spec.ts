import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericLabelInfo } from '@2026-p4-fe/ui';
import { Observable, Subject, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { COURSE_PARAMETERS_API } from '../../data-access/course-parameters.api';
import {
  CourseParameterView,
  CourseParametersApi,
  ParameterValidation,
} from '../../data-access/course-parameters.models';
import {
  CourseParametersService,
  toDefaultView,
} from '../../data-access/course-parameters.service';
import { CourseParametersEditorComponent } from './course-parameters-editor.component';

const PAR_13: CourseParameterView = {
  key: 'PAR-13',
  name: 'Máximo de reintentos',
  description: 'Reintentos permitidos por desafío',
  valueType: 'INTEGER',
  consumers: ['T03'],
  constraints: {},
  globalValue: 3,
  globalVersion: 2,
  mode: 'DEFAULT',
  value: 3,
};

const PAR_12: CourseParameterView = {
  key: 'PAR-12',
  name: 'Vidas iniciales y máximo',
  description: 'Vidas del tanque',
  valueType: 'OBJECT',
  consumers: ['T08'],
  constraints: {},
  globalValue: { initial_lives: 3, max_lives: 3 },
  globalVersion: 4,
  mode: 'OVERRIDDEN',
  value: { initial_lives: 5, max_lives: 6 },
  basedOnGlobalVersion: 4,
};

const OUTDATED: CourseParameterView = {
  ...PAR_13,
  key: 'PAR-08',
  name: 'XP por defecto',
  globalVersion: 5,
  mode: 'OVERRIDDEN',
  value: 9,
  basedOnGlobalVersion: 2,
};

/**
 * Built from the real wire shape: `status` is the registry state of the row (CONFIRMED), the
 * lifecycle travels in `lifecycle_status`.
 */
const INACTIVE_PARAM: CourseParameterView = toDefaultView({
  key: 'PAR-99',
  name: 'Parámetro Inactivo Deprecado',
  value: 0,
  version: 2,
  status: 'CONFIRMED',
  lifecycle_status: 'DEPRECATED',
});

const CONFIRMED_ACTIVE_PARAM: CourseParameterView = toDefaultView({
  key: 'PAR-77',
  name: 'Parámetro Activo Confirmado',
  value: 1,
  version: 2,
  status: 'CONFIRMED',
  lifecycle_status: 'ACTIVE',
});

const VALID: ParameterValidation = { valid: true, errors: [], globalVersion: 2 };

/** Port of the course, in memory: it keeps what the editor asks it to save. */
class FakePort implements CourseParametersApi {
  writable: boolean | undefined = true;
  loaded: Observable<CourseParameterView[]> = of([PAR_13, PAR_12]);
  updateResult: (value: unknown) => Observable<CourseParameterView> = value =>
    of({ ...PAR_13, mode: 'OVERRIDDEN', value, basedOnGlobalVersion: 2 });
  restoreResult: Observable<CourseParameterView> = of({ ...PAR_12, mode: 'DEFAULT' });
  readonly updates: { courseId: string; key: string; value: unknown }[] = [];
  readonly restores: string[] = [];
  readonly requested: string[] = [];

  getCourseParameters(courseId: string): Observable<CourseParameterView[]> {
    this.requested.push(courseId);
    return this.loaded;
  }

  updateCourseParameter(
    courseId: string,
    key: string,
    value: unknown,
  ): Observable<CourseParameterView> {
    this.updates.push({ courseId, key, value });
    return this.updateResult(value);
  }

  restoreDefault(_courseId: string, key: string): Observable<CourseParameterView> {
    this.restores.push(key);
    return this.restoreResult;
  }
}

/** Backoffice validation, in memory. */
class FakeValidation {
  answer: Observable<ParameterValidation> = of(VALID);
  readonly validated: { key: string; value: unknown }[] = [];

  validate(key: string, value: unknown): Observable<ParameterValidation> {
    this.validated.push({ key, value });
    return this.answer;
  }
}

describe('CourseParametersEditorComponent', () => {
  let fixture: ComponentFixture<CourseParametersEditorComponent>;
  let host: HTMLElement;
  let port: FakePort;
  let validation: FakeValidation;

  async function render(): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CourseParametersEditorComponent],
      providers: [
        provideSpanishI18n(),
        { provide: COURSE_PARAMETERS_API, useValue: port },
        { provide: CourseParametersService, useValue: validation },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseParametersEditorComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    await settle();
    host = fixture.nativeElement as HTMLElement;
  }

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      (candidate.getAttribute('aria-label') ?? candidate.textContent ?? '').includes(label),
    );
    if (!found) throw new Error(`Button "${label}" not rendered`);
    return found;
  }

  async function click(label: string): Promise<void> {
    button(label).click();
    await settle();
  }

  function typeInto(field: HTMLInputElement | HTMLTextAreaElement, text: string): void {
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function numberField(): HTMLInputElement {
    const field = host.querySelector<HTMLInputElement>('input[aria-label="Nuevo valor numérico"]');
    if (!field) throw new Error('Numeric input not rendered');
    return field;
  }

  function jsonField(): HTMLTextAreaElement {
    const field = host.querySelector<HTMLTextAreaElement>('textarea');
    if (!field) throw new Error('JSON textarea not rendered');
    return field;
  }

  function text(): string {
    return host.textContent ?? '';
  }

  beforeEach(() => {
    port = new FakePort();
    validation = new FakeValidation();
  });

  describe('listing', () => {
    it('asks the port for the parameters of the course and lists them with their value', async () => {
      await render();

      expect(port.requested).toEqual(['course-1']);
      expect(text()).toContain('Máximo de reintentos');
      expect(text()).toContain('PAR-13');
      expect(text()).toContain('Vidas iniciales y máximo');
    });

    it('shows a parameter of a micro by its name, with its technical key behind an info button', async () => {
      port.loaded = of([
        { ...PAR_13, key: 't08.coin_grants.max_amount', name: 'Tope de monedas por ajuste' },
      ]);
      await render();

      expect(text()).toContain('Tope de monedas por ajuste');
      expect(text()).not.toContain('t08.coin_grants.max_amount');
      expect(host.querySelector('.item-key')).toBeNull();
      const info = fixture.debugElement.query(By.directive(GenericLabelInfo))?.componentInstance as
        GenericLabelInfo | undefined;
      expect(info?.text()).toBe('t08.coin_grants.max_amount');
      expect(host.querySelector('generic-label-info button')?.getAttribute('aria-label')).toBe(
        'Clave técnica de Tope de monedas por ajuste',
      );
      // Nothing focusable inside the heading: the button sits beside it.
      expect(host.querySelector('.item-title [tabindex], .item-title button')).toBeNull();
    });

    it('tells a value inherited from the system from a customized one', async () => {
      port.loaded = of([PAR_13, PAR_12, OUTDATED]);
      await render();

      expect(text()).toContain('Heredado del Sistema');
      expect(text()).toContain('Personalizado');
      expect(text()).toContain('Basado en la v2');
      expect(text()).toContain('Valor del sistema (v4)');
    });

    it('shows no system value for a parameter that is only inherited', async () => {
      port.loaded = of([PAR_13]);
      await render();

      expect(text()).not.toContain('Valor del sistema (v');
    });

    it('shows an empty state when the course has no parameters', async () => {
      port.loaded = of([]);
      await render();

      expect(text()).toContain('Sin parámetros');
    });

    it('shows a retry when the parameters cannot be loaded, and loads them again', async () => {
      port.loaded = throwError(() => new Error('down'));
      await render();
      expect(text()).toContain('No se pudieron cargar los parámetros');

      port.loaded = of([PAR_13]);
      await click('Reintentar');

      expect(port.requested).toEqual(['course-1', 'course-1']);
      expect(text()).toContain('Máximo de reintentos');
    });

    it('lists the parameters in a labelled list', async () => {
      await render();

      const list = host.querySelector('ul[aria-label="Parámetros del curso"]');
      expect(list?.querySelectorAll(':scope > li').length).toBe(2);
    });

    it('filters parameters by default to active only, hiding inactive/deprecated parameters', async () => {
      port.loaded = of([PAR_13, PAR_12, CONFIRMED_ACTIVE_PARAM, INACTIVE_PARAM]);
      await render();

      expect(text()).toContain('PAR-13');
      expect(text()).toContain('PAR-12');
      expect(text()).toContain('PAR-77');
      expect(text()).not.toContain('PAR-99');
    });

    it('shows inactive parameters when selecting the Inactive status filter', async () => {
      port.loaded = of([PAR_13, PAR_12, CONFIRMED_ACTIVE_PARAM, INACTIVE_PARAM]);
      await render();

      const segmentedButtons = host.querySelectorAll<HTMLButtonElement>('.filter-box button');
      const inactiveBtn = Array.from(segmentedButtons).find(b =>
        b.textContent?.includes('Inactivos'),
      );
      expect(inactiveBtn).toBeDefined();
      inactiveBtn?.click();
      await settle();

      expect(text()).toContain('PAR-99');
      expect(text()).toContain('Inactivo');
      expect(text()).not.toContain('PAR-13');
      expect(text()).not.toContain('PAR-12');
      expect(text()).not.toContain('PAR-77');
    });

    it('shows all parameters when selecting the All status filter', async () => {
      port.loaded = of([PAR_13, PAR_12, CONFIRMED_ACTIVE_PARAM, INACTIVE_PARAM]);
      await render();

      const segmentedButtons = host.querySelectorAll<HTMLButtonElement>('.filter-box button');
      const allBtn = Array.from(segmentedButtons).find(b => b.textContent?.includes('Todos'));
      expect(allBtn).toBeDefined();
      allBtn?.click();
      await settle();

      expect(text()).toContain('PAR-13');
      expect(text()).toContain('PAR-12');
      expect(text()).toContain('PAR-77');
      expect(text()).toContain('PAR-99');
    });

    it('filters parameters by search query input', async () => {
      port.loaded = of([PAR_13, PAR_12]);
      await render();

      const searchInput = host.querySelector<HTMLInputElement>('.search-box input');
      expect(searchInput).not.toBeNull();
      if (searchInput) {
        typeInto(searchInput, 'vidas');
      }
      await settle();

      expect(text()).toContain('PAR-12');
      expect(text()).not.toContain('PAR-13');
    });
  });

  describe('when the port cannot save', () => {
    it('shows the values read-only with a notice and no edit button', async () => {
      port.writable = false;
      await render();

      expect(text()).toContain('Solo lectura');
      expect(host.querySelector('button[aria-label^="Modificar"]')).toBeNull();
    });

    it('is read-only when the embedding page asks for it, even with a writable port', async () => {
      await render();
      fixture.componentRef.setInput('readOnly', true);
      await settle();

      expect(text()).toContain('Solo lectura');
      expect(host.querySelector('button[aria-label^="Modificar"]')).toBeNull();
    });

    it('offers the edit button when the port can save', async () => {
      await render();

      expect(
        host.querySelector('button[aria-label="Modificar Máximo de reintentos"]'),
      ).not.toBeNull();
      expect(text()).not.toContain('Solo lectura');
    });
  });

  describe('visual mode', () => {
    it('opens the controls of the global form preloaded with the value of the course', async () => {
      await render();
      await click('Modificar Máximo de reintentos');

      expect(numberField().value).toBe('3');
    });

    it('validates in Backoffice, then saves the override and shows the new value', async () => {
      await render();
      await click('Modificar Máximo de reintentos');

      typeInto(numberField(), '5');
      await click('Guardar cambio');

      expect(validation.validated).toEqual([{ key: 'PAR-13', value: 5 }]);
      expect(port.updates).toEqual([{ courseId: 'course-1', key: 'PAR-13', value: 5 }]);
      expect(host.querySelector('input[aria-label="Nuevo valor numérico"]')).toBeNull();
      expect(text()).toContain('Personalizado');
    });

    it('announces the saved parameter to screen readers', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');

      const status = host.querySelector('[role="status"]');
      expect(status?.textContent).toContain('Se guardó el valor de Máximo de reintentos.');
    });

    it('does not call Backoffice while the value has problems', async () => {
      await render();
      await click('Modificar Máximo de reintentos');

      typeInto(numberField(), '');
      await click('Guardar cambio');

      expect(validation.validated).toEqual([]);
      expect(port.updates).toEqual([]);
      expect(text()).toContain('El valor es obligatorio.');
    });

    it('keeps the form open and lists what Backoffice rejects in the user words, without saving', async () => {
      validation.answer = of({
        valid: false,
        errors: [
          {
            field: 'value',
            code: 'OUT_OF_RANGE',
            params: { min: 1, max: 10 },
            message: 'Value for PAR-13 must be between 1 and 10',
          },
        ],
        globalVersion: 2,
      });
      await render();
      await click('Modificar Máximo de reintentos');

      typeInto(numberField(), '50');
      await click('Guardar cambio');

      expect(text()).toContain('El valor no es válido');
      expect(text()).toContain('El valor tiene que estar entre 1 y 10.');
      expect(text()).not.toContain('must be between');
      expect(port.updates).toEqual([]);
      expect(numberField().value).toBe('50');
    });

    it('words a rule the front has no text for as an invalid value, never the server text', async () => {
      validation.answer = of({
        valid: false,
        errors: [{ field: 'value', code: 'SOME_NEW_RULE', message: 'XP values must increase' }],
        globalVersion: 2,
      });
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Guardar cambio');

      expect(text()).toContain('Hay datos que no son válidos. Revisalos e intentá de nuevo.');
      expect(text()).not.toContain('XP values must increase');
    });

    it('explains a rejection that comes with no detail', async () => {
      validation.answer = of({ valid: false, errors: [], globalVersion: 2 });
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Guardar cambio');

      expect(text()).toContain('El sistema rechazó el valor.');
    });

    it('does not save when Backoffice cannot validate, and says so', async () => {
      validation.answer = throwError(() => new Error('down'));
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Guardar cambio');

      expect(text()).toContain('No se pudo validar el valor.');
      expect(port.updates).toEqual([]);
      expect(button('Guardar cambio').disabled).toBe(false);
    });

    it('keeps the form open when the port fails to save', async () => {
      port.updateResult = (): Observable<CourseParameterView> =>
        throwError(() => new Error('down'));
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Guardar cambio');

      expect(text()).toContain('No se pudo guardar el cambio');
      expect(numberField()).toBeTruthy();
    });

    it('says why the save failed and what to do, never the server text (ERR-104)', async () => {
      port.updateResult = (): Observable<CourseParameterView> =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: { code: 'FORBIDDEN', params: {}, message: 'Access Denied' },
            }),
        );
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Guardar cambio');

      expect(text()).toContain('No se pudo guardar el cambio');
      expect(text()).toContain('Tu usuario no tiene permisos para realizar esta acción.');
      expect(text()).not.toContain('Access Denied');
    });

    it('closes the form on cancel without calling anyone', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Cancelar');

      expect(host.querySelector('form')).toBeNull();
      expect(validation.validated).toEqual([]);
      expect(port.updates).toEqual([]);
    });

    it('edits one parameter at a time', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('Modificar Vidas iniciales y máximo');

      expect(host.querySelectorAll('form').length).toBe(1);
      expect(host.querySelector('#field-initial_lives')).not.toBeNull();
    });
  });

  describe('JSON mode', () => {
    it('shows the value as indented JSON', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      expect(jsonField().value).toBe('{\n  "initial_lives": 5,\n  "max_lives": 6\n}');
    });

    it('saves the typed JSON keeping the snake_case keys', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      typeInto(jsonField(), '{"initial_lives": 4, "max_lives": 8}');
      await click('Guardar cambio');

      expect(validation.validated).toEqual([
        { key: 'PAR-12', value: { initial_lives: 4, max_lives: 8 } },
      ]);
      expect(port.updates[0].value).toEqual({ initial_lives: 4, max_lives: 8 });
    });

    it('reports invalid JSON on save and does not call Backoffice', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      typeInto(jsonField(), '{"initial_lives": ');
      await click('Guardar cambio');

      expect(text()).toContain('El JSON no es válido');
      expect(validation.validated).toEqual([]);
    });

    it('rejects a value of another type than the current one', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      typeInto(jsonField(), '7');
      await click('Guardar cambio');

      expect(text()).toContain('El tipo del valor no coincide con el del valor vigente.');
      expect(validation.validated).toEqual([]);
    });

    it('does not save a field left as null, which would be stored without a value', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      typeInto(jsonField(), '{"initial_lives": null, "max_lives": 8}');
      await click('Guardar cambio');

      expect(text()).toContain('en lugar de null: initial_lives');
      expect(validation.validated).toEqual([]);
    });

    it('keeps the fields of a parameter whose fields are fixed', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');

      typeInto(jsonField(), '{"initial_lives": 4}');
      await click('Guardar cambio');

      expect(text()).toContain('mantiene exactamente estos campos: initial_lives, max_lives');
      expect(validation.validated).toEqual([]);
    });

    it('carries what was edited visually into the JSON', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '9');
      await click('JSON');

      expect(jsonField().value).toBe('9');
    });

    it('carries the JSON back to the visual controls', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('JSON');
      typeInto(jsonField(), '8');
      await click('Visual');

      expect(numberField().value).toBe('8');
    });

    it('stays in JSON when it cannot be read, so the typed text is not lost', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('JSON');
      typeInto(jsonField(), '{oops');
      await click('Visual');

      expect(jsonField().value).toBe('{oops');
      expect(text()).toContain('El JSON no es válido');
      expect(host.querySelector('input[aria-label="Nuevo valor numérico"]')).toBeNull();
    });

    it('edits as JSON a value the visual controls cannot draw', async () => {
      port.loaded = of([
        { ...PAR_13, key: 'PAR-99', name: 'Lista', globalValue: [1], value: [1, 2] },
      ]);
      await render();
      await click('Modificar Lista');

      expect(jsonField().value).toBe('[\n  1,\n  2\n]');
      expect(button('Visual').disabled).toBe(true);
    });
  });

  describe('restoring the system value', () => {
    it('offers it only for a customized parameter', async () => {
      await render();

      expect(
        host.querySelector(
          'button[aria-label="Restaurar el valor del sistema de Vidas iniciales y máximo"]',
        ),
      ).not.toBeNull();
      expect(
        host.querySelector(
          'button[aria-label="Restaurar el valor del sistema de Máximo de reintentos"]',
        ),
      ).toBeNull();
    });

    it('asks the port to drop the override and shows the inherited value', async () => {
      await render();
      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      expect(port.restores).toEqual(['PAR-12']);
      expect(host.querySelectorAll('button[aria-label^="Restaurar"]').length).toBe(0);
      expect(host.querySelector('[role="status"]')?.textContent).toContain(
        'Vidas iniciales y máximo volvió al valor del sistema.',
      );
    });

    it('says so when the port fails to restore, and keeps the override', async () => {
      port.restoreResult = throwError(() => new Error('down'));
      await render();
      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      expect(text()).toContain('No se pudo restaurar el valor del sistema.');
      expect(host.querySelectorAll('button[aria-label^="Restaurar"]').length).toBe(1);
    });

    it('says why the restore failed and what to do (ERR-105)', async () => {
      port.restoreResult = throwError(
        () =>
          new HttpErrorResponse({
            status: 503,
            error: { code: 'SERVICE_UNAVAILABLE', params: {} },
          }),
      );
      await render();
      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      expect(text()).toContain('No se pudo restaurar el valor');
      expect(text()).toContain(
        'El servidor no responde en este momento. Intentá de nuevo en unos minutos.',
      );
    });
  });

  describe('review fixes', () => {
    function pressed(label: string): string | null {
      return button(label).getAttribute('aria-pressed');
    }

    it('keeps the switch on JSON when the typed JSON cannot be read', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('JSON');
      typeInto(jsonField(), '{oops');
      await click('Visual');

      expect(pressed('JSON')).toBe('true');
      expect(pressed('Visual')).toBe('false');
    });

    it('does not let the mode change while the value is being validated', async () => {
      const answer = new Subject<ParameterValidation>();
      validation.answer = answer;
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');

      expect(button('JSON').disabled).toBe(true);
      expect(button('Visual').disabled).toBe(true);
      answer.next({ valid: false, errors: [], globalVersion: 2 });
      await settle();
      expect(numberField().value).toBe('5');
    });

    it('saves in the course of the click even if the course changes while validating', async () => {
      const answer = new Subject<ParameterValidation>();
      validation.answer = answer;
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');

      fixture.componentRef.setInput('courseId', 'course-2');
      await settle();
      answer.next(VALID);
      await settle();

      expect(port.updates).toEqual([{ courseId: 'course-1', key: 'PAR-13', value: 5 }]);
    });

    it('closes the open form when another course is shown', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      await click('JSON');
      typeInto(jsonField(), '7');

      fixture.componentRef.setInput('courseId', 'course-2');
      await settle();

      expect(host.querySelector('textarea')).toBeNull();
    });

    it('edits as JSON an object that is not only numbers', async () => {
      port.loaded = of([
        {
          ...PAR_12,
          key: 'PAR-98',
          name: 'Mixto',
          globalValue: { initial_lives: 3, mode: 'easy' },
          value: { initial_lives: 3, mode: 'hard' },
        },
      ]);
      await render();
      await click('Modificar Mixto');

      expect(jsonField()).toBeTruthy();
      expect(button('Visual').disabled).toBe(true);
    });

    it('stays visual while a field is blank, instead of dropping it from the JSON', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      const field = host.querySelector<HTMLInputElement>('input[type="number"]');
      if (!field) throw new Error('Object field not rendered');
      typeInto(field, '');
      await click('JSON');

      expect(host.querySelector('textarea')).toBeNull();
      expect(pressed('Visual')).toBe('true');
      expect(text()).toContain('Completá todos los campos con un número.');
    });
  });

  describe('review of the course editor', () => {
    it('starts from the value in force when the same parameter is edited again after a cancel', async () => {
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '99');
      await click('Cancelar');
      await click('Modificar Máximo de reintentos');

      expect(numberField().value).toBe('3');
    });

    it('drops the options added before a cancel when the parameter is edited again', async () => {
      port.loaded = of([
        {
          ...PAR_12,
          key: 'PAR-01',
          name: 'XP por dificultad',
          globalValue: { easy: 100, medium: 250 },
          value: { easy: 100, medium: 250 },
        },
      ]);
      await render();
      await click('Modificar XP por dificultad');
      await click('Agregar opción');
      expect(host.querySelectorAll('.extra-row').length).toBe(1);
      await click('Cancelar');
      await click('Modificar XP por dificultad');

      expect(host.querySelectorAll('.extra-row').length).toBe(0);
    });

    it('restores in the course of the click and ignores the answer if the course changed', async () => {
      const answer = new Subject<CourseParameterView>();
      port.restoreResult = answer;
      await render();
      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      fixture.componentRef.setInput('courseId', 'course-2');
      await settle();
      answer.next({ ...PAR_12, mode: 'DEFAULT' });
      await settle();

      expect(text()).not.toContain('volvió al valor del sistema');
      expect(host.querySelectorAll('button[aria-label^="Restaurar"]').length).toBe(1);
    });

    it('frees the buttons of another course while a request of the previous one is pending', async () => {
      const answer = new Subject<ParameterValidation>();
      validation.answer = answer;
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');

      fixture.componentRef.setInput('courseId', 'course-2');
      await settle();

      expect(button('Modificar Máximo de reintentos').disabled).toBe(false);
    });

    it('does not show the save error of one course in the next one', async () => {
      const answer = new Subject<ParameterValidation>();
      validation.answer = answer;
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');
      fixture.componentRef.setInput('courseId', 'course-2');
      await settle();

      answer.error(new Error('down'));
      await settle();

      expect(text()).not.toContain('No se pudo validar el valor');
    });

    it('keeps the errors of the open form when another parameter is restored', async () => {
      validation.answer = of({
        valid: false,
        errors: [{ field: 'value', code: 'OUT_OF_RANGE', params: { max: 3 }, message: 'x' }],
        globalVersion: 2,
      });
      await render();
      await click('Modificar Máximo de reintentos');
      typeInto(numberField(), '5');
      await click('Guardar cambio');
      expect(text()).toContain('El valor no puede superar 3.');

      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      expect(text()).toContain('El valor no puede superar 3.');
    });

    it('stays in JSON with an error when the JSON cannot be drawn visually', async () => {
      await render();
      await click('Modificar Vidas iniciales y máximo');
      await click('JSON');
      typeInto(jsonField(), '{"initial_lives":"tres","max_lives":3}');
      await click('Visual');

      expect(button('JSON').getAttribute('aria-pressed')).toBe('true');
      expect(text()).toContain('los controles visuales no pueden mostrar');
    });

    it('titles a failed restore as a restore, not as a save', async () => {
      port.restoreResult = throwError(() => new Error('down'));
      await render();
      await click('Restaurar el valor del sistema de Vidas iniciales y máximo');

      expect(text()).toContain('No se pudo restaurar el valor');
      expect(text()).not.toContain('No se pudo guardar el cambio');
    });
  });
});
