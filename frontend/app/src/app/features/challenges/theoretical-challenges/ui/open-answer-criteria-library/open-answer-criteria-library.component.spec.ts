import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  SavedCriterion,
  SavedRubric,
  SavedRubricRequest,
} from '../../data-access/saved-library.models';
import { SavedLibraryService } from '../../data-access/saved-library.service';
import { OpenAnswerGradingCriterion } from '../../data-access/theory-bank.models';
import { SavedLibraryPickerComponent } from '../saved-library-picker/saved-library-picker.component';
import { OpenAnswerCriteriaLibraryComponent } from './open-answer-criteria-library.component';

const RUBRIC: SavedRubric = {
  id: 'r-1',
  version: 3,
  name: 'Pilas',
  description: 'Para preguntas de pilas',
  generalInstructions: 'No penalizar la ortografía',
  criteria: [
    {
      savedCriterionId: 'sc-1',
      savedCriterionVersion: 2,
      key: 'concepto',
      name: 'Concepto',
      description: 'Explica qué es',
      weight: 60,
    },
    {
      savedCriterionId: 'sc-2',
      savedCriterionVersion: 1,
      key: 'ejemplo',
      name: 'Ejemplo',
      description: 'Da uno propio',
      weight: 40,
    },
  ],
  updatedAt: '2026-11-01T10:00:00Z',
};

const SAVED: SavedCriterion = {
  id: 'sc-9',
  version: 1,
  key: 'claridad',
  name: 'Claridad',
  description: 'Se entiende',
  updatedAt: '2026-11-01T10:00:00Z',
};

const row = (key: string, weight: number): OpenAnswerGradingCriterion => ({
  key,
  name: key,
  description: `About ${key}`,
  weight,
});

const failure = (status: number, errors: unknown[]): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: { status, errors } });

describe('OpenAnswerCriteriaLibraryComponent (D24 T-R4)', () => {
  let library: Record<string, ReturnType<typeof vi.fn>>;
  let toastSuccess: ReturnType<typeof vi.fn>;
  let course: BehaviorSubject<ReturnType<typeof convertToParamMap>>;

  beforeEach(() => {
    course = new BehaviorSubject(convertToParamMap({ cohortId: 'course-1' }));
    library = {
      searchCriteria: vi.fn().mockReturnValue(of({ content: [], totalElements: 0 })),
      searchRubrics: vi.fn().mockReturnValue(of({ content: [], totalElements: 0 })),
      getCriterion: vi.fn(),
      createCriterion: vi.fn(),
      updateCriterion: vi.fn(),
      getRubric: vi.fn().mockReturnValue(of(RUBRIC)),
      createRubric: vi.fn(),
      updateRubric: vi.fn(),
    };
    toastSuccess = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: SavedLibraryService, useValue: library },
        { provide: ToastService, useValue: { success: toastSuccess, error: vi.fn() } },
        { provide: ActivatedRoute, useValue: { pathFromRoot: [{ paramMap: course }] } },
      ],
    });
  });

  const render = (
    criteria: OpenAnswerGradingCriterion[] = [],
    extra: { generalInstructions?: string; savedRubricRef?: { id: string; version: number } } = {},
  ): ComponentFixture<OpenAnswerCriteriaLibraryComponent> => {
    const fixture = TestBed.createComponent(OpenAnswerCriteriaLibraryComponent);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('generalInstructions', extra.generalInstructions ?? '');
    fixture.componentRef.setInput('rubricRef', { id: 'general', version: 1 });
    fixture.componentRef.setInput('savedRubricRef', extra.savedRubricRef ?? null);
    fixture.detectChanges();
    return fixture;
  };

  const host = (fixture: ComponentFixture<OpenAnswerCriteriaLibraryComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  const click = (
    fixture: ComponentFixture<OpenAnswerCriteriaLibraryComponent>,
    selector: string,
  ): void => {
    const target = host(fixture).querySelector<HTMLElement>(selector);
    expect(target, selector).not.toBeNull();
    target?.click();
    fixture.detectChanges();
  };

  const picker = (
    fixture: ComponentFixture<OpenAnswerCriteriaLibraryComponent>,
  ): SavedLibraryPickerComponent =>
    fixture.debugElement.query(By.directive(SavedLibraryPickerComponent))
      .componentInstance as SavedLibraryPickerComponent;

  /** Opens the save dialog, names the rubric and presses the button of the given class. */
  const saveRubric = (
    fixture: ComponentFixture<OpenAnswerCriteriaLibraryComponent>,
    button: '.save-new' | '.update-rubric',
    name = 'Pilas',
  ): void => {
    click(fixture, '.save-rubric');
    const input = host(fixture).querySelector<HTMLInputElement>('.rubric-name input');
    if (input) {
      input.value = name;
      input.dispatchEvent(new Event('input'));
    }
    fixture.detectChanges();
    click(fixture, `${button} button`);
  };

  it('offers the library only inside a course', () => {
    const inside = render();
    expect(inside.componentInstance.available()).toBe(true);
    expect(host(inside).querySelector('.add-saved-criterion')).not.toBeNull();

    course.next(convertToParamMap({}));
    const outside = render();

    expect(outside.componentInstance.available()).toBe(false);
    expect(host(outside).querySelector('.add-saved-criterion')).toBeNull();
    expect(host(outside).querySelector('.save-criterion')).toBeNull();
  });

  it('keeps "Agregar un criterio guardado" with the empty question and "Guardar como rúbrica" with the criteria, in the criteria header', () => {
    const empty = render();
    expect(host(empty).querySelector('.add-saved-criterion')).not.toBeNull();
    expect(host(empty).querySelector('.save-rubric')).toBeNull();

    const filled = render([row('a', 100)]);
    expect(host(filled).querySelector('.criteria-header .add-saved-criterion')).not.toBeNull();
    expect(host(filled).querySelector('.criteria-header .save-rubric')).not.toBeNull();
  });

  it('keeps "Agregar un criterio guardado" after "Agregar criterios" adds the first row', () => {
    const fixture = render();

    click(fixture, '.add-criterion');

    expect(fixture.componentInstance.criteria()).toHaveLength(1);
    expect(host(fixture).querySelector('.criteria-header .add-saved-criterion')).not.toBeNull();
    expect(host(fixture).querySelector('.criteria-header .save-rubric')).not.toBeNull();
  });

  it('puts "Guardar como rúbrica" at the right end, with "Cargar una rúbrica guardada" and "Agregar un criterio guardado" on its left and no icon', () => {
    const fixture = render([row('a', 100)]);
    const actions = [...host(fixture).querySelectorAll('.library-actions > button')];

    expect(actions.map(button => button.className)).toEqual([
      expect.stringContaining('load-rubric'),
      expect.stringContaining('add-saved-criterion'),
      expect.stringContaining('save-rubric'),
    ]);
    expect(actions.every(button => button.querySelector('generic-icon') === null)).toBe(true);
  });

  it('opens the picker of rubrics from "Cargar una rúbrica guardada", beside the saved criterion', () => {
    const fixture = render();
    const load = host(fixture).querySelector('.criteria-header .load-rubric');

    expect(load?.textContent).toContain('Cargar una rúbrica guardada');
    click(fixture, '.load-rubric');

    expect(picker(fixture).open()).toBe(true);
    expect(picker(fixture).kind()).toBe('rubric');
  });

  it('copies a rubric into an empty question, with its instruction and its origin', () => {
    const fixture = render();
    const component = fixture.componentInstance;

    picker(fixture).pickedRubric.emit(RUBRIC);
    fixture.detectChanges();

    expect(component.criteria().map(each => [each.key, each.weight])).toEqual([
      ['concepto', 60],
      ['ejemplo', 40],
    ]);
    expect(component.generalInstructions()).toBe('No penalizar la ortografía');
    expect(component.savedRubricRef()).toEqual({ id: 'r-1', version: 3 });
    expect(component.rubricRef()).toBeNull();
    expect(toastSuccess).toHaveBeenCalledWith('Se copió la rúbrica «Pilas»');
  });

  it('asks before a rubric replaces the criteria the professor wrote', () => {
    const fixture = render([row('propio', 100)]);

    picker(fixture).pickedRubric.emit(RUBRIC);
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria().map(each => each.key)).toEqual(['propio']);
    const dialog = host(fixture).querySelector('[role="alertdialog"]');
    expect(dialog?.textContent).toContain('La rúbrica «Pilas» reemplaza los 1 criterios');

    const confirm = Array.from(dialog?.querySelectorAll('button') ?? []).find(each =>
      each.textContent?.includes('Reemplazar'),
    );
    confirm?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria().map(each => each.key)).toEqual([
      'concepto',
      'ejemplo',
    ]);
  });

  it('adds a saved criterion as a new row with what is left of the weight', () => {
    const fixture = render([row('concepto', 70)]);

    picker(fixture).pickedCriterion.emit(SAVED);
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria().at(-1)).toEqual({
      key: 'claridad',
      name: 'Claridad',
      description: 'Se entiende',
      weight: 30,
      savedCriterionRef: { id: 'sc-9', version: 1 },
    });
    expect(host(fixture).textContent).toContain('De la biblioteca · v1');
  });

  it('does not add a saved criterion the question already has, in any version', () => {
    const fixture = render([
      { ...row('claridad', 100), savedCriterionRef: { id: 'sc-9', version: 3 } },
    ]);

    picker(fixture).pickedCriterion.emit(SAVED);
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria()).toHaveLength(1);
    expect(picker(fixture).takenIds()).toEqual(['sc-9']);
  });

  it('saves one row as a new criterion of the library, and the row points to it', () => {
    library['createCriterion'].mockReturnValue(of({ ...SAVED, key: 'concepto', name: 'concepto' }));
    const fixture = render([row('concepto', 100)]);

    click(fixture, '.save-criterion');

    expect(library['createCriterion']).toHaveBeenCalledWith('course-1', {
      key: 'concepto',
      name: 'concepto',
      description: 'About concepto',
    });
    expect(fixture.componentInstance.criteria()[0].savedCriterionRef).toEqual({
      id: 'sc-9',
      version: 1,
    });
  });

  it('updates a row that came from the library as a new version of that criterion', () => {
    library['updateCriterion'].mockReturnValue(of({ ...SAVED, id: 'sc-1', version: 3 }));
    const fixture = render([
      { ...row('concepto', 100), savedCriterionRef: { id: 'sc-1', version: 2 } },
    ]);

    click(fixture, '.save-criterion');

    expect(library['updateCriterion']).toHaveBeenCalledWith('course-1', 'sc-1', expect.anything());
    expect(fixture.componentInstance.criteria()[0].savedCriterionRef).toEqual({
      id: 'sc-1',
      version: 3,
    });
  });

  it('tells why saving a row failed, on the screen', () => {
    library['createCriterion'].mockReturnValue(throwError(() => failure(403, [])));
    const fixture = render([row('concepto', 100)]);

    click(fixture, '.save-criterion');

    expect(host(fixture).textContent).toContain(
      'No se pudo guardar el criterio 1: Tenés acceso de solo lectura en este curso',
    );
  });

  it('saves every row as a new rubric, and keeps where each criterion was saved', () => {
    library['createRubric'].mockReturnValue(of(RUBRIC));
    const fixture = render([row('concepto', 60), row('ejemplo', 40)], {
      generalInstructions: 'No penalizar la ortografía',
    });

    saveRubric(fixture, '.save-new');

    expect(library['createRubric']).toHaveBeenCalledWith('course-1', {
      name: 'Pilas',
      generalInstructions: 'No penalizar la ortografía',
      criteria: [
        { key: 'concepto', name: 'concepto', description: 'About concepto', weight: 60 },
        { key: 'ejemplo', name: 'ejemplo', description: 'About ejemplo', weight: 40 },
      ],
    });
    const component = fixture.componentInstance;
    expect(component.savedRubricRef()).toEqual({ id: 'r-1', version: 3 });
    expect(component.criteria().map(each => each.savedCriterionRef?.id)).toEqual(['sc-1', 'sc-2']);
  });

  it('updates the rubric the criteria came from, sending again each saved id and version', () => {
    library['updateRubric'].mockReturnValue(of({ ...RUBRIC, version: 4 }));
    const fixture = TestBed.createComponent(OpenAnswerCriteriaLibraryComponent);
    fixture.componentRef.setInput('savedRubricRef', { id: 'r-1', version: 3 });
    fixture.detectChanges();
    fixture.componentInstance.criteria.set([
      { ...row('concepto', 60), savedCriterionRef: { id: 'sc-1', version: 2 } },
      { ...row('ejemplo', 40), savedCriterionRef: { id: 'sc-2', version: 1 } },
    ]);
    fixture.detectChanges();

    click(fixture, '.save-rubric');
    // The dialog brings the name of the rubric they came from.
    expect(host(fixture).querySelector<HTMLInputElement>('.rubric-name input')?.value).toBe(
      'Pilas',
    );
    // Updating names the rubric it overwrites.
    expect(host(fixture).querySelector('.update-rubric')?.textContent).toContain(
      'Actualizar «Pilas»',
    );
    click(fixture, '.update-rubric button');

    const [cohortId, id, request] = library['updateRubric'].mock.calls[0] as [
      string,
      string,
      SavedRubricRequest,
    ];
    expect([cohortId, id]).toEqual(['course-1', 'r-1']);
    expect(request.criteria.map(each => each.savedCriterionId)).toEqual(['sc-1', 'sc-2']);
    expect(fixture.componentInstance.savedRubricRef()).toEqual({ id: 'r-1', version: 4 });
  });

  it('with another name, only saves a new rubric: it never overwrites the one they came from', () => {
    library['createRubric'].mockReturnValue(
      of({ ...RUBRIC, id: 'r-2', version: 1, name: 'Colas' }),
    );
    const fixture = TestBed.createComponent(OpenAnswerCriteriaLibraryComponent);
    fixture.componentRef.setInput('savedRubricRef', { id: 'r-1', version: 3 });
    fixture.detectChanges();
    fixture.componentInstance.criteria.set([row('concepto', 100)]);
    fixture.detectChanges();

    saveRubric(fixture, '.save-new', 'Colas');

    expect(host(fixture).querySelector('.update-rubric')).toBeNull();
    expect(library['updateRubric']).not.toHaveBeenCalled();
    expect(library['createRubric']).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.savedRubricRef()).toEqual({ id: 'r-2', version: 1 });
  });

  it('does not offer to update while the rubric they came from could not be read', () => {
    library['getRubric'].mockReturnValue(throwError(() => failure(404, [])));
    const fixture = TestBed.createComponent(OpenAnswerCriteriaLibraryComponent);
    fixture.componentRef.setInput('savedRubricRef', { id: 'r-1', version: 3 });
    fixture.detectChanges();
    fixture.componentInstance.criteria.set([row('concepto', 100)]);
    fixture.detectChanges();

    click(fixture, '.save-rubric');

    expect(host(fixture).querySelector('.update-rubric')).toBeNull();
    expect(host(fixture).querySelector('.save-new')?.textContent).toContain('Guardar como nueva');
  });

  it('offers to bring the current version of a criterion another professor edited (409)', () => {
    library['createRubric'].mockReturnValue(
      throwError(() =>
        failure(409, [
          {
            field: 'criteria[0].saved_criterion_version',
            code: 'VALIDATION_RULE',
            params: { rule: 'library.criterion.version_stale', currentVersion: 5 },
          },
        ]),
      ),
    );
    library['getCriterion'].mockReturnValue(
      of({ ...SAVED, id: 'sc-1', version: 5, name: 'Concepto (v5)' }),
    );
    const fixture = render([
      { ...row('concepto', 100), savedCriterionRef: { id: 'sc-1', version: 2 } },
    ]);

    saveRubric(fixture, '.save-new');

    const text = host(fixture).textContent ?? '';
    expect(text).toContain('Criterio 1: Otro docente cambió este criterio en la biblioteca');
    expect(text).toContain('versión 5');
    const reload = Array.from(host(fixture).querySelectorAll('.problem button')).find(each =>
      each.textContent?.includes('Traer la versión actual del criterio 1'),
    ) as HTMLButtonElement | undefined;
    reload?.click();
    fixture.detectChanges();

    expect(library['getCriterion']).toHaveBeenCalledWith('course-1', 'sc-1');
    expect(fixture.componentInstance.criteria()[0]).toMatchObject({
      key: 'concepto',
      name: 'Concepto (v5)',
      weight: 100,
      savedCriterionRef: { id: 'sc-1', version: 5 },
    });
  });

  it('offers to save as new a criterion gone from the library (422)', () => {
    library['createRubric'].mockReturnValue(
      throwError(() =>
        failure(422, [
          {
            field: 'criteria[0].saved_criterion_id',
            code: 'VALIDATION_RULE',
            params: { rule: 'library.criterion.not_found' },
          },
        ]),
      ),
    );
    const fixture = render([
      { ...row('concepto', 100), savedCriterionRef: { id: 'sc-gone', version: 1 } },
    ]);

    saveRubric(fixture, '.save-new');

    expect(host(fixture).textContent).toContain('Este criterio ya no está en la biblioteca');
    const unlink = Array.from(host(fixture).querySelectorAll('.problem button')).find(each =>
      each.textContent?.includes('Guardar el criterio 1 como nuevo'),
    ) as HTMLButtonElement | undefined;
    unlink?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria()[0]).not.toHaveProperty('savedCriterionRef');
  });

  it('says the library is not available, not that the person is no professor, on ROUTE_NOT_FOUND', () => {
    library['createRubric'].mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 404,
            error: { status: 404, code: 'ROUTE_NOT_FOUND', params: {}, errors: [] },
          }),
      ),
    );
    const fixture = render([row('concepto', 100)]);

    saveRubric(fixture, '.save-new');

    expect(host(fixture).textContent).toContain('todavía no está disponible en este servidor');
    expect(host(fixture).textContent).not.toContain('No sos docente');
  });

  it('says the person is not a professor of the course when the library answers 404', () => {
    library['createRubric'].mockReturnValue(throwError(() => failure(404, [])));
    const fixture = render([row('concepto', 100)]);

    saveRubric(fixture, '.save-new');

    expect(host(fixture).textContent).toContain('No sos docente de este curso');
  });
});
