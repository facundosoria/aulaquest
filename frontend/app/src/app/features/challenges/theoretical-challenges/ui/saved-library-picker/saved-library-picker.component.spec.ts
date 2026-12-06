import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  SavedCriterion,
  SavedLibraryKind,
  SavedLibraryPage,
  SavedRubric,
} from '../../data-access/saved-library.models';
import { SavedLibraryService } from '../../data-access/saved-library.service';
import { SavedLibraryPickerComponent } from './saved-library-picker.component';

const CRITERION: SavedCriterion = {
  id: 'sc-1',
  version: 2,
  key: 'concepto',
  name: 'Concepto',
  description: 'Explica qué es',
  updatedAt: '2026-11-01T10:00:00Z',
};

const RUBRIC: SavedRubric = {
  id: 'r-1',
  version: 1,
  name: 'Pilas',
  description: null,
  generalInstructions: null,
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
      description: 'Da uno',
      weight: 40,
    },
  ],
  updatedAt: '2026-11-01T10:00:00Z',
};

const page = <T>(content: T[], totalElements = content.length): SavedLibraryPage<T> => ({
  content,
  page: 0,
  size: 10,
  totalElements,
  totalPages: Math.ceil(totalElements / 10),
});

describe('SavedLibraryPickerComponent (D24 T-R4)', () => {
  let searchCriteria: ReturnType<typeof vi.fn>;
  let searchRubrics: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    searchCriteria = vi.fn().mockReturnValue(of(page([CRITERION])));
    searchRubrics = vi.fn().mockReturnValue(of(page([RUBRIC])));
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: SavedLibraryService, useValue: { searchCriteria, searchRubrics } },
      ],
    });
  });

  afterEach(() => vi.useRealTimers());

  const render = async (
    kind: SavedLibraryKind,
    open = true,
  ): Promise<ComponentFixture<SavedLibraryPickerComponent>> => {
    const fixture = TestBed.createComponent(SavedLibraryPickerComponent);
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('open', open);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  };

  const text = (fixture: ComponentFixture<SavedLibraryPickerComponent>): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  const useButton = (
    fixture: ComponentFixture<SavedLibraryPickerComponent>,
    name: string,
  ): HTMLButtonElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      `[aria-label="Usar «${name}»"]`,
    );

  it('asks nothing while it is closed', async () => {
    await render('criterion', false);

    expect(searchCriteria).not.toHaveBeenCalled();
  });

  it('lists the saved criteria of the course and picks one', async () => {
    const fixture = await render('criterion');
    const picked = vi.fn();
    fixture.componentInstance.pickedCriterion.subscribe(picked);

    expect(searchCriteria).toHaveBeenCalledWith('course-1', { q: '', page: 0, size: 10 });
    expect(text(fixture)).toContain('Criterios guardados del curso');
    expect(text(fixture)).toContain('Explica qué es');

    useButton(fixture, 'Concepto')?.click();
    fixture.detectChanges();

    expect(picked).toHaveBeenCalledWith(CRITERION);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('shows each rubric with its criteria and weights, and picks the whole rubric', async () => {
    const fixture = await render('rubric');
    const picked = vi.fn();
    fixture.componentInstance.pickedRubric.subscribe(picked);

    expect(text(fixture)).toContain('Concepto · 60 %');
    expect(text(fixture)).toContain('Ejemplo · 40 %');

    useButton(fixture, 'Pilas')?.click();

    expect(picked).toHaveBeenCalledWith(RUBRIC);
  });

  it('searches from the first page a moment after the professor stops typing', async () => {
    vi.useFakeTimers();
    const fixture = await render('criterion');
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-search-field input',
    );
    input!.value = 'pila';
    input!.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(searchCriteria).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(300);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(searchCriteria).toHaveBeenLastCalledWith('course-1', { q: 'pila', page: 0, size: 10 });
  });

  it('shows a criterion the question already has, but does not let it be picked again', async () => {
    const fixture = TestBed.createComponent(SavedLibraryPickerComponent);
    fixture.componentRef.setInput('kind', 'criterion');
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('takenIds', ['sc-1']);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture)).toContain('Concepto');
    expect(text(fixture)).toContain('Ya está en esta pregunta');
    expect(useButton(fixture, 'Concepto')).toBeNull();
  });

  it('says when the library has nothing to show', async () => {
    searchRubrics.mockReturnValue(of(page([])));
    const fixture = await render('rubric');

    expect(text(fixture)).toContain('No hay rúbricas guardadas');
  });

  it('says the library is not available when its route is missing (ROUTE_NOT_FOUND)', async () => {
    searchCriteria.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 404,
            error: { status: 404, code: 'ROUTE_NOT_FOUND', params: {}, errors: [] },
          }),
      ),
    );
    const fixture = await render('criterion');

    expect(text(fixture)).toContain('todavía no está disponible en este servidor');
    expect(text(fixture)).not.toContain('No sos docente');
  });

  it('says the person is not a professor of the course on a 404, and lets them retry', async () => {
    searchCriteria.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    const fixture = await render('criterion');

    expect(text(fixture)).toContain('No sos docente de este curso');
    expect(text(fixture)).toContain('Reintentar');
  });

  it('pages a long library', async () => {
    searchCriteria.mockReturnValue(of(page([CRITERION], 25)));
    const fixture = await render('criterion');

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-pagination'),
    ).not.toBeNull();
  });
});
