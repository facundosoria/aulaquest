import { describe, expect, it } from 'vitest';

import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { COURSE_UUID } from '../../data-access/ai-consumption-users.fixture';
import { CourseConsumption } from '../../data-access/courses-consumption';
import { UsersSort } from '../../data-access/users-sort';
import { CoursesTableComponent } from './courses-table.component';

/** What the students of the fixture course consumed together. */
const COURSE: CourseConsumption = {
  courseCohortId: COURSE_UUID,
  allocatedUsd: '50.0000',
  consumedUsd: '16.7500',
  remainingUsd: '33.2500',
  calls: 12,
  tokens: 3_000,
};

describe('CoursesTableComponent', () => {
  let fixture: ComponentFixture<CoursesTableComponent>;
  let component: CoursesTableComponent;

  /** Builds the table with the given courses; the first render is left to the test. */
  async function setUp(courses: CourseConsumption[] = [COURSE]): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CoursesTableComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: new ActivatedRoute() },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CoursesTableComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courses', courses);
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ').trim();

  it('rows_courseWithoutResolvedName_showsRealMoneyAndNoId', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN: the string stays exact: 16.7500 -> US$ 16,75
    const row = component.rows()[0];
    expect(text()).toContain('Curso sin nombre');
    expect(text()).not.toContain('34f19b88');
    expect(row['allocatedLabel']).toBe('US$ 50,00');
    expect(row['consumedLabel']).toBe('US$ 16,75');
    expect(row['remainingLabel']).toBe('US$ 33,25');
    expect(row['callsLabel']).toBe('12');
    expect(row['tokensLabel']).toBe('3.000');
  });

  it('rows_resolvedName_showsTheCourse', async () => {
    // GIVEN
    await setUp();
    fixture.componentRef.setInput('courseNames', new Map([[COURSE_UUID, 'Programación IV']]));

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('.course-name')?.textContent?.trim()).toBe('Programación IV');
    expect(host().querySelector('.course-name.unnamed')).toBeNull();
    expect(host().querySelector<HTMLAnchorElement>('.course-name')?.getAttribute('href')).toBe(
      `/admin/ai-consumption/users/course/${COURSE_UUID}`,
    );
  });

  it('rows_unreadableSum_showsADashInsteadOfAZero', async () => {
    // GIVEN: a sum the page could not add up
    await setUp([{ ...COURSE, consumedUsd: null }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.rows()[0]['consumedLabel']).toBe('—');
  });

  it('columns_anyCourse_startWithTheCourseAndHaveNoUserColumn', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.columns().map(column => column.key)).toEqual([
      'course',
      'allocated',
      'consumed',
      'remaining',
      'calls',
      'tokens',
    ]);
    expect(component.columns().every(column => column.sortable)).toBe(true);
    expect(text()).not.toContain('Usuario');
  });

  it('columns_usdAmounts_readAsAllocationAndPhysicalCostNotAsABalance', async () => {
    // GIVEN: remaining is the allocation minus the estimated physical cost, not a balance
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.columns().map(column => column.header)).toEqual([
      'Curso',
      'Asignado a alumnos (USD)',
      'Costo físico estimado',
      'Asignado menos costo',
      'Llamadas',
      'Tokens',
    ]);
    expect(host().querySelector('.note')?.textContent).toContain('no es un saldo');
  });

  it('sortChange_adminClicksAHeader_reportsTheColumnAndDirection', async () => {
    // GIVEN
    await setUp();
    fixture.detectChanges();
    const sorts: UsersSort[] = [];
    component.sortChange.subscribe(sort => sorts.push(sort));
    const header = Array.from(host().querySelectorAll<HTMLButtonElement>('th button')).find(
      button => button.textContent?.includes('Tokens'),
    )!;

    // WHEN
    header.click();

    // THEN
    expect(sorts).toEqual([{ key: 'tokens', direction: 'asc' }]);
  });
});
