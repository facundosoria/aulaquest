import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { type Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  RecalculationConflict,
  TotalGradeConflict,
} from '../../data-access/recalculation-conflicts.models';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { RecalculationConflictsService } from '../../data-access/recalculation-conflicts.service';
import { RecalculationConflictsPageComponent } from './recalculation-conflicts-page.component';

const ATTEMPT_ID = 'a-1234567890';
const CONTENT_ID = 'c-9876543210';

const totalConflict = (overrides: Partial<TotalGradeConflict> = {}): TotalGradeConflict => ({
  attemptId: ATTEMPT_ID,
  contentId: CONTENT_ID,
  currentGrade: 80,
  calculatedGrade: 60,
  gradeScale: 10,
  ...overrides,
});

const pointsConflict = (overrides: Partial<RecalculationConflict> = {}): RecalculationConflict => ({
  correctionId: 'corr-1234567890',
  contentId: CONTENT_ID,
  statement: 'Explique la herencia',
  pointsObtained: 90,
  currentPoints: 80,
  pendingPoints: 50,
  gradeScale: 10,
  ...overrides,
});

/** A resource stand-in: the page reads only `value`, `isLoading`, `error` and `reload`. */
interface ResourceStub<T> {
  value: WritableSignal<T | undefined>;
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  reload: Mock;
}

const resource = <T>(value: T | undefined, error: unknown = undefined): ResourceStub<T> => ({
  value: signal<T | undefined>(value),
  isLoading: signal(false),
  error: signal<unknown>(error),
  reload: vi.fn(),
});

/**
 * The course a resource was asked for: the page hands the service a function that reads it.
 * @param factory the stub of the service method that builds the resource
 * @returns the course that function answers now
 */
const courseOf = (factory: Mock): string => (factory.mock.calls[0][0] as () => string)();

/** The handles the page exposes to its tests: the decision methods, which the DOM reaches through the modal. */
interface PageHandle {
  choose(conflict: TotalGradeConflict, choice: 'KEEP_MANUAL' | 'USE_CALCULATED'): void;
  confirmChoice(): void;
}

describe('RecalculationConflictsPageComponent (O-6, HU53)', () => {
  let fixture: ComponentFixture<RecalculationConflictsPageComponent>;
  let totals: ResourceStub<TotalGradeConflict[]>;
  let points: ResourceStub<RecalculationConflict[]>;
  let activeCourse: WritableSignal<{ id: string } | null>;
  let service: {
    totalGradesFor: Mock;
    pointsConflictsFor: Mock;
    resolveTotalGrade: Mock;
  };

  const render = (): void => {
    fixture = TestBed.createComponent(RecalculationConflictsPageComponent);
    fixture.detectChanges();
  };
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const handle = (): PageHandle => fixture.componentInstance as unknown as PageHandle;

  beforeEach(() => {
    totals = resource<TotalGradeConflict[]>([]);
    points = resource<RecalculationConflict[]>([]);
    activeCourse = signal<{ id: string } | null>(null);
    service = {
      totalGradesFor: vi.fn(() => totals),
      pointsConflictsFor: vi.fn(() => points),
      resolveTotalGrade: vi.fn(() =>
        of({ grade: 80, gradeRevision: 2, auditId: 'audit-1', changed: true }),
      ),
    };
    TestBed.configureTestingModule({
      imports: [RecalculationConflictsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RecalculationConflictsService, useValue: service },
        { provide: CohortContextFacade, useValue: { cohort: activeCourse } },
      ],
    });
  });

  it('reads the conflicts of the active course, which the backend only lists with its course (QA H-02)', () => {
    activeCourse.set({ id: 'cohort-1' });
    render();

    expect(courseOf(service.totalGradesFor)).toBe('cohort-1');
    expect(courseOf(service.pointsConflictsFor)).toBe('cohort-1');
  });

  it('reads the conflicts without a course when the professor has none open', () => {
    render();

    expect(courseOf(service.totalGradesFor)).toBe('');
    expect(courseOf(service.pointsConflictsFor)).toBe('');
  });

  it('shows the manual grade and the calculated one in the scale of the quiz, without the student', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    expect(text()).toContain('Tu nota: 8,00');
    expect(text()).toContain('Nota calculada: 6,00');
    expect(text()).toContain('Intento a-123456');
    expect(text()).not.toContain(ATTEMPT_ID);
  });

  it('offers both decisions on each attempt, with a label that names the attempt', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    const buttons = [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-button')];
    const labels = buttons.map(button => button.textContent?.trim());

    expect(labels).toContain('Conservar mi nota');
    expect(labels).toContain('Volver a la calculada');
    expect(buttons.map(button => button.getAttribute('aria-label'))).toContain(
      'Conservar mi nota del intento a-123456',
    );
  });

  it('shows the empty state when neither list has a conflict', () => {
    render();

    expect(text()).toContain('No hay conflictos pendientes');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-error-state')).toBeNull();
  });

  it('shows the error state, with its retry, when both lists fail', () => {
    totals = resource<TotalGradeConflict[]>(undefined, new Error('boom'));
    points = resource<RecalculationConflict[]>(undefined, new Error('boom'));
    render();

    expect(text()).toContain('No pudimos cargar los conflictos');
    expect(text()).not.toContain('No hay conflictos pendientes');
  });

  it('shows the score conflicts with their numbers in the scale of the quiz', () => {
    points = resource<RecalculationConflict[]>([pointsConflict()]);
    render();

    expect(text()).toContain('Explique la herencia');
    expect(text()).toContain('Tu puntaje: 9,00');
    expect(text()).toContain('Máximo nuevo: 5,00');
    expect(text()).toContain('Máximo vigente: 8,00');
  });

  it('keeps the manual grade only after the professor confirms, and calls the keep decision', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    handle().choose(totalConflict(), 'KEEP_MANUAL');
    fixture.detectChanges();
    expect(service.resolveTotalGrade).not.toHaveBeenCalled();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
    ).not.toBeNull();

    handle().confirmChoice();

    expect(service.resolveTotalGrade).toHaveBeenCalledWith(ATTEMPT_ID, 'KEEP_MANUAL');
    expect(totals.reload).toHaveBeenCalled();
    expect(points.reload).toHaveBeenCalled();
  });

  it('moves the grade to the calculated one only after the professor confirms, and calls the use-calculated decision', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    handle().choose(totalConflict(), 'USE_CALCULATED');
    handle().confirmChoice();

    expect(service.resolveTotalGrade).toHaveBeenCalledWith(ATTEMPT_ID, 'USE_CALCULATED');
  });

  it('does not send anything when the professor cancels the confirmation', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    handle().choose(totalConflict(), 'USE_CALCULATED');
    (fixture.componentInstance as unknown as { cancelChoice(): void }).cancelChoice();
    fixture.detectChanges();

    expect(service.resolveTotalGrade).not.toHaveBeenCalled();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
    ).toBeNull();
  });

  it('confirms the kept grade with a notice, and reloads the list', () => {
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    handle().choose(totalConflict(), 'KEEP_MANUAL');
    handle().confirmChoice();
    fixture.detectChanges();

    expect(text()).toContain('Conservaste tu nota.');
    expect(totals.reload).toHaveBeenCalled();
    expect(points.reload).toHaveBeenCalled();
  });

  it('shows the failure next to the list when the decision is rejected, and reloads it', () => {
    service.resolveTotalGrade.mockReturnValue(throwError(() => new Error('409')));
    totals = resource<TotalGradeConflict[]>([totalConflict()]);
    render();

    handle().choose(totalConflict(), 'USE_CALCULATED');
    handle().confirmChoice();
    fixture.detectChanges();

    expect(text()).toContain('No pudimos guardar tu decisión');
    expect(totals.reload).toHaveBeenCalled();
    expect(points.reload).toHaveBeenCalled();
  });
});
