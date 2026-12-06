import { ComponentFixture, TestBed } from '@angular/core/testing';

import { RecentCourseCard } from '../../data-access/dashboard-home.models';
import { RecentCoursesComponent } from './recent-courses.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

describe('RecentCoursesComponent', () => {
  let fixture: ComponentFixture<RecentCoursesComponent>;

  const courses: readonly RecentCourseCard[] = [
    { cohortId: 'cohort-msi', name: 'Metodología de Sistemas II', period: 'mar 2026 – jul 2026' },
    { cohortId: 'cohort-gds', name: 'Gestión de Desarrollo de Software', period: '' },
  ];

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function cardButtons(css: string): HTMLButtonElement[] {
    return [...element().querySelectorAll<HTMLButtonElement>(`.recent-card ${css} button`)];
  }

  async function render(list: readonly RecentCourseCard[]): Promise<void> {
    fixture.componentRef.setInput('courses', list);
    fixture.detectChanges();
    await fixture.whenStable();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RecentCoursesComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(RecentCoursesComponent);
  });

  it('renders one card per course', async () => {
    await render(courses);

    expect(element().querySelectorAll('.recent-card').length).toBe(2);
    expect(element().textContent).toContain('Metodología de Sistemas II');
  });

  it('emits the cohort id of the clicked card', async () => {
    await render(courses);
    const opened: string[] = [];
    fixture.componentInstance.opened.subscribe(id => opened.push(id));

    cardButtons('.enter')[1].click();

    expect(opened).toEqual(['cohort-gds']);
  });

  it('emits the cohort id when the roadmap button is clicked', async () => {
    await render(courses);
    const roadmap: string[] = [];
    fixture.componentInstance.openRoadmap.subscribe(id => roadmap.push(id));

    cardButtons('.roadmap')[0].click();

    expect(roadmap).toEqual(['cohort-msi']);
  });

  it('shows the empty state without courses', async () => {
    await render([]);

    expect(element().querySelector('generic-empty-state')).not.toBeNull();
    expect(element().querySelector('.recent-grid')).toBeNull();
  });
});
