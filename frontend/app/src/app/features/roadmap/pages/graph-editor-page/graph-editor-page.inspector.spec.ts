import { provideHttpClient } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  Activity,
  Connection,
  Roadmap,
  RoadmapRelation,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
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
              { op: 'OR', minXp: 0, operands: [{ elementId: 'B' }, { elementId: 'C' }] },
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
  addRelation: ReturnType<typeof vi.fn>;
  editActivity: ReturnType<typeof vi.fn>;
  updateRelation: ReturnType<typeof vi.fn>;
  removeRelation: ReturnType<typeof vi.fn>;
  sectionsSignal: ReturnType<typeof signal<Section[]>>;
}

function mount(query: Record<string, string> = { node: 'E' }): Mounted {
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
  const addRelation = vi.fn();
  const editActivity = vi.fn();
  const updateRelation = vi.fn();
  const removeRelation = vi.fn();
  const sectionsSignal = signal(sections);
  TestBed.configureTestingModule({
    imports: [GraphEditorPageComponent],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideSpanishI18n(),
      {
        provide: CourseRoadmapsService,
        useValue: {
          listResource: () => ({
            value: signal([]),
            error: signal(null),
            isLoading: signal(false),
          }),
        },
      },
      {
        provide: CohortGroupsService,
        useValue: { listGroups: () => ({ value: signal([]), error: signal(null) }) },
      },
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
          roadmapStatus: signal('ready'),
          sections: sectionsSignal,
          connections: signal(connections),
          courseCohortId: signal('course-1'),
          roadmapId: signal(null),
          selectedGroupId: signal(null),
          availableGroups: signal([]),
          loadMaterials: vi.fn(),
          materialChoicesOf: vi.fn(() => ({ status: 'unmatched', materials: [] })),
          sectionById: (id: string): Section | undefined =>
            sectionsSignal().find(section => section.id === id),
          ensureOpen: vi.fn(),
          filterByGroup: vi.fn(),
          reload: vi.fn(),
          saveRules,
          addRelation,
          editActivity,
          updateRelation,
          removeRelation,
          // The real store words the error from its code; here the screen's own text is enough.
          failureMessage: (_err: unknown, fallback: string): string => fallback,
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
    addRelation,
    editActivity,
    updateRelation,
    removeRelation,
    sectionsSignal,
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

/** A callback the first call of a store command received (`index` is its argument position). */
function callbackOf(command: ReturnType<typeof vi.fn>, index: number): () => void {
  const callback: unknown = command.mock.calls[0]?.[index];
  if (typeof callback !== 'function') throw new Error(`No callback at argument ${index}`);
  return callback as () => void;
}

/** Text of an element with its whitespace collapsed, as the teacher reads it. */
function textOf(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function hostOf(view: ComponentFixture<GraphEditorPageComponent>): HTMLElement {
  return view.nativeElement as HTMLElement;
}

describe('Learning map inspector · status line', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the incoming prerequisites and XP, updating when the selection changes', () => {
    const { page, view } = mount();
    const host = hostOf(view);
    expect(textOf(host.querySelector('.xp-pill'))).toBe('200 XP');
    expect(
      Array.from(
        host.querySelector('#connections-in')!.parentElement!.querySelectorAll('.connection-name'),
      ).map(textOf),
    ).toEqual(['Introducción', 'Práctica guiada', 'Cuestionario']);
    page.onSelectNode({ id: 'A' });
    view.detectChanges();
    expect(host.querySelector('.xp-pill')).toBeNull();
  });
});

/*
 * «Conexiones» in the head: every arrow touching the node, split into what it needs (Entrantes)
 * and what it unlocks or points to (Salientes). It is the keyboard way to each arrow, folded by
 * default so the head stays short (inspector doc, Node view · Conexiones).
 */
describe('Learning map inspector · connections', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('shows the connection groups without a toggle', () => {
    const { view } = mount();
    expect(hostOf(view).querySelector('.connections-toggle')).toBeNull();
    expect(hostOf(view).querySelector('#graph-connections')).not.toBeNull();
    expect(textOf(hostOf(view).querySelector('.connections-title'))).toBe('Conexiones');
  });

  /*
   * Entrantes are the arrows that end on the node: for E, the three prerequisites of its rule,
   * each with the other node's name, the type label and the full sentence for screen readers.
   * Given E, when its incoming rows are read, then they are A, B and C as «Requiere».
   */
  it('lists the prerequisites of E as incoming rows', () => {
    const { page } = mount();

    expect(page.incomingRows().map(({ name, type, text }) => ({ name, type, text }))).toEqual([
      {
        name: 'Introducción',
        type: 'Requiere',
        text: '«Entrega final» requiere «Introducción»',
      },
      {
        name: 'Práctica guiada',
        type: 'Requiere',
        text: '«Entrega final» requiere «Práctica guiada»',
      },
      { name: 'Cuestionario', type: 'Requiere', text: '«Entrega final» requiere «Cuestionario»' },
    ]);
  });

  /*
   * Salientes are the arrows that leave the node: E unlocks F (F requires E).
   * Given E, when its outgoing rows are read, then F is the only one, as «Requiere».
   */
  it('lists what E unlocks as outgoing rows', () => {
    const { page } = mount();

    expect(page.outgoingRows().map(({ name, type, text }) => ({ name, type, text }))).toEqual([
      {
        name: 'Validación final',
        type: 'Requiere',
        text: '«Validación final» requiere «Entrega final»',
      },
    ]);
  });

  /*
   * An informational relation shows its own label instead of the type name, and a hidden one is
   * still listed for the teacher (inspector doc, Conexiones; DEC-018 relation labels).
   * Given C, which D relates to with the hidden «Lectura de apoyo», when its rows are read,
   * then D is incoming with that label and E is outgoing.
   */
  it('labels an informational row with its own label and keeps a hidden one', () => {
    const { page } = mount();
    page.onSelectNode({ id: 'C' });

    expect(page.incomingRows().map(({ name, type, text }) => ({ name, type, text }))).toEqual([
      {
        name: 'Lectura extra',
        type: 'Lectura de apoyo',
        text: '«Lectura extra» y «Cuestionario»: Lectura de apoyo (oculta)',
      },
    ]);
    expect(page.outgoingRows().map(row => row.name)).toEqual(['Entrega final']);
  });

  /*
   * The toolbar's «Mostrar relaciones ocultas» also applies to the rows: the inspector never lists
   * an arrow the map hides.
   * Given C, when hidden relations are turned off, then its incoming row from D disappears.
   */
  it('follows the toolbar when hidden relations are turned off', () => {
    const { page } = mount();
    page.onSelectNode({ id: 'C' });

    page.showHidden.set(false);

    expect(page.incomingRows()).toEqual([]);
    expect(page.outgoingRows().map(row => row.name)).toEqual(['Entrega final']);
  });

  it('shows the selected node’s incoming rows after moving to another node', () => {
    const { page } = mount();
    page.onSelectNode({ id: 'F' });
    expect(page.incomingRows().map(row => row.name)).toEqual(['Entrega final']);
  });
});

/*
 * Relation view: a selected arrow drawn as ORIGEN, the type and DESTINO. For REQUIRES the origin
 * is the node that owns the rule, and removing it is only a draft change until the rule is saved;
 * informational relations are saved at once with their own commands (inspector doc, Relation view).
 */
describe('Learning map inspector · relation view', () => {
  afterEach(() => TestBed.resetTestingModule());

  /*
   * A REQUIRES relation reads «dependent ↓ Requiere prerequisite»: the owner of the rule on top,
   * although the map draws the arrow from the prerequisite (inspector doc, Relation view).
   * Given the A → E arrow selected, then E is the origin, A the destination, verb «Requiere», ↓.
   */
  it('puts the dependent on top and the prerequisite below for REQUIRES', () => {
    const { page, view } = mount();

    page.selectRelation(relationOf(page, 'A', 'E'));
    view.detectChanges();

    expect(page.edgeView()).toEqual({
      top: 'Entrega final',
      bottom: 'Introducción',
      verb: 'Requiere',
      arrow: '↓',
      hidden: false,
    });
    const ends = [...hostOf(view).querySelectorAll('.edge-end')].map(end => [
      textOf(end.querySelector('.edge-role')),
      textOf(end.querySelector('.edge-name')),
    ]);
    expect(ends).toEqual([
      ['Origen', 'Entrega final'],
      ['Destino', 'Introducción'],
    ]);
  });

  /*
   * An informational relation keeps the map's direction and its own label; a symmetric one uses
   * ↕ since it has no direction (inspector doc, Relation view).
   * Given A → B «Recomienda» and the hidden D – C «Lectura de apoyo»,
   * then the first reads A ↓ B and the second D ↕ C, hidden.
   */
  it('keeps the map direction for informational relations and uses ↕ for RELATED_TO', () => {
    const { page } = mount();

    page.selectRelation(relationOf(page, 'A', 'B'));
    expect(page.edgeView()).toEqual({
      top: 'Introducción',
      bottom: 'Práctica guiada',
      verb: 'Recomienda',
      arrow: '↓',
      hidden: false,
    });

    page.selectRelation(relationOf(page, 'D', 'C'));
    expect(page.edgeView()).toEqual({
      top: 'Lectura extra',
      bottom: 'Cuestionario',
      verb: 'Lectura de apoyo',
      arrow: '↕',
      hidden: true,
    });
  });

  /*
   * An informational relation saves its label and visibility at once through its own command; a
   * blank label goes as null so the type name is used (backend contract of `updateRelation`).
   * Given A → B selected, when it is hidden with a blank label and saved,
   * then `updateRelation('r1', { label: null, visible: false })` runs and success is announced.
   */
  it('saves an informational relation with a blank label as null', () => {
    const { page, updateRelation } = mount();
    page.selectRelation(relationOf(page, 'A', 'B'));
    page.edgeLabel.set('   ');
    page.edgeVisible.set(false);

    page.saveRelation();

    expect(updateRelation).toHaveBeenCalledExactlyOnceWith(
      'r1',
      { label: null, visible: false },
      expect.any(Function),
      expect.any(Function),
      // The screen words the failure itself: the store adds no toast.
      { inlineError: true },
    );
    expect(page.edgeSaving()).toBe(true);
    callbackOf(updateRelation, 2)();
    expect(page.edgeSaving()).toBe(false);
    expect(page.liveStatus()).toBe('Relación guardada.');
  });

  /*
   * Removing an informational relation asks first (destructive confirm) and removes exactly that
   * relation by id; a failure keeps it selected with the error (inspector doc, Relation view:
   * «Eliminar relación (confirm)»).
   * Given A → B selected, when removal is requested, then only the confirmation opens;
   * when it is confirmed, `removeRelation('r1')` runs; when the store fails, the error shows.
   */
  it('removes an informational relation by id only after the confirmation', () => {
    const { page, removeRelation } = mount();
    const key = relationOf(page, 'A', 'B').key;
    page.selectRelation(relationOf(page, 'A', 'B'));

    page.requestRemoveRelation();
    expect(page.confirmRemoveRelation()).toBe(true);
    expect(removeRelation).not.toHaveBeenCalled();

    // The confirm modal's «Quitar relación» calls this.
    page.removeRelation();
    expect(page.confirmRemoveRelation()).toBe(false);
    expect(removeRelation).toHaveBeenCalledExactlyOnceWith(
      'r1',
      expect.any(Function),
      expect.any(Function),
      // The screen words the failure itself: the store adds no toast.
      { inlineError: true },
    );

    callbackOf(removeRelation, 2)();
    expect(page.selectedRelation()?.key).toBe(key);
    expect(page.edgeError()).toBe('La relación no se quitó. Volvé a intentar.');
    expect(page.liveAlert()).toBe('La relación no se quitó. Volvé a intentar.');
  });

  /*
   * A REQUIRES relation is never saved or removed through the informational commands: it is part
   * of a rule (backend contract: requires arrows are projections of saved rules).
   * Given A → E selected, when save, remove request and remove run,
   * then no confirmation opens and neither command is called.
   */
  it('never sends a REQUIRES relation through the informational commands', () => {
    const { page, updateRelation, removeRelation } = mount();
    page.selectRelation(relationOf(page, 'A', 'E'));
    page.edgeLabel.set('Otra');

    page.saveRelation();
    page.requestRemoveRelation();
    page.removeRelation();

    expect(page.confirmRemoveRelation()).toBe(false);
    expect(updateRelation).not.toHaveBeenCalled();
    expect(removeRelation).not.toHaveBeenCalled();
  });
});

/*
 * Unit view: pressing a region's name shows the unit (name, order, node count) with the way to its
 * own prerequisites. It replaces the node view and must not trap the teacher there (inspector doc,
 * Views).
 */
describe('Learning map inspector · unit view', () => {
  afterEach(() => TestBed.resetTestingModule());

  /*
   * The unit view shows the region's name, its 1-based order and how many nodes it holds
   * (inspector doc, Views · Unit).
   * Given the scene, when «Práctica» is pressed, then the view shows it as order 2 with 2 nodes;
   * when it is pressed again, the view closes.
   */
  it('shows the selected unit and toggles it off on a second press', () => {
    const { page, view } = mount();

    page.onSelectUnit('u2');
    view.detectChanges();

    expect(page.selectedUnit()).toEqual({
      id: 'u2',
      name: 'Práctica',
      icon: '🗺️',
      biome: '',
      order: 2,
      nodeCount: 2,
    });
    const chips = textOf(hostOf(view).querySelector('.inspector-chips'));
    expect(chips).toContain('Sin bioma');
    expect(chips).toContain('2 nodos');
    expect(chips).toContain('2');

    page.onSelectUnit('u2');
    expect(page.selectedUnit()).toBeNull();
  });

  /*
   * The panel shows one thing at a time: a unit closes the relation view, and a node closes the
   * unit view (inspector doc, Views: the order the panel picks its view).
   * Given a relation selected, when a unit is pressed, the relation closes; when a node is
   * selected, the unit closes.
   */
  it('replaces the relation view and gives way to a node', () => {
    const { page } = mount();
    page.selectRelation(relationOf(page, 'A', 'B'));

    page.onSelectUnit('u1');
    expect(page.selectedRelation()).toBeNull();
    expect(page.selectedUnit()?.name).toBe('Fundamentos');

    page.onSelectNode({ id: 'B' });
    expect(page.selectedUnit()).toBeNull();
    expect(page.selectedId()).toBe('B');
  });
});

/*
 * Pending relation: a connection drawn in «Relacionar» mode waits for its type in a quick picker
 * next to the drop, or in the inspector via «Más opciones…». Every refused type must say why, and
 * cancelling must leave nothing behind (docs/roadmap/learning-map-editor.md; inspector doc, Views).
 */
describe('Learning map inspector · pending relation', () => {
  afterEach(() => TestBed.resetTestingModule());

  /*
   * The drop preselects the first allowed type (design decision: one click on the highlighted
   * option creates the usual relation).
   * Given A → F (A can be a prerequisite of F), when it is dropped,
   * then the pending pair is set, the type is REQUIRES and nothing is in the inspector yet.
   */
  it('preselects REQUIRES when it is allowed', () => {
    const { page } = mount();

    page.onConnect({ from: 'A', to: 'F' });

    expect(page.pending()).toEqual({ from: 'A', to: 'F' });
    expect(page.pendingType()).toBe('REQUIRES');
    expect(page.pendingInInspector()).toBe(false);
    expect(page.liveStatus()).toBe(
      'Relación propuesta: «Introducción» → «Validación final». Elegí el tipo.',
    );
  });

  /*
   * The quick picker offers Requiere, Recomienda and Relacionado, each with its sentence; a
   * refused one carries the policy's reason and the first allowed type is preselected
   * (learning-map-editor.md, quick type picker).
   * Given F → E (E already unlocks F), when it is dropped,
   * then REQUIRES is refused as a cycle and RECOMMENDS is preselected.
   */
  it('offers three quick types with sentences and refuses a cycle with its reason', () => {
    const { page } = mount();

    page.onConnect({ from: 'F', to: 'E' });

    expect(page.pendingType()).toBe('RECOMMENDS');
    expect(page.quickOptions()).toEqual([
      {
        type: 'REQUIRES',
        label: 'Requiere',
        sentence: '«Entrega final» requiere «Validación final»',
        allowed: false,
        reason: 'formaría un ciclo de prerrequisitos',
      },
      {
        type: 'RECOMMENDS',
        label: 'Recomienda',
        sentence: '«Validación final» recomienda «Entrega final»',
        allowed: true,
        reason: '',
      },
      {
        type: 'RELATED_TO',
        label: 'Relacionado con',
        sentence: '«Validación final» y «Entrega final» se relacionan',
        allowed: true,
        reason: '',
      },
    ]);
  });

  /*
   * A relation that already exists is refused for that type only (learning-map-editor.md:
   * `optionsFor` refuses duplicates); a REQUIRES already in the target's rule counts.
   * Given A → E (A is in E's rule) and A → B (A already recommends B),
   * then REQUIRES and RECOMMENDS respectively are refused as duplicates.
   */
  it('refuses a type the pair already has', () => {
    const { page } = mount();

    page.onConnect({ from: 'A', to: 'E' });
    expect(page.quickOptions()[0]).toMatchObject({
      type: 'REQUIRES',
      allowed: false,
      reason: 'ya existe esta relación',
    });
    expect(page.pendingType()).toBe('RECOMMENDS');

    page.onConnect({ from: 'A', to: 'B' });
    expect(page.quickOptions()[1]).toMatchObject({
      type: 'RECOMMENDS',
      allowed: false,
      reason: 'ya existe esta relación',
    });
    expect(page.pendingType()).toBe('REQUIRES');
  });

  /*
   * The quick picker opens near the drop but always fully inside the map (design decision in
   * `onConnect`: 300 × 260 px picker, 8 px margin).
   * Given a drop well inside and one near the bottom-right corner,
   * then the first opens 12 px from the pointer and the second is pulled back inside.
   */
  it('anchors the quick picker near the drop and inside the map', () => {
    const { page } = mount();

    page.onConnect({ from: 'A', to: 'F', x: 100, y: 50, viewportWidth: 1000, viewportHeight: 800 });
    expect(page.pendingAnchor()).toEqual({ x: 112, y: 62 });
    expect(page.popoverAnchor()).toEqual({ x: 112, y: 62 });

    page.onConnect({
      from: 'A',
      to: 'F',
      x: 990,
      y: 790,
      viewportWidth: 1000,
      viewportHeight: 800,
    });
    expect(page.pendingAnchor()).toEqual({ x: 700, y: 540 });
  });

  /*
   * The rendered picker disables a refused type and shows its reason in place of the sentence
   * (learning-map-editor.md, quick type picker).
   * Given F → E dropped and rendered, then «Requiere» is disabled with the cycle reason and
   * «Recomienda» is enabled with its sentence.
   */
  it('renders a refused quick type disabled with its reason', () => {
    const { page, view } = mount();

    page.onConnect({ from: 'F', to: 'E' });
    view.detectChanges();

    const options = [...hostOf(view).querySelectorAll('.relation-popover .popover-option')];
    const rows = options.map(option => ({
      disabled: option.querySelector('button')?.disabled,
      text: textOf(option),
    }));
    expect(rows).toEqual([
      { disabled: true, text: 'Requiere formaría un ciclo de prerrequisitos' },
      { disabled: false, text: 'Recomienda «Validación final» recomienda «Entrega final»' },
      {
        disabled: false,
        text: 'Relacionado con «Validación final» y «Entrega final» se relacionan',
      },
    ]);
  });

  /*
   * «Más opciones…» moves the pending relation into the inspector, reopening it if the teacher had
   * folded it, with every type and the refused ones disabled (inspector doc, Views · New relation).
   * Given a folded inspector and F → E dropped, when «Más opciones…» is pressed,
   * then the quick picker hides, the inspector opens on both ends and REQUIRES is disabled.
   */
  it('moves the pending relation to the inspector with every type', () => {
    const { page } = mount();
    expect(page.inspectorOpen()).toBe(true);
    page.onConnect({ from: 'F', to: 'E' });

    page.openPendingInInspector();

    expect(page.pendingInInspector()).toBe(true);
    expect(page.popoverAnchor()).toBeNull();
    expect(page.inspectorOpen()).toBe(true);
    // «Recomienda» is preselected (REQUIRES would close a cycle): drawn source on top, as saved.
    expect(page.pendingEnds()).toEqual({
      top: 'Validación final',
      bottom: 'Entrega final',
      arrow: '↓',
    });
    expect(page.pendingTypeOptions()).toEqual([
      { value: 'REQUIRES', label: 'Requiere', disabled: true },
      { value: 'RECOMMENDS', label: 'Recomienda', disabled: false },
      { value: 'BELONGS_TO', label: 'Pertenece a', disabled: false },
      { value: 'PART_OF', label: 'Parte de', disabled: false },
      { value: 'RELATED_TO', label: 'Relacionado con', disabled: false },
    ]);
    expect(page.pendingChoice()?.type).toBe('RECOMMENDS');
  });

  /*
   * «Cancelar» drops the whole intent and creates nothing (inspector doc, Views · New relation).
   * Given F → E in the inspector after a refused REQUIRES confirm, when «Cancelar» is pressed,
   * then the pending pair, anchor, inspector view and error are cleared, and no draft or relation
   * was created.
   */
  it('clears everything and creates nothing on «Cancelar»', () => {
    const { page, addRelation } = mount();
    page.onConnect({ from: 'F', to: 'E' });
    page.openPendingInInspector();
    page.setPendingType('REQUIRES');
    page.confirmPending();
    expect(page.pendingError()).not.toBe('');

    page.cancelPending();

    expect(page.pending()).toBeNull();
    expect(page.pendingAnchor()).toBeNull();
    expect(page.pendingInInspector()).toBe(false);
    expect(page.pendingEnds()).toBeNull();
    expect(page.pendingError()).toBe('');
    expect(page.liveStatus()).toBe('Relación cancelada; no se creó nada.');
    expect(page.drafts().size).toBe(0);
    expect(addRelation).not.toHaveBeenCalled();
  });

  /*
   * Leaving «Relacionar» mode cancels a pending relation silently: the mode change is what gets
   * announced (`setMode` calls `cancelPending(false)`).
   * Given F → E pending in connect mode, when the teacher switches back to «Seleccionar»,
   * then nothing is pending and the announcement is the mode change.
   */
  it('cancels a pending relation silently when connect mode is left', () => {
    const { page } = mount();
    page.setMode('connect');
    page.onConnect({ from: 'F', to: 'E' });

    page.setMode('select');

    expect(page.pending()).toBeNull();
    expect(page.liveStatus()).toBe('Modo seleccionar.');
  });

  /*
   * Drag feedback: a target is valid when at least one type is possible (learning-map-editor.md,
   * `canConnect` asks `optionsFor`). Self and unknown targets are refused; a cycle refuses only
   * REQUIRES, so the target stays droppable for an informational type.
   * Given the scene, then A → A and A → ghost are refused, A → F and F → E are connectable,
   * and F → E offers no REQUIRES.
   */
  it('refuses self and unknown targets; a cycle refuses only REQUIRES', () => {
    const { page } = mount();

    expect(page.isConnectable('A', 'A')).toBe(false);
    expect(page.isConnectable('A', 'ghost')).toBe(false);
    expect(page.isConnectable('A', 'F')).toBe(true);
    expect(page.isConnectable('F', 'E')).toBe(true);
    expect(
      page
        .optionsFor('F', 'E')
        .filter(option => option.allowed)
        .map(o => o.type),
    ).toEqual(['RECOMMENDS', 'BELONGS_TO', 'PART_OF', 'RELATED_TO']);
    expect(
      page.optionsFor('A', 'A').every(option => option.reason === 'es este mismo elemento'),
    ).toBe(true);
  });

  /*
   * The «Nueva relación» view uses the same orientation as the saved relation view (`edgeView`):
   * a requirement reads «dependent ↓ Requiere prerequisite», an informational relation «source ↓
   * type target», and a relation without direction uses ↕.
   * Given F → E moved to the inspector with «Más opciones…»
   * When the type changes between «Recomienda», «Relacionado con» and «Requiere»
   * Then the ends and the arrow follow the type exactly as the saved view would draw them
   */
  it('draws a new informational relation in the same orientation as the saved relation view', () => {
    const { page } = mount();
    page.setMode('connect');
    page.onConnect({ from: 'F', to: 'E' });
    page.openPendingInInspector();

    page.setPendingType('RECOMMENDS');
    expect(page.pendingEnds()).toEqual({
      top: 'Validación final',
      bottom: 'Entrega final',
      arrow: '↓',
    });

    page.setPendingType('RELATED_TO');
    expect(page.pendingEnds()?.arrow).toBe('↕');

    // A requirement puts the node that owns the rule (the dependent) on top.
    page.setPendingType('REQUIRES');
    expect(page.pendingEnds()).toEqual({
      top: 'Entrega final',
      bottom: 'Validación final',
      arrow: '↓',
    });
  });
});
