import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, RouterOutlet } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CourseRoadmap } from '../../data-access/course-roadmaps/course-roadmaps.models';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { RoadmapApiError } from '../../data-access/roadmap-http/http-roadmap.adapter';
import { RoadmapSetupPageComponent } from './roadmap-setup-page.component';

@Component({ selector: 'app-shell-stub', imports: [RouterOutlet], template: '<router-outlet />' })
class ShellStub {}

const roadmapsUrl = '/api/roadmap/courses/c-1/roadmaps';
const settingsUrl = '/api/roadmap/courses/c-1/settings';
const groupsUrl = '/api/course/course-cohorts/c-1/groups';
const groups = [
  { id: 'g-1', courseCohortId: 'c-1', name: '2W1' },
  { id: 'g-2', courseCohortId: 'c-1', name: '2W2' },
];
const roadmap = (
  id: string,
  name: string,
  visibleToAll = true,
  groupIds: string[] = [],
): CourseRoadmap => ({
  roadmapId: id,
  courseId: 'c-1',
  name,
  isPrimary: id === 'r-1',
  progressScope: 'COURSE',
  archived: false,
  createdAt: '2026-10-01T00:00:00Z',
  visibleToAll,
  groupIds,
});
const envelope = <T>(data: T) => ({ data, success: true, timestamp: '2026-10-16T00:00:00Z' });

describe('RoadmapSetupPageComponent', () => {
  let harness: RouterTestingHarness;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([
          {
            path: 'teacher/course/:id',
            component: ShellStub,
            children: [{ path: 'roadmaps/setup', component: RoadmapSetupPageComponent }],
          },
        ]),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  async function open(
    existing: CourseRoadmap[] = [],
    courseGroups = groups,
    allowed = false,
  ): Promise<RoadmapSetupPageComponent> {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/teacher/course/c-1/roadmaps/setup');
    http.expectOne(roadmapsUrl).flush(envelope(existing));
    http
      .expectOne(settingsUrl)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: allowed }));
    http.expectOne(groupsUrl).flush(courseGroups);
    await harness.fixture.whenStable();
    harness.detectChanges();
    return harness.fixture.debugElement.query(
      el => el.componentInstance instanceof RoadmapSetupPageComponent,
    ).componentInstance as RoadmapSetupPageComponent;
  }

  function mockMutations(failFirstAssignment = false) {
    const service = TestBed.inject(CourseRoadmapsService);
    let nextId = 0;
    const create = vi.spyOn(service, 'create').mockImplementation((_id, name) => {
      nextId += 1;
      return of(roadmap(`r-${nextId}`, name));
    });
    const updateSettings = vi
      .spyOn(service, 'updateSettings')
      .mockReturnValue(of({ courseId: 'c-1', multipleRoadmapsAllowed: true }));
    let assignmentCount = 0;
    const assignGroups = vi
      .spyOn(service, 'assignGroups')
      .mockImplementation((id, all, groupIds) => {
        assignmentCount += 1;
        if (failFirstAssignment && assignmentCount === 1)
          return throwError(() => new Error('offline'));
        return of(roadmap(id, id, all, [...groupIds]));
      });
    return { create, updateSettings, assignGroups };
  }

  for (const failing of [roadmapsUrl, groupsUrl, settingsUrl]) {
    it(`shows an error with a retry, not a spinner, when ${failing} fails at first`, async () => {
      harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/teacher/course/c-1/roadmaps/setup');
      const fail = { status: 500, statusText: 'Server Error' };
      const roadmaps = http.expectOne(roadmapsUrl);
      if (failing === roadmapsUrl) roadmaps.flush(null, fail);
      else roadmaps.flush(envelope([]));
      const settingsRequest = http.expectOne(settingsUrl);
      if (failing === settingsUrl) settingsRequest.flush(null, fail);
      else settingsRequest.flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false }));
      const groupsRequest = http.expectOne(groupsUrl);
      if (failing === groupsUrl) groupsRequest.flush(null, fail);
      else groupsRequest.flush(groups);
      await harness.fixture.whenStable();
      harness.detectChanges();
      const root = harness.routeNativeElement!;

      expect(root.querySelector('app-error-state')).toBeTruthy();
      expect(root.querySelector('[aria-busy="true"]')).toBeNull();

      root.querySelector<HTMLButtonElement>('app-error-state button')?.click();
      harness.detectChanges();
      http
        .expectOne(failing)
        .flush(
          failing === roadmapsUrl
            ? envelope([])
            : failing === settingsUrl
              ? envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false })
              : groups,
        );
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(root.querySelector('app-error-state')).toBeNull();
      expect(root.querySelector('[aria-busy="true"]')).toBeNull();
      expect(root.textContent).toContain('Uno por grupo');
    });
  }

  it('is a section of the shell, not a second main landmark', async () => {
    await open([], []);
    const root = harness.routeNativeElement!;

    expect(root.querySelector('main')).toBeNull();
    expect(root.querySelector('section.setup')?.getAttribute('aria-labelledby')).toBe(
      'setup-title',
    );
  });

  it('creates one shared roadmap without changing settings', async () => {
    const page = await open([], []);
    const mutations = mockMutations();
    page.update(0, 'Compartido');
    await page.save();
    expect(mutations.create).toHaveBeenCalledExactlyOnceWith('c-1', 'Compartido');
    expect(mutations.updateSettings).not.toHaveBeenCalled();
    expect(mutations.assignGroups).not.toHaveBeenCalled();
  });

  it('creates a roadmap per group, enables multiples, and adds the extra assignment', async () => {
    const page = await open();
    const mutations = mockMutations();
    page.setMode('groups');
    page.add();
    page.update(2, 'Extra');
    page.toggle(2, 'g-1', true);
    await page.save();
    expect(mutations.create.mock.calls.map(([, name]) => name)).toEqual([
      'Roadmap 2W1',
      'Roadmap 2W2',
      'Extra',
    ]);
    expect(mutations.create).toHaveBeenNthCalledWith(1, 'c-1', 'Roadmap 2W1');
    expect(mutations.create).toHaveBeenNthCalledWith(2, 'c-1', 'Roadmap 2W2', 'OWN');
    expect(mutations.create).toHaveBeenNthCalledWith(3, 'c-1', 'Extra', 'OWN');
    expect(mutations.updateSettings).toHaveBeenCalledExactlyOnceWith('c-1', true);
    expect(mutations.assignGroups.mock.calls.map(([, all, ids]) => [all, [...ids]])).toEqual([
      [false, ['g-1']],
      [false, ['g-2']],
      [false, ['g-1']],
    ]);
  });

  it('keeps successful creates and retries pending work without duplicating them', async () => {
    const page = await open();
    const mutations = mockMutations(true);
    page.setMode('groups');
    page.add();
    page.update(2, 'Extra');
    page.toggle(2, 'g-1', true);
    await page.save();
    harness.detectChanges();
    expect(page.failure()).toBe(true);
    await page.save();
    expect(mutations.create).toHaveBeenCalledTimes(3);
    expect(mutations.updateSettings).toHaveBeenCalledTimes(1);
    expect(mutations.assignGroups).toHaveBeenCalledTimes(4);
  });

  it('takes out a draft added by mistake, never the last one nor one already created', async () => {
    const page = await open([], []);
    page.add();
    page.update(1, 'Por error');
    harness.detectChanges();

    page.remove(1);
    expect(page.drafts().map(draft => draft.name)).toEqual(['']);

    // The only draft left stays: there is always one roadmap to create.
    page.remove(0);
    expect(page.drafts()).toHaveLength(1);
  });

  it('asks for a name before confirming, instead of failing the creation', async () => {
    const page = await open([], []);
    const mutations = mockMutations();
    page.add();
    page.update(0, 'Compartido');
    harness.detectChanges();

    page.askConfirm();
    harness.detectChanges();

    expect(page.confirmOpen()).toBe(false);
    expect(page.nameErrors()).toEqual(['', 'Escribí un nombre para el roadmap.']);
    expect(harness.routeNativeElement?.textContent).toContain('Escribí un nombre para el roadmap.');
    expect(mutations.create).not.toHaveBeenCalled();

    page.update(1, 'Segundo');
    page.askConfirm();
    expect(page.nameErrors()).toEqual(['', '']);
    expect(page.confirmOpen()).toBe(true);
  });

  it('does not offer mode selection once roadmaps exist and includes their audiences in coverage', async () => {
    const page = await open([roadmap('r-1', 'Existing', false, ['g-1'])], groups, true);
    expect(harness.routeNativeElement?.textContent).not.toContain('Uno por comisión');
    page.toggleAll(0, false);
    page.toggle(0, 'g-1', true);
    expect(page.uncovered().map(group => group.id)).toEqual(['g-2']);
  });

  it('blocks confirmation while any group is uncovered and lists both groups', async () => {
    const page = await open();
    expect(page.groupList().map(group => group.name)).toEqual(['2W1', '2W2']);
    expect(page.uncovered()).toHaveLength(0);
    page.setMode('groups');
    page.toggle(0, 'g-1', false);
    harness.detectChanges();
    expect(page.uncovered().some(group => group.id === 'g-1')).toBe(true);
    expect(harness.routeNativeElement?.textContent).toContain('2W1');
    const confirm = Array.from(harness.routeNativeElement?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.includes('Confirmar'),
    );
    expect(confirm?.disabled).toBe(true);
  });

  it('shows the group empty state and link while still allowing shared setup', async () => {
    const page = await open([], []);
    expect(harness.routeNativeElement?.querySelector('generic-empty-state')).not.toBeNull();
    expect(
      harness.routeNativeElement?.querySelector('a[href="/courses/c-1/groups"]'),
    ).not.toBeNull();
    expect(page.drafts()[0].all).toBe(true);
  });
  for (const count of [1, 2]) {
    it(`blocks creation with ${count} existing roadmaps when multiples are disabled`, async () => {
      const existing = Array.from({ length: count }, (_, index) =>
        roadmap(`r-${index + 1}`, 'Existing'),
      );
      const page = await open(existing, groups, false);
      const mutations = mockMutations();
      const root = harness.routeNativeElement!;
      expect(root.textContent).toContain('No se pueden crear más roadmaps');
      expect(root.textContent).toContain('Activá «Permitir varios roadmaps»');
      expect(root.textContent).not.toContain('Agregá los que necesites');
      expect(root.querySelector('generic-input')).toBeNull();
      expect(root.querySelector('generic-segmented')).toBeNull();
      expect(
        root.querySelector('generic-callout a[href="/roadmap/teacher/course/c-1/roadmaps"]')
          ?.textContent,
      ).toContain('ajustes');
      page.update(0, 'Blocked');
      page.add();
      page.setMode('groups');
      page.askConfirm();
      await page.save();
      expect(page.confirmOpen()).toBe(false);
      expect(page.drafts()).toHaveLength(1);
      expect(mutations.create).not.toHaveBeenCalled();
      expect(mutations.assignGroups).not.toHaveBeenCalled();
      expect(mutations.updateSettings).not.toHaveBeenCalled();
    });
  }

  it('allows adding one roadmap to an existing course only when multiples are enabled', async () => {
    const page = await open([roadmap('existing', 'Existing')], groups, true);
    const mutations = mockMutations();
    page.update(0, 'Additional');
    await page.save();
    expect(mutations.create).toHaveBeenCalledExactlyOnceWith('c-1', 'Additional', 'OWN');
    expect(mutations.updateSettings).not.toHaveBeenCalled();
  });

  it('waits for settings before displaying or submitting a draft', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/teacher/course/c-1/roadmaps/setup');
    http.expectOne(roadmapsUrl).flush(envelope([roadmap('existing', 'Existing')]));
    http.expectOne(groupsUrl).flush(groups);
    const settings = http.expectOne(settingsUrl);
    harness.detectChanges();
    const page = harness.fixture.debugElement.query(
      el => el.componentInstance instanceof RoadmapSetupPageComponent,
    ).componentInstance as RoadmapSetupPageComponent;
    const mutations = mockMutations();
    page.update(0, 'Not ready');
    page.add();
    page.askConfirm();
    await page.save();
    expect(page.ready()).toBe(false);
    expect(page.confirmOpen()).toBe(false);
    expect(harness.routeNativeElement?.querySelector('generic-input')).toBeNull();
    expect(mutations.create).not.toHaveBeenCalled();
    expect(mutations.updateSettings).not.toHaveBeenCalled();
    settings.flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false }));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(page.creationBlocked()).toBe(true);
  });

  it('does not submit or silently enable multiples after a settings failure', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/teacher/course/c-1/roadmaps/setup');
    http.expectOne(roadmapsUrl).flush(envelope([roadmap('existing', 'Existing')]));
    http.expectOne(groupsUrl).flush(groups);
    http.expectOne(settingsUrl).flush(null, { status: 503, statusText: 'Unavailable' });
    await harness.fixture.whenStable();
    const page = harness.fixture.debugElement.query(
      el => el.componentInstance instanceof RoadmapSetupPageComponent,
    ).componentInstance as RoadmapSetupPageComponent;
    const mutations = mockMutations();
    page.update(0, 'Blocked');
    page.askConfirm();
    await page.save();
    expect(page.confirmOpen()).toBe(false);
    expect(mutations.create).not.toHaveBeenCalled();
    expect(mutations.assignGroups).not.toHaveBeenCalled();
    expect(mutations.updateSettings).not.toHaveBeenCalled();
  });

  it('closes an open confirmation if refreshed settings forbid another roadmap', async () => {
    const page = await open([roadmap('existing', 'Existing')], groups, true);
    const mutations = mockMutations();
    page.update(0, 'Additional');
    page.askConfirm();
    expect(page.confirmOpen()).toBe(true);
    page.settings.reload();
    harness.detectChanges();
    http
      .expectOne(settingsUrl)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false }));
    await harness.fixture.whenStable();
    harness.detectChanges();
    await page.save();
    expect(page.confirmOpen()).toBe(false);
    expect(page.creationBlocked()).toBe(true);
    expect(mutations.create).not.toHaveBeenCalled();
  });

  it('can finish an existing draft assignment after multiples are disabled without offering another create', async () => {
    const page = await open([roadmap('existing', 'Existing')], groups, true);
    const mutations = mockMutations(true);
    page.update(0, 'Additional');
    page.toggleAll(0, false);
    page.toggle(0, 'g-1', true);
    await page.save();
    expect(page.drafts()[0].created).toBeDefined();
    expect(page.drafts()[0].assigned).not.toBe(true);
    page.settings.reload();
    harness.detectChanges();
    http
      .expectOne(settingsUrl)
      .flush(envelope({ courseId: 'c-1', multipleRoadmapsAllowed: false }));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(page.creationBlocked()).toBe(false);
    expect(page.canAdd()).toBe(false);
    page.add();
    expect(page.drafts()).toHaveLength(1);
    expect(
      Array.from(harness.routeNativeElement?.querySelectorAll('button') ?? []).some(button =>
        button.textContent?.includes('Agregar roadmap'),
      ),
    ).toBe(false);
    await page.save();
    expect(mutations.create).toHaveBeenCalledTimes(1);
    expect(mutations.assignGroups).toHaveBeenCalledTimes(2);
    expect(mutations.updateSettings).not.toHaveBeenCalled();
    expect(page.drafts()[0].assigned).toBe(true);
  });

  it('explains a backend policy rejection and stops offering futile retries', async () => {
    const page = await open([roadmap('existing', 'Existing')], groups, true);
    const mutations = mockMutations();
    mutations.create.mockReturnValue(
      throwError(
        () =>
          new RoadmapApiError(
            'createRoadmap',
            409,
            'ROADMAP_MULTIPLE_NOT_ALLOWED',
            'private server message',
            { detail: 'private server detail' },
          ),
      ),
    );
    page.update(0, 'Additional');
    await page.save();
    harness.detectChanges();
    expect(page.failure()).toBe(true);
    expect(page.failureMessage()).toContain('Este curso no admite varios roadmaps');
    expect(page.creationBlocked()).toBe(true);
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Este curso no admite varios roadmaps');
    expect(root.textContent).not.toContain('private server');
    expect(root.textContent).not.toContain('reintentá para completar');
    expect(root.querySelector('generic-input')).toBeNull();
    await page.save();
    expect(mutations.create).toHaveBeenCalledTimes(1);
    expect(mutations.updateSettings).not.toHaveBeenCalled();
  });

  it('keeps the agreed business explanation for other management failures', async () => {
    const page = await open([], []);
    const mutations = mockMutations();
    mutations.create.mockReturnValue(
      throwError(
        () => new RoadmapApiError('createRoadmap', 409, 'ROADMAP_NAME_TAKEN', 'private detail'),
      ),
    );
    page.update(0, 'Repeated');
    await page.save();
    harness.detectChanges();
    expect(page.failureMessage()).toBeTruthy();
    expect(page.failureMessage()).not.toContain('private');
    expect(page.creationBlocked()).toBe(false);
    expect(harness.routeNativeElement?.textContent).toContain(page.failureMessage());
  });
});
