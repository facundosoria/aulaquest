import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  AdminCourseCatalogService,
  CourseCatalogState,
} from '../../../../data-access/admin-course-catalog.service';
import { TeacherPanelCourseFormComponent } from './course-form.component';

const COURSES = [
  {
    id: 'c-redes',
    name: 'Redes',
    status: 'ACTIVE',
    startDate: '2026-03-02',
    endDate: '2026-07-10',
  },
  {
    id: 'c-prog',
    name: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-02',
    endDate: '2026-07-10',
  },
];

describe('TeacherPanelCourseFormComponent', () => {
  let fixture: ComponentFixture<TeacherPanelCourseFormComponent>;
  let selected: string[];
  let catalogCourses: ReturnType<typeof signal<typeof COURSES>>;
  let catalogState: ReturnType<typeof signal<CourseCatalogState>>;

  beforeEach(async () => {
    catalogCourses = signal(COURSES);
    catalogState = signal<CourseCatalogState>('ready');
    await TestBed.configureTestingModule({
      imports: [TeacherPanelCourseFormComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: catalogCourses, state: catalogState, ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelCourseFormComponent);
    selected = [];
    fixture.componentInstance.courseSelected.subscribe(course => selected.push(course));
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const input = (): HTMLInputElement => host().querySelector('app-course-picker input')!;

  function pick(name: string): void {
    input().click();
    fixture.detectChanges();
    Array.from(host().querySelectorAll<HTMLElement>('[role="option"]'))
      .find(option => option.textContent?.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  it('render_course_isPickedFromTheListOfCourses_neverTypedAsAnIdentifier', () => {
    expect(host().querySelector('app-course-picker')).not.toBeNull();
    expect(host().textContent).not.toContain('Escribir el identificador');
    expect(host().textContent).not.toContain('Identificador del curso');
  });

  it('render_course_listsTheCoursesAlphabeticallyByName', () => {
    input().click();
    fixture.detectChanges();

    expect(
      Array.from(host().querySelectorAll('[role="option"]')).map(option =>
        option.textContent?.trim(),
      ),
    ).toEqual(['Programación IV', 'Redes']);
  });

  it('render_coursesFromTheAdminOverview_areAvailableWhenTheCatalogHasNotListedThem', () => {
    fixture.componentRef.setInput('extraCourseIds', ['c-admin-alert', 'c-admin-kpi']);
    fixture.detectChanges();
    input().click();
    fixture.detectChanges();

    expect(
      Array.from(host().querySelectorAll('[role="option"]')).map(option =>
        option.textContent?.trim(),
      ),
    ).toContain('Curso sin nombre (1)');
    expect(
      Array.from(host().querySelectorAll('[role="option"]')).map(option =>
        option.textContent?.trim(),
      ),
    ).toContain('Curso sin nombre (2)');
  });

  it('typing_aPieceOfACourseId_findsNoCourse', () => {
    // GIVEN: ids are UUIDs, so matching them would let any hex fragment ("de", "ba") list a course
    input().value = 'c-prog';

    // WHEN
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();

    // THEN
    expect(host().querySelectorAll('[role="option"]').length).toBe(0);
  });

  it('render_course_keepsTheInputEnabledWhileTheCatalogIsLoading', () => {
    // GIVEN
    catalogCourses.set([]);
    catalogState.set('loading');

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(input().disabled).toBe(false);
    expect(input().placeholder).toBe('Buscar curso…');
  });

  it('render_course_saysThereAreNoCoursesOnceTheCatalogAnswersEmpty', () => {
    // GIVEN
    catalogCourses.set([]);
    catalogState.set('ready');

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(input().disabled).toBe(true);
    expect(host().querySelector('.control')?.getAttribute('title')).toBe(
      'Todavía no hay cursos para elegir.',
    );
  });

  it('render_course_chevronOpensTheFullCourseList', () => {
    const toggle = host().querySelector<HTMLButtonElement>('button.chevron-btn')!;
    toggle.click();
    fixture.detectChanges();

    expect(
      Array.from(host().querySelectorAll<HTMLElement>('[role="option"]')).map(option =>
        option.textContent?.trim(),
      ),
    ).toEqual(['Programación IV', 'Redes']);
  });

  it('render_course_saysThePanelOpensWhenACourseIsPicked', () => {
    expect(host().textContent).not.toContain('El panel se abre al elegir el curso.');
  });

  it('pick_aCourse_opensItsPanelAtOnce', () => {
    pick('Redes');

    expect(selected).toEqual(['c-redes']);
  });

  it('render_courseOnScreen_isShownByItsName', () => {
    fixture.componentRef.setInput('courseId', 'c-prog');
    fixture.detectChanges();

    expect(input().value).toBe('Programación IV');
  });

  it('pick_theCourseAlreadyOnScreen_doesNotAskForItAgain', () => {
    fixture.componentRef.setInput('courseId', 'c-redes');
    fixture.detectChanges();

    pick('Redes');

    expect(selected).toEqual([]);
  });

  it('pick_wholePlatformWhenOffered_asksForIt', () => {
    // GIVEN: a course on screen and the whole platform offered
    fixture.componentRef.setInput('allowPlatform', true);
    fixture.componentRef.setInput('courseId', 'c-redes');
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.pick('');

    // THEN
    expect(selected).toEqual(['']);
  });

  it('pick_emptyValueWhenThePlatformIsNotOffered_asksForNothing', () => {
    // GIVEN
    fixture.componentRef.setInput('courseId', 'c-redes');
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.pick('');

    // THEN
    expect(selected).toEqual([]);
  });

  it('pick_wholePlatformAlreadyOnScreen_doesNotAskForItAgain', () => {
    // GIVEN: no course, so the whole platform is on screen
    fixture.componentRef.setInput('allowPlatform', true);
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.pick('');

    // THEN
    expect(selected).toEqual([]);
  });

  it('render_course_offersTheWholePlatformFirstOnlyWhenAllowed', () => {
    // GIVEN
    fixture.componentRef.setInput('allowPlatform', true);
    fixture.detectChanges();

    // WHEN
    input().click();
    fixture.detectChanges();

    // THEN
    const options = Array.from(host().querySelectorAll('[role="option"]')).map(option =>
      (option.textContent ?? '').trim(),
    );
    expect(options[0]).toBe('Todos los cursos');
  });

  it('render_courseOnScreenOutsideTheList_isStillShownInsteadOfAnEmptyField', () => {
    fixture.componentRef.setInput('courseId', 'c-other');
    fixture.detectChanges();

    expect(input().value).toBe('Curso sin nombre');
  });
});
