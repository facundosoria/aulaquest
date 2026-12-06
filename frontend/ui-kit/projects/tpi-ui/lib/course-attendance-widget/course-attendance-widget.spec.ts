import { By } from '@angular/platform-browser';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericWidget } from '../widget/widget';
import {
  GenericAttendanceStudent,
  GenericCourseAttendance,
  GenericCourseAttendanceWidget,
} from './course-attendance-widget';

const COURSES: GenericCourseAttendance[] = [
  { id: 'p5', course: 'Programación 5', average: 88, classes: 9, belowMinimum: 1 },
  { id: 'bd1', course: 'Base de Datos I', average: 74, classes: 7, belowMinimum: 2 },
  { id: 'p4', course: 'Programación IV', average: 61, classes: 8, belowMinimum: 3 },
];

const STUDENTS: GenericAttendanceStudent[] = [
  {
    id: 'lucia',
    name: 'Lucía Ferreyra',
    course: 'Programación IV',
    average: 38,
    detail: '4 ausencias seguidas',
  },
  { id: 'joaquin', name: 'Joaquín Paz', course: 'Programación IV', average: 50 },
];

describe('GenericCourseAttendanceWidget', () => {
  function render(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCourseAttendanceWidget);
    for (const [name, value] of Object.entries({ courses: COURSES, ...inputs })) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const widget = fixture.debugElement.query(By.directive(GenericWidget))
      .componentInstance as GenericWidget;
    return { fixture, el, widget };
  }

  /** Text as a browser renders it: runs of template whitespace collapse to one space. */
  const texts = (el: HTMLElement, selector: string) =>
    Array.from(el.querySelectorAll(selector)).map(n => n.textContent?.replace(/\s+/g, ' ').trim());

  it('should default to the professor texts', () => {
    const { widget } = render();
    expect(widget.title()).toBe('Asistencia');
    expect(widget.actionLabel()).toBe('Ver asistencias');
    expect(widget.subtitle()).toBe('Promedio por curso');
  });

  it('should draw one bar per course with the percentage written in mini', () => {
    const { el } = render();
    expect(texts(el, '.name')).toEqual(['Programación 5', 'Base de Datos I', 'Programación IV']);
    expect(texts(el, '.percent')).toEqual(['88 %', '74 %', '61 %']);
    const fills = Array.from(el.querySelectorAll<HTMLElement>('.fill')).map(f => f.style.width);
    expect(fills).toEqual(['88%', '74%', '61%']);
    expect(el.querySelector('.note')?.textContent?.trim()).toBe('Mínimo para regularizar: 70 %');
    expect(el.querySelector('.classes')).toBeNull();
    expect(el.querySelector('generic-badge')).toBeNull();
  });

  it('should mark a course below the minimum and say it in the bar value', () => {
    const { el } = render();
    const courses = el.querySelectorAll('.course');
    expect(courses[2].classList.contains('is-below')).toBe(true);
    expect(courses[0].classList.contains('is-below')).toBe(false);
    const bars = Array.from(el.querySelectorAll('[role="progressbar"]'));
    expect(bars[2].getAttribute('aria-valuetext')).toBe('61 %, por debajo del mínimo de 70 %');
    expect(bars[0].getAttribute('aria-valuetext')).toBe('88 %');
    expect(bars[0].getAttribute('aria-label')).toBe('Asistencia promedio en Programación 5');
    expect(bars[0].getAttribute('aria-valuenow')).toBe('88');
  });

  it('should follow the minimum input', () => {
    const { el, widget } = render({ minimum: 80, size: 'medium' });
    expect(widget.subtitle()).toBe('Promedio por curso · mínimo 80 %');
    const below = Array.from(el.querySelectorAll('.course')).map(c =>
      c.classList.contains('is-below'),
    );
    expect(below).toEqual([false, true, true]);
  });

  it('should add the classes and the students below the minimum in medium', () => {
    const { el, widget } = render({ size: 'medium' });
    expect(widget.subtitle()).toBe('Promedio por curso · mínimo 70 %');
    expect(texts(el, '.classes')).toEqual(['9 clases', '7 clases', '8 clases']);
    expect(texts(el, 'generic-badge')).toEqual([
      '1 bajo el mínimo',
      '2 bajo el mínimo',
      '3 bajo el mínimo',
    ]);
    expect(el.querySelector('.note')).toBeNull();
    expect(el.querySelector('.students')).toBeNull();
  });

  it('should not show a badge for a course with nobody below the minimum', () => {
    const { el } = render({
      size: 'medium',
      courses: [{ id: 'x', course: 'Algoritmos', average: 95, classes: 1, belowMinimum: 0 }],
    });
    expect(el.querySelector('generic-badge')).toBeNull();
    expect(texts(el, '.classes')).toEqual(['1 clase']);
  });

  it('should list the students below the minimum next to the bars in large', () => {
    const { el, widget } = render({ size: 'large', students: STUDENTS });
    expect(widget.subtitle()).toBe('Promedio por curso y alumnos bajo el mínimo (70 %)');
    expect(el.querySelector('.layout')?.classList.contains('is-split')).toBe(true);
    const section = el.querySelector('section.students') as HTMLElement;
    const heading = section.querySelector('h4') as HTMLElement;
    expect(heading.textContent?.trim()).toBe('Alumnos bajo el mínimo');
    expect(section.getAttribute('aria-labelledby')).toBe(heading.id);
    expect(texts(el, 'generic-widget-row .title')).toEqual(['Lucía Ferreyra', 'Joaquín Paz']);
    expect(texts(el, 'generic-widget-row .subtitle')).toEqual([
      'Programación IV · 4 ausencias seguidas',
      'Programación IV',
    ]);
    expect(texts(el, 'generic-widget-row .value')).toEqual(['38 %', '50 %']);
  });

  it('should say so when nobody is below the minimum in large', () => {
    const { el } = render({ size: 'large', students: [] });
    expect(el.querySelector('.students-empty')?.textContent?.trim()).toBe(
      'Nadie está por debajo del mínimo.',
    );
  });

  it('should clamp and round the averages', () => {
    const { el } = render({
      courses: [
        { id: 'a', course: 'A', average: 140 },
        { id: 'b', course: 'B', average: -5 },
        { id: 'c', course: 'C', average: Number.NaN },
        { id: 'd', course: 'D', average: 72.6 },
      ],
    });
    expect(texts(el, '.percent')).toEqual(['100 %', '0 %', '0 %', '73 %']);
  });

  it('should offer to take attendance when there are no courses', () => {
    const { fixture, el, widget } = render({ courses: [] });
    expect(widget.subtitle()).toBe('Promedio por curso');
    expect(widget.showAction()).toBe(false);
    expect(el.querySelector('.empty-title')?.textContent?.trim()).toBe('Todavía no hay clases');
    let taken = false;
    fixture.componentInstance.emptyActionClicked.subscribe(() => (taken = true));
    const button = el.querySelector('.empty-action button') as HTMLButtonElement;
    expect(button.textContent?.trim()).toBe('Tomar asistencia');
    button.click();
    expect(taken).toBe(true);
  });

  it('should render the empty action as a native button, so Enter and Space trigger it', () => {
    const { fixture, el } = render({ courses: [] });
    const button = el.querySelector('.empty-action button') as HTMLButtonElement;
    expect(button.tagName).toBe('BUTTON');
    expect(button.getAttribute('type')).toBe('button');
    expect(button.disabled).toBe(false);
    let taken = 0;
    fixture.componentInstance.emptyActionClicked.subscribe(() => taken++);
    // A native button turns Enter and Space into a click; this is that click.
    button.focus();
    expect(document.activeElement).toBe(button);
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 0 }));
    expect(taken).toBe(1);
  });

  it('should hide the empty action when its label is empty', () => {
    const { el } = render({ courses: [], emptyActionLabel: '' });
    expect(el.querySelector('.empty-action')).toBeNull();
  });

  it('should show a loading state', () => {
    const { el, widget } = render({ loading: true });
    expect(el.querySelector('[role="status"]')?.getAttribute('aria-label')).toBe(
      'Cargando asistencia',
    );
    expect(el.querySelector('.course')).toBeNull();
    expect(widget.subtitle()).toBe('');
  });

  it('should take custom labels', () => {
    const { el } = render({
      size: 'medium',
      labels: { classes: (n: number) => `${n} classes`, belowMinimum: (n: number) => `${n} below` },
    });
    expect(texts(el, '.classes')[0]).toBe('9 classes');
    expect(texts(el, 'generic-badge')[0]).toBe('1 below');
  });

  it('should emit the "see all" action and the menu outputs', () => {
    const { fixture, widget } = render({ size: 'medium' });
    const seen: string[] = [];
    fixture.componentInstance.actionClicked.subscribe(() => seen.push('action'));
    fixture.componentInstance.sizeChange.subscribe(size => seen.push(`size:${size}`));
    fixture.componentInstance.removed.subscribe(() => seen.push('removed'));
    widget.actionClicked.emit();
    widget.sizeChange.emit('large');
    widget.removed.emit();
    expect(seen).toEqual(['action', 'size:large', 'removed']);
  });
});
