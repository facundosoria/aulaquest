import { LOCALE_ID, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../data-access/course-lookup.service';
import { CoursePickerComponent } from './course-picker.component';

const ID = '0776184b-80eb-4727-b626-ad50de2c057b';

function entry(
  id: string,
  name: string,
  overrides: Partial<CourseCatalogEntry> = {},
): CourseCatalogEntry {
  return {
    id,
    name,
    status: 'ACTIVE',
    startDate: '2026-03-02',
    endDate: '2026-07-10',
    ...overrides,
  };
}

describe('CoursePickerComponent', () => {
  let fixture: ComponentFixture<CoursePickerComponent>;
  let entries: ReturnType<typeof signal<readonly CourseCatalogEntry[]>>;
  let ensureLoaded: ReturnType<typeof vi.fn<() => void>>;
  let picked: string[];
  let lookupNames: ReturnType<typeof signal<ReadonlyMap<string, string>>>;
  let lookupRequest: ReturnType<typeof vi.fn<(ids: Iterable<string>) => void>>;

  function create(withLookup = false): void {
    entries = signal<readonly CourseCatalogEntry[]>([
      entry('c-redes', 'Redes'),
      entry('c-bd', 'Bases de Datos'),
      entry('c-prog', 'Programación IV'),
    ]);
    ensureLoaded = vi.fn<() => void>();
    lookupNames = signal<ReadonlyMap<string, string>>(new Map());
    lookupRequest = vi.fn<(ids: Iterable<string>) => void>();
    TestBed.configureTestingModule({
      imports: [CoursePickerComponent],
      providers: [
        provideSpanishI18n(),
        { provide: LOCALE_ID, useValue: 'es-AR' },
        { provide: AdminCourseCatalogService, useValue: { entries, ensureLoaded } },
        ...(withLookup
          ? [
              {
                provide: CourseLookupService,
                useValue: {
                  names: lookupNames,
                  request: lookupRequest,
                  label: (id: string): string => lookupNames().get(id) ?? 'Curso sin nombre',
                },
              },
            ]
          : []),
      ],
    });
    fixture = TestBed.createComponent(CoursePickerComponent);
    fixture.componentRef.setInput('label', 'Curso');
    picked = [];
    fixture.componentInstance.valueChange.subscribe(value => picked.push(value));
    fixture.detectChanges();
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const input = (): HTMLInputElement => host().querySelector('input')!;

  function open(): void {
    input().click();
    fixture.detectChanges();
  }

  function listed(): string[] {
    open();
    return Array.from(host().querySelectorAll('[role="option"]')).map(
      option => option.textContent?.trim() ?? '',
    );
  }

  function setInputs(inputs: Record<string, unknown>): void {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  it('creation_asksTheCatalogToLoad', () => {
    create();

    expect(ensureLoaded).toHaveBeenCalled();
  });

  it('specialOptions_areOfferedAfterTheWholePlatformOptionAndNeverAsACourse', () => {
    create();
    setInputs({
      allowAll: true,
      allLabel: 'Todos los cursos',
      specialOptions: [{ value: '__platform__', label: 'Solo plataforma (global)' }],
      value: '__platform__',
    });

    expect(input().value).toBe('Solo plataforma (global)');
    expect(listed()).toEqual([
      'Todos los cursos',
      'Solo plataforma (global)',
      'Bases de Datos',
      'Programación IV',
      'Redes',
    ]);
  });

  it('options_areAlphabeticalByCourseName', () => {
    create();

    expect(listed()).toEqual(['Bases de Datos', 'Programación IV', 'Redes']);
  });

  it('options_neverShowAnIdentifier', () => {
    create();

    expect(listed().join(' ')).not.toContain('c-redes');
  });

  it('typing_filtersTheCoursesIgnoringCaseAndAccents', () => {
    create();
    open();

    input().value = 'PROGRAMACION';
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(
      Array.from(host().querySelectorAll('[role="option"]')).map(o => o.textContent?.trim()),
    ).toEqual(['Programación IV']);
  });

  it('picking_emitsTheIdOfTheCourse', () => {
    create();
    open();

    (host().querySelectorAll('[role="option"]')[2] as HTMLElement).click();

    expect(picked).toEqual(['c-redes']);
  });

  it('allowAll_putsTheWholePlatformFirstWithAnEmptyValue', () => {
    create();
    setInputs({ allowAll: true });

    expect(listed()).toEqual(['Todos los cursos', 'Bases de Datos', 'Programación IV', 'Redes']);
  });

  it('allowAll_showsTheWholePlatformWhileNothingIsPicked', () => {
    create();
    setInputs({ allowAll: true, value: '' });

    expect(input().value).toBe('Todos los cursos');
  });

  it('allowAll_pickingTheWholePlatformEmitsAnEmptyValue', () => {
    create();
    setInputs({ allowAll: true, value: 'c-bd' });
    open();

    (host().querySelectorAll('[role="option"]')[0] as HTMLElement).click();

    expect(picked).toEqual(['']);
  });

  it('allowAll_labelCanBeReplacedByTheHost', () => {
    create();
    setInputs({ allowAll: true, allLabel: 'Toda la plataforma' });

    expect(listed()[0]).toBe('Toda la plataforma');
  });

  it('withoutAllowAll_thereIsNoWholePlatformOption', () => {
    create();

    expect(listed()).not.toContain('Todos los cursos');
  });

  it('restrictTo_offersOnlyThoseCourses', () => {
    create();
    setInputs({ restrictTo: ['c-redes', 'c-bd'] });

    expect(listed()).toEqual(['Bases de Datos', 'Redes']);
  });

  it('restrictTo_aCourseTheCatalogDoesNotHaveIsOfferedAsAnUnnamedCourse', () => {
    create();
    setInputs({ restrictTo: ['c-redes', ID] });

    const options = listed();
    expect(options).toEqual(['Redes', expect.stringContaining('Curso sin nombre')]);
    expect(options.join(' ')).not.toContain(ID.slice(0, 8));
  });

  it('extraCourses_theLookupKnowsAreOfferedByTheirName', () => {
    create(true);
    lookupNames.set(new Map([[ID, 'Álgebra']]));
    setInputs({ extraIds: [ID] });

    expect(listed()).toEqual(['Álgebra', 'Bases de Datos', 'Programación IV', 'Redes']);
  });

  it('extraCourses_areAskedFromTheLookup', () => {
    create(true);
    setInputs({ extraIds: [ID] });

    expect(lookupRequest).toHaveBeenCalledWith([ID]);
  });

  it('twoCoursesWithTheSameName_areToldApartByStatusAndDates', () => {
    create();
    entries.set([
      entry('old', 'Programación IV', {
        status: 'ARCHIVED',
        startDate: '2025-03-03',
        endDate: '2025-07-11',
      }),
      entry('new', 'Programación IV'),
      entry('c-bd', 'Bases de Datos'),
    ]);
    fixture.detectChanges();

    const options = listed();
    expect(options[0]).toBe('Bases de Datos');
    expect(options[1]).toContain('Programación IV · En curso');
    expect(options[2]).toContain('Programación IV · Finalizado');
    expect(options[1]).toContain('02/03/2026');
  });

  it('twoUnnamedCoursesTheCatalogDoesNotList_areNumberedInsteadOfShowingAPieceOfTheirId', () => {
    const other = 'b6c0e3b7-b776-41a0-9ea9-d12681b0cfe9';
    create();
    setInputs({ restrictTo: ['c-redes', ID, other] });

    const options = listed();
    expect(options).toEqual(['Redes', 'Curso sin nombre (1)', 'Curso sin nombre (2)']);
    expect(options.join(' ')).not.toContain(ID.slice(0, 8));
    expect(options.join(' ')).not.toContain(other.slice(0, 8));
  });

  it('twoCoursesTheLookupNamesTheSame_areNumberedInsteadOfShowingAPieceOfTheirId', () => {
    const other = 'b6c0e3b7-b776-41a0-9ea9-d12681b0cfe9';
    create(true);
    lookupNames.set(
      new Map([
        [ID, 'Álgebra'],
        [other, 'Álgebra'],
      ]),
    );
    setInputs({ restrictTo: [ID, other] });

    expect(listed()).toEqual(['Álgebra (1)', 'Álgebra (2)']);
  });

  it('aCourseWithoutAName_isOfferedLastAsAnUnnamedCourse', () => {
    create();
    entries.set([entry('x', ''), entry('c-bd', 'Bases de Datos')]);
    fixture.detectChanges();

    expect(listed()).toEqual(['Bases de Datos', 'Curso sin nombre']);
  });

  it('aValueOutsideTheList_isAddedSoTheNameStillShows', () => {
    create(true);
    lookupNames.set(new Map([[ID, 'Álgebra']]));
    setInputs({ value: ID });

    expect(input().value).toBe('Álgebra');
  });

  it('noCourses_disablesThePickerAndSaysWhy', () => {
    create();
    entries.set([]);
    fixture.detectChanges();

    expect(input().disabled).toBe(true);
    expect(host().querySelector('.control')?.getAttribute('title')).toBe(
      'Todavía no hay cursos para elegir.',
    );
  });

  it('noCourses_withTheWholePlatformOption_stillLetsThePlatformBePicked', () => {
    create();
    entries.set([]);
    setInputs({ allowAll: true });

    expect(input().disabled).toBe(false);
  });

  it('disabled_withCustomDisabledHint_forwardsItInsteadOfTheEmptyCatalogHint', () => {
    create();
    setInputs({
      allowAll: true,
      disabled: true,
      disabledHint: 'Este reporte abarca toda la plataforma.',
    });

    expect(input().disabled).toBe(true);
    expect(host().querySelector('.control')?.getAttribute('title')).toBe(
      'Este reporte abarca toda la plataforma.',
    );
  });

  it('focus_movesFocusToTheInput', () => {
    create();

    fixture.componentInstance.focus();

    expect(document.activeElement).toBe(input());
  });

  it('required_error_andHint_reachTheField', () => {
    create();
    setInputs({ required: true, error: 'El curso es obligatorio.', hint: 'Elegí uno.' });

    expect(input().getAttribute('aria-required')).toBe('true');
    expect(input().getAttribute('aria-invalid')).toBe('true');
    expect(host().querySelector('.field-error')?.textContent).toContain('El curso es obligatorio.');
    expect(host().querySelector('label')?.textContent).toContain('obligatorio');
  });
});
