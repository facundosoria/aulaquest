import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericTodayClass,
  GenericTodayClassCourse,
  GenericTodayClassWidget,
} from './today-class-widget';

const COURSES: readonly GenericTodayClassCourse[] = [
  { id: 'c1', name: 'Base de Datos I', commission: 'K2051' },
  { id: 'c2', name: 'Programación IV', commission: 'K2052' },
  { id: 'c3', name: 'Arquitectura', commission: 'K2053' },
];

const CLASSES: readonly GenericTodayClass[] = [
  {
    id: 'cl-live',
    courseId: 'c1',
    course: 'Base de Datos I',
    commission: 'K2051',
    room: 'Aula 304',
    start: '14:30',
    end: '18:00',
    live: true,
    present: 8,
    total: 12,
    qrValue: 'https://aulaquest.app/qr/cl-live',
  },
  {
    id: 'cl-next',
    courseId: 'c2',
    course: 'Programación IV',
    commission: 'K2052',
    room: 'Lab 3',
    start: '18:30',
    end: '22:00',
    live: false,
    studentsCount: 24,
  },
];

describe('GenericTodayClassWidget', () => {
  it('renders live class with present count, course selector, Mostrar QR, and Cerrar clase', () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('classes', CLASSES);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tc-present-num')?.textContent?.trim()).toBe('8');
    expect(el.querySelector('.tc-dd-label')?.textContent?.trim()).toBe('Base de Datos I');
    expect(el.querySelector('.tc-live-pill')).toBeNull();
  });

  it('opens fullscreen QR overlay on Mostrar QR and closes on Salir · Esc', async () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('classes', CLASSES);
    fixture.detectChanges();

    const qrEvents: string[] = [];
    fixture.componentInstance.showQr.subscribe(id => qrEvents.push(id));

    const el = fixture.nativeElement as HTMLElement;
    const qrTrigger = el.querySelector('.tpi-btn-primary') as HTMLButtonElement;
    qrTrigger.click();
    fixture.detectChanges();

    expect(qrEvents).toEqual(['cl-live']);
    expect(el.querySelector('.tc-qr-overlay')).toBeTruthy();

    (el.querySelector('.tc-qr-exit') as HTMLButtonElement).click();
    fixture.detectChanges();
    await Promise.resolve();
    expect(el.querySelector('.tc-qr-overlay')).toBeNull();
    expect(document.activeElement).toBe(qrTrigger);
  });

  it('hides the course selector when the page already picks the course', () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('classes', CLASSES);
    fixture.componentRef.setInput('showCourse', false);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.tc-dd-btn')).toBeNull();
    expect(root.textContent).toContain('Base de Datos I');
  });

  it('hides Mostrar QR when a live class does not provide qrValue', () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('classes', [
      {
        ...CLASSES[0],
        qrValue: undefined,
      },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tpi-btn-primary')).toBeNull();
    expect(el.querySelector('.tpi-btn-secondary')).toBeTruthy();
  });

  it('switches course via header dropdown, emits courseChange, and emits takeAttendance', () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('classes', CLASSES);
    fixture.detectChanges();

    const changed: string[] = [];
    const taken: string[] = [];
    fixture.componentInstance.courseChange.subscribe(id => changed.push(id));
    fixture.componentInstance.takeAttendance.subscribe(id => taken.push(id));

    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.tc-dd-btn') as HTMLButtonElement).click();
    fixture.detectChanges();

    const opts = el.querySelectorAll<HTMLButtonElement>('.tc-dd-opt');
    expect(opts.length).toBe(3);
    opts[1].click();
    fixture.detectChanges();

    expect(changed).toEqual(['c2']);
    expect(el.querySelector('.tc-dd-label')?.textContent?.trim()).toBe('Programación IV');

    (el.querySelector('.tpi-btn-primary') as HTMLButtonElement).click();
    expect(taken).toEqual(['cl-next']);
  });

  it('shows empty state while keeping course selector accessible when selected course has no class', () => {
    const fixture = TestBed.createComponent(GenericTodayClassWidget);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('courseId', 'c3');
    fixture.componentRef.setInput('classes', CLASSES);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tc-empty')).toBeTruthy();
    expect(el.querySelector('.tc-dd-btn')).toBeTruthy();
  });
});
