import { provideHttpClient } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  Activity,
  Connection,
  Roadmap,
  RoadmapRelation,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { SectionsService } from '../../../courses/data-access/sections.service';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { ResourceWizardHandoffService } from '../../ui/resource-wizard/resource-wizard-handoff.service';
import { GraphEditorPageComponent } from './graph-editor-page.component';

/** The six-node scene of docs/roadmap/graph-editor-handoff.md, with fixture ids A–F. */
function fixture(): {
  sections: Section[];
  connections: Connection[];
  relations: RoadmapRelation[];
} {
  const node = (id: string, name: string, extra: Partial<Activity> = {}): Activity => ({
    id,
    name,
    type: 'theoretical-challenge',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    ...extra,
  });
  const sections: Section[] = [
    {
      id: 'u1',
      name: 'Fundamentos',
      order: 0,
      xpThreshold: 0,
      activities: [
        node('A', 'Introducción'),
        node('D', 'Lectura extra', { type: 'theory', isMandatory: false }),
      ],
    },
    {
      id: 'u2',
      name: 'Práctica',
      order: 1,
      xpThreshold: 0,
      activities: [
        node('B', 'Práctica guiada', { type: 'practical-challenge' }),
        node('C', 'Cuestionario'),
      ],
    },
    {
      id: 'u3',
      name: 'Proyecto',
      order: 2,
      xpThreshold: 0,
      activities: [
        node('E', 'Entrega final', {
          type: 'practical-challenge',
          rule: {
            op: 'AND',
            minXp: 200,
            operands: [
              { elementId: 'A' },
              { op: 'OR', operands: [{ elementId: 'B' }, { elementId: 'C' }] },
            ],
          },
        }),
        node('F', 'Validación final'),
      ],
    },
  ];
  const connections: Connection[] = [
    { id: 'ae', nodeOriginId: 'A', nodeDestinationId: 'E' },
    { id: 'be', nodeOriginId: 'B', nodeDestinationId: 'E' },
    { id: 'ce', nodeOriginId: 'C', nodeDestinationId: 'E' },
    { id: 'ef', nodeOriginId: 'E', nodeDestinationId: 'F' },
  ];
  const relations: RoadmapRelation[] = [
    {
      id: 'r1',
      sourceId: 'A',
      targetId: 'B',
      relationType: 'RECOMMENDS',
      visible: true,
      affectsUnlock: false,
    },
    {
      id: 'r2',
      sourceId: 'D',
      targetId: 'C',
      relationType: 'RELATED_TO',
      label: 'Lectura de apoyo',
      visible: false,
      affectsUnlock: false,
    },
  ];
  return { sections, connections, relations };
}

interface Mounted {
  page: GraphEditorPageComponent;
  view: ComponentFixture<GraphEditorPageComponent>;
  saveRules: ReturnType<typeof vi.fn>;
  saveUnitRules: ReturnType<typeof vi.fn>;
  addRelation: ReturnType<typeof vi.fn>;
  editActivity: ReturnType<typeof vi.fn>;
  moveActivityToSection: ReturnType<typeof vi.fn>;
  updateRelation: ReturnType<typeof vi.fn>;
  removeRelation: ReturnType<typeof vi.fn>;
  sectionsSignal: ReturnType<typeof signal<Section[]>>;
  contentsLoading: ReturnType<typeof signal<boolean>>;
  contentsReload: ReturnType<typeof vi.fn>;
}

function mount(
  query: Record<string, string> = { node: 'E' },
  initialContents: CourseContent[] = [],
): Mounted {
  const { sections, connections, relations } = fixture();
  const roadmap: Roadmap = {
    courseCohortId: 'course-1',
    name: 'Programación',
    sections,
    connections,
    relations,
  };
  const params = new BehaviorSubject(convertToParamMap({ id: 'course-1' }));
  const queryParams = new BehaviorSubject(convertToParamMap(query));
  const saveRules = vi.fn();
  const saveUnitRules = vi.fn();
  const addRelation = vi.fn();
  const editActivity = vi.fn();
  const moveActivityToSection = vi.fn();
  const updateRelation = vi.fn();
  const removeRelation = vi.fn();
  const sectionsSignal = signal(sections);
  const contentsSignal = signal(initialContents);
  const contentsLoading = signal(false);
  const contentsReload = vi.fn((): boolean => !contentsLoading());
  const roadmapStatus = signal<'ready' | 'missing' | 'error'>('ready');
  const listReload = vi.fn();
  const createRoadmap = vi.fn(() => of({}));
  const createSection = vi.fn(() => of({ id: 'course-section-new' }));
  TestBed.configureTestingModule({
    imports: [GraphEditorPageComponent],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideSpanishI18n(),
      {
        provide: CourseContentService,
        useValue: {
          listContents: (): unknown => ({
            hasValue: (): boolean => true,
            value: contentsSignal,
            error: signal(null),
            isLoading: contentsLoading,
            reload: contentsReload,
          }),
          getContent: vi.fn((id: string) => of(contentsSignal().find(item => item.id === id))),
        },
      },
      {
        provide: CourseRoadmapsService,
        useValue: {
          create: createRoadmap,
          listResource: (): unknown => ({
            reload: listReload,
            value: signal([
              { roadmapId: 'primary', name: 'Primary', isPrimary: true, sectionSource: 'COURSE' },
              {
                roadmapId: 'secondary',
                name: 'Secondary',
                isPrimary: false,
                sectionSource: 'OWN',
                visibleToAll: false,
                groupIds: ['group-1'],
              },
            ]),
            error: signal(null),
            isLoading: signal(false),
          }),
        },
      },
      {
        provide: CohortGroupsService,
        useValue: {
          listGroups: (): unknown => ({
            value: signal([{ id: 'group-1', name: 'el equipo del módulo' }]),
            error: signal(null),
          }),
        },
      },
      {
        provide: CohortContextFacade,
        useValue: {
          cohort: signal({ id: 'course-1', courseBaseName: 'Programación IV' }),
          canWrite: signal(true),
          loadCohort: vi.fn(),
        },
      },
      {
        provide: SectionsService,
        useValue: {
          createSection,
          getSectionById: (): unknown => ({
            hasValue: (): boolean => false,
            value: signal(undefined),
            isLoading: signal(false),
            error: signal(null),
            reload: vi.fn(),
          }),
        },
      },
      { provide: PermissionsService, useValue: { can: (): boolean => false } },
      {
        provide: ActivatedRoute,
        useValue: {
          paramMap: params,
          queryParamMap: queryParams,
          snapshot: { paramMap: params.value, queryParamMap: queryParams.value },
          parent: { paramMap: params, snapshot: { paramMap: params.value } },
        },
      },
      {
        provide: RoadmapStore,
        useValue: {
          roadmap: signal(roadmap),
          roadmapStatus,
          sections: sectionsSignal,
          connections: signal(connections),
          courseCohortId: signal('course-1'),
          roadmapId: signal(query['roadmap'] ?? null),
          selectedGroupId: signal(null),
          availableGroups: signal([]),
          addSection: vi.fn(),
          editSection: vi.fn(),
          updateSectionVisibility: vi.fn(),
          syncSections: vi.fn(),
          ensureOpen: vi.fn(),
          filterByGroup: vi.fn(),
          reload: vi.fn(),
          loadMaterials: vi.fn(),
          materialChoicesOf: vi.fn(() => ({ status: 'unmatched', materials: [] })),
          saveRules,
          saveUnitRules,
          requirersOf: vi.fn((nodeId: string) =>
            nodeId === 'A' ? [sections[2].activities[0]] : [],
          ),
          turnOff: vi.fn(),
          updateAvailability: vi.fn(),
          sectionById: (id: string): Section | undefined =>
            sectionsSignal().find(section => section.id === id),
          addRelation,
          editActivity,
          moveActivityToSection,
          updateRelation,
          removeRelation,
          // The real store words the error from its code; here the screen's own text is enough.
          failureMessage: (err: unknown, fallback: string): string =>
            (err as { reason?: string } | null)?.reason ?? fallback,
        },
      },
    ],
  });
  const view = TestBed.createComponent(GraphEditorPageComponent);
  view.detectChanges();
  return {
    page: view.componentInstance,
    view,
    saveRules,
    saveUnitRules,
    addRelation,
    editActivity,
    moveActivityToSection,
    updateRelation,
    removeRelation,
    sectionsSignal,
    contentsLoading,
    contentsReload,
  };
}

/** The relation of the list that goes from `source` to `target`. */
function relationOf(
  page: GraphEditorPageComponent,
  source: string,
  target: string,
): ReturnType<GraphEditorPageComponent['relations']>[number] {
  const relation = page
    .relations()
    .find(item => item.sourceId === source && item.targetId === target);
  if (!relation) throw new Error(`No relation ${source} → ${target}`);
  return relation;
}

describe('GraphEditorPageComponent on a narrow viewport', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });

  it('moves focus into a drawer and returns it to its trigger after Escape', async () => {
    vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ matches: true }));
    vi.stubGlobal('innerWidth', 360);
    const { view } = mount({});
    const host = view.nativeElement as HTMLElement;
    const trigger = host.querySelector<HTMLButtonElement>('.mobile-actions button');
    expect(trigger).toBeTruthy();
    trigger?.focus();
    trigger?.click();
    view.detectChanges();
    await view.whenStable();
    const dialog = host.querySelector<HTMLElement>('generic-drawer#graph-structure [role=dialog]');
    expect(dialog?.contains(document.activeElement)).toBe(true);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    await view.whenStable();
    expect(document.activeElement).toBe(trigger);
  });

  it('opens only one drawer and opens the inspector for a selected node', () => {
    vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ matches: true }));
    vi.stubGlobal('innerWidth', 360);
    const { page, view } = mount({});
    expect(page.isMobile()).toBe(true);
    expect(page.mobilePanel()).toBeNull();
    const host = view.nativeElement as HTMLElement;
    expect(host.querySelector('generic-dropdown')).toBeTruthy();
    expect(host.querySelector('.topbar-search')).toBeTruthy();
    const actions = host.querySelectorAll('.mobile-actions button');
    expect(actions.length).toBe(2);
    (actions[0] as HTMLButtonElement).click();
    view.detectChanges();
    expect(page.treeVisible()).toBe(true);
    expect(page.inspectorOpen()).toBe(false);
    page.selectTreeItem({ id: 'A', kind: 'node' });
    view.detectChanges();
    expect(page.treeVisible()).toBe(false);
    expect(page.inspectorOpen()).toBe(true);
    expect(
      (view.nativeElement as HTMLElement).querySelector('generic-drawer#graph-panel'),
    ).toBeTruthy();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    expect(page.mobilePanel()).toBeNull();
  });

  it('lets Escape clear selection, pending relation, or batch when only a mobile panel is open (N-17)', () => {
    vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ matches: true }));
    vi.stubGlobal('innerWidth', 360);
    const { page, view } = mount({});

    // Selected node with the mobile inspector drawer open.
    page.selectTreeItem({ id: 'A', kind: 'node' });
    view.detectChanges();
    expect(page.mobilePanel()).toBe('inspector');
    expect(page.selectedId()).toBe('A');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    expect(page.selectedId()).toBeNull();
    expect(page.mobilePanel()).toBeNull();

    // Pending connection with a mobile drawer open.
    page.onConnect({ from: 'A', to: 'C' });
    page.mobilePanel.set('inspector');
    view.detectChanges();
    expect(page.pending()).not.toBeNull();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    expect(page.pending()).toBeNull();
    expect(page.mobilePanel()).toBeNull();

    // Active batch with the mobile structure drawer open.
    page.startBatch();
    page.mobilePanel.set('tree');
    view.detectChanges();
    expect(page.batchActive()).toBe(true);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    expect(page.batchActive()).toBe(false);
    expect(page.mobilePanel()).toBeNull();

    // A real overlay above the mobile panel still claims Escape without clearing selection.
    page.selectTreeItem({ id: 'A', kind: 'node' });
    page.biomeDialogOpen.set(true);
    view.detectChanges();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    expect(page.selectedId()).toBe('A');
  });
});

describe('GraphEditorPageComponent (six-node fixture)', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('rejects a cyclic REQUIRES connection without saving', () => {
    const { page, saveRules } = mount();
    page.onConnect({ from: 'F', to: 'E' });
    page.setPendingType('REQUIRES');
    page.confirmPending();
    expect(page.pending()).not.toBeNull();
    expect(page.pendingError()).toContain('ciclo');
    expect(saveRules).not.toHaveBeenCalled();
  });

  it('saves a REQUIRES connection immediately and closes it only after success', () => {
    const { page, saveRules } = mount();
    page.onConnect({ from: 'A', to: 'F' });
    page.setPendingType('REQUIRES');
    page.confirmPending();
    expect(saveRules).toHaveBeenCalledWith(
      'F',
      { mode: 'AND', prerequisiteIds: ['A', 'E'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    expect(page.pending()).not.toBeNull();
    expect(page.pendingBusy()).toBe(true);
    (saveRules.mock.calls[0][2] as () => void)();
    expect(page.pending()).toBeNull();
    expect(page.pendingBusy()).toBe(false);
    expect(page.selectedId()).toBe('F');
    expect(page.drafts().size).toBe(0);
  });

  it('keeps the REQUIRES connection open when saving fails', () => {
    const { page, saveRules } = mount();
    page.onConnect({ from: 'A', to: 'F' });
    page.setPendingType('REQUIRES');
    page.confirmPending();
    (saveRules.mock.calls[0][3] as (err: unknown) => void)({ reason: 'Cycle detected' });
    expect(page.pending()).not.toBeNull();
    expect(page.pendingBusy()).toBe(false);
    expect(page.pendingError()).toBe('Cycle detected');
    expect(page.liveAlert()).toBe('Cycle detected');
  });

  it('navigates to SubsectionCreatePage from the section menu add action for Courses and OWN-roadmap sections', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.sectionAction({ id: 'u1', action: 'add' });

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'subsection', 'new'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: null,
          group: 'group-1',
          prerequisiteId: undefined,
          prerequisiteKind: undefined,
          returnUrl: router.url,
        },
      },
    );

    TestBed.resetTestingModule();
    const own = mount({ roadmap: 'secondary' });
    const ownRouter = TestBed.inject(Router);
    const ownNavigate = vi.spyOn(ownRouter, 'navigate').mockResolvedValue(true);

    own.page.sectionAction({ id: 'u1', action: 'add' });

    expect(ownNavigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'subsection', 'new'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: 'secondary',
          group: 'group-1',
          prerequisiteId: undefined,
          prerequisiteKind: undefined,
          returnUrl: ownRouter.url,
        },
      },
    );
  });

  it('opens creation with the canvas section and prerequisite context', () => {
    const { page } = mount();
    page.openCreation({ sectionId: 'u1', prerequisiteId: 'A' });
    expect(page.creationContext()).toEqual({ sectionId: 'u1', prerequisiteId: 'A' });
  });

  it('announces typed section prerequisites in the creation context', () => {
    const { page } = mount();
    page.openCreation({ sectionId: 'u2', prerequisiteId: 'u1', prerequisiteKind: 'section' });
    expect(page.liveStatus()).toContain('Práctica');
    expect(page.liveStatus()).toContain('Fundamentos');
  });

  it('opens creation instead of navigating when adding a node', () => {
    const { page } = mount();
    page.onAddNode();
    expect(page.creationContext()).toEqual({});
  });

  it('toggles the structure panel with a shortcut and ignores modified shortcuts', () => {
    const { page } = mount({});
    page.onPanelKeydown(new KeyboardEvent('keydown', { key: '[' }));
    expect(page.treeCollapsed()).toBe(true);
    page.onPanelKeydown(new KeyboardEvent('keydown', { key: '[', ctrlKey: true }));
    expect(page.treeCollapsed()).toBe(true);
  });

  it('clears a selected node, section or relation on Escape and returns focus to the canvas', async () => {
    const { page, view } = mount();
    const host = view.nativeElement as HTMLElement;
    const viewport = host.querySelector<HTMLElement>('.viewport');
    expect(viewport).not.toBeNull();
    expect(page.selectedId()).toBe('E');

    viewport?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
    );
    view.detectChanges();
    await view.whenStable();

    expect(page.selectedId()).toBeNull();
    expect(host.querySelector('app-graph-overview-panel')).not.toBeNull();
    expect(document.activeElement).toBe(viewport);

    page.onSelectUnit('u1');
    view.detectChanges();
    expect(page.selectedUnitId()).toBe('u1');
    window.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
    );
    view.detectChanges();
    await view.whenStable();
    expect(page.selectedUnitId()).toBeNull();
    expect(document.activeElement).toBe(viewport);

    const relation = page.relations()[0];
    page.selectRelation(relation);
    view.detectChanges();
    expect(page.selectedRelationKey()).toBe(relation.key);
    viewport?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
    );
    view.detectChanges();
    await view.whenStable();
    expect(page.selectedRelationKey()).toBeNull();
    expect(document.activeElement).toBe(viewport);
  });

  it('does not clear selection on Escape when typing in an input or when a modal is open', () => {
    const { page, view } = mount();
    const host = view.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('input');
    expect(page.selectedId()).toBe('E');

    input?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
    );
    expect(page.selectedId()).toBe('E');

    page.biomeDialogOpen.set(true);
    view.detectChanges();
    document.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
    );
    expect(page.selectedId()).toBe('E');
  });

  it('keeps the inspector collapsed on selection without changing its preference', () => {
    const { page } = mount({});
    page.sidePanelCollapsed.set(true);
    page.onSelectNode({ id: 'A' });
    expect(page.inspectorOpen()).toBe(false);
    expect(page.sidePanelCollapsed()).toBe(true);
  });

  it('starts with the overview when no node is requested', () => {
    const { page, view } = mount({});
    expect(page.selectedId()).toBeNull();
    expect(
      (view.nativeElement as HTMLElement).querySelector('app-graph-overview-panel'),
    ).not.toBeNull();
  });

  it('selects a section from the structure tree', () => {
    const { page } = mount({});
    page.selectTreeItem({ id: 'u1', kind: 'section' });
    expect(page.selectedUnitId()).toBe('u1');
    expect(page.selectedId()).toBeNull();
  });

  it('opens on the node an entry point asks for, and ignores an unknown one', () => {
    expect(mount({ node: 'F' }).page.selectedId()).toBe('F');
    TestBed.resetTestingModule();
    expect(mount({ node: 'ghost' }).page.selectedId()).toBeNull();
  });

  it('uses section names in prerequisite relation sentences', () => {
    const { page, sectionsSignal } = mount();
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u2' ? { ...section, prerequisiteSectionIds: ['u1'] } : section,
      ),
    );
    expect(page.relationRows().map(row => row.text)).toContain('«Práctica» requiere «Fundamentos»');
  });

  it('refuses D because it is optional and F because it closes a cycle', () => {
    const { page } = mount();
    // The canvas of E carries the shared policy's verdict for every node of the course.
    const items = page.canvas()?.units.flatMap(unit => unit.items) ?? [];

    expect(items.find(item => item.id === 'D')?.reasons).toEqual(['optional']);
    expect(items.find(item => item.id === 'F')?.reasons).toEqual(['cycle']);
    expect(items.find(item => item.id === 'E')?.self).toBe(true);
  });
});

describe('GraphEditorPageComponent node shape', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('restores per-teacher preferences and falls back to cards when storage fails', () => {
    const { page } = mount();
    const restore = (
      page as unknown as { restorePanelPreferences(id: string): void }
    ).restorePanelPreferences.bind(page);
    const getItem = vi
      .spyOn(Storage.prototype, 'getItem')
      .mockReturnValue('{"nodeShape":"circle"}');
    restore('teacher-1');
    expect(getItem).toHaveBeenCalledWith('roadmap.panels.teacher-1');
    expect(page.nodeShape()).toBe('circle');
    getItem.mockImplementation(() => {
      throw new Error('storage unavailable');
    });
    restore('teacher-1');
    expect(page.nodeShape()).toBe('card');
    getItem.mockRestore();
  });

  it('defaults to cards and announces changing to circles', () => {
    const { page } = mount();
    expect(page.nodeShape()).toBe('card');
    page.setNodeShape('circle');
    expect(page.nodeShape()).toBe('circle');
    expect(page.liveStatus()).toContain('Círculo');
    page.setNodeShape('invalid');
    expect(page.nodeShape()).toBe('circle');
  });
});

describe('GraphEditorPageComponent search', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('finds sections and nodes case- and accent-insensitively and cycles matches', () => {
    const { page } = mount();
    page.setSearchQuery('PRACTICA');
    expect(page.searchResults()).toEqual([
      { id: 'u2', kind: 'section' },
      { id: 'B', kind: 'node' },
    ]);
    page.searchNext(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(page.selectedUnitId()).toBe('u2');
    expect(page.searchIndex()).toBe(0);
    page.searchNext(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(page.selectedId()).toBe('B');
    expect(page.searchIndex()).toBe(1);
  });

  it('announces no matches and ignores other keys', () => {
    const { page } = mount();
    page.setSearchQuery('no matching item');
    page.searchNext(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(page.searchResults()).toEqual([]);
    expect(page.liveStatus()).toBe('No se encontraron resultados.');
    page.searchNext(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(page.searchIndex()).toBe(-1);
  });
});

describe('GraphEditorPageComponent «Datos» tab', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('does not submit an invalid destination', () => {
    const { page, moveActivityToSection } = mount();
    page.setMoveSection('missing-section');

    page.moveSelectedToSection();

    expect(moveActivityToSection).not.toHaveBeenCalled();
    expect(page.moveSectionPreflight()).not.toBe('');
  });

  it('rederives prerequisite eligibility from the reloaded store when D becomes mandatory', () => {
    const { page, sectionsSignal } = mount();
    const reasonsOfD = (): readonly string[] | undefined =>
      page
        .canvas()
        ?.units.flatMap(unit => unit.items)
        .find(item => item.id === 'D')?.reasons;
    expect(reasonsOfD()).toEqual(['optional']);

    sectionsSignal.set(
      sectionsSignal().map(section => ({
        ...section,
        activities: section.activities.map(activity =>
          activity.id === 'D' ? { ...activity, isMandatory: true } : activity,
        ),
      })),
    );

    expect(reasonsOfD()).toEqual([]);
  });
});

describe('GraphEditorPageComponent edge editor', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('renders every connection of the node as a pressed-state button', () => {
    const { page, view } = mount();
    // «Conexiones» is folded by default; the rows exist once it is open.
    page.connectionsOpen.set(true);
    view.detectChanges();
    const rows = (view.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
      'button[data-relation-key]',
    );
    expect(rows).toHaveLength(page.ownerRelationRows().length);
    expect(rows[0].getAttribute('aria-pressed')).toBe('false');

    const key = rows[0].getAttribute('data-relation-key');
    rows[0].click();
    view.detectChanges();

    // Pressing a row opens that relation in the panel, in place of the node view.
    expect(page.selectedRelation()?.key).toBe(key);
    expect((view.nativeElement as HTMLElement).querySelector('.edge-editor')).not.toBeNull();
  });

  it('saves the label and visibility of an informational relation by its id', () => {
    const { page, updateRelation } = mount();
    page.selectRelation(relationOf(page, 'A', 'B'));
    page.edgeLabel.set('  Conviene antes ');
    page.edgeVisible.set(false);

    page.saveRelation();

    expect(updateRelation).toHaveBeenCalledWith(
      'r1',
      { label: 'Conviene antes', visible: false },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    const onError = updateRelation.mock.calls[0][3] as (err: unknown) => void;
    onError(new Error('save failed'));
    expect(page.edgeLabel()).toBe('  Conviene antes ');
    expect(page.edgeError()).toContain('La relación no se guardó');
  });

  it('removes an informational relation only after the destructive confirmation', () => {
    const { page, view, removeRelation } = mount();
    page.selectRelation(relationOf(page, 'D', 'C'));

    page.requestRemoveRelation();
    view.detectChanges();
    expect(page.confirmRemoveRelation()).toBe(true);
    expect(removeRelation).not.toHaveBeenCalled();

    page.removeRelation();
    expect(removeRelation).toHaveBeenCalledWith('r2', expect.any(Function), expect.any(Function), {
      inlineError: true,
    });
    const onOk = removeRelation.mock.calls[0][1] as () => void;
    onOk();
    expect(page.selectedRelation()).toBeNull();
  });

  it('closes when a node is selected', () => {
    const { page } = mount();
    page.selectRelation(relationOf(page, 'A', 'B'));

    page.onSelectNode({ id: 'C' });

    expect(page.selectedRelation()).toBeNull();
    expect(page.selectedId()).toBe('C');
  });

  it('returns focus to the row on Escape', async () => {
    const { page, view } = mount();
    const host = view.nativeElement as HTMLElement;
    // The rows live in the folded «Conexiones» of the selected node (E).
    page.connectionsOpen.set(true);
    view.detectChanges();
    const key = relationOf(page, 'A', 'E').key;
    const row = host.querySelector<HTMLButtonElement>(`[data-relation-key="${CSS.escape(key)}"]`);
    row?.click();
    view.detectChanges();

    const editor = host.querySelector('.edge-editor');
    expect(editor).not.toBeNull();
    editor?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    view.detectChanges();
    await view.whenStable();

    expect(page.selectedRelation()).toBeNull();
    expect(host.querySelector('.edge-editor')).toBeNull();
    expect(document.activeElement?.getAttribute('data-relation-key')).toBe(key);
  });
});

describe('GraphEditorPageComponent leaving with drafts', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lets the teacher leave right away without drafts', () => {
    const { page } = mount();
    expect(page.canLeave()).toBe(true);
  });
});

describe('graph connection requests', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lists the selected node requirements with typed identities and names', () => {
    const { page } = mount();
    expect(page.inspectorPrerequisites()).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          ownerId: 'E',
          ownerKind: 'node',
          leafId: 'A',
          leafKind: 'node',
          name: 'Introducción',
        }),
      ]),
    );
  });

  it('uses the shared pessimistic rule command for a canvas arrow', () => {
    const { page, saveRules } = mount();
    const before = page.graphEdges();
    page.removeEdgeFromCanvas({ ownerId: 'E', ownerKind: 'node', leafId: 'A', leafKind: 'node' });
    expect(saveRules).toHaveBeenCalled();
    expect(page.graphEdges()).toEqual(before);
  });

  it('removes a saved leaf without flattening the rest of the rule', () => {
    const { page, saveRules } = mount();
    page.removeSavedConnection({ ownerId: 'E', ownerKind: 'node', leafId: 'A', leafKind: 'node' });
    expect(saveRules).toHaveBeenCalledWith(
      'E',
      expect.objectContaining({
        rule: {
          op: 'AND',
          minXp: 200,
          operands: [{ op: 'OR', operands: [{ elementId: 'B' }, { elementId: 'C' }] }],
        },
      }),
      expect.any(Function),
      expect.any(Function),
    );
  });

  it('removes only the requested typed identity when node and section ids coincide', () => {
    const { page, saveRules, sectionsSignal } = mount();
    sectionsSignal.update(sections =>
      sections.map(section => ({
        ...section,
        activities: section.activities.map(activity =>
          activity.id === 'E'
            ? {
                ...activity,
                rule: {
                  op: 'AND' as const,
                  operands: [
                    { elementId: 'u1', elementType: 'NODE' as const },
                    { elementId: 'u1', elementType: 'SECTION' as const },
                  ],
                },
              }
            : activity,
        ),
      })),
    );
    page.removeSavedConnection({ ownerId: 'E', ownerKind: 'node', leafId: 'u1', leafKind: 'node' });
    expect(saveRules).toHaveBeenCalledWith(
      'E',
      expect.objectContaining({
        rule: {
          op: 'AND',
          operands: [{ elementId: 'u1', elementType: 'SECTION' }],
        },
      }),
      expect.any(Function),
      expect.any(Function),
    );
  });

  it('closes and resets the batch panel from the view menu', () => {
    const { page } = mount();
    page.onViewMenu('batch');
    expect(page.batchActive()).toBe(true);
    expect(page.viewMenuItems().find(item => item.id === 'batch')?.disabled).toBe(false);
    page.batchSources.set([{ id: 'A', kind: 'node' }]);
    page.batchTarget.set({ id: 'u2', kind: 'section' });
    page.onViewMenu('batch');
    expect(page.batchActive()).toBe(false);
    expect(page.batchSources()).toEqual([]);
    expect(page.batchTarget()).toBeNull();
  });

  it('adds an external node as a typed leaf to a section rule', () => {
    const { page, saveUnitRules } = mount();
    page.onConnectionRequested({
      sourceId: 'A',
      sourceKind: 'node',
      targetId: 'u2',
      targetKind: 'section',
    });
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u2',
      expect.objectContaining({
        rule: { op: 'AND', operands: [{ elementId: 'A', elementType: 'NODE' }] },
      }),
      expect.any(Function),
      expect.any(Function),
    );
  });

  it('rejects a node contained by the target section and does not submit', () => {
    const { page, saveUnitRules } = mount();
    page.onConnectionRequested({
      sourceId: 'B',
      sourceKind: 'node',
      targetId: 'u2',
      targetKind: 'section',
    });
    expect(saveUnitRules).not.toHaveBeenCalled();
  });
});

describe('GraphEditorPageComponent roadmap context', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('opens the node edit page with roadmap context and return URL', () => {
    const { page } = mount({});
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const node = page.nodes().find(item => item.id === 'A')!;
    page.nodeAction({ id: 'A', action: 'edit' });
    const [commands, options] = navigate.mock.calls[0];
    expect(commands).toContain('A');
    expect(commands.at(-1)).toBe('edit');
    expect(options?.queryParams?.['nodeUnitId']).toBe(node.unitId);
    expect(options?.queryParams?.['returnUrl']).toBe(router.url);
  });

  it('asks before removing a recovery node from the graph, even with nothing depending on it', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section => ({
        ...section,
        activities: section.activities.map(activity =>
          activity.id === 'D' ? { ...activity, livesPolicy: 'RECOVERY' as const } : activity,
        ),
      })),
    );

    page.nodeAction({ id: 'D', action: 'delete' });

    expect(page.recoveryDeleteOpen()).toBe(true);
    expect(page.deletingNodeId()).toBe('D');
    page.cancelNodeDelete();
    expect(page.recoveryDeleteOpen()).toBe(false);
    expect(page.deletingNodeId()).toBeNull();
  });

  it('opens change on the challenge step, and edits a reading as content', () => {
    const { page } = mount({});
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    page.nodeAction({ id: 'A', action: 'change' });
    let [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-3)).toEqual(['challenge', 'A', 'edit']);
    expect(options?.queryParams?.['stepStart']).toBe('challenge');
    expect(options?.queryParams?.['returnUrl']).toBe(router.url);
    navigate.mockClear();
    page.nodeAction({ id: 'D', action: 'edit' });
    [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-3)).toEqual(['content', 'D', 'edit']);
    expect(options?.queryParams?.['nodeUnitId']).toBe('u1');
  });

  it('sends creation and prerequisite context to the challenge page without type', () => {
    const { page } = mount({});
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    page.openCreation({ sectionId: 'u2', prerequisiteId: 'A', prerequisiteKind: 'node' });
    page.onCreateChosen({ kind: 'challenge', sectionId: 'u2' });
    const [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-2)).toEqual(['challenge', 'new']);
    expect(options?.queryParams?.['nodeUnitId']).toBe('u2');
    expect(options?.queryParams?.['prerequisiteId']).toBe('A');
    expect(options?.queryParams?.['prerequisiteKind']).toBe('node');
    expect(options?.queryParams).not.toHaveProperty('type');
    expect(options?.queryParams?.['returnUrl']).toBe(router.url);
  });

  it('offers node rule editing in the menu and navigates with a node owner', () => {
    const { page } = mount();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    expect(
      page
        .nodeMenus()
        .get('E')
        ?.map(item => item.id),
    ).toContain('rule');
    page.nodeAction({ id: 'E', action: 'rule' });
    expect(navigate).toHaveBeenCalledWith([page.unitRulesLink()], {
      queryParams: { owner: 'node', id: 'E', returnUrl: TestBed.inject(Router).url },
    });
  });

  it('navigates to the selected secondary roadmap', async () => {
    const { page } = mount({});
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    await page.onRoadmapChange('secondary');
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({
      group: null,
      roadmap: 'secondary',
      node: null,
    });
    expect(navigate.mock.calls[0][1]?.queryParamsHandling).toBe('merge');
  });

  it('removes the roadmap parameter for the primary roadmap', async () => {
    const { page } = mount({ roadmap: 'secondary' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    await page.onRoadmapChange('primary');
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({
      group: null,
      roadmap: null,
      node: null,
    });
  });

  it('chooses a visible roadmap when the commission changes', async () => {
    const { page } = mount({ roadmap: 'secondary' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    await page.onCommissionChange('other-group');
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({
      group: 'other-group',
      roadmap: null,
      node: null,
    });
  });

  it('filters the nodes by the commission in the address, even with a single roadmap', () => {
    mount({ group: 'group-1' });
    const store = TestBed.inject(RoadmapStore);

    expect(store.filterByGroup).toHaveBeenLastCalledWith('group-1');
  });

  it('shows the whole roadmap without a commission, and clears the filter on leaving', () => {
    const { view } = mount({ group: 'group-1' });
    const store = TestBed.inject(RoadmapStore);

    view.destroy();

    expect(store.filterByGroup).toHaveBeenLastCalledWith(null);
    TestBed.resetTestingModule();

    mount({});
    expect(TestBed.inject(RoadmapStore).filterByGroup).toHaveBeenLastCalledWith(null);
  });
});

describe('GraphEditorPageComponent creation entry points', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('creates a missing course roadmap from the empty state and reloads both resources', () => {
    const { view } = mount();
    const store = TestBed.inject(RoadmapStore);
    const api = TestBed.inject(CourseRoadmapsService);
    (store.roadmapStatus as ReturnType<typeof signal<string>>).set('missing');
    view.detectChanges();
    const button = Array.from((view.nativeElement as HTMLElement).querySelectorAll('button')).find(
      element => element.textContent?.includes('Crear mapa del curso'),
    );
    expect(button).toBeTruthy();
    button?.click();
    expect(api.create).toHaveBeenCalledWith('course-1', expect.any(String));
    expect(store.reload).toHaveBeenCalled();
    expect(api.listResource(() => 'course-1').reload).toHaveBeenCalled();
  });

  it('keeps the retry action for a failed roadmap load', () => {
    const { view } = mount();
    const store = TestBed.inject(RoadmapStore);
    (store.roadmapStatus as ReturnType<typeof signal<string>>).set('error');
    view.detectChanges();
    const retry = (view.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'app-error-state button',
    );
    expect(retry).toBeTruthy();
    retry?.click();
    expect(store.reload).toHaveBeenCalled();
  });

  it.each<Record<string, string>>([{}, { roadmap: 'secondary' }])(
    'offers section creation to writers for %o',
    query => {
      const { page, view } = mount(query);
      page.onAddNode();
      view.detectChanges();
      expect(
        (view.nativeElement as HTMLElement).querySelector('app-create-type-chooser')?.textContent,
      ).toContain('Sección');
    },
  );

  it('exposes the simplified section menu in the exact order for Courses and OWN-roadmap sections', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1'
          ? {
              ...section,
              courseSectionId: 'sec-1',
              subsections: [
                {
                  id: 'd2',
                  name: 'D2',
                  xpThreshold: 0,
                  order: 1,
                  courseSectionId: 'sec-d2',
                  activities: [],
                  subsections: [
                    {
                      id: 'd3',
                      name: 'D3',
                      xpThreshold: 0,
                      order: 1,
                      courseSectionId: 'sec-d3',
                      activities: [],
                      subsections: [
                        {
                          id: 'd4',
                          name: 'D4',
                          xpThreshold: 0,
                          order: 1,
                          courseSectionId: 'sec-d4',
                          activities: [],
                          subsections: [
                            {
                              id: 'd5',
                              name: 'D5',
                              xpThreshold: 0,
                              order: 1,
                              courseSectionId: 'sec-d5',
                              visible: false,
                              activities: [],
                            },
                          ],
                        },
                      ],
                    },
                  ],
                },
              ],
            }
          : section,
      ),
    );

    expect(page.sectionMenus().get('u1')).toEqual([
      { id: 'biome', label: 'Tema / bioma' },
      { id: 'edit', label: 'Editar sección' },
      { id: 'add', label: 'Agregar subsección' },
      { id: 'hide', label: 'Ocultar' },
      { id: 'delete', label: 'Eliminar' },
    ]);
    expect(
      page
        .sectionMenus()
        .get('d5')
        ?.map(item => item.id),
    ).toEqual(['biome', 'edit', 'show', 'delete']);

    TestBed.resetTestingModule();
    const own = mount({ roadmap: 'secondary' });
    expect(
      own.page
        .sectionMenus()
        .get('u1')
        ?.map(item => item.id),
    ).toEqual(['biome', 'edit', 'add', 'hide', 'delete']);
  });

  it('navigates to SectionEditPage when editing a Courses-managed section and opens SectionFormModal for an OWN-roadmap section', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.sectionAction({ id: 'u1', action: 'edit' });

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'edit'],
      {
        queryParams: {
          returnUrl: router.url,
        },
      },
    );

    TestBed.resetTestingModule();
    const own = mount({ roadmap: 'secondary' });
    const ownStore = TestBed.inject(RoadmapStore);

    own.page.sectionAction({ id: 'u1', action: 'edit' });
    own.view.detectChanges();

    expect(own.page.ownSectionEditing()?.id).toBe('u1');
    expect(
      (own.view.nativeElement as HTMLElement).querySelector('app-section-form-modal'),
    ).not.toBeNull();
    expect(
      (own.view.nativeElement as HTMLElement).querySelector(
        'app-section-form-modal generic-textarea',
      ),
    ).toBeNull();
    own.page.saveOwnSectionEdit({ title: 'Renamed', description: '', isVisible: true });
    expect(ownStore.editSection).toHaveBeenCalledWith(
      'u1',
      { name: 'Renamed', xpThreshold: 0, biome: undefined },
      expect.any(Function),
      expect.any(Function),
    );
  });

  it('opens SectionEditPage on the rules step when editing a Courses section requires relation', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u2'
          ? {
              ...section,
              courseSectionId: 'sec-2',
              prerequisiteMode: 'AND',
              prerequisiteSectionIds: ['u1'],
            }
          : section,
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const sectionRelation = page
      .relations()
      .find(
        rel => rel.kind === 'requires' && rel.targetKind === 'section' && rel.targetId === 'u2',
      );
    expect(sectionRelation).toBeDefined();

    page.selectRelation(sectionRelation!);
    page.editRequiresRule();

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-2', 'edit'],
      {
        queryParams: {
          returnUrl: router.url,
          stepStart: 'rules',
        },
      },
    );
  });

  it('navigates to RepositorySelectionPage for a Courses section and opens the drawer for an OWN-roadmap unit', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.openCreation({ sectionId: 'u1' });
    page.onCreateChosen({ kind: 'repository', sectionId: 'u1' });

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'repository'],
      {
        queryParams: {
          returnUrl: router.url,
          nodeUnitId: 'u1',
        },
      },
    );

    TestBed.resetTestingModule();
    const own = mount({ roadmap: 'secondary' });
    const ownNavigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    own.page.openCreation({ sectionId: 'u1' });
    own.page.onCreateChosen({ kind: 'repository', sectionId: 'u1' });
    own.view.detectChanges();

    expect(ownNavigate).not.toHaveBeenCalled();
    expect(own.page.repositoryDrawerUnitId()).toBe('u1');
    expect(
      (own.view.nativeElement as HTMLElement).querySelector('app-repository-selection-drawer'),
    ).not.toBeNull();

    own.page.onRepositoryDrawerFinished();
    expect(own.page.repositoryDrawerUnitId()).toBeNull();
    expect(TestBed.inject(RoadmapStore).reload).toHaveBeenCalled();
  });

  it('navigates to the resource wizard page in edit mode for file/link/video/text nodes and keeps navigateNodeEdit for repos and challenges', () => {
    const initialContents: CourseContent[] = [
      {
        id: 'content-pdf',
        courseCohortId: 'course-1',
        courseSectionId: 'sec-1',
        type: 'FILE',
        title: 'Apunte PDF',
        externalUrl: null,
        fileName: 'apunte.pdf',
        contentType: 'application/pdf',
        size: 1024,
        status: 'READY',
        createdDatetime: '2026-01-01T00:00:00Z',
      },
      {
        id: 'content-repo',
        courseCohortId: 'course-1',
        courseSectionId: 'sec-1',
        type: 'GITHUB_REPO',
        title: 'Repo TP',
        externalUrl: 'https://github.com/utn/tp',
        fileName: null,
        contentType: null,
        size: null,
        status: 'READY',
        createdDatetime: '2026-01-01T00:00:00Z',
      },
    ];
    const { page, sectionsSignal } = mount({}, initialContents);
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1'
          ? {
              ...section,
              courseSectionId: 'sec-1',
              activities: [
                ...section.activities.map(activity =>
                  activity.id === 'D' ? { ...activity, contentId: 'content-pdf' } : activity,
                ),
                {
                  id: 'R',
                  name: 'Repo TP',
                  type: 'theory' as const,
                  isMandatory: true,
                  positionX: 0,
                  positionY: 0,
                  contentId: 'content-repo',
                },
              ],
            }
          : section,
      ),
    );
    const router = TestBed.inject(Router);
    const handoffService = TestBed.inject(ResourceWizardHandoffService);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.nodeAction({ id: 'D', action: 'edit' });

    const handoff = handoffService.take();
    expect(handoff?.edit).toMatchObject({
      rowKey: 'D',
      contentId: 'content-pdf',
      kind: 'file',
      title: 'Apunte PDF',
    });
    expect(handoff?.unitRows.map(row => row.id)).toContain('D');
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'resource-wizard'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: null,
          group: 'group-1',
          returnUrl: router.url,
        },
        state: handoff,
      },
    );

    navigate.mockClear();
    page.nodeAction({ id: 'R', action: 'edit' });
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'content', 'R', 'edit'],
      expect.any(Object),
    );

    navigate.mockClear();
    page.nodeAction({ id: 'B', action: 'edit' });
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'challenge', 'B', 'edit'],
      expect.any(Object),
    );
  });

  it('navigates to the resource wizard page with handoff for Courses-backed and OWN units when creating a resource (N-18)', () => {
    const { page, view, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const handoffService = TestBed.inject(ResourceWizardHandoffService);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.openCreation({ sectionId: 'u1' });
    page.onCreateChosen({ kind: 'resource', sectionId: 'u1' });
    view.detectChanges();

    const coursesHandoff = handoffService.take();
    expect(coursesHandoff?.edit).toBeNull();
    expect(coursesHandoff?.unitRows.length).toBeGreaterThan(0);
    expect(
      (view.nativeElement as HTMLElement).querySelector('app-resource-wizard-host'),
    ).toBeNull();
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'resource-wizard'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: null,
          group: 'group-1',
          returnUrl: router.url,
        },
        state: coursesHandoff,
      },
    );

    TestBed.resetTestingModule();
    const own = mount({ roadmap: 'secondary' });
    const ownRouter = TestBed.inject(Router);
    const ownHandoffService = TestBed.inject(ResourceWizardHandoffService);
    const ownNavigate = vi.spyOn(ownRouter, 'navigate').mockResolvedValue(true);

    own.page.openCreation({ sectionId: 'u1' });
    own.page.onCreateChosen({ kind: 'resource', sectionId: 'u1' });
    own.view.detectChanges();

    const ownHandoff = ownHandoffService.take();
    expect(ownHandoff?.edit).toBeNull();
    expect(ownNavigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'resource-wizard'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: 'secondary',
          group: 'group-1',
          returnUrl: ownRouter.url,
        },
        state: ownHandoff,
      },
    );
  });

  it('navigates to challenge creation without a preselected type', () => {
    const { page, sectionsSignal } = mount({});
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.openCreation({ sectionId: 'u1', prerequisiteId: 'A', prerequisiteKind: 'node' });
    page.onCreateChosen({ kind: 'challenge', sectionId: 'u1' });

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'course-1', 'general', 'sections', 'sec-1', 'challenge', 'new'],
      {
        queryParams: {
          nodeUnitId: 'u1',
          roadmapId: null,
          group: 'group-1',
          prerequisiteId: 'A',
          prerequisiteKind: 'node',
          returnUrl: router.url,
        },
      },
    );
    const [, extras] = navigate.mock.calls[0];
    expect(extras?.queryParams).not.toHaveProperty('type');
  });

  it('navigates to general/section/new for a course-managed section without opening SectionFormModal', () => {
    const { page, view } = mount({});
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.onAddNode();
    page.onCreateChosen({ kind: 'section', sectionId: '' });
    view.detectChanges();

    expect((view.nativeElement as HTMLElement).querySelector('app-section-form-modal')).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/courses', 'course-1', 'general', 'section', 'new'], {
      queryParams: { returnUrl: router.url, group: 'group-1' },
    });
  });

  it('navigates to general/section/new with roadmapId for an OWN roadmap section', () => {
    const { page, view } = mount({ roadmap: 'secondary' });
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.onAddNode();
    page.onCreateChosen({ kind: 'section', sectionId: '' });
    view.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/courses', 'course-1', 'general', 'section', 'new'], {
      queryParams: { returnUrl: router.url, roadmapId: 'secondary', group: 'group-1' },
    });
  });

  it('passes returnUrl with active group and roadmap to every screen opened from the graph', () => {
    const { page, sectionsSignal } = mount({ group: 'group-1' });
    sectionsSignal.update(sections =>
      sections.map(section =>
        section.id === 'u1' ? { ...section, courseSectionId: 'sec-1' } : section,
      ),
    );
    const router = TestBed.inject(Router);
    const graphUrl = '/roadmap/teacher/course/course-1/map?group=group-1&roadmap=primary';
    vi.spyOn(router, 'url', 'get').mockReturnValue(graphUrl);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    page.openNewSection();
    page.sectionAction({ id: 'u1', action: 'add' });
    page.sectionAction({ id: 'u1', action: 'edit' });
    page.openCreation({ sectionId: 'u1' });
    page.onCreateChosen({ kind: 'resource', sectionId: 'u1' });
    page.openCreation({ sectionId: 'u1' });
    page.onCreateChosen({ kind: 'repository', sectionId: 'u1' });
    page.openCreation({ sectionId: 'u1' });
    page.onCreateChosen({ kind: 'challenge', sectionId: 'u1' });
    page.nodeAction({ id: 'B', action: 'edit' });
    page.nodeAction({ id: 'B', action: 'rule' });

    expect(navigate).toHaveBeenCalledTimes(8);
    for (const [, extras] of navigate.mock.calls) {
      expect(extras?.queryParams?.['returnUrl']).toBe(graphUrl);
    }
  });

  it('queues a cohortContents reload via reloadAfterWrite when a write finishes mid-load', () => {
    const { page, view, contentsLoading, contentsReload } = mount({});
    contentsLoading.set(true);
    page.onRepositoryDrawerFinished();
    expect(contentsReload).toHaveBeenCalledTimes(1);

    contentsLoading.set(false);
    view.detectChanges();
    expect(contentsReload).toHaveBeenCalledTimes(2);
  });

  it('opens node deletion when returning from the resource wizard with removeRowKey in history state (N-18)', () => {
    history.replaceState({ removeRowKey: 'A' }, '');
    const { page, view } = mount({});
    view.detectChanges();
    expect(page.showNodeDeleteDialog()).toBe(true);
    expect((history.state as { removeRowKey?: string } | null)?.removeRowKey).toBeUndefined();
  });
});
