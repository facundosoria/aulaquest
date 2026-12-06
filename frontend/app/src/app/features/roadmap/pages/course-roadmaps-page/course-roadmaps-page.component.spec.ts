import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, RouterOutlet } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { mockOverlayLayout } from '../../../../core/a11y/testing/overlay-focus-test-helpers';
import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ToastService } from '../../../../core/services/toast.service';
import type { CourseRoadmap } from '../../data-access/course-roadmaps/course-roadmaps.models';
import {
  RecoveryEventsService,
  type RecoveryStreamEvent,
} from '../../data-access/recovery/recovery-events.service';
import { CourseRoadmapsPageComponent } from './course-roadmaps-page.component';

@Component({
  selector: 'app-course-shell-stub',
  imports: [RouterOutlet],
  template: '<router-outlet />',
})
class CourseShellStub {}

const LIST_URL = '/api/roadmap/courses/c-1/roadmaps';
const SETTINGS_URL = '/api/roadmap/courses/c-1/settings';
const GROUPS_URL = '/api/course/course-cohorts/c-1/groups';

/** Groups of the course in Courses (HU-61, T-61.3). */
const GROUPS = [
  { id: 'g-1', courseCohortId: 'c-1', name: '2W1' },
  { id: 'g-2', courseCohortId: 'c-1', name: '2W2' },
];

const PRIMARY: CourseRoadmap = {
  roadmapId: 'r-1',
  courseId: 'c-1',
  name: 'Roadmap principal',
  isPrimary: true,
  progressScope: 'COURSE',
  archived: false,
  createdAt: '2026-10-01T00:00:00Z',
  visibleToAll: true,
  groupIds: [],
};
const PRACTICE: CourseRoadmap = {
  ...PRIMARY,
  roadmapId: 'r-2',
  name: 'Práctico',
  isPrimary: false,
  progressScope: 'ROADMAP',
  createdAt: '2026-10-02T00:00:00Z',
};
const OWN_PRACTICE: CourseRoadmap = { ...PRACTICE, sectionSource: 'OWN' };

function envelope<T>(data: T): { data: T; success: boolean; timestamp: string } {
  return { data, success: true, timestamp: '2026-10-16T00:00:00Z' };
}

function problem(code: string): { type: string; title: string } {
  return { type: `https://tpi.utn.frc/errors/${code}`, title: code };
}

describe('CourseRoadmapsPageComponent (T-57.3)', () => {
  let harness: RouterTestingHarness;
  let http: HttpTestingController;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  const logger = { error: vi.fn() };
  let emitStreamEvent: (type: RecoveryStreamEvent) => void;
  const unsubscribeStream = vi.fn<() => void>();
  const courseStream = {
    subscribe: vi.fn(
      (_courseCohortId: string, listener: (type: RecoveryStreamEvent) => void): (() => void) => {
        emitStreamEvent = listener;
        return unsubscribeStream;
      },
    ),
  };

  beforeEach(() => {
    mockOverlayLayout();
    localStorage.clear();
    logger.error.mockClear();
    courseStream.subscribe.mockClear();
    unsubscribeStream.mockClear();
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        { provide: LoggerService, useValue: logger },
        { provide: RecoveryEventsService, useValue: courseStream },
        provideRouter([
          {
            path: 'teacher/course/:id',
            component: CourseShellStub,
            children: [{ path: 'roadmaps', component: CourseRoadmapsPageComponent }],
          },
        ]),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
    localStorage.clear();
  });

  const page = (): HTMLElement => harness.routeNativeElement ?? document.createElement('div');
  const component = (): CourseRoadmapsPageComponent =>
    harness.fixture.debugElement.query(
      debug => debug.componentInstance instanceof CourseRoadmapsPageComponent,
    ).componentInstance as CourseRoadmapsPageComponent;

  async function settle(): Promise<void> {
    await harness.fixture.whenStable();
    harness.detectChanges();
  }

  async function open(
    roadmaps: CourseRoadmap[] | 'error',
    allowed = true,
    groups: typeof GROUPS | 'error' = GROUPS,
  ): Promise<void> {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/teacher/course/c-1/roadmaps');
    harness.detectChanges();
    const list = http.expectOne(LIST_URL);
    if (roadmaps === 'error') {
      list.flush(problem('internal'), { status: 500, statusText: 'Server Error' });
    } else {
      list.flush(envelope(roadmaps));
    }
    http
      .expectOne(SETTINGS_URL)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: allowed }));
    const groupsRead = http.expectOne(GROUPS_URL);
    if (groups === 'error') {
      groupsRead.flush(problem('internal'), { status: 503, statusText: 'Unavailable' });
    } else {
      groupsRead.flush(groups);
    }
    await settle();
  }

  /** Native button (or button-styled link) whose accessible name or text matches. */
  function control(name: string): HTMLElement | undefined {
    return Array.from(page().querySelectorAll<HTMLElement>('button, a')).find(
      el => (el.getAttribute('aria-label') ?? el.textContent ?? '').trim() === name,
    );
  }

  function click(name: string): void {
    const el = control(name);
    if (!el) throw new Error(`no control named "${name}"`);
    el.click();
    harness.detectChanges();
  }

  /** Submits a form the way Enter or its submit button does. */
  function submit(selector: string): void {
    const form = page().querySelector(selector);
    if (!form) throw new Error(`no form ${selector}`);
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    harness.detectChanges();
  }

  /** Answers the list read a change asks for (a pending read keeps `whenStable` waiting). */
  async function expectReload(roadmaps: CourseRoadmap[]): Promise<void> {
    harness.detectChanges();
    http.expectOne(LIST_URL).flush(envelope(roadmaps));
    await settle();
  }

  it('lists the roadmaps with the primary badge, the XP mode and available actions', async () => {
    await open([PRIMARY, PRACTICE]);
    const text = page().textContent ?? '';

    expect(text).toContain('Roadmap principal');
    expect(text).toContain('Práctico');
    expect(page().querySelector('generic-badge')?.textContent).toContain('Principal');
    expect(text).toContain('Suma al curso');
    expect(text).toContain('XP propio');
    expect(control('Hacer principal Práctico')).toBeDefined();
    // Only the primary roadmap has the primary badge or hides the make-primary action.
    expect(control('Hacer principal Roadmap principal')).toBeUndefined();
    expect(control('Editar Roadmap principal')).toBeDefined();
  });

  it('reads the list and the multiple-roadmaps switch again when the course streams roadmaps_changed', async () => {
    await open([PRIMARY], false);
    expect(courseStream.subscribe).toHaveBeenCalledWith('c-1', expect.any(Function));

    emitStreamEvent('roadmaps_changed');
    // Not `settle()`: the page waits for the two reads it just asked for, and they are answered below.
    harness.detectChanges();

    http.expectOne(LIST_URL).flush(envelope([PRIMARY, PRACTICE]));
    http
      .expectOne(SETTINGS_URL)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: true }));
    await settle();

    expect(
      component()
        .roadmaps()
        .map(roadmap => roadmap.roadmapId),
    ).toEqual(['r-1', 'r-2']);
    expect(component().allowMultiple()).toBe(true);
  });

  it('ignores the stream events that are not about roadmaps', async () => {
    await open([PRIMARY]);

    emitStreamEvent('badges_changed');
    emitStreamEvent('progress_changed');
    harness.detectChanges();

    http.expectNone(LIST_URL);
    http.expectNone(SETTINGS_URL);
  });

  it('closes its stream subscription when the page goes away', async () => {
    await open([PRIMARY]);

    harness.fixture.destroy();

    expect(unsubscribeStream).toHaveBeenCalled();
  });

  it('links each roadmap to its map with ?roadmap=<id>', async () => {
    await open([PRIMARY, PRACTICE]);

    const link = control('Abrir mapa de Práctico');
    expect(link?.getAttribute('href')).toBe('/roadmap/teacher/course/c-1/map?roadmap=r-2');
  });

  it('links to the roadmap setup page for this course', async () => {
    await open([]);
    expect(control('Configurar roadmaps')?.getAttribute('href')).toBe(
      '/roadmap/teacher/course/c-1/roadmaps/setup',
    );
  });

  it('shows the empty state, which offers to create the first roadmap', async () => {
    await open([], false);

    expect(page().querySelector('generic-empty-state')?.textContent).toContain(
      'Este curso todavía no tiene roadmaps',
    );
    expect(control('Crear el primer roadmap')).toBeDefined();
  });

  it('shows the error state with a retry that reads the list again', async () => {
    await open('error');

    expect(page().textContent).toContain('No se pudieron cargar los roadmaps');
    // The failed read replaces the list: it is said politely, not just drawn.
    expect(page().querySelector('generic-empty-state')?.getAttribute('role')).toBe('status');
    click('Reintentar');
    await expectReload([PRIMARY]);

    expect(page().textContent).toContain('Roadmap principal');
  });

  it('still manages the roadmaps of an archived course, and says what stays blocked', async () => {
    await open([
      { ...PRIMARY, archived: true },
      { ...PRACTICE, archived: true },
    ]);

    // An archived course no longer locks the roadmaps themselves: only their content is blocked.
    expect(page().querySelector('generic-callout')?.textContent).toContain('Curso archivado');
    expect(control('Abrir mapa de Práctico')).toBeDefined();
    expect(control('Editar Práctico')).toBeDefined();
    expect(control('Hacer principal Práctico')).toBeDefined();
    expect(page().querySelector<HTMLInputElement>('input[role="switch"]')?.disabled).toBe(false);
    expect(control('Nuevo roadmap')).toBeDefined();
  });

  it('turns the setting with PUT /settings and keeps the answer', async () => {
    await open([PRIMARY], false);

    page().querySelector<HTMLInputElement>('input[role="switch"]')?.click();
    harness.detectChanges();
    const request = http.expectOne(SETTINGS_URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ multipleRoadmapsAllowed: true });
    request.flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: true }));
    await settle();

    expect(component().allowMultiple()).toBe(true);
    expect(toast.success).toHaveBeenCalled();
    expect(control('Nuevo roadmap')).toBeDefined();
  });

  it('reads the setting quietly and shows its failure next to the switch, once', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/teacher/course/c-1/roadmaps');
    harness.detectChanges();
    http.expectOne(LIST_URL).flush(envelope([PRIMARY]));
    const settings = http.expectOne(SETTINGS_URL);
    expect(settings.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    settings.flush(problem('internal'), { status: 500, statusText: 'Server Error' });
    http.expectOne(GROUPS_URL).flush(GROUPS);
    await settle();

    expect(page().textContent).toContain('No se pudo leer el ajuste del curso');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('sends the change of the setting without the global toast: the page explains it', async () => {
    await open([PRIMARY], false);

    page().querySelector<HTMLInputElement>('input[role="switch"]')?.click();
    harness.detectChanges();
    const request = http.expectOne(SETTINGS_URL);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: true }));
    await settle();
  });

  it('puts the switch back when the change fails', async () => {
    await open([PRIMARY], false);

    page().querySelector<HTMLInputElement>('input[role="switch"]')?.click();
    harness.detectChanges();
    http
      .expectOne(SETTINGS_URL)
      .flush(problem('course.archived'), { status: 409, statusText: 'Conflict' });
    await expectReload([PRIMARY]);

    expect(component().allowMultiple()).toBe(false);
    expect(component().readOnly()).toBe(true);
    expect(toast.error).toHaveBeenCalledWith(
      'El curso está archivado: sus roadmaps son de solo lectura.',
    );
  });

  it('asks to turn the setting on instead of offering a second roadmap', async () => {
    await open([PRIMARY], false);

    expect(control('Nuevo roadmap')).toBeUndefined();
    expect(page().textContent).toContain('activá «Permitir varios roadmaps»');
    expect(page().querySelector('app-help-hint')).toBeTruthy();
  });

  it('creates a roadmap with POST and reads the list again', async () => {
    await open([PRIMARY]);

    click('Nuevo roadmap');
    const createPanel = page().querySelector('.create-panel');
    expect(createPanel?.querySelector('.create-name')).toBeTruthy();
    expect(createPanel?.querySelector('.create-hint')).toBeTruthy();
    expect(createPanel?.querySelector('.form-actions')).toBeTruthy();
    expect(getComputedStyle(createPanel!).display).toBe('grid');
    component().createName.set('  Práctico  ');
    submit('form.create-panel');
    const request = http.expectOne(LIST_URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ name: 'Práctico', sectionSource: 'OWN' });
    request.flush(envelope(PRACTICE));
    await expectReload([PRIMARY, PRACTICE]);

    expect(page().textContent).toContain('Práctico');
    expect(toast.success).toHaveBeenCalledWith('Se creó «Práctico».');
  });

  it('checks the name before calling the backend', async () => {
    await open([PRIMARY]);

    click('Nuevo roadmap');
    submit('form.create-panel');

    expect(page().textContent).toContain('Escribí un nombre para el roadmap.');
  });

  it('shows a taken name at the field', async () => {
    await open([PRIMARY]);

    click('Nuevo roadmap');
    component().createName.set('Roadmap principal');
    submit('form.create-panel');
    http
      .expectOne(LIST_URL)
      .flush(problem('roadmap.name-taken'), { status: 409, statusText: 'Conflict' });
    await settle();

    expect(component().createError()).toBe(
      'Ya hay un roadmap con ese nombre en el curso. Elegí otro.',
    );
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('reads the setting again when the backend refuses a second roadmap', async () => {
    await open([PRIMARY]);

    click('Nuevo roadmap');
    component().createName.set('Práctico');
    submit('form.create-panel');
    http
      .expectOne(LIST_URL)
      .flush(problem('roadmap.multiple-not-allowed'), { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    http
      .expectOne(SETTINGS_URL)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false }));
    await expectReload([PRIMARY]);

    expect(toast.error).toHaveBeenCalledWith(
      'Este curso no admite varios roadmaps. Activá «Permitir varios roadmaps» y probá de nuevo.',
    );
  });

  it('makes a roadmap primary with PATCH is_primary and reads the list again', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Hacer principal Práctico');
    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ isPrimary: true });
    request.flush(envelope({ ...PRACTICE, isPrimary: true }));
    await expectReload([
      { ...PRACTICE, isPrimary: true },
      { ...PRIMARY, isPrimary: false },
    ]);

    expect(control('Hacer principal Roadmap principal')).toBeDefined();
  });

  it('hides a roadmap from students with PATCH is_hidden, a toast and a reload', async () => {
    await open([PRIMARY, PRACTICE]);

    expect(control('Ocultar Roadmap principal a alumnos')).toBeUndefined();
    expect(page().textContent).not.toContain('Oculto a alumnos');
    click('Ocultar Práctico a alumnos');
    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ isHidden: true });
    request.flush(envelope({ ...PRACTICE, isHidden: true }));
    await expectReload([PRIMARY, { ...PRACTICE, isHidden: true }]);

    expect(page().textContent).toContain('Oculto a alumnos');
    expect(control('Ocultar Práctico a alumnos')).toBeUndefined();
    expect(control('Mostrar Práctico a alumnos')).toBeDefined();
  });

  it('shows a hidden roadmap again with is_hidden false', async () => {
    await open([PRIMARY, { ...PRACTICE, isHidden: true }]);

    click('Mostrar Práctico a alumnos');
    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.body).toEqual({ isHidden: false });
    request.flush(envelope(PRACTICE));
    await expectReload([PRIMARY, PRACTICE]);

    expect(page().textContent).not.toContain('Oculto a alumnos');
  });

  it('still offers the visibility action on an archived course', async () => {
    await open([
      { ...PRIMARY, archived: true },
      { ...PRACTICE, archived: true },
    ]);

    // An archived course no longer locks the roadmaps themselves: only their content is blocked.
    expect(control('Ocultar Práctico a alumnos')).toBeDefined();
  });

  it('archives a non-primary roadmap after confirming, with POST archive and a reload', async () => {
    await open([PRIMARY, PRACTICE]);

    expect(control('Archivar Roadmap principal')).toBeUndefined();
    click('Archivar Práctico');
    expect(component().archiveTarget()).toEqual(PRACTICE);
    component().confirmArchive();
    const request = http.expectOne('/api/roadmap/roadmaps/r-2/archive');
    expect(request.request.method).toBe('POST');
    request.flush(null, { status: 204, statusText: 'No Content' });
    await expectReload([PRIMARY]);

    expect(component().archiveTarget()).toBeUndefined();
  });

  it('does not archive when the confirmation is cancelled', async () => {
    await open([PRIMARY, PRACTICE]);

    component().askArchive(PRACTICE);
    component().archiveTarget.set(undefined);
    component().confirmArchive();
    http.expectNone('/api/roadmap/roadmaps/r-2/archive');
  });

  it('renames and changes the XP mode in one PATCH, sending only what changed', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Editar Práctico');
    component().editName.set('Práctico 2');
    component().editScope.set('COURSE');
    harness.detectChanges();
    submit('form.edit-form');
    const request = http.expectOne('/api/roadmap/roadmaps/r-2');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ name: 'Práctico 2', progressScope: 'COURSE' });
    request.flush(envelope({ ...PRACTICE, name: 'Práctico 2', progressScope: 'COURSE' }));
    await expectReload([PRIMARY, { ...PRACTICE, name: 'Práctico 2', progressScope: 'COURSE' }]);

    expect(component().editOpen()).toBe(false);
  });

  it('closes the edit drawer at once when nothing was changed', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Editar Práctico');
    component().closeEdit();

    expect(component().confirmEditDiscard()).toBe(false);
    expect(component().editOpen()).toBe(false);
  });

  it('asks before the edit drawer drops unsaved changes, and keeps them to go on', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Editar Práctico');
    component().editName.set('Práctico 2');
    harness.detectChanges();
    component().closeEdit();

    expect(component().confirmEditDiscard()).toBe(true);
    expect(component().editOpen()).toBe(true);

    component().resolveEditDiscard(false);
    expect(component().editOpen()).toBe(true);
    expect(component().editName()).toBe('Práctico 2');

    component().closeEdit();
    component().resolveEditDiscard(true);
    expect(component().editOpen()).toBe(false);
  });

  it('explains in the edit drawer that the XP mode applies from now on', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Editar Práctico');

    expect(page().textContent).toContain('El cambio rige desde ahora');
  });

  describe('who sees each roadmap (HU-61, T-61.3)', () => {
    const FOR_2W1: CourseRoadmap = { ...PRACTICE, visibleToAll: false, groupIds: ['g-1'] };

    /** Checkbox of one group in the edit drawer, by its visible name. */
    function groupBox(name: string): HTMLInputElement {
      const box = Array.from(page().querySelectorAll('generic-checkbox')).find(
        host => host.textContent?.trim() === name,
      );
      const input = box?.querySelector<HTMLInputElement>('input');
      if (!input) throw new Error(`no group checkbox "${name}"`);
      return input;
    }

    it('says in the list who sees each roadmap: everyone or its groups by name', async () => {
      await open([PRIMARY, { ...FOR_2W1, groupIds: ['g-1', 'g-2'] }]);
      const rows = page().querySelectorAll('tbody tr');

      expect(page().querySelector('thead')?.textContent).toContain('Lo ven');
      expect(rows[0].textContent).toContain('Todos los alumnos');
      expect(rows[1].textContent).toContain('2W1, 2W2');
    });

    it('shows that a hidden roadmap is not visible to students', async () => {
      await open([PRIMARY, { ...PRACTICE, isHidden: true }]);

      const row = page().querySelectorAll('tbody tr')[1];
      expect(row.textContent).toContain('Oculto a alumnos');
      expect(row.textContent).toContain('Ningún alumno (oculto)');
      expect(row.textContent).not.toContain('Todos los alumnos');
    });

    it('reads a backend without HU-61 (no visible_to_all nor group_ids) as for everyone', async () => {
      const { visibleToAll: _all, groupIds: _ids, ...older } = PRACTICE;
      await open([PRIMARY, older]);

      expect(page().querySelectorAll('tbody tr')[1].textContent).toContain('Todos los alumnos');
      click('Editar Práctico');
      expect(component().editAudience()).toBe('all');
    });

    it('says how many groups there are while Courses does not give their names', async () => {
      await open([PRIMARY, FOR_2W1], true, 'error');

      expect(page().querySelectorAll('tbody tr')[1].textContent).toContain('Comisiones: 1');
    });

    it('shows the audience in the cards too', async () => {
      await open([PRIMARY, FOR_2W1]);

      component().viewMode.set('cards');
      await settle();

      expect(page().querySelectorAll('.cards > li')[1].textContent).toContain('Lo ven: 2W1');
    });

    it('opens the drawer with the saved groups checked', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');

      expect(component().editAudience()).toBe('groups');
      expect(groupBox('2W1').checked).toBe(true);
      expect(groupBox('2W2').checked).toBe(false);
    });

    it('assigns groups with PUT /groups only, since the name and XP mode did not change', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      groupBox('2W2').click();
      harness.detectChanges();
      submit('form.edit-form');
      const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
      expect(request.request.method).toBe('PUT');
      expect(request.request.body).toEqual({ all: false, groupIds: ['g-1', 'g-2'] });
      request.flush(envelope({ ...FOR_2W1, groupIds: ['g-1', 'g-2'] }));
      await expectReload([PRIMARY, { ...FOR_2W1, groupIds: ['g-1', 'g-2'] }]);

      expect(component().editOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('Se guardó «Práctico».');
    });

    it('marks a roadmap for everyone again', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      component().editAudience.set('all');
      harness.detectChanges();
      submit('form.edit-form');
      const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
      expect(request.request.body).toEqual({ all: true, groupIds: [] });
      request.flush(envelope(PRACTICE));
      await expectReload([PRIMARY, PRACTICE]);
    });

    it('saves the name first and then the groups when both change', async () => {
      await open([PRIMARY, PRACTICE]);

      click('Editar Práctico');
      component().editName.set('Práctico 2W1');
      component().editAudience.set('groups');
      harness.detectChanges();
      groupBox('2W1').click();
      harness.detectChanges();
      submit('form.edit-form');
      http
        .expectOne('/api/roadmap/roadmaps/r-2')
        .flush(envelope({ ...PRACTICE, name: 'Práctico 2W1' }));
      const groups = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
      expect(groups.request.body).toEqual({ all: false, groupIds: ['g-1'] });
      groups.flush(envelope({ ...FOR_2W1, name: 'Práctico 2W1' }));
      await expectReload([PRIMARY, { ...FOR_2W1, name: 'Práctico 2W1' }]);

      expect(toast.success).toHaveBeenCalledWith('Se guardó «Práctico 2W1».');
    });

    it('does not call the backend when the saved groups are picked again', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      submit('form.edit-form');

      expect(component().editOpen()).toBe(false);
    });

    it('asks for a group before calling the backend', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      groupBox('2W1').click();
      harness.detectChanges();
      submit('form.edit-form');

      const error = page().querySelector('.groups-error');
      expect(error?.textContent).toContain('Elegí al menos un grupo');
      expect(error?.getAttribute('role')).toBe('alert');
      expect(page().querySelector('.groups-field')?.getAttribute('aria-describedby')).toBe(
        'groups-error',
      );
      expect(component().editOpen()).toBe(true);
    });

    it('shows a group that no longer exists at the field and reads the groups again', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      groupBox('2W2').click();
      harness.detectChanges();
      submit('form.edit-form');
      http
        .expectOne('/api/roadmap/roadmaps/r-2/groups')
        .flush(problem('roadmap.group-unknown'), { status: 400, statusText: 'Bad Request' });
      harness.detectChanges();
      http.expectOne(GROUPS_URL).flush([GROUPS[0]]);
      await expectReload([PRIMARY, FOR_2W1]);

      expect(page().querySelector('.groups-error')?.textContent).toContain(
        'Uno de los grupos ya no existe',
      );
      expect(toast.error).not.toHaveBeenCalled();
      expect(component().editOpen()).toBe(true);
    });

    describe('a group deleted in Courses never blocks the roadmap', () => {
      const WITH_DELETED: CourseRoadmap = { ...FOR_2W1, groupIds: ['g-1', 'g-9'] };
      const ONLY_DELETED: CourseRoadmap = { ...FOR_2W1, groupIds: ['g-9'] };

      it('names the groups that still exist and counts the deleted ones in the list', async () => {
        await open([PRIMARY, WITH_DELETED, { ...ONLY_DELETED, roadmapId: 'r-3', name: 'Otro' }]);
        const rows = page().querySelectorAll('tbody tr');

        expect(rows[1].textContent).toContain('2W1 (borradas: 1)');
        expect(rows[2].textContent).toContain('Comisiones borradas: 1');
      });

      it('says in the drawer that a deleted group goes away on save', async () => {
        await open([PRIMARY, WITH_DELETED]);

        click('Editar Práctico');

        expect(page().querySelector('.groups-note')?.textContent).toContain(
          'Comisiones asignadas que ya no existen en el curso: 1. Se quitan al guardar.',
        );
      });

      it('saves only the groups that still exist, so the roadmap is never stuck', async () => {
        await open([PRIMARY, WITH_DELETED]);

        click('Editar Práctico');
        submit('form.edit-form');
        const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
        expect(request.request.body).toEqual({ all: false, groupIds: ['g-1'] });
        request.flush(envelope(FOR_2W1));
        await expectReload([PRIMARY, FOR_2W1]);

        expect(component().editOpen()).toBe(false);
      });

      it('asks for a group that exists when only deleted ones were assigned', async () => {
        await open([PRIMARY, ONLY_DELETED]);

        click('Editar Práctico');
        submit('form.edit-form');
        expect(page().querySelector('.groups-error')?.textContent).toContain(
          'Elegí al menos un grupo',
        );

        groupBox('2W2').click();
        harness.detectChanges();
        submit('form.edit-form');
        const request = http.expectOne('/api/roadmap/roadmaps/r-2/groups');
        expect(request.request.body).toEqual({ all: false, groupIds: ['g-2'] });
        request.flush(envelope({ ...FOR_2W1, groupIds: ['g-2'] }));
        await expectReload([PRIMARY, { ...FOR_2W1, groupIds: ['g-2'] }]);
      });
    });

    it('reads the list again when the name was saved but Courses failed the groups', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      component().editName.set('Práctico nuevo');
      groupBox('2W2').click();
      harness.detectChanges();
      submit('form.edit-form');
      http
        .expectOne('/api/roadmap/roadmaps/r-2')
        .flush(envelope({ ...FOR_2W1, name: 'Práctico nuevo' }));
      http
        .expectOne('/api/roadmap/roadmaps/r-2/groups')
        .flush(problem('internal'), { status: 503, statusText: 'Service Unavailable' });
      await expectReload([PRIMARY, { ...FOR_2W1, name: 'Práctico nuevo' }]);

      expect(toast.error).toHaveBeenCalled();
      expect(page().querySelector('tbody')?.textContent).toContain('Práctico nuevo');
    });

    it('reads the list again when the name was saved but the groups were not', async () => {
      await open([PRIMARY, FOR_2W1]);

      click('Editar Práctico');
      component().editName.set('Práctico nuevo');
      groupBox('2W2').click();
      harness.detectChanges();
      submit('form.edit-form');
      http
        .expectOne('/api/roadmap/roadmaps/r-2')
        .flush(envelope({ ...FOR_2W1, name: 'Práctico nuevo' }));
      http
        .expectOne('/api/roadmap/roadmaps/r-2/groups')
        .flush(problem('roadmap.group-unknown'), { status: 400, statusText: 'Bad Request' });
      harness.detectChanges();
      http.expectOne(GROUPS_URL).flush([GROUPS[0]]);
      await expectReload([PRIMARY, { ...FOR_2W1, name: 'Práctico nuevo' }]);

      expect(page().querySelector('tbody')?.textContent).toContain('Práctico nuevo');
    });

    it('explains that the course has no groups yet', async () => {
      await open([PRIMARY, PRACTICE], true, []);

      click('Editar Práctico');
      component().editAudience.set('groups');
      harness.detectChanges();

      expect(page().querySelector('.groups-field')?.textContent).toContain(
        'El curso todavía no tiene comisiones',
      );
    });

    it('offers to read the groups again when Courses does not answer', async () => {
      await open([PRIMARY, FOR_2W1], true, 'error');

      click('Editar Práctico');
      expect(page().querySelector('.groups-field')?.textContent).toContain(
        'No pudimos cargar las comisiones del curso.',
      );
      click('Reintentar');
      http.expectOne(GROUPS_URL).flush(GROUPS);
      await settle();

      expect(groupBox('2W1').checked).toBe(true);
    });
  });

  it('includes the failed primary operation and safe HTTP reason in an unknown error', async () => {
    await open([PRIMARY, PRACTICE]);
    click('Hacer principal Práctico');
    http
      .expectOne('/api/roadmap/roadmaps/r-2')
      .flush(
        { code: 'NEW_SERVER_CODE', detail: 'SECRET', traceId: 'trace-123' },
        { status: 403, statusText: 'Forbidden' },
      );
    await expectReload([PRIMARY, PRACTICE]);
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('roadmap principal'));
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('No tenés permiso'));
    expect(logger.error).toHaveBeenCalledWith('Course roadmap operation failed', {
      operation: 'primary',
      status: 403,
      code: 'NEW_SERVER_CODE',
      traceId: 'trace-123',
    });
    expect(JSON.stringify(logger.error.mock.calls)).not.toContain('SECRET');
  });

  it('recognizes the contracted uppercase archived code as read-only', async () => {
    await open([PRIMARY, PRACTICE]);
    click('Hacer principal Práctico');
    http
      .expectOne('/api/roadmap/roadmaps/r-2')
      .flush({ code: 'ROADMAP_COURSE_ARCHIVED' }, { status: 409, statusText: 'Conflict' });
    await expectReload([PRIMARY, PRACTICE]);
    expect(component().readOnly()).toBe(true);
  });

  it('keeps working when a change answers course.archived', async () => {
    await open([PRIMARY, PRACTICE]);

    click('Hacer principal Práctico');
    http
      .expectOne('/api/roadmap/roadmaps/r-2')
      .flush(problem('course.archived'), { status: 409, statusText: 'Conflict' });
    await expectReload([PRIMARY, PRACTICE]);

    // The answer is reported, but the page does not lock the roadmaps of an archived course.
    expect(page().textContent).toContain('Curso archivado');
    expect(control('Hacer principal Práctico')).toBeDefined();
  });

  it('switches to cards with the same actions and remembers the choice', async () => {
    await open([PRIMARY, PRACTICE]);

    component().viewMode.set('cards');
    await settle();

    expect(page().querySelectorAll('.cards > li').length).toBe(2);
    expect(control('Editar Práctico')).toBeDefined();
    expect(control('Hacer principal Práctico')).toBeDefined();
    expect(control('Abrir mapa de Práctico')).toBeDefined();
    expect(localStorage.getItem('tpi.view.roadmap.course-roadmaps')).toBe('cards');
  });

  it('does not offer to make an OWN roadmap primary in list or card view', async () => {
    await open([PRIMARY, { ...PRACTICE, sectionSource: 'OWN' }]);
    expect(control('Hacer principal Práctico')).toBeUndefined();

    component().viewMode.set('cards');
    await settle();
    expect(control('Hacer principal Práctico')).toBeUndefined();
  });

  it('rejects an OWN roadmap in the primary action without sending a write', async () => {
    await open([PRIMARY, OWN_PRACTICE]);
    component().makePrimary(OWN_PRACTICE);
    await settle();
    http.expectNone(request => request.method !== 'GET');
    expect(component().saving()).toBe(false);
    expect(toast.success).not.toHaveBeenCalled();
  });

  describe('clone dialog (T-71.3)', () => {
    const COURSES_URL = '/api/course/course-cohorts/me?page=0&size=100';
    const CLONE_URL = '/api/roadmap/roadmaps/r-2/clone';
    const COHORTS = [
      { id: 'c-1', courseBaseName: 'Programación I', status: 'ACTIVE', startDate: '', endDate: '' },
      { id: 'c-2', courseBaseName: 'Programación II', status: 'DRAFT', startDate: '', endDate: '' },
      { id: 'c-3', courseBaseName: 'Física', status: 'ARCHIVED', startDate: '', endDate: '' },
    ];
    const SECTION = { type: 'SECTION', id: 's-1', name: 'Unidad 1' };
    const NODE = { type: 'NODE', id: 'n-1', name: 'Lectura de bucles' };

    /** The clone form is the last drawer of the page (the edit drawer comes first). */
    const cloneModalText = (): string =>
      Array.from(page().querySelectorAll('generic-drawer')).at(-1)?.textContent ?? '';

    function cloned(courseId: string, unlinked: unknown[]): object {
      return envelope({
        ...PRACTICE,
        roadmapId: 'r-9',
        courseId,
        name: 'Práctico B',
        unlinked,
      });
    }

    async function openClone(): Promise<void> {
      await open([PRIMARY, PRACTICE]);
      click('Clonar Práctico');
      http.expectOne(COURSES_URL).flush({ content: COHORTS });
      await settle();
    }

    it.each(['cancel', 'drawer'] as const)(
      'cancels destination loading on %s close and fetches again on reopening',
      async closePath => {
        await open([PRIMARY, PRACTICE]);
        click('Clonar Práctico');
        const abandoned = http.expectOne(COURSES_URL);
        if (closePath === 'cancel') component().closeClone();
        else
          harness
            .routeDebugElement!.queryAll(By.css('generic-drawer'))
            .at(-1)!
            .triggerEventHandler('openChange', false);
        expect(abandoned.cancelled).toBe(true);
        // Reopen before change detection: cleanup must not depend on an effect seeing false.
        component().openClone(PRACTICE);
        harness.detectChanges();
        http.expectOne(COURSES_URL).flush({ content: COHORTS });
        await settle();
        expect(component().cloneCoursesState()).toBe('ready');
      },
    );

    it.each(['escape', 'close button'] as const)(
      'cancels destination loading through the actual drawer %s action',
      async action => {
        await open([PRIMARY, PRACTICE]);
        click('Clonar Práctico');
        const abandoned = http.expectOne(COURSES_URL);
        const drawer = Array.from(page().querySelectorAll<HTMLElement>('generic-drawer')).at(-1)!;
        expect(drawer.querySelector('[role="dialog"]')).not.toBeNull();

        if (action === 'escape') {
          document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        } else {
          const closeButton = drawer.querySelector<HTMLButtonElement>(
            'button[aria-label="Cerrar"]',
          );
          expect(closeButton).not.toBeNull();
          closeButton!.click();
        }

        expect(component().cloneOpen()).toBe(false);
        expect(abandoned.cancelled).toBe(true);
        // Neither close route may retain its old request until the next render.
        component().openClone(PRACTICE);
        harness.detectChanges();
        http.expectOne(COURSES_URL).flush({ content: COHORTS });
        await settle();
        expect(component().cloneOpen()).toBe(true);
        expect(component().cloneCoursesState()).toBe('ready');
      },
    );

    function fillAndSubmit(target: string, name = 'Práctico B'): void {
      component().cloneTarget.set(target);
      component().cloneName.set(name);
      submit('form.clone-form');
    }

    it('cancels destination loading synchronously after a successful clone', async () => {
      await openClone();
      component().loadCloneCourses();
      harness.detectChanges();
      const abandoned = http.expectOne(COURSES_URL);
      fillAndSubmit('c-2');
      http.expectOne(CLONE_URL).flush(cloned('c-2', []));
      expect(component().cloneOpen()).toBe(false);
      expect(abandoned.cancelled).toBe(true);
      component().openClone(PRACTICE);
      harness.detectChanges();
      http.expectOne(COURSES_URL).flush({ content: COHORTS });
      await settle();
      expect(component().cloneCoursesState()).toBe('ready');
    });

    it('keeps clone input and destination context after an unexpected conflict', async () => {
      await openClone();
      fillAndSubmit('c-2');
      http
        .expectOne(CLONE_URL)
        .flush({ detail: 'PRIVATE' }, { status: 409, statusText: 'Conflict' });
      await settle();
      expect(component().cloneOpen()).toBe(true);
      expect(component().cloneTarget()).toBe('c-2');
      expect(component().cloneName()).toBe('Práctico B');
      expect(cloneModalText()).toContain('curso destino');
      expect(cloneModalText()).toContain('otro cambio');
      expect(cloneModalText()).not.toContain('PRIVATE');
    });

    it('logs destination-course loading metadata without retaining server text', async () => {
      await open([PRIMARY, PRACTICE]);
      click('Clonar Práctico');
      http
        .expectOne(COURSES_URL)
        .flush(
          { code: 'DENIED', detail: 'PRIVATE', traceId: 'courses-trace' },
          { status: 401, statusText: 'Unauthorized' },
        );
      await settle();
      expect(component().cloneSessionFailed()).toBe(true);
      expect(logger.error).toHaveBeenCalledWith('Course roadmap operation failed', {
        operation: 'courses',
        status: 401,
        code: 'DENIED',
        traceId: 'courses-trace',
      });
      expect(JSON.stringify(logger.error.mock.calls)).not.toContain('PRIVATE');
    });

    it('offers to clone every roadmap, also when the course is archived', async () => {
      await open([{ ...PRIMARY, archived: true }]);

      expect(control('Clonar Roadmap principal')).toBeDefined();
    });

    it('lists the courses that can receive the copy and proposes a name', async () => {
      await openClone();

      expect(
        component()
          .cloneTargetOptions()
          .map(option => option.label),
      ).toEqual(['Programación I (este curso)', 'Programación II']);
      expect(component().cloneName()).toBe('Práctico (copia)');
      expect(component().cloneTarget()).toBe('');
      expect(cloneModalText()).toContain('Clonar «Práctico»');
    });

    it('asks for the destination before calling the backend', async () => {
      await openClone();

      submit('form.clone-form');

      expect(component().cloneTargetError()).toBe('Elegí el curso destino.');
    });

    it('checks the name before calling the backend', async () => {
      await openClone();

      fillAndSubmit('c-2', '  ');

      expect(component().cloneNameError()).not.toBe('');
    });

    it('clones into another course and says what lost its anchor to Courses', async () => {
      await openClone();

      fillAndSubmit('c-2');
      const request = http.expectOne(CLONE_URL);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({ targetCourseId: 'c-2', name: 'Práctico B' });
      request.flush(cloned('c-2', [SECTION, NODE]));
      await settle();

      const text = cloneModalText();
      expect(text).toContain('Unidad: Unidad 1');
      expect(text).toContain('Nodo: Lectura de bucles');
      expect(toast.success).toHaveBeenCalled();
    });

    it('clones into this course, reads the list again and closes the dialog', async () => {
      await openClone();

      fillAndSubmit('c-1');
      const request = http.expectOne(CLONE_URL);
      expect(request.request.body).toEqual({
        targetCourseId: 'c-1',
        name: 'Práctico B',
        sectionSource: 'OWN',
      });
      request.flush(cloned('c-1', []));
      await expectReload([
        PRIMARY,
        PRACTICE,
        { ...PRACTICE, roadmapId: 'r-9', name: 'Práctico B' },
      ]);

      expect(component().cloneOpen()).toBe(false);
      expect(page().textContent).toContain('Práctico B');
    });

    it('shows a taken name at the name field and keeps the dialog open', async () => {
      await openClone();

      fillAndSubmit('c-2');
      http
        .expectOne(CLONE_URL)
        .flush(problem('roadmap.name-taken'), { status: 409, statusText: 'Conflict' });
      await settle();

      expect(component().cloneNameError()).toBe(
        'Ya hay un roadmap con ese nombre en el curso. Elegí otro.',
      );
      expect(component().cloneOpen()).toBe(true);
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('explains, about the target course, that the teacher is not the owner of both', async () => {
      await openClone();

      fillAndSubmit('c-2');
      http
        .expectOne(CLONE_URL)
        .flush(problem('course.not-owner'), { status: 403, statusText: 'Forbidden' });
      await settle();

      expect(component().cloneError()).toBe(
        'Para clonar tenés que ser el profesor a cargo de los dos cursos.',
      );
      expect(cloneModalText()).toContain(
        'Para clonar tenés que ser el profesor a cargo de los dos cursos.',
      );
    });

    it('offers to retry when the courses cannot be read', async () => {
      await open([PRIMARY, PRACTICE]);
      click('Clonar Práctico');
      http
        .expectOne(COURSES_URL)
        .flush(problem('internal'), { status: 500, statusText: 'Server Error' });
      await settle();
      expect(cloneModalText()).toContain('No pudimos cargar tus cursos');

      click('Reintentar');
      http.expectOne(COURSES_URL).flush({ content: COHORTS });
      await settle();

      expect(component().cloneCoursesState()).toBe('ready');
    });

    it('cancels without calling the backend and works as a real form for the keyboard', async () => {
      await openClone();
      expect(page().querySelector('#clone-form generic-button[type="submit"]')).not.toBeNull();

      component().closeClone();
      harness.detectChanges();

      expect(component().cloneOpen()).toBe(false);
    });
  });
});
