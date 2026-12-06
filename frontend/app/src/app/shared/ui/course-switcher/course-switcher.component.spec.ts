import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericDropdown } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CourseSwitcherComponent, SwitchableCourse } from './course-switcher.component';

const PROGRAMMING: SwitchableCourse = { id: 'c-1', name: 'Programación IV' };
const DATABASES: SwitchableCourse = { id: 'c-2', name: 'Bases de Datos' };
const TESTING: SwitchableCourse = { id: 'c-3', name: 'Testing QA' };

describe('CourseSwitcherComponent', () => {
  let fixture: ComponentFixture<CourseSwitcherComponent>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function dropdown(): GenericDropdown | undefined {
    return fixture.debugElement.query(By.directive(GenericDropdown))?.componentInstance as
      GenericDropdown | undefined;
  }

  async function render(courses: readonly SwitchableCourse[], courseId = 'c-1'): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CourseSwitcherComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseSwitcherComponent);
    fixture.componentRef.setInput('courses', courses);
    fixture.componentRef.setInput('courseId', courseId);
    fixture.componentRef.setInput(
      'currentName',
      courses.find(course => course.id === courseId)?.name ?? 'Curso',
    );
    fixture.detectChanges();
  }

  it('names the current course on the trigger and lists only the other ones', async () => {
    await render([PROGRAMMING, DATABASES, TESTING]);

    expect(dropdown()?.label()).toBe('Programación IV');
    expect(dropdown()?.items()).toEqual([
      { id: 'c-2', label: 'Bases de Datos' },
      { id: 'c-3', label: 'Testing QA' },
    ]);
    expect(element().querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Curso');
  });

  it('names the menu after the other courses, not after the current one', async () => {
    await render([PROGRAMMING, DATABASES]);

    expect(dropdown()?.menuLabel()).toBe('Otros cursos');
  });

  it('lets the kit match the menu to the trigger and cut a long name', async () => {
    await render([PROGRAMMING, DATABASES]);

    expect(dropdown()?.matchTriggerWidth()).toBe(true);
    expect(dropdown()?.truncate()).toBe(true);
  });

  it('emits the picked course', async () => {
    await render([PROGRAMMING, DATABASES]);
    const picked: string[] = [];
    fixture.componentInstance.courseChange.subscribe(id => picked.push(id));

    dropdown()?.itemSelect.emit({ id: 'c-2', label: 'Bases de Datos' });

    expect(picked).toEqual(['c-2']);
  });

  it('shows a single course as text, with no menu to open', async () => {
    await render([PROGRAMMING]);

    expect(dropdown()).toBeUndefined();
    expect(element().querySelector('.single')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Curso: Programación IV',
    );
  });

  it('shows the name as text when no course could be listed, never an empty menu', async () => {
    await render([]);

    expect(dropdown()).toBeUndefined();
    expect(element().querySelector('.single')?.textContent).toContain('Curso');
  });
});
