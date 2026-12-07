import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  Router,
  UrlTree,
  convertToParamMap,
  provideRouter,
  type ParamMap,
} from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { afterEach, describe, expect, it, vi, type Mock, type MockInstance } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  Activity,
  Connection,
  NodeType,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RequirementsPickerPageComponent } from './requirements-picker-page.component';

const COURSE = 'course-1';
const GRAPH_URL = `/roadmap/teacher/course/${COURSE}/graph`;
const MAP_URL = `/roadmap/teacher/course/${COURSE}/map`;

const activity = (
  id: string,
  name: string,
  type: NodeType,
  extra: Partial<Activity> = {},
): Activity => ({ id, name, type, isMandatory: true, positionX: 0, positionY: 0, ...extra });

/**
 * A course of six units in this order (subsection `z5` right after its parent):
 *
 * - u1 Fundamentos (Forest): a start boundary, n1, n2 (n2 requires n1 through a connection).
 * - u2 Estructuras (Desert): n3.
 * - u3 Álgebra (no biome): n4, n5 (boss with a saved grouped rule: n3 and (n1 or n4)), n6 optional.
 * - u4 Proyecto (Space): requires u5 through the flat `prerequisiteSectionIds`.
 * - u5 Redes (Snow): n8, no rule; holds the subsection z5 Laboratorio (n9).
 * - u6 Seguridad (Japan): saved tree «u4 and (u1 or u2)» with 150 XP.
 *
 * So u5 cannot require u4 (direct cycle), u6 (cycle through a rule tree) nor z5 (it contains it).
 */
function courseSections(): Section[] {
  return [
    {
      id: 'u1',
      name: 'Fundamentos',
      order: 0,
      xpThreshold: 0,
      biome: 'Forest',
      activities: [
        {
          id: 's1',
          name: 'Inicio',
          isMandatory: true,
          positionX: 0,
          positionY: 0,
          boundary: 'start',
        },
        activity('n1', 'Variables', 'theory'),
        activity('n2', 'Quiz de variables', 'theoretical-challenge'),
      ],
    },
    {
      id: 'u2',
      name: 'Estructuras',
      order: 1,
      xpThreshold: 0,
      biome: 'Desert',
      activities: [activity('n3', 'Listas', 'practical-challenge')],
    },
    {
      id: 'u3',
      name: 'Álgebra',
      order: 2,
      xpThreshold: 0,
      activities: [
        activity('n4', 'Matrices', 'theory'),
        activity('n5', 'Examen de álgebra', 'boss', {
          rule: {
            op: 'AND',
            operands: [
              { elementId: 'n3' },
              { op: 'OR', operands: [{ elementId: 'n1' }, { elementId: 'n4' }] },
            ],
          },
        }),
        activity('n6', 'Lectura extra', 'theory', { isMandatory: false }),
      ],
    },
    {
      id: 'u4',
      name: 'Proyecto',
      order: 3,
      xpThreshold: 0,
      biome: 'Space',
      prerequisiteMode: 'AND',
      prerequisiteSectionIds: ['u5'],
      activities: [activity('n7', 'Entrega', 'milestone')],
    },
    {
      id: 'u5',
      name: 'Redes',
      order: 4,
      xpThreshold: 0,
      biome: 'Snow',
      activities: [activity('n8', 'Protocolos', 'theory')],
      subsections: [
        {
          id: 'z5',
          name: 'Laboratorio',
          order: 0,
          xpThreshold: 0,
          parentSectionId: 'u5',
          activities: [activity('n9', 'Sockets', 'practical-challenge')],
        },
      ],
    },
    {
      id: 'u6',
      name: 'Seguridad',
      order: 5,
      xpThreshold: 0,
      biome: 'Japan',
      rule: {
        op: 'AND',
        operands: [
          { elementId: 'u4' },
          { op: 'OR', operands: [{ elementId: 'u1' }, { elementId: 'u2' }] },
        ],
        minXp: 150,
      },
      activities: [activity('n10', 'Cifrado', 'theory')],
    },
  ];
}

const CONNECTIONS: Connection[] = [{ id: 'n1-n2', nodeOriginId: 'n1', nodeDestinationId: 'n2' }];

interface Mounted {
  readonly page: RequirementsPickerPageComponent;
  readonly query: BehaviorSubject<ParamMap>;
  readonly saveRules: Mock<RoadmapStore['saveRules']>;
  readonly saveUnitRules: Mock<RoadmapStore['saveUnitRules']>;
  readonly failureMessage: Mock<RoadmapStore['failureMessage']>;
  readonly navigate: MockInstance<Router['navigateByUrl']>;
}

/**
 * Mounts the screen for one owner. `returnUrl` defaults to the graph editor with a query of its
 * own, so the tests can see that the editor's query survives the trip back.
 */
function mount(query: Record<string, string>, sections = courseSections()): Mounted {
  const params = new BehaviorSubject(convertToParamMap({ id: COURSE }));
  const queryMap = new BehaviorSubject(
    convertToParamMap({ returnUrl: `${GRAPH_URL}?view=units`, ...query }),
  );
  const saveRules = vi.fn<RoadmapStore['saveRules']>();
  const saveUnitRules = vi.fn<RoadmapStore['saveUnitRules']>();
  // The real store words the error from its code; the screen's own text is the fallback.
  const failureMessage = vi.fn((_err: unknown, fallback: string): string => fallback);
  TestBed.configureTestingModule({
    imports: [RequirementsPickerPageComponent],
    providers: [
      provideRouter([]),
      provideSpanishI18n(),
      {
        provide: ActivatedRoute,
        useValue: {
          paramMap: params,
          queryParamMap: queryMap,
          snapshot: { paramMap: params.value, queryParamMap: queryMap.value },
        },
      },
      {
        provide: RoadmapStore,
        useValue: {
          sections: signal(sections),
          connections: signal(CONNECTIONS),
          roadmapStatus: signal('ready'),
          ensureOpen: vi.fn(),
          saveRules,
          saveUnitRules,
          failureMessage,
        },
      },
    ],
  });
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  const page = TestBed.createComponent(RequirementsPickerPageComponent).componentInstance;
  return { page, query: queryMap, saveRules, saveUnitRules, failureMessage, navigate };
}

const unitOwner = (id = 'u5'): Mounted => mount({ owner: 'section', id });
const nodeOwner = (id = 'n3'): Mounted => mount({ owner: 'node', id });

function candidateIds(page: RequirementsPickerPageComponent): string[] {
  return page.candidates().map(candidate => candidate.id);
}

function candidate(
  page: RequirementsPickerPageComponent,
  id: string,
): ReturnType<RequirementsPickerPageComponent['candidates']>[number] | undefined {
  return page.candidates().find(item => item.id === id);
}

function pick(page: RequirementsPickerPageComponent, ...ids: string[]): void {
  for (const id of ids) page.toggleCandidate(id);
}

/** Where the last navigation went, as a URL string (a saved return carries a UrlTree). */
function lastNavigation(navigate: MockInstance<Router['navigateByUrl']>): string {
  const target = navigate.mock.lastCall?.[0];
  return target instanceof UrlTree ? TestBed.inject(Router).serializeUrl(target) : String(target);
}

/*
 * The candidate list of a unit owner: the left column the teacher scans to decide what a unit
 * needs. It must never offer a unit that would lock the course (a cycle, or a unit inside or
 * around the owner), and it must say why in a few words, or the teacher is left guessing.
 */
describe('RequirementsPickerPage flows: unit candidates', () => {
  afterEach(() => TestBed.resetTestingModule());

  // The owner is never a candidate: it can never require itself (screen doc, «Candidate list»).
  // Given the unit «Redes» opened as owner
  // When the candidate list is read
  // Then every other unit is listed in course order, the subsection included, and «Redes» is not
  it('lists every unit but the owner', () => {
    const { page } = unitOwner();

    expect(candidateIds(page)).toEqual(['u1', 'u2', 'u3', 'u4', 'z5', 'u6']);
  });

  // A row shows the biome icon on its accent and «N nodos» (screen doc, «Row»). Boundaries are
  // system nodes, not content, so they are not counted (HU-64).
  // Given units with Forest, Desert and no biome, one of them with a start boundary
  // When their rows are read
  // Then each carries its biome's icon and accent, a neutral one without biome, and its node count
  it('shows each unit with its biome icon, accent and node count', () => {
    const { page } = unitOwner();

    expect(candidate(page, 'u1')).toMatchObject({ icon: '🌲', accent: 'success', meta: '2 nodos' });
    expect(candidate(page, 'u2')).toMatchObject({ icon: '🏜️', accent: 'gold', meta: '1 nodo' });
    expect(candidate(page, 'u3')).toMatchObject({ icon: '🗺️', accent: 'neutral', meta: '3 nodos' });
    expect(candidate(page, 'u1')).toMatchObject({ eligible: true, short: '', full: '' });
  });

  // Cycles refuse a unit, whether the saved rule is flat or a tree (prerequisite policy; screen
  // doc, «Refused row»: short reason plus the full one in the tooltip).
  // Given u4 requiring «Redes» by `prerequisiteSectionIds` and u6 requiring u4 in a rule tree
  // When «Redes» looks at them
  // Then both are refused with «Crearía una dependencia circular» and the policy's full reason
  it('refuses a unit that already depends on the owner, directly or through a rule tree', () => {
    const { page } = unitOwner();

    for (const id of ['u4', 'u6']) {
      expect(candidate(page, id)).toMatchObject({
        eligible: false,
        short: 'Crearía una dependencia circular',
        full: 'formaría un ciclo de prerrequisitos',
      });
    }
  });

  // Containment refuses a unit in both directions (prerequisite policy, screen doc «Candidate
  // list»): a unit cannot wait for its own subsection, nor a subsection for the unit around it.
  // Given «Redes» and its subsection «Laboratorio»
  // When each one is opened as owner
  // Then the other one is refused with the generic short reason and the containment explanation
  it('refuses the subsection of the owner and the unit that contains the owner', () => {
    const containment = {
      eligible: false,
      short: 'No se puede usar como prerrequisito',
      full: 'contiene a este elemento o está dentro de él',
    };
    const parent = unitOwner('u5');
    expect(candidate(parent.page, 'z5')).toMatchObject(containment);
    TestBed.resetTestingModule();

    const child = unitOwner('z5');

    expect(candidateIds(child.page)).not.toContain('z5');
    expect(candidate(child.page, 'u5')).toMatchObject(containment);
  });

  // A subsection opens only inside its open unit (prerequisite policy, unit gate): «Laboratorio»
  // requiring «Proyecto», which requires «Redes», which cannot be completed without the nodes of
  // «Laboratorio», is a deadlock nobody could ever unlock.
  // Given the subsection «Laboratorio» as owner
  // When «Proyecto» (requires the parent «Redes») and «Seguridad» (requires «Proyecto») are read
  // Then both are refused as a cycle, while an unrelated unit such as «Fundamentos» stays eligible
  it('refuses a unit that requires the unit containing the owner (deadlock through containment)', () => {
    const { page } = unitOwner('z5');

    for (const id of ['u4', 'u6']) {
      expect(candidate(page, id)).toMatchObject({
        eligible: false,
        short: 'Crearía una dependencia circular',
        full: 'formaría un ciclo de prerrequisitos',
      });
    }
    expect(candidate(page, 'u1')).toMatchObject({ eligible: true, short: '', full: '' });
  });

  // One click on a row picks it, a second one takes it out (screen doc, «Normal flow»), and a
  // screen reader hears which one changed.
  // Given «Redes» with nothing picked
  // When «Fundamentos» is clicked twice
  // Then it is picked, announced, and then unpicked and announced again
  it('picks a row on the first click and unpicks it on the second', () => {
    const { page } = unitOwner();

    page.toggleCandidate('u1');
    expect(page.leafIds()).toEqual(['u1']);
    expect(candidate(page, 'u1')?.picked).toBe(true);
    expect(page.announcement()).toBe('«Fundamentos» marcado como prerrequisito.');

    page.toggleCandidate('u1');
    expect(page.leafIds()).toEqual([]);
    expect(candidate(page, 'u1')?.picked).toBe(false);
    expect(page.announcement()).toBe('«Fundamentos» quitado de la regla.');
  });

  // A refused unit never enters the draft, even if the click reaches the component (policy
  // checked again on every add, design decision of `applyCandidateBatch`).
  // Given «Redes» and the refused «Proyecto»
  // When «Proyecto» is toggled
  // Then nothing is picked and the screen reader hears that nothing was added
  it('never picks a refused unit', () => {
    const { page } = unitOwner();

    page.toggleCandidate('u4');

    expect(page.leafIds()).toEqual([]);
    expect(page.announcement()).toBe('No se agregó nada: hay elementos que no se pueden pedir.');
  });
});

/*
 * «Guardar y volver»: the only moment the teacher's choice reaches the backend. The payload must
 * follow the store contract (flat for a plain list, tree when a group or XP needs it, ids in course
 * order) and a failure must keep the teacher's work on screen instead of losing it.
 */
describe('RequirementsPickerPage flows: saving', () => {
  afterEach(() => TestBed.resetTestingModule());

  // A unit rule is saved with `saveUnitRules`, ids in course order, whatever the click order
  // (screen doc «Saving and leaving»; `draftToRule` sorts by position for a stable rule).
  // Given «Redes» as owner
  // When «Álgebra» and then «Fundamentos» are picked and saved
  // Then `saveUnitRules` gets the flat body with u1 before u3, and the node endpoint is untouched
  it('saves a unit rule with saveUnitRules and the ids in course order', () => {
    const { page, saveUnitRules, saveRules } = unitOwner();
    pick(page, 'u3', 'u1');

    page.save();

    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      { mode: 'AND', prerequisiteIds: ['u1', 'u3'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    expect(saveRules).not.toHaveBeenCalled();
  });

  it('saves a mixed unit and typed node rule', () => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'n1', 'u2');
    page.save();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      expect.objectContaining({
        rule: {
          op: 'AND',
          operands: [{ elementId: 'u2' }, { elementId: 'n1', elementType: 'NODE' }],
        },
      }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('preserves a node type when moving it into a group', () => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'n1', 'u2');
    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('n1', '1');
    page.applyCombine();
    page.save();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      expect.objectContaining({
        rule: {
          op: 'AND',
          operands: [
            { elementId: 'u2' },
            { op: 'AND', operands: [{ elementId: 'n1', elementType: 'NODE' }] },
          ],
        },
      }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('reads a saved typed node as picked and retains it on a subsequent save', () => {
    const sections = courseSections();
    sections[4].rule = { op: 'AND', operands: [{ elementId: 'n1', elementType: 'NODE' }] };
    const { page, saveUnitRules, navigate } = mount({ owner: 'section', id: 'u5' }, sections);
    expect(candidate(page, 'u1')?.contents.find(item => item.id === 'n1')?.picked).toBe(true);
    page.save();
    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalled();
    pick(page, 'u2');
    page.save();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      expect.objectContaining({
        rule: {
          op: 'AND',
          operands: [{ elementId: 'u2' }, { elementId: 'n1', elementType: 'NODE' }],
        },
      }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('refuses optional nodes and nodes inside the owner', () => {
    const { page } = unitOwner();
    pick(page, 'n6', 'n8', 'n9');
    expect(page.leafIds()).toEqual([]);
    expect(candidate(page, 'u3')?.contents.find(item => item.id === 'n6')?.eligible).toBe(false);
  });

  it('keeps eligible nodes visible in a refused unit', () => {
    const sections = courseSections();
    sections[0].activities[2].rule = {
      op: 'AND',
      operands: [{ elementId: 'u5', elementType: 'SECTION' }],
    };
    const { page } = mount({ owner: 'section', id: 'u5' }, sections);
    expect(candidate(page, 'u1')?.eligible).toBe(false);
    expect(candidate(page, 'u1')?.contents.find(item => item.id === 'n1')?.eligible).toBe(true);
    expect(candidate(page, 'u1')?.contents.find(item => item.id === 'n2')?.eligible).toBe(false);
    page.setListFilter('available');
    expect(candidateIds(page)).toContain('u1');
    pick(page, 'n1');
    expect(page.leafIds()).toContain('n1');
  });

  // A minimum XP cannot travel in the flat body, so it goes as a tree (backend contract,
  // `RuleSaveRequest.rule`: only when a flat list would lose something).
  // Given «Redes» with «Fundamentos» picked
  // When 200 XP is typed and the rule is saved
  // Then the call carries the tree with `minXp: 200` next to the flat fields
  it('sends the rule tree when a minimum XP is asked', () => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'u1');
    page.setXp('200');

    page.save();

    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      {
        mode: 'AND',
        prerequisiteIds: ['u1'],
        rule: { op: 'AND', operands: [{ elementId: 'u1' }], minXp: 200 },
      },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  // After a save the editor is told which element changed, keeping its own query (screen doc
  // «Saving and leaving»: `requirementsUpdated` in the query).
  // Given «Redes» opened from the graph editor with `?view=units`
  // When a pick is saved and the store confirms it
  // Then the screen goes back there with `requirementsUpdated=u5` added
  it('returns to the editor with requirementsUpdated after a successful save', () => {
    const { page, saveUnitRules, navigate } = unitOwner();
    saveUnitRules.mockImplementation((_id, _choice, onOk) => onOk?.());
    pick(page, 'u1');

    page.save();

    expect(page.saving()).toBe(false);
    expect(lastNavigation(navigate)).toBe(`${GRAPH_URL}?view=units&requirementsUpdated=u5`);
  });

  // A failed save keeps the draft and says so (screen doc; «lo que elegiste sigue acá» is the
  // promise of the error copy).
  // Given «Redes» with two picks and a store that answers with an error
  // When the rule is saved
  // Then the picks stay, the screen is still dirty, the error is shown and nothing navigates
  it('keeps the draft and shows the error when the save fails', () => {
    const { page, saveUnitRules, navigate } = unitOwner();
    saveUnitRules.mockImplementation((_id, _choice, _onOk, onError) => onError?.(new Error('409')));
    pick(page, 'u1', 'u2');

    page.save();

    expect(page.leafIds()).toEqual(['u1', 'u2']);
    expect(page.dirty()).toBe(true);
    expect(page.saving()).toBe(false);
    expect(page.saveError()).toBe(
      'La regla no se guardó. Volvé a intentar; lo que elegiste sigue acá.',
    );
    expect(navigate).not.toHaveBeenCalled();
  });

  // One failure, one message (audit 2026-10-27, theme 01): the footer says why the save failed
  // and the store is asked not to add its toast.
  // Given «Redes» with a pick and a store that refuses the rule with a reason
  // When the rule is saved
  // Then the footer shows that reason and the save asked for an inline error
  it('says why the save failed in the footer, without the store toast', () => {
    const { page, saveUnitRules, failureMessage } = unitOwner();
    const refused = Object.assign(new Error('409'), { status: 409 });
    saveUnitRules.mockImplementation((_id, _choice, _onOk, onError) => onError?.(refused));
    failureMessage.mockReturnValueOnce('Esa regla cerraría un ciclo.');
    pick(page, 'u1');

    page.save();

    expect(saveUnitRules.mock.calls[0][4]).toEqual({ inlineError: true });
    expect(failureMessage).toHaveBeenCalledWith(refused, expect.any(String));
    expect(page.saveError()).toBe('Esa regla cerraría un ciclo.');
  });

  // One request at a time: a second press while saving must not send the rule twice (design
  // decision, `saving` guard of `save()`).
  // Given a save still in flight (the store has not answered)
  // When «Guardar y volver» is pressed again
  // Then the store was called only once
  it('ignores a second save while the first one is in flight', () => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'u1');

    page.save();
    page.save();

    expect(page.saving()).toBe(true);
    expect(saveUnitRules).toHaveBeenCalledTimes(1);
  });

  it('saves a unit and a node together in a node rule with the unit typed as SECTION', () => {
    const { page, saveRules } = nodeOwner();
    pick(page, 'u1', 'n7');
    page.save();
    expect(saveRules).toHaveBeenCalledWith(
      'n3',
      expect.objectContaining({
        rule: {
          op: 'AND',
          operands: [{ elementId: 'u1', elementType: 'SECTION' }, { elementId: 'n7' }],
        },
      }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  it('refuses the owner unit while offering its other nodes but not the owner node', () => {
    const { page } = nodeOwner('n2');
    const ownerUnit = candidate(page, 'u1')!;
    expect(ownerUnit.eligible).toBe(false);
    expect(ownerUnit.contents.find(node => node.id === 'n1')?.eligible).toBe(true);
    expect(ownerUnit.contents.map(node => node.id)).not.toContain('n2');
  });

  // A node rule is saved with `saveRules`, node ids in course order across units (screen doc
  // «Saving and leaving»).
  // Given the node «Listas» as owner
  // When «Entrega» (u4) and then «Variables» (u1) are picked and saved
  // Then `saveRules` gets n1 before n7 and the unit endpoint is untouched
  it('saves a node rule with saveRules and the ids in course order', () => {
    const { page, saveRules, saveUnitRules } = nodeOwner();
    pick(page, 'n7', 'n1');

    page.save();

    expect(saveRules).toHaveBeenCalledWith(
      'n3',
      { mode: 'AND', prerequisiteIds: ['n1', 'n7'] },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    expect(saveUnitRules).not.toHaveBeenCalled();
  });
});

/*
 * Search and filters: a course can have dozens of units or hundreds of nodes, so the teacher has
 * to find one by typing it the way it comes out (no accents, any case) and narrow the list to
 * what is still available or already picked.
 */
describe('RequirementsPickerPage flows: search and filters', () => {
  afterEach(() => TestBed.resetTestingModule());

  // The search ignores case and accents (screen doc, «Search»: case and accent insensitive).
  // Given a unit called «Álgebra»
  // When the teacher types «ALGEBRA» or « álgebra » with spaces
  // Then only «Álgebra» is listed
  it('finds a unit ignoring case, accents and surrounding spaces', () => {
    const { page } = unitOwner();

    page.search.set('ALGEBRA');
    expect(candidateIds(page)).toEqual(['u3']);

    page.search.set('  álgebra ');
    expect(candidateIds(page)).toEqual(['u3']);
  });

  it('searches unit cards and nested nodes by name', () => {
    const { page } = nodeOwner();
    page.search.set('sockets');
    expect(candidateIds(page)).toEqual(['z5']);
    expect(candidate(page, 'z5')?.contents.map(node => node.id)).toEqual(['n9']);
    page.search.set('algebra');
    expect(candidateIds(page)).toEqual(['u3']);
    expect(candidate(page, 'u3')?.contents.map(node => node.id)).toEqual(['n5']);
  });

  // «Todas / Disponibles / Seleccionadas» replaces a second list of picks (screen doc, «Filter»).
  // Given «Redes» with «Fundamentos» picked
  // When each filter is chosen, then an unknown value
  // Then available retains u1 because it has unpicked nodes, picked shows u1, all shows everything,
  // and the unknown value leaves the last filter in place
  it('filters the list by available, picked and all', () => {
    const { page } = unitOwner();
    pick(page, 'u1');

    page.setListFilter('available');
    expect(candidateIds(page)).toEqual(['u1', 'u2', 'u3']);

    page.setListFilter('picked');
    expect(candidateIds(page)).toEqual(['u1']);

    page.setListFilter('all');
    expect(candidateIds(page)).toEqual(['u1', 'u2', 'u3', 'u4', 'z5', 'u6']);

    page.setListFilter('bogus');
    expect(page.listFilter()).toBe('all');
  });

  // «Seleccionadas» carries the count of picks, and the labels agree with what is listed
  // (screen doc, «Filter»; units are feminine in Spanish, nodes masculine).
  // Given a unit owner with two picks and a node owner with one
  // When the filter options are read
  // Then the unit labels read «Todas / Disponibles / Seleccionadas» (2), the node ones
  // «Todos / Disponibles / Seleccionados» (1)
  it('counts the picks on «Seleccionadas» and words the filter for units or nodes', () => {
    const unit = unitOwner();
    pick(unit.page, 'u1', 'u2');
    expect(unit.page.filterOptions()).toEqual([
      { value: 'all', label: 'Todos' },
      { value: 'available', label: 'Disponibles' },
      { value: 'picked', label: 'Seleccionados', count: 2 },
    ]);
    TestBed.resetTestingModule();

    const node = nodeOwner();
    pick(node.page, 'n1');

    expect(node.page.filterOptions().map(option => [option.label, option.count])).toEqual([
      ['Todos', undefined],
      ['Disponibles', undefined],
      ['Seleccionados', 1],
    ]);
  });

  // Node candidates follow the same policy: a node that already requires the owner closes a
  // cycle, an optional one can be skipped (prerequisite policy; screen doc, «Refused row»).
  // Given the node «Listas», required by the boss «Examen de álgebra», and the optional n6
  // When their rows are read
  // Then the boss reads the cycle reason, the optional node the generic one with its explanation
  it('refuses node candidates that close a cycle or are optional', () => {
    const { page } = nodeOwner();

    expect(candidateIds(page)).not.toContain('n3');
    expect(candidate(page, 'u3')?.contents.find(node => node.id === 'n5')).toMatchObject({
      eligible: false,
      short: 'Crearía una dependencia circular',
    });
    expect(candidate(page, 'u3')?.contents.find(node => node.id === 'n6')).toMatchObject({
      eligible: false,
      short: 'No se puede usar como prerrequisito',
      full: 'es opcional y el alumno puede saltearlo',
    });
  });
});

/*
 * The chevron of a unit row unfolds its nodes, so the teacher can check what a unit contains
 * before requiring it. Exploring must stay separate from picking, and only one unit opens at a
 * time so a long course never turns into an endless list.
 */
describe('RequirementsPickerPage flows: unit contents accordion', () => {
  afterEach(() => TestBed.resetTestingModule());

  // One unit unfolded at a time; a second press closes it (screen doc, «Chevron»).
  // Given «Redes» with every unit folded
  // When «Fundamentos» opens, then «Álgebra», then «Álgebra» again
  // Then only the last opened one is unfolded and the second press folds it, without picking
  it('unfolds one unit at a time and folds it on a second press', () => {
    const { page } = unitOwner();
    expect(page.expandedId()).toBeNull();

    page.toggleExpanded('u1');
    expect(page.expandedId()).toBe('u1');

    page.toggleExpanded('u3');
    expect(page.expandedId()).toBe('u3');

    page.toggleExpanded('u3');
    expect(page.expandedId()).toBeNull();
    expect(page.leafIds()).toEqual([]);
  });

  // An unfolded unit lists «name · type» and a lock with how many prerequisites each node asks
  // for, read from the saved node rule or its connections (screen doc, «Chevron»).
  // Given «Fundamentos» (a boundary, n1, n2 requiring n1) and «Álgebra» (a boss with a 3-leaf rule)
  // When their contents are read
  // Then the boundary is left out and each node shows its type label and its prerequisite count
  it('lists the nodes of a unit with their type and prerequisite count', () => {
    const { page } = unitOwner();

    expect(candidate(page, 'u1')?.contents).toEqual([
      {
        id: 'n1',
        name: 'Variables',
        type: 'Contenido',
        requires: 0,
        eligible: true,
        picked: false,
        short: '',
        full: '',
      },
      {
        id: 'n2',
        name: 'Quiz de variables',
        type: 'Desafío teórico',
        requires: 1,
        eligible: true,
        picked: false,
        short: '',
        full: '',
      },
    ]);
    expect(candidate(page, 'u3')?.contents).toEqual([
      {
        id: 'n4',
        name: 'Matrices',
        type: 'Contenido',
        requires: 0,
        eligible: true,
        picked: false,
        short: '',
        full: '',
      },
      {
        id: 'n5',
        name: 'Examen de álgebra',
        type: 'Examen final',
        requires: 3,
        eligible: true,
        picked: false,
        short: '',
        full: '',
      },
      expect.objectContaining({
        id: 'n6',
        name: 'Lectura extra',
        type: 'Contenido',
        requires: 0,
        eligible: false,
        picked: false,
      }),
    ]);
  });

  it('offers nodes inside their unit cards for a node owner', () => {
    const { page } = nodeOwner();
    expect(candidate(page, 'u3')?.contents.map(node => node.id)).toEqual(['n4', 'n5', 'n6']);
  });
});

/*
 * Access settings, the right panel: there is no «automatic / with prerequisites» question, the
 * state is inferred from what is picked. The panel only shows what means something for the
 * current picks, so the teacher is never asked a question with a single possible answer.
 */
describe('RequirementsPickerPage flows: access settings', () => {
  afterEach(() => TestBed.resetTestingModule());

  // The count line agrees in number and in kind (screen doc, «Access settings»).
  // Given a unit owner and a node owner
  // When zero, one and two elements are picked
  // Then the line reads none / one / many, worded for units or for nodes
  it('words the picked count for zero, one and many, for units and nodes', () => {
    const unit = unitOwner();
    expect(unit.page.pickedText()).toBe('Ningún elemento seleccionado');
    pick(unit.page, 'u1');
    expect(unit.page.pickedText()).toBe('1 unidad seleccionada');
    pick(unit.page, 'u2');
    expect(unit.page.pickedText()).toBe('2 unidades seleccionadas');
    TestBed.resetTestingModule();

    const node = nodeOwner();
    expect(node.page.pickedText()).toBe('Ningún elemento seleccionado');
    pick(node.page, 'n1');
    expect(node.page.pickedText()).toBe('1 nodo seleccionado');
    pick(node.page, 'n7');
    expect(node.page.pickedText()).toBe('2 nodos seleccionados');
  });

  // «Todas / Cualquiera» only from two members of the main rule (screen doc: with one, both
  // would mean the same). A group counts as one member.
  // Given «Redes»
  // When it has one pick, then two, then three moved into a single group
  // Then the choice is hidden, shown, and hidden again (the root has one member, the group)
  it('offers Todas / Cualquiera only with two or more members in the main rule', () => {
    const { page } = unitOwner();
    pick(page, 'u1');
    expect(page.showMatch()).toBe(false);

    pick(page, 'u2');
    expect(page.showMatch()).toBe(true);

    pick(page, 'u3');
    page.openCombine();
    page.comboAddGroup();
    for (const id of ['u1', 'u2', 'u3']) page.comboMoveLeaf(id, '1');
    page.applyCombine();
    expect(page.showMatch()).toBe(false);
  });

  // The root mode is «AND» unless «OR» is chosen; any other value falls back to «AND» (design
  // decision: the backend only knows AND / OR).
  // Given «Redes» with two picks
  // When «OR» and then an unknown value are chosen
  // Then the draft reads OR and then AND
  it('sets the main rule to any or all', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2');

    page.setRootOp('OR');
    expect(page.draft().op).toBe('OR');

    page.setRootOp('whatever');
    expect(page.draft().op).toBe('AND');
  });

  // The XP field stays out of the way until asked for; a saved minimum shows it from the start
  // (screen doc, «XP»).
  // Given «Redes» without a saved minimum and «Seguridad» with 150 XP saved
  // When «+ XP mínimo» is pressed on «Redes»
  // Then the field appears there, and «Seguridad» shows it already with 150
  it('shows the XP field on request or when a minimum is saved', () => {
    const open = unitOwner('u5');
    expect(open.page.showXp()).toBe(false);
    open.page.openXp();
    expect(open.page.showXp()).toBe(true);
    TestBed.resetTestingModule();

    const saved = unitOwner('u6');

    expect(saved.page.showXp()).toBe(true);
    expect(saved.page.draft().minXpText).toBe('150');
  });

  // Typing sets the root minimum; the remove button clears it and hides the field (screen doc,
  // «XP»: the field has a remove button).
  // Given «Redes» with the XP field open and 200 typed
  // When the remove button is pressed
  // Then the minimum is empty, the field is hidden and nothing is left to save
  it('types and removes the minimum XP', () => {
    const { page } = unitOwner();
    page.openXp();

    page.setXp('200');
    expect(page.draft().minXpText).toBe('200');
    expect(page.dirty()).toBe(true);

    page.removeXp();
    expect(page.draft().minXpText).toBe('');
    expect(page.showXp()).toBe(false);
    expect(page.dirty()).toBe(false);
  });

  // A minimum that is not a whole number of zero or more stops the save with an inline error
  // (screen doc «Casos borde»; `isValidMinXp`, the same check the backend applies).
  // Given «Redes» with a pick and an invalid minimum typed
  // When the rule is saved, then the minimum is fixed to 20 and saved again
  // Then the first save is refused with the XP error, the fix clears it and the second one goes out
  it.each(['-3', '1.5'])('blocks the save while the minimum XP is %s', typed => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'u1');
    page.setXp(typed);

    page.save();

    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(page.invalidXp()).toBe(true);
    expect(page.showXp()).toBe(true);
    expect(page.saveError()).toBe('Escribí un número entero de 0 o más, sin signo ni decimales.');

    page.setXp('20');
    expect(page.invalidXp()).toBe(false);
    expect(page.saveError()).toBe('');
    page.save();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      expect.objectContaining({ rule: { op: 'AND', operands: [{ elementId: 'u1' }], minXp: 20 } }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  // An invalid minimum alone still stops the save. `draftToRule` drops it, so it does not count as
  // a change; the save checks the XP before its «nothing changed, just go back» shortcut, so the
  // teacher sees the inline error instead of leaving silently and losing what was typed.
  // Given «Redes» with no other change and «-3» typed as minimum XP
  // When «Guardar y volver» is pressed
  // Then nothing is saved, the screen stays, and the XP error is shown
  it('blocks the save when an invalid minimum XP is the only change', () => {
    const { page, saveUnitRules, navigate } = unitOwner();
    page.openXp();
    page.setXp('-3');

    page.save();

    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
    expect(page.invalidXp()).toBe(true);
    expect(page.saveError()).toBe('Escribí un número entero de 0 o más, sin signo ni decimales.');
  });
});

/*
 * The summary under the settings is the rule in one line, as the student will meet it. It is the
 * teacher's check that the picks say what was meant, so its wording must follow the picks, the
 * mode and the XP exactly.
 */
describe('RequirementsPickerPage flows: summary', () => {
  afterEach(() => TestBed.resetTestingModule());

  // Nothing asked means open, and the summary says so, unlocked (screen doc, «Access settings»).
  // Given a unit owner and a node owner with nothing picked and no XP
  // When the summary is read
  // Then it is not locked and says the unit (or the node) opens automatically
  it('reads «Sin prerrequisitos» when nothing is asked', () => {
    const unit = unitOwner();
    expect(unit.page.summary()).toEqual({
      locked: false,
      title: 'Sin prerrequisitos',
      detail: 'La unidad estará disponible automáticamente.',
    });
    TestBed.resetTestingModule();

    const node = nodeOwner();

    expect(node.page.summary()).toEqual({
      locked: false,
      title: 'Sin prerrequisitos',
      detail: 'El nodo estará disponible automáticamente.',
    });
  });

  // A minimum XP alone already locks the unit (screen doc, «XP»; HU-58).
  // Given «Redes» with nothing picked
  // When 200 XP is typed
  // Then the summary is locked and reads «Requiere un mínimo de XP · 200 XP»
  it('reads an XP-only rule as locked', () => {
    const { page } = unitOwner();

    page.setXp('200');

    expect(page.summary()).toEqual({
      locked: true,
      title: 'Requiere un mínimo de XP',
      detail: '200 XP',
    });
  });

  // One pick names it (screen doc: «Requiere Unidad 2»), and the XP follows as detail.
  // Given «Redes»
  // When «Fundamentos» is picked, then 200 XP typed
  // Then the title is «Requiere Fundamentos», first without detail and then with «200 XP»
  it('names the single pick and appends the XP', () => {
    const { page } = unitOwner();

    pick(page, 'u1');
    expect(page.summary()).toEqual({ locked: true, title: 'Requiere Fundamentos', detail: '' });

    page.setXp('200');
    expect(page.summary().detail).toBe('200 XP');
  });

  // Two or more picks read «all» or «any» with the count, worded for units or nodes (screen doc,
  // «Two or more»).
  // Given a unit owner and a node owner, each with two picks
  // When the mode is AND and then OR
  // Then the titles read «Requiere las/los 2 … seleccionadas/os» and «Requiere cualquiera de …»
  it('reads all or any with the count of picks', () => {
    const unit = unitOwner();
    pick(unit.page, 'u1', 'u2');
    expect(unit.page.summary().title).toBe('Requiere las 2 unidades seleccionadas');
    unit.page.setRootOp('OR');
    expect(unit.page.summary().title).toBe('Requiere cualquiera de las 2 unidades');
    TestBed.resetTestingModule();

    const node = nodeOwner();
    pick(node.page, 'n1', 'n7');
    expect(node.page.summary().title).toBe('Requiere los 2 nodos seleccionados');
    node.page.setRootOp('OR');
    expect(node.page.summary().title).toBe('Requiere cualquiera de los 2 nodos');
  });

  // A rule with groups reads «Regla combinada» and the rule in words (screen doc, «Groups»:
  // «Debe completar: Unidad 2 y una de estas: Unidad 3 o Unidad 4»), with the XP after it.
  // Given «Seguridad», saved as «Proyecto and (Fundamentos or Estructuras)» with 150 XP
  // When the summary is read
  // Then it is locked, titled «Regla combinada», and spells the rule out followed by «150 XP»
  it('spells out a combined rule in natural language', () => {
    const { page } = unitOwner('u6');

    expect(page.summary()).toEqual({
      locked: true,
      title: 'Regla combinada',
      detail: 'Debe completar: Proyecto y una de estas: Fundamentos o Estructuras · 150 XP',
    });
  });

  // The summary reads the minimum exactly as the save does (`parseMinXp`): «1.5» or «1e3» are not
  // whole numbers, so they are never announced as a real minimum the save would then refuse.
  // Given «Redes» with nothing picked
  // When «1.5», then «1e3», then «200» are typed as minimum XP
  // Then only «200» is announced; the invalid ones leave the rule open
  it('does not announce a minimum XP that the save would refuse', () => {
    const { page } = unitOwner();
    page.openXp();

    for (const typed of ['1.5', '1e3']) {
      page.setXp(typed);
      // Not a valid minimum: the summary stays on «Sin prerrequisitos», never «1.5 XP».
      expect(page.summary().locked).toBe(false);
      expect(page.summary().title).toBe('Sin prerrequisitos');
    }

    page.setXp('200');
    expect(page.summary().locked).toBe(true);
    expect(page.summary().detail).toBe('200 XP');
  });

  // An empty group applied from «Combinar condiciones» is dropped by the save (`draftToRule`), so
  // it must not turn the rule into a «Regla combinada» with a dangling «… y una de estas: », nor
  // hide «Todas / Cualquiera» in the panel.
  // Given «Redes» with three picks
  // When an empty group is created and «Aplicar regla» is pressed
  // Then the summary still reads «Requiere las 3 unidades seleccionadas» and the mode stays shown
  it('ignores an empty group when wording the summary', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');

    page.openCombine();
    page.comboAddGroup();
    page.applyCombine();

    expect(page.hasGroups()).toBe(false);
    expect(page.summary().title).toBe('Requiere las 3 unidades seleccionadas');
    expect(page.showMatch()).toBe(true);
  });
});

/*
 * «Combinar condiciones»: groups such as «A y (B o C)» live in a modal that edits a copy. The
 * teacher must be able to try a combination and walk away from it, and whatever is applied must
 * be exactly what the preview tree showed.
 */
describe('RequirementsPickerPage flows: combine conditions', () => {
  afterEach(() => TestBed.resetTestingModule());

  // Offered from three picks, or when the rule already combines groups (screen doc, «Access
  // settings»: with fewer there is nothing worth combining).
  // Given «Redes» with two picks, and «Seguridad» whose saved rule has a group
  // When a third unit is picked on «Redes», and «Proyecto» is unpicked on «Seguridad»
  // Then «Redes» starts offering it, and «Seguridad» keeps offering it with two picks
  it('offers combining from three picks or when the rule already has groups', () => {
    const plain = unitOwner('u5');
    pick(plain.page, 'u1', 'u2');
    expect(plain.page.showCombine()).toBe(false);
    pick(plain.page, 'u3');
    expect(plain.page.showCombine()).toBe(true);
    TestBed.resetTestingModule();

    const grouped = unitOwner('u6');
    expect(grouped.page.hasGroups()).toBe(true);

    grouped.page.toggleCandidate('u4');

    expect(grouped.page.leafIds()).toEqual(['u1', 'u2']);
    expect(grouped.page.showCombine()).toBe(true);
  });

  // The modal works on a copy (screen doc, «Combine conditions»): the screen's draft does not
  // move until «Aplicar regla».
  // Given «Redes» with three picks and the modal open
  // When a group is created and two picks are moved into it
  // Then the copy shows the group while the draft still has no groups and is unchanged
  it('edits a copy of the draft while the modal is open', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    const before = page.draft();

    page.openCombine();
    expect(page.combo()).toEqual(before);
    page.comboAddGroup();
    page.comboMoveLeaf('u2', '1');
    page.comboMoveLeaf('u3', '1');

    expect(page.comboGroups()).toEqual([
      { id: 1, title: 'el equipo del módulo', op: 'OR', members: ['Estructuras', 'Álgebra'] },
    ]);
    expect(page.draft()).toBe(before);
    expect(page.hasGroups()).toBe(false);
  });

  // «+ Crear grupo» adds an empty «Cualquiera» group, and every pick can go to the main rule or
  // to any group (screen doc, «Dónde va cada elemento»).
  // Given the modal open on three picks
  // When a group is created
  // Then the place options are «Regla principal» and «el equipo del módulo», and every pick sits in the root
  it('creates an empty any-of group and offers it as a place', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    page.openCombine();
    expect(page.comboPlaceOptions()).toEqual([{ value: '0', label: 'Regla principal' }]);

    page.comboAddGroup();

    expect(page.comboPlaceOptions()).toEqual([
      { value: '0', label: 'Regla principal' },
      { value: '1', label: 'el equipo del módulo' },
    ]);
    expect(page.comboGroups()).toEqual([{ id: 1, title: 'el equipo del módulo', op: 'OR', members: [] }]);
    expect(page.comboLeaves().map(leaf => leaf.place)).toEqual(['0', '0', '0']);
  });

  // Moving is remove then add, and the preview tree draws the copy with its depth (screen doc,
  // «Así queda»: each group indented under «Cualquiera de:»).
  // Given a group with «Estructuras» and «Álgebra»
  // When «Estructuras» is moved back to the main rule
  // Then the places and the tree follow: first both under the group at depth 1, then u2 at depth 0
  it('moves a pick into a group and back, and draws the tree with depth', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('u2', '1');
    page.comboMoveLeaf('u3', '1');

    expect(page.comboLeaves()).toEqual([
      { id: 'u1', name: 'Fundamentos', place: '0' },
      { id: 'u2', name: 'Estructuras', place: '1' },
      { id: 'u3', name: 'Álgebra', place: '1' },
    ]);
    expect(page.comboTree()).toEqual([
      { key: 'leaf-u1', depth: 0, kind: 'leaf', text: 'Fundamentos' },
      { key: 'group-1', depth: 0, kind: 'group', text: 'Cualquiera de:' },
      { key: 'leaf-u2', depth: 1, kind: 'leaf', text: 'Estructuras' },
      { key: 'leaf-u3', depth: 1, kind: 'leaf', text: 'Álgebra' },
    ]);

    page.comboMoveLeaf('u2', '0');

    expect(page.comboTree().map(row => [row.key, row.depth])).toEqual([
      ['leaf-u1', 0],
      ['group-1', 0],
      ['leaf-u3', 1],
      ['leaf-u2', 0],
    ]);
  });

  // A move to where the pick already is, or to a place that is not a number, changes nothing
  // (design decision, guard of `comboMoveLeaf`).
  // Given the modal open with a group
  // When «Fundamentos» is moved to the main rule it is in, and to «abc»
  // Then the copy is the same object as before
  it('ignores a move to the same place or to an unknown place', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    page.openCombine();
    page.comboAddGroup();
    const copy = page.combo();

    page.comboMoveLeaf('u1', '0');
    page.comboMoveLeaf('u1', 'abc');

    expect(page.combo()).toBe(copy);
  });

  // Each group has its own Todas / Cualquiera, and so does the main rule (screen doc, «Left»).
  // Given a group with two picks in the modal
  // When the group is set to AND and the main rule to OR
  // Then the tree reads «Todas estas:» for the group, the copy's root is OR, the draft still AND
  it('sets the mode of a group and of the main rule in the copy', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('u2', '1');
    page.comboMoveLeaf('u3', '1');

    page.setComboOp(1, 'AND');
    page.setComboOp(0, 'OR');

    expect(page.comboGroups()[0].op).toBe('AND');
    expect(page.comboTree()[1].text).toBe('Todas estas:');
    expect(page.comboOp()).toBe('OR');
    expect(page.draft().op).toBe('AND');
  });

  // Removing a group keeps its members in the main rule (doc of `comboRemoveGroup`: nothing the
  // teacher chose is lost).
  // Given «Seguridad», saved as «Proyecto and (Fundamentos or Estructuras)»
  // When the group is removed in the modal
  // Then the three units stay, all in the main rule, and no group is left
  it('keeps the members of a removed group in the main rule', () => {
    const { page } = unitOwner('u6');
    page.openCombine();
    expect(page.comboLeaves().map(leaf => leaf.place)).toEqual(['0', '1', '1']);

    page.comboRemoveGroup(1);

    expect(page.comboGroups()).toEqual([]);
    expect(page.comboLeaves()).toEqual([
      { id: 'u4', name: 'Proyecto', place: '0' },
      { id: 'u1', name: 'Fundamentos', place: '0' },
      { id: 'u2', name: 'Estructuras', place: '0' },
    ]);
  });

  // A group that loses its last member disappears (screen doc, «Combine conditions»), so an
  // empty group never reaches the backend.
  // Given «Seguridad» with the group «Fundamentos or Estructuras» in the modal
  // When both members are moved to the main rule
  // Then the group is gone from the groups, the places and the tree
  it('drops a group that loses its last member', () => {
    const { page } = unitOwner('u6');
    page.openCombine();

    page.comboMoveLeaf('u1', '0');
    expect(page.comboGroups()).toHaveLength(1);
    page.comboMoveLeaf('u2', '0');

    expect(page.comboGroups()).toEqual([]);
    expect(page.comboPlaceOptions()).toEqual([{ value: '0', label: 'Regla principal' }]);
    expect(page.comboTree().every(row => row.kind === 'leaf')).toBe(true);
  });

  // «Aplicar regla» writes the copy to the draft, which still needs «Guardar y volver» (screen
  // doc, «Combine conditions»); the save then sends the tree (backend contract: groups need it).
  // Given a group «Estructuras or Álgebra» built in the modal
  // When «Aplicar regla» and then «Guardar y volver» are pressed
  // Then the draft has the group, the summary spells it, and the tree goes to saveUnitRules
  it('writes the combination on «Aplicar regla» and saves it as a tree', () => {
    const { page, saveUnitRules } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('u2', '1');
    page.comboMoveLeaf('u3', '1');

    page.applyCombine();

    expect(page.combo()).toBeNull();
    expect(page.hasGroups()).toBe(true);
    expect(page.announcement()).toBe('Regla combinada aplicada.');
    expect(page.summary().detail).toBe(
      'Debe completar: Fundamentos y una de estas: Estructuras o Álgebra',
    );
    expect(saveUnitRules).not.toHaveBeenCalled();

    page.save();
    expect(saveUnitRules).toHaveBeenCalledWith(
      'u5',
      {
        mode: 'AND',
        prerequisiteIds: ['u1', 'u2', 'u3'],
        rule: {
          op: 'AND',
          operands: [
            { elementId: 'u1' },
            { op: 'OR', operands: [{ elementId: 'u2' }, { elementId: 'u3' }] },
          ],
        },
      },
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
  });

  // «Cancelar» drops the copy (screen doc, «Combine conditions»).
  // Given a group built in the modal
  // When «Cancelar» is pressed
  // Then the copy is gone, the draft has no groups and nothing counts as changed beyond the picks
  it('drops the copy on «Cancelar»', () => {
    const { page } = unitOwner();
    pick(page, 'u1', 'u2', 'u3');
    const before = page.draft();
    page.openCombine();
    page.comboAddGroup();
    page.comboMoveLeaf('u2', '1');

    page.cancelCombine();

    expect(page.combo()).toBeNull();
    expect(page.hasGroups()).toBe(false);
    expect(page.draft()).toBe(before);
  });
});

/*
 * Dirty state, «Descartar» and leaving: the footer tells the teacher whether something would be
 * lost, so it must only light up when the saved rule would really change, and every way out must
 * land back in the editor of this app, never on another site.
 */
describe('RequirementsPickerPage flows: dirty, discard and leaving', () => {
  afterEach(() => TestBed.resetTestingModule());

  // A change counts only when what would be saved differs (screen doc, «Saving and leaving»:
  // `dirty` compares `draftToRule` of both). With one member, AND and OR save the same rule.
  // Given «Proyecto», saved as requiring «Redes» only
  // When the mode is switched to OR, the combine modal is opened and cancelled, «Redes» is
  // unpicked and picked again
  // Then the screen is never dirty
  it('is dirty only when the rule that would be saved differs', () => {
    const { page } = unitOwner('u4');
    expect(page.leafIds()).toEqual(['u5']);

    page.setRootOp('OR');
    expect(page.dirty()).toBe(false);

    page.openCombine();
    page.cancelCombine();
    expect(page.dirty()).toBe(false);

    page.toggleCandidate('u5');
    expect(page.dirty()).toBe(true);
    page.toggleCandidate('u5');
    expect(page.dirty()).toBe(false);
  });

  // «Descartar» goes back to the saved rule, XP field and pending combination included (screen
  // doc, «Saving and leaving»).
  // Given «Seguridad» with «Proyecto» unpicked, an invalid XP refused by a save and a pending
  // combination in the modal
  // When «Descartar» is pressed
  // Then the saved picks and 150 XP are back, the copy, the error and the XP mark are cleared
  it('restores the saved rule on «Descartar»', () => {
    const { page } = unitOwner('u6');
    page.toggleCandidate('u4');
    page.setXp('1.5');
    page.save();
    expect(page.saveError()).not.toBe('');
    page.openCombine();
    page.comboAddGroup();

    page.discard();

    expect(page.leafIds()).toEqual(['u4', 'u1', 'u2']);
    expect(page.draft().minXpText).toBe('150');
    expect(page.hasGroups()).toBe(true);
    expect(page.combo()).toBeNull();
    expect(page.saveError()).toBe('');
    expect(page.invalidXp()).toBe(false);
    expect(page.dirty()).toBe(false);
    expect(page.showXp()).toBe(true);
    expect(page.announcement()).toBe('Cambios descartados.');
  });

  // «Descartar» also folds an XP field the teacher opened on a rule without minimum (screen doc:
  // the XP field is part of what is discarded).
  // Given «Redes» with the XP field open and 50 typed
  // When «Descartar» is pressed
  // Then the field is hidden and the minimum is empty
  it('hides an XP field opened on a rule without minimum on «Descartar»', () => {
    const { page } = unitOwner();
    page.openXp();
    page.setXp('50');

    page.discard();

    expect(page.showXp()).toBe(false);
    expect(page.draft().minXpText).toBe('');
  });

  // Without changes «Guardar y volver» just goes back, with no request (screen doc).
  // Given «Redes» untouched
  // When «Guardar y volver» is pressed
  // Then the store is not called and the screen returns to `returnUrl` as given
  it('goes back without a request when nothing changed', () => {
    const { page, saveUnitRules, navigate } = unitOwner();

    page.save();

    expect(saveUnitRules).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(`${GRAPH_URL}?view=units`);
  });

  // «Cancelar» returns to the editor that opened the screen (screen doc, `returnUrl`), and the
  // back link names the map when it came from the graph editor (including `/map` with query params).
  // Given «Redes» opened with `returnUrl` on the graph editor
  // When the teacher leaves
  // Then the screen navigates to that URL without `requirementsUpdated`
  it('leaves to returnUrl without telling the editor anything changed', () => {
    const { page, query, navigate } = unitOwner();
    query.next(convertToParamMap({ owner: 'section', id: 'u5', returnUrl: GRAPH_URL }));
    expect(page.backLabel()).toBe('Volver al mapa');

    page.leave();

    expect(navigate).toHaveBeenCalledWith(GRAPH_URL);
  });

  it('recognizes /map with query parameters as the graph editor and preserves them in returnLink', () => {
    const { page, query } = unitOwner();
    const mapWithQuery = `${MAP_URL}?roadmap=rm-2&group=g1`;
    query.next(convertToParamMap({ owner: 'section', id: 'u5', returnUrl: mapWithQuery }));

    expect(page.backLabel()).toBe('Volver al mapa');
    expect(page.returnLink().queryParams).toEqual({ roadmap: 'rm-2', group: 'g1' });
  });

  // A `returnUrl` to another site is ignored and the screen falls back to the course map (screen
  // doc «Casos borde»; `isInternalUrl` blocks open redirects, protocol-relative ones included).
  // Given «Redes» opened with `returnUrl` set to an absolute and to a protocol-relative address
  // When the teacher leaves each time
  // Then both go to the course map, and the back link reads «Volver al mapa»
  it('ignores a returnUrl to another site and falls back to the course map', () => {
    const { page, query, navigate } = unitOwner();

    for (const returnUrl of ['https://evil.test/phish', '//evil.test/phish']) {
      query.next(convertToParamMap({ owner: 'section', id: 'u5', returnUrl }));
      expect(page.returnUrl()).toBe(MAP_URL);
      expect(page.backLabel()).toBe('Volver al mapa');

      page.leave();

      expect(navigate).toHaveBeenLastCalledWith(MAP_URL);
    }
  });
});
