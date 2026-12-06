import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CourseBaseCourse,
  CourseBaseResponse,
  CreateCourseBaseRequest,
  InstitutionResponse,
  UpdateCourseBaseRequest,
} from '../../data-access/course-base.models';
import { CourseBasesService } from '../../data-access/course-bases.service';
import { CoursesService } from '../../data-access/courses.service';
import { SubjectsPageComponent } from './subjects-page.component';

function subject(overrides: Partial<CourseBaseResponse>): CourseBaseResponse {
  return {
    id: 'subject',
    institutionId: 'institution-1',
    name: 'Materia',
    createdAt: '2026-03-01T00:00:00Z',
    active: true,
    ...overrides,
  };
}

const programming = subject({
  id: 'piv',
  name: 'Programación IV',
  shortName: 'PIV',
  shortDescription: 'Desarrollo web',
});
const databases = subject({ id: 'bd', name: 'Bases de Datos', shortName: 'BD' });
const statistics = subject({ id: 'est', name: 'Estadística', active: false });

/** A 409 problem as the backend answers it, with its contract `code`. */
function conflict(code: string): HttpErrorResponse {
  return new HttpErrorResponse({
    status: 409,
    error: { type: 'about:blank', status: 409, code, detail: 'English detail never shown' },
  });
}

class CoursesServiceStub {
  getInstitutionByName = vi.fn<(name: string) => Observable<InstitutionResponse>>(() =>
    of({ id: 'institution-1', name: 'Universidad Tecnológica Nacional' }),
  );
  createCourseBase = vi.fn<(payload: CreateCourseBaseRequest) => Observable<CourseBaseResponse>>();
}

class CourseBasesServiceStub {
  listAll = vi.fn<(institutionId: string) => Observable<CourseBaseResponse[]>>(() =>
    of([statistics, programming, databases]),
  );
  update =
    vi.fn<(id: string, payload: UpdateCourseBaseRequest) => Observable<CourseBaseResponse>>();
  deactivate = vi.fn<(id: string) => Observable<void>>(() => of(undefined));
  activate = vi.fn<(id: string) => Observable<void>>(() => of(undefined));
  listCourses = vi.fn<(id: string) => Observable<CourseBaseCourse[]>>(() => of([]));
}

function course(overrides: Partial<CourseBaseCourse>): CourseBaseCourse {
  return {
    id: 'course',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    ...overrides,
  };
}

const commission = course({ id: 'c1', settings: { displayName: 'Comisión 1' } });
const archivedCourse = course({
  id: 'c0',
  status: 'ARCHIVED',
  startDate: '2025-03-01',
  endDate: '2025-07-31',
});

describe('SubjectsPageComponent', () => {
  let fixture: ComponentFixture<SubjectsPageComponent>;
  let component: SubjectsPageComponent;
  let courses: CoursesServiceStub;
  let courseBases: CourseBasesServiceStub;

  /** @param settle waits for the first read; a test that keeps it pending skips it */
  async function render(settle = true): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [SubjectsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CoursesService, useValue: courses },
        { provide: CourseBasesService, useValue: courseBases },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(SubjectsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    if (!settle) return;
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function page(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function titles(): string[] {
    return Array.from(page().querySelectorAll('generic-disclosure .title-text')).map(
      title => title.textContent?.trim() ?? '',
    );
  }

  function visibleIds(): string[] {
    return component.visible().map(s => s.id);
  }

  beforeEach(() => {
    courses = new CoursesServiceStub();
    courseBases = new CourseBasesServiceStub();
  });

  afterEach(() => {
    document
      .querySelectorAll('generic-confirm-modal, generic-drawer')
      .forEach(node => node.remove());
  });

  describe('loading the subjects', () => {
    it('asks the subjects of the institution it looked up, the deactivated ones included', async () => {
      await render();

      expect(courses.getInstitutionByName).toHaveBeenCalledWith(
        'Universidad Tecnológica Nacional',
        {
          quiet: true,
        },
      );
      expect(courseBases.listAll).toHaveBeenCalledWith('institution-1');
      expect(component.institutionId()).toBe('institution-1');
    });

    it('shows the active subjects by name, with their status, until the filter changes', async () => {
      await render();

      expect(visibleIds()).toEqual(['bd', 'piv']);
      expect(titles()).toEqual(['Bases de Datos (BD)', 'Programación IV (PIV)']);
      expect(page().textContent).toContain('Activa');
      expect(page().textContent).not.toContain('Estadística');
    });

    it('names each subject with its short name beside it', async () => {
      await render();

      expect(component.titleOf(programming)).toBe('Programación IV (PIV)');
      expect(component.titleOf(statistics)).toBe('Estadística');
    });

    it('describes each subject under its name, or says it has no description', async () => {
      await render();

      expect(component.subtitleOf(programming)).toBe('Desarrollo web');
      expect(component.subtitleOf(databases)).toBe('Sin descripción');
    });

    it('marks the list busy while it loads', async () => {
      const pending = new Subject<CourseBaseResponse[]>();
      courseBases.listAll.mockReturnValue(pending);
      await render(false);

      expect(component.loading()).toBe(true);
      expect(page().querySelector('[aria-busy="true"]')).not.toBeNull();

      pending.next([programming]);
      pending.complete();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(component.loading()).toBe(false);
      expect(titles()).toEqual(['Programación IV (PIV)']);
    });

    it('explains a failed read and reads again on retry', async () => {
      courseBases.listAll.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      await render();

      const alert = page().querySelector('app-error-state');
      expect(alert?.textContent).toContain('No se pudieron cargar las materias');
      expect(alert?.textContent).not.toContain('500');

      component.subjectsResource.reload();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(courseBases.listAll).toHaveBeenCalledTimes(2);
      expect(page().querySelector('app-error-state')).toBeNull();
      expect(titles()).toHaveLength(2);
    });

    it('also fails clearly when the institution cannot be found', async () => {
      courses.getInstitutionByName.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 404 })),
      );
      await render();

      expect(courseBases.listAll).not.toHaveBeenCalled();
      expect(component.loadFailed()).toBe(true);
      expect(component.institutionId()).toBeNull();
    });

    it('invites to create the first subject when the institution has none', async () => {
      courseBases.listAll.mockReturnValue(of([]));
      await render();

      const empty = page().querySelector('generic-empty-state');
      expect(empty?.textContent).toContain('Todavía no hay materias');
      expect(empty?.textContent).toContain('Crear materia');
    });
  });

  describe('search and filters', () => {
    beforeEach(async () => {
      await render();
    });

    it('shows the deactivated subjects or all of them', () => {
      component.setStatus('INACTIVE');
      expect(visibleIds()).toEqual(['est']);

      component.setStatus('ALL');
      expect(visibleIds()).toEqual(['bd', 'piv', 'est']);
    });

    it('ignores a status it does not know', () => {
      component.setStatus('DELETED');

      expect(component.status()).toBe('ACTIVE');
    });

    it('searches without minding accents or case', () => {
      component.query.set('programacion');

      expect(visibleIds()).toEqual(['piv']);
    });

    it('tells a search that hides everything apart from an empty institution, and clears it', () => {
      component.query.set('química');
      fixture.detectChanges();

      expect(component.filteredOut()).toBe(true);
      expect(page().textContent).toContain('Ninguna materia coincide');
      expect(page().textContent).not.toContain('Todavía no hay materias');

      component.clearFilters();
      fixture.detectChanges();

      expect(component.query()).toBe('');
      expect(component.status()).toBe('ACTIVE');
      expect(visibleIds()).toEqual(['bd', 'piv']);
    });
    it('sorts by newest or oldest, updating the visible list', () => {
      component.subjects.set([
        subject({ id: 'older', name: 'Materia Antigua', createdAt: '2026-01-01T00:00:00Z' }),
        subject({ id: 'newer', name: 'Materia Nueva', createdAt: '2026-06-01T00:00:00Z' }),
      ]);
      fixture.detectChanges();

      component.onSortChange('NEWEST');
      fixture.detectChanges();
      expect(visibleIds()).toEqual(['newer', 'older']);

      component.onSortChange('OLDEST');
      fixture.detectChanges();
      expect(visibleIds()).toEqual(['older', 'newer']);
    });

    it('announces how many subjects are on screen', () => {
      expect(page().querySelector('[role="status"]')?.textContent).toContain(
        '2 materias en pantalla, 2 activas en total.',
      );
    });
  });

  describe('pages', () => {
    const many = Array.from({ length: 25 }, (_, index) =>
      subject({ id: `s${index}`, name: `Materia ${String(index).padStart(2, '0')}` }),
    );

    beforeEach(async () => {
      courseBases.listAll.mockReturnValue(of(many));
      await render();
    });

    it('shows 10 subjects per page', () => {
      expect(component.visible()).toHaveLength(10);
      expect(page().querySelector('generic-view-toggle')).toBeNull();
    });

    it('goes back to the first page when the search changes', () => {
      component.page.set(2);
      expect(visibleIds()[0]).toBe('s20');

      component.query.set('materia');

      expect(component.page()).toBe(0);
    });

    it('offers the pager only while the subjects do not fit in one page', () => {
      fixture.detectChanges();
      expect(page().querySelector('generic-pagination')).not.toBeNull();

      component.query.set('Materia 01');
      fixture.detectChanges();

      expect(page().querySelector('generic-pagination')).toBeNull();
    });
  });

  describe('menu of each subject', () => {
    beforeEach(async () => {
      await render();
    });

    it('offers edit and deactivate on an active subject, deactivate as dangerous', () => {
      const actions = component.actionsOf(programming);

      expect(actions.map(a => a.label)).toEqual(['Editar', 'Dar de baja']);
      expect(actions[1].danger).toBe(true);
    });

    it('only offers to reactivate a deactivated subject', () => {
      expect(component.actionsOf(statistics).map(a => a.label)).toEqual(['Reactivar']);
    });

    it('disables the menu of a subject while one of its actions is in flight', () => {
      component.busyId.set('piv');

      expect(component.actionsOf(programming).every(a => a.disabled)).toBe(true);
      expect(component.actionsOf(databases).some(a => a.disabled)).toBe(false);
    });
  });

  describe('deactivation offered only when it can be used', () => {
    it('hides "Dar de baja" on a subject that has courses, keeping "Editar"', async () => {
      courseBases.listCourses.mockImplementation(id => of(id === 'piv' ? [commission] : []));
      await render();

      expect(component.actionsOf(programming).map(a => a.label)).toEqual(['Editar']);
      expect(component.actionsOf(databases).map(a => a.label)).toEqual(['Editar', 'Dar de baja']);
    });

    it('hides "Dar de baja" while the courses of the subject are not known yet', async () => {
      courseBases.listCourses.mockReturnValue(new Subject<CourseBaseCourse[]>());
      await render(false);
      fixture.detectChanges();

      expect(component.actionsOf(programming).map(a => a.label)).toEqual(['Editar']);
    });
  });

  describe('dates of the courses of a subject', () => {
    it('writes the start and end dates of each course', async () => {
      courseBases.listCourses.mockReturnValue(of([commission]));
      await render();

      expect(component.courseDates(commission)).toBe('01/03/2026 – 31/07/2026');
    });
  });

  describe('creating a subject', () => {
    beforeEach(async () => {
      await render();
    });

    it('adds the new subject to the list and says it can be used', () => {
      const created = subject({ id: 'ana', name: 'Análisis Matemático', active: undefined });
      courses.createCourseBase.mockReturnValue(of(created));
      component.openForm();
      fixture.detectChanges();

      component.create({ institutionId: 'institution-1', name: 'Análisis Matemático' });
      fixture.detectChanges();

      expect(courses.createCourseBase).toHaveBeenCalledWith({
        institutionId: 'institution-1',
        name: 'Análisis Matemático',
      });
      expect(component.form()).toBeNull();
      expect(visibleIds()).toEqual(['ana', 'bd', 'piv']);
      expect(component.feedback()).toEqual({
        tone: 'success',
        title: 'Materia creada',
        message: 'La materia Análisis Matemático ya se puede usar para crear cursos.',
      });
    });

    it('keeps the form open and tells a taken name under its field, not above the form', () => {
      courses.createCourseBase.mockReturnValue(
        throwError(() => conflict('COURSE_BASE_NAME_TAKEN')),
      );
      component.openForm();

      component.create({ institutionId: 'institution-1', name: 'Programación IV' });
      fixture.detectChanges();

      const taken =
        'Ya existe una materia activa con ese nombre en la institución. Elegí otro nombre.';
      expect(component.form()).toBe('new');
      expect(component.saving()).toBe(false);
      expect(component.nameTakenError()).toBe(taken);
      expect(component.formError()).toBe('');
      const drawer = document.body.querySelector('app-course-base-form-modal');
      expect(drawer?.textContent).toContain(taken);
      expect(drawer?.querySelector('generic-callout')).toBeNull();
    });

    it('forgets a taken name when the form opens again', () => {
      courses.createCourseBase.mockReturnValue(
        throwError(() => conflict('COURSE_BASE_NAME_TAKEN')),
      );
      component.openForm();
      component.create({ institutionId: 'institution-1', name: 'Programación IV' });
      component.closeForm();

      component.openForm();

      expect(component.nameTakenError()).toBe('');
      expect(component.shortNameTakenError()).toBe('');
    });

    it('falls back to its own text for an unexpected failure, never the backend detail', () => {
      courses.createCourseBase.mockReturnValue(
        throwError(
          () => new HttpErrorResponse({ status: 500, error: { detail: 'NPE at line 3' } }),
        ),
      );
      component.openForm();

      component.create({ institutionId: 'institution-1', name: 'Física' });

      expect(component.formError()).not.toContain('NPE');
      expect(component.formError()).not.toBe('');
    });
  });

  describe('editing a subject', () => {
    beforeEach(async () => {
      await render();
    });

    it('opens the form with the subject, in edition', () => {
      component.onAction(programming, { id: 'edit', label: 'Editar' });

      expect(component.editing()).toEqual(programming);
    });

    it('saves the changes in place and says so', () => {
      courseBases.update.mockReturnValue(
        of({ ...programming, name: 'Programación 4', active: undefined }),
      );
      component.onAction(programming, { id: 'edit', label: 'Editar' });
      const payload: UpdateCourseBaseRequest = {
        shortName: 'PIV',
        name: 'Programación 4',
        shortDescription: '',
        longDescription: '',
      };

      component.update(payload);
      fixture.detectChanges();

      expect(courseBases.update).toHaveBeenCalledWith('piv', payload);
      expect(component.form()).toBeNull();
      expect(component.subjects().find(s => s.id === 'piv')).toMatchObject({
        name: 'Programación 4',
        active: true,
      });
      expect(component.feedback()?.title).toBe('Materia actualizada');
    });

    it('tells a short name taken by another subject', () => {
      courseBases.update.mockReturnValue(
        throwError(() => conflict('COURSE_BASE_SHORT_NAME_TAKEN')),
      );
      component.onAction(programming, { id: 'edit', label: 'Editar' });

      component.update({
        shortName: 'BD',
        name: 'Programación IV',
        shortDescription: '',
        longDescription: '',
      });

      expect(component.editing()).toEqual(programming);
      expect(component.shortNameTakenError()).toBe(
        'Ya existe una materia activa con esa sigla en la institución. Elegí otra sigla.',
      );
      expect(component.formError()).toBe('');
    });

    it('does nothing when no subject is being edited', () => {
      component.update({ shortName: '', name: 'X', shortDescription: '', longDescription: '' });

      expect(courseBases.update).not.toHaveBeenCalled();
    });

    it('does not close the form while it saves', () => {
      courseBases.update.mockReturnValue(new Subject<CourseBaseResponse>());
      component.onAction(programming, { id: 'edit', label: 'Editar' });
      component.update({ shortName: 'PIV', name: 'P', shortDescription: '', longDescription: '' });

      component.closeForm();

      expect(component.form()).not.toBeNull();
    });
  });

  describe('deactivating a subject', () => {
    beforeEach(async () => {
      await render();
      component.onAction(programming, { id: 'deactivate', label: 'Dar de baja' });
      fixture.detectChanges();
    });

    it('asks first, naming the subject and what happens to its courses', () => {
      expect(component.confirmOpen()).toBe(true);
      expect(courseBases.deactivate).not.toHaveBeenCalled();
      expect(document.body.textContent).toContain('¿Dar de baja esta materia?');
      expect(document.body.textContent).toContain(
        '«Programación IV» dejará de ofrecerse al crear un curso.',
      );
    });

    it('moves the subject out of the active ones once confirmed', () => {
      component.confirmDeactivate();
      fixture.detectChanges();

      expect(courseBases.deactivate).toHaveBeenCalledWith('piv');
      expect(component.confirmOpen()).toBe(false);
      expect(visibleIds()).toEqual(['bd']);
      expect(component.subjects().find(s => s.id === 'piv')?.active).toBe(false);
      expect(component.feedback()).toMatchObject({
        tone: 'success',
        title: 'Materia dada de baja',
      });
    });

    it('explains that any course, even archived, blocks it and keeps the subject active', () => {
      courseBases.deactivate.mockReturnValue(throwError(() => conflict('COURSE_BASE_HAS_COHORTS')));

      component.confirmDeactivate();
      fixture.detectChanges();

      expect(component.confirmOpen()).toBe(false);
      expect(visibleIds()).toEqual(['bd', 'piv']);
      expect(component.feedback()).toEqual({
        tone: 'danger',
        title: 'No se pudo dar de baja la materia',
        message:
          'Esta materia tiene cursos, incluso archivados, y no se puede dar de baja. Solo se puede dar de baja una materia sin cursos.',
      });
      expect(page().querySelector('generic-callout')?.textContent).toContain('incluso archivados');
    });

    it('warns before confirming that archived courses also block it', () => {
      expect(document.body.textContent).toContain(
        'Solo se puede dar de baja una materia que no tenga cursos, ni siquiera archivados.',
      );
    });

    it('keeps the confirmation while the request is in flight and can be cancelled afterwards', () => {
      const pending = new Subject<void>();
      courseBases.deactivate.mockReturnValue(pending);

      component.confirmDeactivate();
      component.cancelDeactivate();

      expect(component.confirmOpen()).toBe(true);
      expect(component.busyId()).toBe('piv');

      pending.error(new HttpErrorResponse({ status: 500 }));

      expect(component.busyId()).toBeNull();
      expect(component.confirmOpen()).toBe(false);
    });

    it('closes without calling the backend when cancelled', () => {
      component.cancelDeactivate();

      expect(component.confirmOpen()).toBe(false);
      expect(component.toDeactivate()).toBeNull();
      expect(courseBases.deactivate).not.toHaveBeenCalled();
    });
  });

  describe('reactivating a subject', () => {
    beforeEach(async () => {
      await render();
      component.setStatus('INACTIVE');
    });

    it('reactivates it right away, since it can be undone', () => {
      component.onAction(statistics, { id: 'activate', label: 'Reactivar' });

      expect(courseBases.activate).toHaveBeenCalledWith('est');
      expect(visibleIds()).toEqual([]);
      expect(component.feedback()?.message).toBe(
        '«Estadística» se vuelve a ofrecer al crear un curso.',
      );
    });

    it('tells when another active subject took its name meanwhile', () => {
      courseBases.activate.mockReturnValue(throwError(() => conflict('COURSE_BASE_NAME_TAKEN')));

      component.onAction(statistics, { id: 'activate', label: 'Reactivar' });

      expect(visibleIds()).toEqual(['est']);
      expect(component.feedback()).toMatchObject({
        tone: 'danger',
        title: 'No se pudo reactivar la materia',
      });
    });

    it('recognizes a taken name sent only in the problem type by older services', () => {
      courseBases.activate.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { type: 'https://tpi/errors/course-base-name-taken', status: 409 },
            }),
        ),
      );

      component.onAction(statistics, { id: 'activate', label: 'Reactivar' });

      expect(component.feedback()?.message).toBe(
        'Ya existe una materia activa con ese nombre en la institución. Elegí otro nombre.',
      );
    });
  });

  describe('courses inside each subject', () => {
    /** @param id a subject on screen @returns the text of its container */
    function container(id: string): string {
      const index = visibleIds().indexOf(id);
      const item = page().querySelectorAll('ul.list > li')[index];
      return item?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    }

    beforeEach(() => {
      courseBases.listCourses.mockImplementation(id =>
        of(id === 'piv' ? [commission, archivedCourse] : []),
      );
    });

    it('reads the courses of every subject on screen', async () => {
      await render();

      expect(courseBases.listCourses.mock.calls.map(([id]) => id).sort()).toEqual(['bd', 'piv']);
      expect(component.coursesOf(programming)?.map(item => item.id)).toEqual(['c1', 'c0']);
      expect(component.coursesOf(databases)).toEqual([]);
    });

    it('lists the courses inside their subject with their status', async () => {
      await render();

      const programmingBox = container('piv');
      expect(programmingBox).toContain('2 cursos');
      expect(programmingBox).toContain('Comisión 1');
      expect(programmingBox).toContain('Activo');
      expect(programmingBox).toContain('Archivado');
      expect(container('bd')).toContain('0 cursos');
      expect(container('bd')).toContain('Esta materia todavía no tiene cursos.');
    });

    it('counts a single course in singular', async () => {
      courseBases.listCourses.mockImplementation(id => of(id === 'bd' ? [commission] : []));
      await render();

      expect(component.courseCountLabel(databases)).toBe('1 curso');
    });

    it('names a course without display name after its subject', async () => {
      await render();

      expect(component.courseName(commission)).toBe('Comisión 1');
      expect(component.courseName(archivedCourse)).toBe('Programación IV');
    });

    it('colours the status of each course and writes its dates', async () => {
      await render();

      expect(container('piv')).toContain('01/03/2026 – 31/07/2026');
      expect(component.courseTone(commission)).toBe('success');
      expect(component.courseTone(course({ status: 'DRAFT' }))).toBe('gold');
      expect(component.courseTone(archivedCourse)).toBe('neutral');
    });

    it('shows each subject closed with its status and count, and opens it to show its courses', async () => {
      await render();
      const index = visibleIds().indexOf('piv');
      const disclosure = page().querySelectorAll('generic-disclosure')[index];
      const toggle = disclosure.querySelector<HTMLButtonElement>('button.toggle')!;
      const badges = Array.from(disclosure.querySelectorAll('[disclosureBadges]')).map(badge =>
        badge.textContent?.trim(),
      );

      expect(badges).toEqual(['Activa', '2 cursos']);
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(disclosure.querySelector('.body')?.hasAttribute('hidden')).toBe(true);

      toggle.click();
      fixture.detectChanges();

      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(disclosure.querySelector('.body')?.hasAttribute('hidden')).toBe(false);
      expect(disclosure.querySelectorAll('ul.course-list > li').length).toBe(2);
    });

    it('offers the actions of each subject in its row menu', async () => {
      await render();

      const menus = Array.from(page().querySelectorAll('generic-disclosure generic-dropdown'));
      expect(menus.length).toBe(2);
    });

    it('links every course to its general tab', async () => {
      await render();

      const links = Array.from(page().querySelectorAll<HTMLAnchorElement>('ul.course-list a'));
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        '/courses/c1/general',
        '/courses/c0/general',
      ]);
    });

    it('opens a course inside the app on a plain click', async () => {
      await render();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const click = new MouseEvent('click', { button: 0, cancelable: true });

      component.openCourse(click, commission);

      expect(click.defaultPrevented).toBe(true);
      expect(navigate).toHaveBeenCalledWith(['/courses', 'c1', 'general']);
    });

    it('lets the browser open a course in a new tab with a modifier key', async () => {
      await render();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const click = new MouseEvent('click', { button: 0, ctrlKey: true, cancelable: true });

      component.openCourse(click, commission);

      expect(click.defaultPrevented).toBe(false);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('reads the courses of the subjects a new filter shows', async () => {
      await render();
      courseBases.listCourses.mockClear();

      component.setStatus('ALL');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(courseBases.listCourses.mock.calls.map(([id]) => id).sort()).toEqual([
        'bd',
        'est',
        'piv',
      ]);
    });

    it('keeps the courses already read when an edit leaves the same subjects on screen', async () => {
      courseBases.update.mockReturnValue(of({ ...programming, shortDescription: 'Angular' }));
      await render();
      courseBases.listCourses.mockClear();

      component.openForm(programming);
      component.update({
        shortName: 'PIV',
        name: 'Programación IV',
        shortDescription: 'Angular',
        longDescription: '',
      });
      fixture.detectChanges();
      await fixture.whenStable();

      expect(courseBases.listCourses).not.toHaveBeenCalled();
      expect(component.coursesOf(programming)?.length).toBe(2);
    });

    it('explains when the courses could not be read and reads them again on retry', async () => {
      courseBases.listCourses.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      await render();

      expect(component.coursesFailed()).toBe(true);
      expect(page().textContent).toContain('No pudimos cargar los cursos');
      expect(container('bd')).toContain('No pudimos cargar los cursos de esta materia.');
      expect(visibleIds()).toEqual(['bd', 'piv']);

      courseBases.listCourses.mockReturnValue(of([]));
      const retry = Array.from(page().querySelectorAll('generic-callout button')).find(button =>
        button.textContent?.includes('Reintentar'),
      ) as HTMLButtonElement;
      retry.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(component.coursesFailed()).toBe(false);
      expect(component.coursesOf(databases)).toEqual([]);
    });

    it('keeps the courses of the other subjects when one of them fails', async () => {
      courseBases.listCourses.mockImplementation(id =>
        id === 'bd'
          ? throwError(() => new HttpErrorResponse({ status: 500 }))
          : of([commission, archivedCourse]),
      );
      await render();

      expect(component.coursesFailed()).toBe(true);
      expect(component.coursesFailedOf(databases)).toBe(true);
      expect(component.coursesFailedOf(programming)).toBe(false);
      expect(container('bd')).toContain('No pudimos cargar los cursos de esta materia.');
      expect(container('piv')).toContain('Comisión 1');
      expect(container('piv')).toContain('2 cursos');
    });
  });
});
