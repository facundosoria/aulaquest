import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericBackpackCourse, GenericBackpackWidget } from './backpack-widget';

const COURSES: readonly GenericBackpackCourse[] = [
  { id: 'c1', name: 'Base de Datos I', items: 3 },
  { id: 'c2', name: 'Programación IV', items: 1 },
  { id: 'c3', name: 'Arquitectura', items: 0 },
];

describe('GenericBackpackWidget', () => {
  it('renders selected course item count, dropdown, and emits open on card click', () => {
    const fixture = TestBed.createComponent(GenericBackpackWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c1');
    fixture.detectChanges();

    const opened: string[] = [];
    fixture.componentInstance.open.subscribe(id => opened.push(id));

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.bp-count')?.textContent?.trim()).toBe('3');
    expect(el.querySelector('.bp-count-line')?.textContent).toContain('ítems');
    expect(el.querySelector('.bp-dd-label')?.textContent?.trim()).toBe('Base de Datos I');

    (el.querySelector('.bp-tile') as HTMLButtonElement).click();
    expect(opened).toEqual(['c1']);
  });

  it('switches course via custom dropdown without firing open', () => {
    const fixture = TestBed.createComponent(GenericBackpackWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c1');
    fixture.detectChanges();

    const changed: string[] = [];
    const opened: string[] = [];
    fixture.componentInstance.courseChange.subscribe(id => changed.push(id));
    fixture.componentInstance.open.subscribe(id => opened.push(id));

    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.bp-dd-btn') as HTMLButtonElement).click();
    fixture.detectChanges();

    const options = el.querySelectorAll<HTMLButtonElement>('.bp-dd-opt');
    expect(options.length).toBe(3);
    options[1].click();
    fixture.detectChanges();

    expect(changed).toEqual(['c2']);
    expect(opened).toEqual([]);
  });

  it('applies highlight animation class when hasNewItem is true', () => {
    const fixture = TestBed.createComponent(GenericBackpackWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c1');
    fixture.componentRef.setInput('hasNewItem', true);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.bp-stage')?.classList.contains('is-new')).toBe(true);
    expect(el.querySelector('generic-icon')).toBeTruthy();
  });

  it('renders empty state when selected course has 0 items and keeps the course dropdown', () => {
    const fixture = TestBed.createComponent(GenericBackpackWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c3');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.bp-empty-sub')?.textContent?.trim()).toBe(
      'Todavía vacía · Ganá comodines en tus desafíos',
    );
    expect(el.querySelector('.bp-dd-btn')).toBeTruthy();
  });
});
