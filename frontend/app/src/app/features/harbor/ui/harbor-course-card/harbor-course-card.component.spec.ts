import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { describe, expect, it, vi, beforeEach } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentCourse } from '../../../courses/data-access/student-courses.models';
import { HarborCourseCardComponent } from './harbor-course-card.component';

function makeStudentCourse(overrides: Partial<StudentCourse> = {}): StudentCourse {
  return {
    id: 'c-1',
    name: 'Programación IV - 2026',
    description: 'Desarrollo avanzado de software',
    subject: 'Programación IV',
    period: '1/3/2026 – 30/6/2026',
    startDate: '2026-03-01',
    endDate: '2026-06-30',
    active: true,
    status: 'ACTIVE',
    color: '#3b82f6',
    modality: 'VIRTUAL',
    ...overrides,
  };
}

describe('HarborCourseCardComponent', () => {
  let fixture: ComponentFixture<HarborCourseCardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HarborCourseCardComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(HarborCourseCardComponent);
    fixture.componentRef.setInput('course', makeStudentCourse());
    fixture.detectChanges();
  });

  const link = (): HTMLAnchorElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>('a[href]')!;

  it('draws the course like My courses: course name and a link to its roadmap', () => {
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Programación IV - 2026');
    expect(link().getAttribute('href')).toBe('/roadmap/play/c-1?from=harbor');
  });

  it('titles the card with the course name, not the subject name', () => {
    fixture.componentRef.setInput(
      'course',
      makeStudentCourse({ name: 'Comisión 3 - Mañana', subject: 'Programación IV' }),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Comisión 3 - Mañana');
    expect(text).not.toContain('Programación IV');
  });

  it('opens the roadmap on a plain click', () => {
    const openedSpy = vi.fn();
    fixture.componentInstance.opened.subscribe(openedSpy);

    link().dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));

    expect(openedSpy).toHaveBeenCalledWith('c-1');
  });

  it('leaves a ctrl-click to the browser', () => {
    const openedSpy = vi.fn();
    fixture.componentInstance.opened.subscribe(openedSpy);

    link().dispatchEvent(
      new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true }),
    );

    expect(openedSpy).not.toHaveBeenCalled();
  });
});
