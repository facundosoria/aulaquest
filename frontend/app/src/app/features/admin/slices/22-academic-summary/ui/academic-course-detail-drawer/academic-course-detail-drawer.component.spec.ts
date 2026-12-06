import { ComponentRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { CoursesService } from '../../../../../courses/data-access/courses.service';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';
import { AcademicCourseDetailDrawerComponent } from './academic-course-detail-drawer.component';

describe('AcademicCourseDetailDrawerComponent', () => {
  let fixture: ComponentFixture<AcademicCourseDetailDrawerComponent>;
  let component: AcademicCourseDetailDrawerComponent;
  let componentRef: ComponentRef<AcademicCourseDetailDrawerComponent>;
  let routerMock: { url: string; navigateByUrl: ReturnType<typeof vi.fn> };
  let coursesServiceMock: { getCohortTeachingStaff: ReturnType<typeof vi.fn> };

  const mockCourse: AcademicCourseRow = {
    courseId: '2bee96b9-b7c1-46b8-a397-1a9ac427d506',
    courseName: 'Metodología Ágil',
    activeStudents: 50,
    approvalRate: 95,
    failureRate: 5,
    promotionRate: 80,
    dropoutRate: 2,
    lateSubmissions: 1,
  };

  beforeEach(async () => {
    routerMock = {
      url: '/o/tup/admin/reports/academic-summary',
      navigateByUrl: vi.fn(),
    };

    coursesServiceMock = {
      getCohortTeachingStaff: vi.fn().mockReturnValue(
        of({
          active: [{ name: 'Prof. Ada Lovelace', role: 'PROFESSOR' }],
          withdrawn: [],
        }),
      ),
    };

    await TestBed.configureTestingModule({
      imports: [AcademicCourseDetailDrawerComponent],
      providers: [
        provideFakeI18n(spanishSubset('admin')),
        { provide: Router, useValue: routerMock },
        { provide: CoursesService, useValue: coursesServiceMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AcademicCourseDetailDrawerComponent);
    component = fixture.componentInstance;
    componentRef = fixture.componentRef;
    componentRef.setInput('course', mockCourse);
    componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  it('renders drawer with course indicators in data list', () => {
    const host = fixture.nativeElement as HTMLElement;
    const dataList = host.querySelector('generic-data-list');
    expect(dataList).toBeTruthy();

    const internal = component as unknown as {
      detailItems: () => { label: string; value: unknown }[];
      goToCohort: () => void;
    };
    const items = internal.detailItems();
    expect(items.find(i => i.label.toLowerCase().includes('curso'))?.value).toBe(
      'Metodología Ágil',
    );
  });

  it('fetches and displays teaching staff in detailItems', () => {
    expect(coursesServiceMock.getCohortTeachingStaff).toHaveBeenCalledWith(
      '2bee96b9-b7c1-46b8-a397-1a9ac427d506',
    );

    const internal = component as unknown as {
      detailItems: () => { label: string; value: unknown }[];
    };
    const items = internal.detailItems();
    const staffItem = items.find(i => i.label.toLowerCase().includes('docente'));
    expect(staffItem).toBeTruthy();
    expect(staffItem?.value).toBe('Prof. Ada Lovelace');
  });

  it('navigates to cohort route and closes drawer when clicking goToCohort', () => {
    const internal = component as unknown as { goToCohort: () => void };
    internal.goToCohort();
    expect(component.open()).toBe(false);
    expect(routerMock.navigateByUrl).toHaveBeenCalledWith(
      '/o/tup/courses/2bee96b9-b7c1-46b8-a397-1a9ac427d506',
    );
  });
});
