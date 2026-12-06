import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericGradeEntry,
  GenericGradedWorkWidget,
  GenericGradesCourse,
} from './graded-work-widget';

const COURSES: readonly GenericGradesCourse[] = [
  { id: 'c1', name: 'Base de Datos I', average: 88 },
  { id: 'c2', name: 'Programación IV', average: 92 },
  { id: 'c3', name: 'Arquitectura', average: null },
];

const GRADES: readonly GenericGradeEntry[] = [
  { id: 'g1', title: 'Parcial 1 · Modelo ER', score: 91, max: 100, date: new Date(2026, 9, 15) },
  {
    id: 'g2',
    title: 'Parcial 2 · Normalización',
    score: 85,
    max: 100,
    date: new Date(2026, 10, 5),
  },
];

describe('GenericGradedWorkWidget', () => {
  it('renders latest grade, centered bars, average, and custom course dropdown in 2x1', () => {
    const fixture = TestBed.createComponent(GenericGradedWorkWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c1');
    fixture.componentRef.setInput('grades', GRADES);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.gw-score-val')?.textContent?.trim()).toBe('85');
    expect(el.querySelector('.gw-eval-title')?.textContent?.trim()).toBe(
      'Parcial 2 · Normalización',
    );
    expect(el.querySelector('.gw-avg')?.textContent?.trim()).toBe('88');
    expect(el.querySelectorAll('.gw-bar-btn').length).toBe(2);
    expect(el.querySelector('.wc-action')?.textContent?.trim()).toBe('Ver calificaciones');
  });

  it('switches inspected evaluation when clicking another bar', () => {
    const fixture = TestBed.createComponent(GenericGradedWorkWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('grades', GRADES);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const bars = el.querySelectorAll<HTMLButtonElement>('.gw-bar-btn');
    bars[0].click();
    fixture.detectChanges();

    expect(el.querySelector('.gw-score-val')?.textContent?.trim()).toBe('91');
    expect(el.querySelector('.gw-eval-title')?.textContent?.trim()).toBe('Parcial 1 · Modelo ER');
  });

  it('emits courseChange from the custom dropdown and hides header action in 1x1', () => {
    const fixture = TestBed.createComponent(GenericGradedWorkWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c1');
    fixture.componentRef.setInput('grades', GRADES);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();

    const changed: string[] = [];
    fixture.componentInstance.courseChange.subscribe(id => changed.push(id));

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.querySelector('.gw-1x1-foot .gw-avg')?.textContent?.trim()).toBe('88');

    (el.querySelector('.gw-dd-btn') as HTMLButtonElement).click();
    fixture.detectChanges();
    el.querySelectorAll<HTMLButtonElement>('.gw-dd-opt')[1].click();

    expect(changed).toEqual(['c2']);
  });

  it('renders empty state ("Todavía no tenés notas") when grades is empty', () => {
    const fixture = TestBed.createComponent(GenericGradedWorkWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('selectedCourseId', 'c3');
    fixture.componentRef.setInput('grades', []);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.gw-empty-title')?.textContent?.trim()).toBe('Todavía no tenés notas');
    expect(el.querySelector('.gw-dd-btn')).toBeTruthy();
  });
});
