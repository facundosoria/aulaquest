import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ToastService } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { SectionsService } from '../../data-access/sections.service';
import { SubsectionCreatePageComponent } from './subsection-create-page.component';

const COHORT_ID = 'cohort-1';
const PARENT_ID = 'sec-1';
const RETURN_URL = `/courses/${COHORT_ID}/general`;

describe('SubsectionCreatePageComponent', () => {
  let fixture: ComponentFixture<SubsectionCreatePageComponent>;
  let navigateByUrl: ReturnType<typeof vi.fn>;
  const toast = vi.fn();
  const createSection = vi.fn();
  const ensureOpen = vi.fn();
  const open = vi.fn();
  const addSection = vi.fn();
  const syncSections = vi.fn();
  const unitOfCourseSection = vi.fn();
  const saveUnitRules = vi.fn();
  const editSection = vi.fn();

  const store = {
    roadmapStatus: signal('ready'),
    sections: signal<unknown[]>([]),
    connections: signal([]),
    sectionById: (id: string): { id: string; name: string } | undefined =>
      id === 'unit-9' ? { id, name: 'Unidad 9' } : undefined,
    ensureOpen,
    open,
    addSection,
    syncSections,
    unitOfCourseSection,
    saveUnitRules,
    editSection,
  };

  function mount(inputs: Record<string, string> = {}): void {
    fixture = TestBed.createComponent(SubsectionCreatePageComponent);
    fixture.componentRef.setInput('cohortId', COHORT_ID);
    fixture.componentRef.setInput('sectionId', PARENT_ID);
    fixture.componentRef.setInput('returnUrl', RETURN_URL);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    for (const fn of [
      toast,
      createSection,
      ensureOpen,
      open,
      addSection,
      syncSections,
      unitOfCourseSection,
      saveUnitRules,
      editSection,
    ]) {
      fn.mockReset();
    }
    createSection.mockReturnValue(of({ id: 'new-1', title: 'Listas', parentSectionId: PARENT_ID }));
    await TestBed.configureTestingModule({
      imports: [SubsectionCreatePageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: RoadmapStore, useValue: store },
        {
          provide: CohortContextFacade,
          useValue: { canWrite: signal(true), cohort: signal(null) },
        },
        { provide: ToastService, useValue: { show: toast, toasts: signal([]) } },
        {
          provide: SectionsService,
          useValue: {
            createSection,
            getSectionById: (): unknown => ({
              value: (): { title: string } => ({ title: 'Unidad 1' }),
              isLoading: (): boolean => false,
              hasValue: (): boolean => true,
              error: (): undefined => undefined,
              reload: vi.fn(),
            }),
          },
        },
      ],
    }).compileComponents();
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  });

  it('shows the steps and the form skeletons while the roadmap loads', () => {
    store.roadmapStatus.set('loading');
    try {
      mount();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('app-form-steps-skeleton')).not.toBeNull();
      expect(host.querySelector('app-form-skeleton')).not.toBeNull();
    } finally {
      store.roadmapStatus.set('ready');
    }
  });

  it('opens the course on its own store and names the section it goes into', () => {
    mount();

    expect(ensureOpen).toHaveBeenCalledWith(COHORT_ID);
    expect(fixture.componentInstance.parentName()).toBe('Unidad 1');
  });

  it('opens the secondary roadmap when the page comes from one', () => {
    mount({ roadmapId: 'rm-2', sectionId: 'unit-9' });

    expect(open).toHaveBeenCalledWith(COHORT_ID, 'rm-2');
    expect(fixture.componentInstance.parentName()).toBe('Unidad 9');
  });

  it('creates the subsection under its section and goes back to the course', () => {
    mount();

    fixture.componentInstance.create({
      title: 'Listas',
      description: 'Teoría',
      isVisible: true,
    });

    expect(createSection).toHaveBeenCalledWith(COHORT_ID, {
      title: 'Listas',
      description: 'Teoría',
      isVisible: true,
      parentSectionId: PARENT_ID,
    });
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('creates a top-level section, with no parent, when the route says so', () => {
    mount({ kind: 'section', sectionId: '' });

    fixture.componentInstance.create({ title: 'Unidad 2', description: '', isVisible: false });

    expect(createSection).toHaveBeenCalledWith(COHORT_ID, {
      title: 'Unidad 2',
      description: '',
      isVisible: false,
    });
    expect(fixture.componentInstance.parentMissing()).toBe(false);
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('creates a top-level section of a secondary roadmap through the roadmap store', () => {
    mount({ kind: 'section', sectionId: '', roadmapId: 'rm-2' });

    fixture.componentInstance.create({ title: 'Unidad propia', description: '', isVisible: true });

    expect(createSection).not.toHaveBeenCalled();
    expect(addSection).toHaveBeenCalledWith(
      { name: 'Unidad propia', description: '', xpThreshold: 0 },
      '__end',
      expect.any(Function),
      expect.any(Function),
    );
  });

  describe('a section created from the roadmap map', () => {
    const MAP_URL = `/teacher/course/${COHORT_ID}/map`;
    const unit = { id: 'unit-new', name: 'Unidad 2', xpThreshold: 0 };

    it('asks for the biome only for a section made from the map', () => {
      const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
      mount({ kind: 'section', sectionId: '', returnUrl: MAP_URL });
      expect(fixture.componentInstance.mapSection()).toBe(true);
      expect(text()).toContain('Bioma');

      mount({ kind: 'section', sectionId: '' });
      expect(fixture.componentInstance.mapSection()).toBe(false);
      expect(text()).not.toContain('Bioma');

      mount({ returnUrl: MAP_URL });
      expect(fixture.componentInstance.mapSection()).toBe(false);
    });

    it('saves the chosen biome on the synced unit, then goes back to the map', () => {
      mount({ kind: 'section', sectionId: '', returnUrl: MAP_URL });
      syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
      unitOfCourseSection.mockReturnValue(unit);
      editSection.mockImplementation((_id: string, _dto: unknown, done: () => void): void =>
        done(),
      );

      fixture.componentInstance.create({
        title: 'Unidad 2',
        description: '',
        isVisible: true,
        biome: 'Desert',
      });

      // Courses keeps title, description and visibility; the biome is the roadmap unit's.
      expect(createSection).toHaveBeenCalledWith(COHORT_ID, {
        title: 'Unidad 2',
        description: '',
        isVisible: true,
      });
      expect(editSection).toHaveBeenCalledWith(
        'unit-new',
        { name: 'Unidad 2', xpThreshold: 0, biome: 'Desert' },
        expect.any(Function),
        expect.any(Function),
      );
      expect(navigateByUrl).toHaveBeenCalledWith(`${MAP_URL}?select=unit-new`);
    });

    it('does not touch the synced unit when the default biome is kept', () => {
      mount({ kind: 'section', sectionId: '', returnUrl: MAP_URL });
      syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
      unitOfCourseSection.mockReturnValue(unit);

      fixture.componentInstance.create({
        title: 'Unidad 2',
        description: '',
        isVisible: true,
        biome: 'Forest',
      });

      expect(editSection).not.toHaveBeenCalled();
      expect(navigateByUrl).toHaveBeenCalledWith(`${MAP_URL}?select=unit-new`);
    });

    it('creates the unit of a secondary roadmap with its biome', () => {
      mount({ kind: 'section', sectionId: '', roadmapId: 'rm-2', returnUrl: MAP_URL });

      fixture.componentInstance.create({
        title: 'Unidad propia',
        description: '',
        isVisible: true,
        biome: 'Snow',
      });

      expect(createSection).not.toHaveBeenCalled();
      expect(addSection).toHaveBeenCalledWith(
        { name: 'Unidad propia', description: '', xpThreshold: 0, biome: 'Snow' },
        '__end',
        expect.any(Function),
        expect.any(Function),
      );
    });

    it('says the biome is pending when the map has not got the unit yet', () => {
      mount({ kind: 'section', sectionId: '', returnUrl: MAP_URL });
      syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
      unitOfCourseSection.mockReturnValue(undefined);

      fixture.componentInstance.create({
        title: 'Unidad 2',
        description: '',
        isVisible: true,
        biome: 'Desert',
      });

      expect(editSection).not.toHaveBeenCalled();
      expect(JSON.stringify(toast.mock.calls)).toContain('el bioma y los prerrequisitos');
      expect(navigateByUrl).toHaveBeenCalledWith(MAP_URL);
    });
  });

  it('attaches the prerequisites once the roadmap knows the new subsection', () => {
    mount();
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    saveUnitRules.mockImplementation((_id: string, _choice: unknown, done: () => void): void =>
      done(),
    );

    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
    });

    expect(syncSections).toHaveBeenCalledTimes(1);
    expect(unitOfCourseSection).toHaveBeenCalledWith('Listas', 'new-1');
    expect(saveUnitRules).toHaveBeenCalledWith(
      'unit-new',
      { mode: 'AND', prerequisiteIds: ['unit-1'] },
      expect.any(Function),
      expect.any(Function),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('warns and still goes back when the rule cannot be attached', () => {
    mount();
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue(undefined);

    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
    });

    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(toast).toHaveBeenCalledWith(
      expect.stringContaining('La regla quedó pendiente'),
      expect.objectContaining({ tone: 'warning' }),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('creates the unit in the store when the section belongs to a secondary roadmap', () => {
    mount({ roadmapId: 'rm-2', sectionId: 'unit-9' });
    addSection.mockImplementation(
      (_dto: unknown, _position: string, onOk: (section: { id: string }) => void): void =>
        onOk({ id: 'unit-new' }),
    );

    fixture.componentInstance.create({
      title: 'Listas',
      description: 'Teoría',
      isVisible: true,
    });

    expect(createSection).not.toHaveBeenCalled();
    expect(addSection.mock.calls[0]?.[0]).toEqual({
      name: 'Listas',
      description: 'Teoría',
      xpThreshold: 0,
      parentSectionId: 'unit-9',
    });
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('stays on the page with a message when the creation fails', () => {
    mount();
    createSection.mockReturnValue(throwError(() => ({ status: 500 })));

    fixture.componentInstance.create({ title: 'Listas', description: '', isVisible: false });

    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(fixture.componentInstance.errorMessage()).not.toBe('');
    expect(fixture.componentInstance.creating()).toBe(false);
  });

  it('does not warn about the sync when the roadmap refuses the rule: the store says why', () => {
    mount();
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    saveUnitRules.mockImplementation(
      (_id: string, _choice: unknown, _done: () => void, failed: () => void): void => failed(),
    );

    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
    });

    expect(toast).not.toHaveBeenCalledWith(
      expect.stringContaining('La regla quedó pendiente'),
      expect.anything(),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
    expect(fixture.componentInstance.creating()).toBe(false);
  });

  it('shows the section that contains the subsection as not pickable', () => {
    store.sections.set([
      {
        id: 'unit-parent',
        name: 'Padre',
        courseSectionId: PARENT_ID,
        order: 1,
        activities: [],
        subsections: [],
      },
    ]);
    mount();

    const parent = fixture.componentInstance
      .prerequisiteOptions()
      .find(section => section.element.id === 'unit-parent');

    expect(parent?.element.blocked).toBe(true);
    store.sections.set([]);
  });

  it('saves the rule as a tree when a node of another section is picked', () => {
    store.sections.set([
      {
        id: 'unit-parent',
        name: 'Padre',
        courseSectionId: 'other-section',
        order: 1,
        activities: [
          { id: 'node-1', name: 'Introducción', type: 'theory', isMandatory: true, order: 1 },
        ],
        subsections: [],
      },
    ]);
    mount();
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    saveUnitRules.mockImplementation((_id: string, _choice: unknown, done: () => void): void =>
      done(),
    );

    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['node-1', 'unit-parent'],
    });

    expect(saveUnitRules.mock.calls[0]?.[1]).toEqual({
      mode: 'AND',
      prerequisiteIds: ['node-1', 'unit-parent'],
      rule: {
        op: 'AND',
        operands: [{ elementId: 'node-1', elementType: 'NODE' }, { elementId: 'unit-parent' }],
      },
    });
    store.sections.set([]);
  });

  it('saves a minimum-XP-only rule when creating a top-level section', () => {
    mount({ kind: 'section', sectionId: '' });
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    saveUnitRules.mockImplementation((_id: string, _choice: unknown, done: () => void): void =>
      done(),
    );

    fixture.componentInstance.create({
      title: 'Unidad XP',
      description: '',
      isVisible: true,
      minXp: 300,
    });

    expect(syncSections).toHaveBeenCalledTimes(1);
    expect(saveUnitRules).toHaveBeenCalledWith(
      'unit-new',
      {
        mode: 'AND',
        prerequisiteIds: [],
        rule: { op: 'AND', operands: [], minXp: 300 },
      },
      expect.any(Function),
      expect.any(Function),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('saves minimum XP together with prerequisite elements for a subsection', () => {
    mount();
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    saveUnitRules.mockImplementation((_id: string, _choice: unknown, done: () => void): void =>
      done(),
    );

    fixture.componentInstance.create({
      title: 'Subsección XP',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
      minXp: 150,
    });

    expect(saveUnitRules).toHaveBeenCalledWith(
      'unit-new',
      {
        mode: 'AND',
        prerequisiteIds: ['unit-1'],
        rule: { op: 'AND', operands: [{ elementId: 'unit-1' }], minXp: 150 },
      },
      expect.any(Function),
      expect.any(Function),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('saves minimum XP on a roadmap-only section without calling Courses', () => {
    mount({ kind: 'section', sectionId: '', roadmapId: 'rm-2' });
    addSection.mockImplementation(
      (_dto: unknown, _position: string, onOk: (section: { id: string }) => void): void =>
        onOk({ id: 'unit-own' }),
    );
    saveUnitRules.mockImplementation((_id: string, _choice: unknown, done: () => void): void =>
      done(),
    );

    fixture.componentInstance.create({
      title: 'Unidad propia XP',
      description: '',
      isVisible: true,
      minXp: 200,
    });

    expect(createSection).not.toHaveBeenCalled();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'unit-own',
      {
        mode: 'AND',
        prerequisiteIds: [],
        rule: { op: 'AND', operands: [], minXp: 200 },
      },
      expect.any(Function),
      expect.any(Function),
    );
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('skips saving a rule when neither prerequisites nor minimum XP are provided', () => {
    mount({ kind: 'section', sectionId: '' });

    fixture.componentInstance.create({
      title: 'Unidad sin regla',
      description: '',
      isVisible: false,
    });

    expect(syncSections).not.toHaveBeenCalled();
    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });

  it('leaves right away when nothing was typed', () => {
    mount();

    fixture.componentInstance.cancel();

    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
    expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
  });

  it('ignores a second click while the section is being created', () => {
    mount();
    createSection.mockReturnValue(new Subject());

    fixture.componentInstance.create({ title: 'Listas', description: '', isVisible: false });
    fixture.componentInstance.create({ title: 'Listas', description: '', isVisible: false });

    expect(createSection).toHaveBeenCalledTimes(1);
  });

  it('keeps the button disabled while the roadmap saves the rule of the new section', () => {
    mount();
    const pending = new Subject<{ id: string; title: string }>();
    createSection.mockReturnValue(pending);
    syncSections.mockImplementation((options: { onOk?: () => void }) => options.onOk?.());
    unitOfCourseSection.mockReturnValue({ id: 'unit-new' });
    // The rule is still being saved: the creation has not finished yet.
    saveUnitRules.mockImplementation(() => undefined);

    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
    });
    pending.next({ id: 'new-1', title: 'Listas' });
    pending.complete();

    expect(fixture.componentInstance.creating()).toBe(true);
    expect(navigateByUrl).not.toHaveBeenCalled();

    // The teacher clicks again while the rule is being saved: no second section.
    fixture.componentInstance.create({
      title: 'Listas',
      description: '',
      isVisible: false,
      prerequisiteIds: ['unit-1'],
    });

    expect(createSection).toHaveBeenCalledTimes(1);
  });

  it('does not create the section twice when the course cannot be opened again', async () => {
    mount();
    navigateByUrl.mockResolvedValue(false);

    fixture.componentInstance.create({ title: 'Listas', description: '', isVisible: false });
    await Promise.resolve();
    await Promise.resolve();

    expect(fixture.componentInstance.creating()).toBe(false);

    fixture.componentInstance.create({ title: 'Listas', description: '', isVisible: false });

    expect(createSection).toHaveBeenCalledTimes(1);
    expect(toast).toHaveBeenCalledWith(
      expect.stringContaining('no se pudo volver al curso'),
      expect.objectContaining({ tone: 'warning' }),
    );
  });
});
