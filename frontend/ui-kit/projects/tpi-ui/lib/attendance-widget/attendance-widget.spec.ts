import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAttendanceCourse, GenericAttendanceWidget } from './attendance-widget';

const COURSES: readonly GenericAttendanceCourse[] = [
  { id: 'c3', name: 'Base de Datos I', percent: 92, absences: 1, classes: 12, status: 'ok' },
  {
    id: 'c1',
    name: 'Análisis Matemático I',
    percent: 67,
    absences: 4,
    classes: 12,
    status: 'alert',
  },
  { id: 'c2', name: 'Física I', percent: 75, absences: 2, classes: 8, status: 'near' },
  { id: 'c4', name: 'Programación 5', percent: 83, absences: 2, classes: 12, status: 'ok' },
  { id: 'c5', name: 'Sistemas Operativos', percent: 90, absences: 1, classes: 10, status: 'ok' },
];

describe('GenericAttendanceWidget', () => {
  it('sorts alerts first, paginates 5+ courses in 2x1 with StoryBars, and never shows a global action link', () => {
    const fixture = TestBed.createComponent(GenericAttendanceWidget);
    fixture.componentRef.setInput('minimum', 70);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.querySelector('.wc-count')?.textContent?.trim()).toBe('· Mínimo 70%');

    const cols = Array.from(el.querySelectorAll<HTMLButtonElement>('.at-col'));
    expect(cols.length).toBe(3);
    expect(cols[0].textContent).toContain('67%');
    expect(cols[0].textContent).toContain('En alerta');
    expect(cols[1].textContent).toContain('75%');
    expect(cols[1].textContent).toContain('Cerca del límite');
    expect(el.querySelectorAll('.sb-btn').length).toBe(2);
  });

  it('emits openCourse with the clicked course id', () => {
    const fixture = TestBed.createComponent(GenericAttendanceWidget);
    fixture.componentRef.setInput('courses', COURSES.slice(0, 2));
    fixture.detectChanges();

    const opened: string[] = [];
    fixture.componentInstance.openCourse.subscribe(id => opened.push(id));

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('.at-col')!.click();
    expect(opened).toEqual(['c1']);
  });

  it('renders single-course wide layout in 2x1 and 1-at-a-time in 1x1', () => {
    const fixture = TestBed.createComponent(GenericAttendanceWidget);
    fixture.componentRef.setInput('courses', [COURSES[0]]);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.at-single')).toBeTruthy();
    expect(el.querySelector('.at-status-text')?.textContent?.trim()).toBe('En regla');

    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();
    expect(el.querySelector('.at-1x1')).toBeTruthy();
    expect(el.querySelectorAll('.sb-btn').length).toBe(5);
  });

  it('renders up to 6 columns in 4x1 without StoryBars when <= 6 courses', () => {
    const fixture = TestBed.createComponent(GenericAttendanceWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('size', '4x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.at-col').length).toBe(5);
    expect(el.querySelector('.sb-group')).toBeNull();
  });
});
