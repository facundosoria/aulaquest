import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericPendingAppeal,
  GenericPendingEnrollmentGroup,
  GenericToResolveWidget,
} from './to-resolve-widget';

const NOW = new Date(2026, 10, 20, 12, 0);

const APPEALS: readonly GenericPendingAppeal[] = [
  {
    id: 'a1',
    statement: 'LEFT JOIN sin coincidencias',
    course: 'Base de Datos I',
    points: 60,
    max: 100,
    createdAt: new Date(2026, 10, 17, 10, 0),
  },
  {
    id: 'a2',
    statement: 'Normalización 3FN',
    course: 'Base de Datos I',
    points: 70,
    max: 100,
    createdAt: new Date(2026, 10, 19, 10, 0),
  },
];

const ENROLLMENTS: readonly GenericPendingEnrollmentGroup[] = [
  { courseId: 'c1', course: 'Base de Datos I', pending: 3, oldestAt: new Date(2026, 10, 18, 9, 0) },
  { courseId: 'c2', course: 'Programación IV', pending: 2, oldestAt: new Date(2026, 10, 20, 9, 0) },
];

describe('GenericToResolveWidget', () => {
  it('renders two halves in 2x1 with anonymous appeals and enrolment summary', () => {
    const fixture = TestBed.createComponent(GenericToResolveWidget);
    fixture.componentRef.setInput('appeals', APPEALS);
    fixture.componentRef.setInput('enrollments', ENROLLMENTS);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('2');
    expect(el.textContent).toContain('apelaciones');
    expect(el.textContent).toContain('hace 3 días');
    expect(el.textContent).toContain('5');
    expect(el.textContent).toContain('solicitudes en 2 cursos');
    expect(el.textContent).toContain('hace 2 días');
    expect(el.querySelector('.wc-action')?.textContent?.trim()).toBe('Ver apelaciones');
  });

  it('emits resolveAppeals and reviewEnrollments (null for multiple courses, courseId for one)', () => {
    const fixture = TestBed.createComponent(GenericToResolveWidget);
    fixture.componentRef.setInput('appeals', APPEALS);
    fixture.componentRef.setInput('enrollments', ENROLLMENTS);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.detectChanges();

    let resolved = 0;
    const reviewed: (string | null)[] = [];
    fixture.componentInstance.resolveAppeals.subscribe(() => resolved++);
    fixture.componentInstance.reviewEnrollments.subscribe(id => reviewed.push(id));

    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
      '.tpi-btn-secondary',
    );
    buttons[0].click();
    buttons[1].click();

    expect(resolved).toBe(1);
    expect(reviewed).toEqual([null]);

    fixture.componentRef.setInput('enrollments', [ENROLLMENTS[0]]);
    fixture.detectChanges();
    (fixture.nativeElement as HTMLElement)
      .querySelectorAll<HTMLButtonElement>('.tpi-btn-secondary')[1]
      .click();
    expect(reviewed).toEqual([null, 'c1']);
  });

  it('renders two compact rows in 1x1 and total empty state when both lists are empty', () => {
    const fixture = TestBed.createComponent(GenericToResolveWidget);
    fixture.componentRef.setInput('appeals', APPEALS);
    fixture.componentRef.setInput('enrollments', ENROLLMENTS);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.tr-row').length).toBe(2);
    expect(el.querySelector('.wc-action')).toBeNull();

    fixture.componentRef.setInput('appeals', []);
    fixture.componentRef.setInput('enrollments', []);
    fixture.detectChanges();
    expect(el.textContent).toContain('Nada por resolver');
  });
});
