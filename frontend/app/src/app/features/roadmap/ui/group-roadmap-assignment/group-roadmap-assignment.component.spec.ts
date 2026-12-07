import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericModal } from '@2026-p4-fe/ui';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import type { CourseRoadmap } from '../../data-access/course-roadmaps/course-roadmaps.models';
import { RoadmapApiError } from '../../data-access/roadmap-http/http-roadmap.adapter';
import { GroupRoadmapAssignmentComponent } from './group-roadmap-assignment.component';

const oldGroups = [
  { id: 'g1', courseCohortId: 'c1', name: 'el equipo del módulo' },
  { id: 'g2', courseCohortId: 'c1', name: 'el equipo del módulo' },
];
const newGroup = { id: 'g3', courseCohortId: 'c1', name: 'Servicio de LLM / Inteligencia Artificial' };
const allRoadmap: CourseRoadmap = {
  roadmapId: 'r1',
  courseId: 'c1',
  name: 'Principal',
  isPrimary: true,
  progressScope: 'COURSE',
  archived: false,
  createdAt: '',
  visibleToAll: true,
};
const assignedRoadmap: CourseRoadmap = {
  ...allRoadmap,
  roadmapId: 'r2',
  name: 'Extra',
  visibleToAll: false,
  groupIds: ['g1'],
};

describe('GroupRoadmapAssignmentComponent', () => {
  const setup = async (
    roadmaps: CourseRoadmap[],
    failures: { assign?: boolean; error?: unknown } = {},
    list?: Record<string, unknown>,
  ) => {
    const calls: string[] = [];
    const service = {
      listResource: vi.fn(
        () =>
          list ?? {
            value: () => roadmaps,
            hasValue: () => true,
            isLoading: () => false,
            error: () => undefined,
            reload: vi.fn(),
          },
      ),
      settingsResource: vi.fn(() => ({
        value: () => ({ multipleRoadmapsAllowed: false }),
        hasValue: () => true,
        reload: vi.fn(),
      })),
      updateSettings: vi.fn(() => {
        calls.push('settings');
        return of({});
      }),
      create: vi.fn(() => {
        calls.push('create');
        return of({ ...allRoadmap, roadmapId: 'new-r' });
      }),
      clone: vi.fn(() => {
        calls.push('clone');
        return of({ ...allRoadmap, roadmapId: 'new-r' });
      }),
      update: vi.fn(() => {
        calls.push('update');
        return of({});
      }),
      assignGroups: vi.fn((id: string, _all: boolean, ids: readonly string[]) => {
        calls.push(`assign:${id}:${ids.join(',')}`);
        if (failures.assign && id === 'new-r')
          return throwError(() => failures.error ?? new Error('failed'));
        return of({});
      }),
    };
    await TestBed.configureTestingModule({
      imports: [GroupRoadmapAssignmentComponent],
      providers: [provideSpanishI18n(), { provide: CourseRoadmapsService, useValue: service }],
    }).compileComponents();
    const fixture = TestBed.createComponent(GroupRoadmapAssignmentComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('group', newGroup);
    fixture.componentRef.setInput('previousGroups', oldGroups);
    fixture.detectChanges();
    return { component: fixture.componentInstance, fixture, service, calls };
  };

  describe('when the roadmaps of the course are not there yet', () => {
    const resource = (state: { loading?: boolean; failed?: boolean }): Record<string, unknown> => ({
      value: () => undefined,
      hasValue: () => false,
      isLoading: () => !!state.loading,
      error: () => (state.failed ? new Error('boom') : undefined),
      reload: vi.fn(),
    });
    const body = (fixture: { nativeElement: unknown }): HTMLElement =>
      fixture.nativeElement as HTMLElement;
    const modalText = (): string => document.body.textContent ?? '';

    it('shows a loading skeleton and keeps Continuar off while they load', async () => {
      const { fixture } = await setup([], {}, resource({ loading: true }));

      expect(document.body.querySelector('generic-modal generic-skeleton')).not.toBeNull();
      expect(modalText()).not.toContain('No pudimos leer los roadmaps del curso');
      const confirm = Array.from(
        document.body.querySelectorAll<HTMLButtonElement>('generic-modal button'),
      ).find(item => item.textContent?.includes('Continuar'));
      expect(confirm?.disabled).toBe(true);
      expect(body(fixture)).toBeTruthy();
    });

    it('survives a real resource that throws when its value is read after a failure', async () => {
      const failing = {
        ...resource({ failed: true }),
        value: () => {
          throw new Error('ResourceValueError');
        },
      };
      await setup([], {}, failing);

      expect(modalText()).toContain('No pudimos leer los roadmaps del curso');
    });

    it('says they could not be read, with a retry, instead of an empty modal', async () => {
      const failing = resource({ failed: true });
      await setup([], {}, failing);

      expect(modalText()).toContain('No pudimos leer los roadmaps del curso');
      const retry = Array.from(
        document.body.querySelectorAll<HTMLButtonElement>('generic-modal button'),
      ).find(item => item.textContent?.includes('Reintentar'));
      expect(retry).toBeDefined();
      retry!.click();
      expect(failing['reload']).toHaveBeenCalled();
      const confirm = Array.from(
        document.body.querySelectorAll<HTMLButtonElement>('generic-modal button'),
      ).find(item => item.textContent?.includes('Continuar'));
      expect(confirm?.disabled).toBe(true);
    });
  });

  it('reads the roadmaps quietly, since the modal says the failure itself', async () => {
    const { service } = await setup([allRoadmap]);

    expect(service.listResource).toHaveBeenCalledWith(expect.any(Function), { quiet: true });
  });

  it('does not call assignment when sharing a roadmap visible to all', async () => {
    const { component, service } = await setup([allRoadmap]);
    await component.save();
    expect(service.assignGroups).not.toHaveBeenCalled();
  });

  it('adds the new group when sharing an already restricted roadmap', async () => {
    const { component, service } = await setup([assignedRoadmap]);
    await component.save();
    expect(service.assignGroups).toHaveBeenCalledWith('r2', false, ['g1', 'g3']);
  });

  it('creates from scratch, scopes and assigns the new roadmap, then restricts shared roadmaps', async () => {
    const { component, service, calls } = await setup([allRoadmap]);
    component.mode.set('new');
    await component.save();
    expect(service.create).toHaveBeenCalledWith('c1', 'Roadmap Servicio de LLM / Inteligencia Artificial', 'OWN');
    expect(calls).toEqual(['settings', 'create', 'update', 'assign:new-r:g3', 'assign:r1:g1,g2']);
    expect(service.update).toHaveBeenCalledWith('new-r', { progressScope: 'ROADMAP' });
  });

  it('shows uncovered group names when assigning a new-from-scratch roadmap fails', async () => {
    const { component } = await setup([allRoadmap], {
      assign: true,
      error: new RoadmapApiError('assignGroups', 409, 'roadmap.group-uncovered', 'failed', {
        params: { groupIds: ['g2', 'g3'] },
      }),
    });
    component.mode.set('new');
    await component.save();
    expect(component.failure()).toContain('el equipo del módulo');
    expect(component.failure()).toContain('Servicio de LLM / Inteligencia Artificial');
  });

  it('clones into the same course and scopes the clone before assigning it', async () => {
    const { component, service, calls } = await setup([allRoadmap]);
    component.mode.set('clone');
    await component.save();
    expect(service.clone).toHaveBeenCalledWith('r1', 'c1', 'Roadmap Servicio de LLM / Inteligencia Artificial', 'OWN');
    expect(calls).toEqual(['settings', 'clone', 'update', 'assign:new-r:g3', 'assign:r1:g1,g2']);
  });

  it('places F9 name and actions in the same responsive form row', async () => {
    const { component, fixture } = await setup([allRoadmap]);
    component.mode.set('new');
    fixture.detectChanges();

    const row = (fixture.nativeElement as HTMLElement).querySelector('.name-actions');
    if (!row) throw new Error('the name actions row should be rendered');
    expect(row?.querySelector('generic-input')).toBeTruthy();
    expect(row?.querySelector('.form-actions')).toBeTruthy();
    expect(getComputedStyle(row).display).toBe('grid');
  });

  it('tells the page when it is closed with the X or Escape, like «Cancelar»', async () => {
    const { component, fixture } = await setup([allRoadmap]);
    const finished: boolean[] = [];
    component.finished.subscribe(done => finished.push(done));

    (
      fixture.debugElement.query(By.directive(GenericModal)).componentInstance as GenericModal
    ).close();
    fixture.detectChanges();

    expect(component.open()).toBe(false);
    expect(finished).toEqual([false]);
  });

  it('cancels without making calls', async () => {
    const { component, service } = await setup([allRoadmap]);
    component.cancel();
    expect(service.updateSettings).not.toHaveBeenCalled();
    expect(service.create).not.toHaveBeenCalled();
    expect(service.assignGroups).not.toHaveBeenCalled();
  });

  it('retries only the unfinished steps without duplicating creation', async () => {
    const { component, service } = await setup([allRoadmap], { assign: true });
    component.mode.set('new');
    await component.save();
    await component.save();
    expect(service.create).toHaveBeenCalledTimes(1);
    expect(service.update).toHaveBeenCalledTimes(1);
  });

  it('does not restrict the new roadmap when the retried list already holds it', async () => {
    const roadmaps = [allRoadmap];
    const { component, service, calls } = await setup(roadmaps, { assign: true });
    component.mode.set('new');
    await component.save();
    roadmaps.push({ ...allRoadmap, roadmapId: 'new-r', isPrimary: false });
    service.assignGroups.mockImplementation((id: string, _all: boolean, ids: readonly string[]) => {
      calls.push(`assign:${id}:${ids.join(',')}`);
      return of({});
    });
    await component.save();
    expect(calls).toContain('assign:new-r:g3');
    expect(calls).toContain('assign:r1:g1,g2');
    expect(calls).not.toContain('assign:new-r:g1,g2');
  });
});
