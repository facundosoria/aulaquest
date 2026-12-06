import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAtRiskStudent, GenericAtRiskStudentsWidget } from './at-risk-students-widget';

const NOW = new Date(2026, 10, 20, 12, 0);

const STUDENTS: readonly GenericAtRiskStudent[] = [
  {
    id: 's3',
    name: 'Sofía Méndez',
    course: 'Base de Datos I',
    risk: 'medium',
    previousRisk: 'high',
    lives: 2,
    maxLives: 3,
    lastActivityAt: new Date(2026, 10, 18, 12, 0),
    attendancePercent: 85,
  },
  {
    id: 's1',
    name: 'Lucas Benítez',
    course: 'Base de Datos I',
    risk: 'high',
    previousRisk: 'medium',
    lives: 0,
    maxLives: 3,
    lastActivityAt: new Date(2026, 10, 11, 12, 0),
    attendancePercent: 52,
  },
  {
    id: 's2',
    name: 'Julián Paredes',
    course: 'Programación IV',
    risk: 'high',
    lives: 1,
    maxLives: 3,
    lastActivityAt: new Date(2026, 10, 16, 12, 0),
  },
];

describe('GenericAtRiskStudentsWidget', () => {
  it('sorts high risk then fewest lives, shows trend and low attendance, and emits notify', () => {
    const fixture = TestBed.createComponent(GenericAtRiskStudentsWidget);
    fixture.componentRef.setInput('students', STUDENTS);
    fixture.componentRef.setInput('attendanceMinimum', 70);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const notified: string[] = [];
    fixture.componentInstance.notify.subscribe(id => notified.push(id));

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.ar-total')?.textContent?.trim()).toBe('3');
    expect(el.querySelector('.ar-breakdown')?.textContent).toContain('2 alto');
    expect(el.querySelector('.ar-breakdown')?.textContent).toContain('1 medio');

    const rows = el.querySelectorAll('.ar-row');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Lucas Benítez');
    expect(rows[0].textContent).toContain('Empeoró');
    expect(rows[0].textContent).toContain('0/3 vidas');
    expect(rows[0].textContent).toContain('Asistencia 52%');

    (rows[0].querySelector('button') as HTMLButtonElement).click();
    expect(notified).toEqual(['s1']);
  });

  it('renders summary and most critical student in 1x1 and empty state when list is empty', () => {
    const fixture = TestBed.createComponent(GenericAtRiskStudentsWidget);
    fixture.componentRef.setInput('students', STUDENTS);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.textContent).toContain('Lucas Benítez');

    fixture.componentRef.setInput('students', []);
    fixture.detectChanges();
    expect(el.textContent).toContain('Sin alumnos en riesgo');
  });
});
