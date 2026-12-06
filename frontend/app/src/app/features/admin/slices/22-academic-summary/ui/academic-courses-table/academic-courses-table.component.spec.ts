import { ComponentRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';
import { AcademicCoursesTableComponent } from './academic-courses-table.component';

describe('AcademicCoursesTableComponent', () => {
  let fixture: ComponentFixture<AcademicCoursesTableComponent>;
  let component: AcademicCoursesTableComponent;
  let componentRef: ComponentRef<AcademicCoursesTableComponent>;

  const mockCourses: AcademicCourseRow[] = [
    {
      courseId: 'c-1',
      courseName: 'Laboratorio de Computación IV',
      activeStudents: 30,
      approvalRate: 90,
      failureRate: 10,
      promotionRate: 70,
      dropoutRate: 2,
      lateSubmissions: 3,
    },
    {
      courseId: 'c-2',
      courseName: 'Programación IV',
      activeStudents: 25,
      approvalRate: 85,
      failureRate: 15,
      promotionRate: 60,
      dropoutRate: 5,
      lateSubmissions: 4,
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AcademicCoursesTableComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AcademicCoursesTableComponent);
    component = fixture.componentInstance;
    componentRef = fixture.componentRef;
    componentRef.setInput('courses', mockCourses);
    fixture.detectChanges();
  });

  it('renders table with course rows', () => {
    const host = fixture.nativeElement as HTMLElement;
    const table = host.querySelector('generic-table');
    expect(table).toBeTruthy();
    expect(host.textContent).toContain('Laboratorio de Computación IV');
    expect(host.textContent).toContain('Programación IV');
  });

  it('emits sortChange when onSort is called', () => {
    const spy = vi.fn();
    component.sortChange.subscribe(spy);

    const internal = component as unknown as {
      onSort: (e: { key: string; direction: 'asc' | 'desc' }) => void;
    };
    internal.onSort({ key: 'activeStudents', direction: 'asc' });

    expect(spy).toHaveBeenCalledWith({ key: 'activeStudents', direction: 'asc' });
  });

  it('emits viewDetail when detail action is triggered', () => {
    const spy = vi.fn();
    component.viewDetail.subscribe(spy);

    const internal = component as unknown as {
      onAction: (c: AcademicCourseRow, actionId: string) => void;
    };
    internal.onAction(mockCourses[0], 'detail');

    expect(spy).toHaveBeenCalledWith(mockCourses[0]);
  });
});
