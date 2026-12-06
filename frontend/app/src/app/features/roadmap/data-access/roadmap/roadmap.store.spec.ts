import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../core/i18n';
import { firstValueFrom, of, Subject, switchMap, throwError } from 'rxjs';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
  type MockInstance,
} from 'vitest';
import { RoadmapStore, groupChoicesOf, nodeAiModeOf } from './roadmap.store';
import { RoadmapDataPort } from './roadmap-data.port';
import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import {
  Activity,
  countableActivityCountOf,
  CONTENT_LINK_FAILED,
  isEditableActivity,
  ITEM_EFFECTS,
  NewActivity,
  Roadmap,
  NodeRules,
  RuleGroup,
  Section,
} from './roadmap.models';
import { COURSE_SEED_ID } from '../mocks/seed';
import { SaveFeedbackService } from '../feedback/save-feedback.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { SyncChannelService } from './sync-channel.service';
import { LoggerService } from '../../../../core/logger/logger.service';

const OTHER_COURSE = '22222222-2222-2222-2222-222222222222';

describe('RoadmapStore', () => {
  let store: RoadmapStore;
  let port: RoadmapDataPort;

  beforeAll(() => {
    if (!globalThis.localStorage || typeof globalThis.localStorage.getItem !== 'function') {
      const store = new Map<string, string>();
      const mockStorage: Storage = {
        get length() {
          return store.size;
        },
        clear() {
          store.clear();
        },
        getItem(key: string) {
          return store.get(key) ?? null;
        },
        key(index: number) {
          return Array.from(store.keys())[index] ?? null;
        },
        removeItem(key: string) {
          store.delete(key);
        },
        setItem(key: string, value: string) {
          store.set(key, String(value));
        },
      };
      Object.defineProperty(globalThis, 'localStorage', {
        value: mockStorage,
        configurable: true,
        writable: true,
      });
    }
  });

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RoadmapStore,
        SaveFeedbackService,
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
      ],
    });
    store = TestBed.inject(RoadmapStore);
    port = TestBed.inject(RoadmapDataPort);
  });

  afterEach(() => {
    localStorage.clear();
  });

  describe('saveNodeEdit', () => {
    it('chains node, availability, rules, effects and AI in order', () => {
      const order: string[] = [];
      const current: Activity = {
        id: 'node',
        name: 'Original',
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge',
        isMandatory: true,
        available: true,
      };
      const dto: NewActivity = { name: 'Edited', type: 'practical-challenge', isMandatory: true };
      vi.spyOn(store, 'editActivity').mockImplementation((_unit, _id, _dto, ok) => {
        order.push('node');
        ok?.();
      });
      vi.spyOn(store, 'turnOff').mockImplementation((_id, ok) => {
        order.push('availability');
        ok?.();
      });
      vi.spyOn(store, 'saveRules').mockImplementation((_id, _rules, ok) => {
        order.push('rules');
        ok?.();
      });
      vi.spyOn(store, 'updateItemEffects').mockImplementation((_id, _effects, ok) => {
        order.push('effects');
        ok?.();
      });
      vi.spyOn(store, 'updateAiUsage').mockImplementation((_id, _value, ok) => {
        order.push('ai');
        ok?.();
      });
      store.saveNodeEdit(
        'unit',
        current,
        dto,
        { available: false, ruleIds: ['prerequisite'], allowedItemEffects: [], usesAi: true },
        () => order.push('done'),
        vi.fn(),
      );
      expect(order).toEqual(['node', 'availability', 'rules', 'effects', 'ai', 'done']);
    });

    it('saves a list of every effect on a node that inherits: its challenge may allow fewer', () => {
      const current: Activity = {
        id: 'node',
        name: 'Original',
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge',
        isMandatory: true,
        allowedItemEffects: null,
      };
      const dto: NewActivity = { name: 'Original', type: 'practical-challenge', isMandatory: true };
      vi.spyOn(store, 'editActivity').mockImplementation((_unit, _id, _dto, ok) => ok?.());
      const effects = vi
        .spyOn(store, 'updateItemEffects')
        .mockImplementation((_i, _e, ok) => ok?.());

      store.saveNodeEdit(
        'unit',
        current,
        dto,
        { allowedItemEffects: [...ITEM_EFFECTS] },
        vi.fn(),
        vi.fn(),
      );

      expect(effects).toHaveBeenCalledWith(
        'node',
        [...ITEM_EFFECTS],
        expect.any(Function),
        expect.any(Function),
      );
    });

    it('does not save the same list again on a node that already has it', () => {
      const current: Activity = {
        id: 'node',
        name: 'Original',
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge',
        isMandatory: true,
        allowedItemEffects: [...ITEM_EFFECTS],
      };
      const dto: NewActivity = { name: 'Original', type: 'practical-challenge', isMandatory: true };
      vi.spyOn(store, 'editActivity').mockImplementation((_unit, _id, _dto, ok) => ok?.());
      const effects = vi.spyOn(store, 'updateItemEffects');

      store.saveNodeEdit(
        'unit',
        current,
        dto,
        { allowedItemEffects: [...ITEM_EFFECTS] },
        vi.fn(),
        vi.fn(),
      );

      expect(effects).not.toHaveBeenCalled();
    });

    it('makes no AI request when the changes carry no AI field (a locked node)', () => {
      const current: Activity = {
        id: 'node',
        name: 'Original',
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge',
        isMandatory: true,
        usesAi: true,
        aiMode: 'AGENT',
        agentLevel: 'AGENTIC',
        aiLocked: true,
      };
      const dto: NewActivity = { name: 'Original', type: 'practical-challenge', isMandatory: true };
      vi.spyOn(store, 'editActivity').mockImplementation((_unit, _id, _dto, ok) => ok?.());
      const ai = vi.spyOn(store, 'updateAiUsage');
      const done = vi.fn();

      store.saveNodeEdit('unit', current, dto, {}, done, vi.fn());

      expect(ai).not.toHaveBeenCalled();
      expect(done).toHaveBeenCalledOnce();
    });

    it('does not save rules for a recovery node', () => {
      const current: Activity = {
        id: 'node',
        name: 'Original',
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge',
        isMandatory: true,
      };
      const dto: NewActivity = {
        name: 'Edited',
        type: 'practical-challenge',
        isMandatory: true,
        livesPolicy: 'RECOVERY',
      };
      const rules = vi.spyOn(store, 'saveRules');
      vi.spyOn(store, 'editActivity').mockImplementation((_unit, _id, _dto, ok) => ok?.());
      const done = vi.fn();
      store.saveNodeEdit('unit', current, dto, { ruleIds: ['prerequisite'] }, done, vi.fn());
      expect(rules).not.toHaveBeenCalled();
      expect(done).toHaveBeenCalledOnce();
    });

    describe('saving a node as recovery, which clears the rules it cannot keep', () => {
      /** What the port answers for a rule save; these tests only look at what is sent. */
      const NO_NODE_RULES = {} as NodeRules;
      const ownRule: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'prerequisite', elementType: 'NODE' }],
      };
      const dependentRule: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'node', elementType: 'NODE' }],
      };
      const base = {
        positionX: 0,
        positionY: 0,
        type: 'practical-challenge' as const,
        isMandatory: true,
      };
      const node: Activity = { ...base, id: 'node', name: 'Recuperación', rule: ownRule };
      const dependent: Activity = { ...base, id: 'dependent', name: 'Otro', rule: dependentRule };
      const dto: NewActivity = {
        name: 'Recuperación',
        type: 'practical-challenge',
        isMandatory: true,
        livesPolicy: 'RECOVERY',
      };
      const linkFailure = (): Error =>
        Object.assign(new Error('material rejected'), { code: CONTENT_LINK_FAILED });

      beforeEach(() => {
        store.open(COURSE_SEED_ID);
        const unitOf: Section = {
          id: 'unit',
          name: 'Unidad',
          order: 1,
          xpThreshold: 0,
          activities: [node, dependent],
        };
        vi.spyOn(store, 'sections').mockReturnValue([unitOf]);
        vi.spyOn(store, 'connections').mockReturnValue([]);
      });

      /** The rule trees sent, in order, as [node, rule]. */
      const sentTrees = (spy: { mock: { calls: unknown[][] } }): unknown[][] =>
        spy.mock.calls.map(([, nodeId, rule]) => [nodeId, rule]);

      it('puts back every rule it changed when the node is then not saved', () => {
        const trees = vi.spyOn(port, 'updateRuleTree').mockReturnValue(of(NO_NODE_RULES));
        vi.spyOn(port, 'updateActivity').mockReturnValue(throwError(() => new Error('refused')));
        const onError = vi.fn();

        store.editActivity('unit', 'node', dto, vi.fn(), onError);

        const sent = sentTrees(trees);
        // First the cleanup (the node's own rule and the one that requires it), then the restore.
        expect(sent.slice(0, 2).map(([nodeId]) => nodeId)).toEqual(['node', 'dependent']);
        expect(sent.slice(2)).toEqual([
          ['node', ownRule],
          ['dependent', dependentRule],
        ]);
        expect(onError).toHaveBeenCalledOnce();
      });

      it('keeps the cleanup when only the material link failed: the node is saved', () => {
        const trees = vi.spyOn(port, 'updateRuleTree').mockReturnValue(of(NO_NODE_RULES));
        vi.spyOn(port, 'updateActivity').mockReturnValue(throwError(linkFailure));
        const onError = vi.fn();

        store.editActivity('unit', 'node', dto, vi.fn(), onError);

        expect(trees).toHaveBeenCalledTimes(2);
        expect(onError).toHaveBeenCalledOnce();
      });

      it('clears a rule that only asks for a minimum XP before saving the node as recovery', () => {
        const onlyXp: Activity = {
          ...base,
          id: 'node',
          name: 'Recuperación',
          rule: { op: 'AND', minXp: 200, operands: [] },
        };
        vi.spyOn(store, 'sections').mockReturnValue([
          { id: 'unit', name: 'Unidad', order: 1, xpThreshold: 0, activities: [onlyXp] },
        ]);
        const order: string[] = [];
        const trees = vi.spyOn(port, 'updateRuleTree').mockImplementation(() => {
          order.push('rules');
          return of(NO_NODE_RULES);
        });
        vi.spyOn(port, 'updateActivity').mockImplementation(() => {
          order.push('node');
          return of({ ...onlyXp, livesPolicy: 'RECOVERY' });
        });
        const onOk = vi.fn();

        store.editActivity('unit', 'node', dto, onOk, vi.fn());

        // The roadmap refuses a recovery node whose rule still asks for XP: it is emptied first.
        expect(order).toEqual(['rules', 'node']);
        expect(trees).toHaveBeenCalledWith(COURSE_SEED_ID, 'node', { op: 'AND', operands: [] });
        expect(onOk).toHaveBeenCalledOnce();
      });

      it('says the prerequisites were already taken out when they cannot be put back', () => {
        let call = 0;
        vi.spyOn(port, 'updateRuleTree').mockImplementation(() =>
          call++ < 2 ? of(NO_NODE_RULES) : throwError(() => new Error('down')),
        );
        vi.spyOn(port, 'updateActivity').mockReturnValue(throwError(() => new Error('refused')));
        const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
        const onError = vi.fn();

        store.editActivity('unit', 'node', dto, vi.fn(), onError);

        expect(error).toHaveBeenCalledWith(
          TestBed.inject(I18nPort).t('roadmapStore.recoveryRuleNotRestored'),
        );
        expect(onError).toHaveBeenCalledOnce();
      });
    });
  });

  it('starts with courseCohortId as null, and mutations do not call the port when no course is open', () => {
    expect(store.courseCohortId()).toBeNull();

    const addSectionSpy = vi.spyOn(port, 'addSection');
    const getRoadmapSpy = vi.spyOn(port, 'getRoadmap');

    store.reload();
    expect(getRoadmapSpy).not.toHaveBeenCalled();

    store.addSection({ name: 'Nueva', xpThreshold: 100 });
    expect(addSectionSpy).not.toHaveBeenCalled();
  });

  it('hands every save back through onError when no course is open, so no saving flag stays on', () => {
    expect(store.courseCohortId()).toBeNull();
    const failed = vi.fn();
    const ok = vi.fn();

    store.editActivity(
      'unit',
      'node',
      { name: 'Nodo', type: 'theory', isMandatory: true },
      ok,
      failed,
    );
    store.updateRules('node', 'AND', [], ok, failed);
    store.updateAvailability('node', true, ok, failed);
    store.updateAiUsage('node', true, ok, failed);
    store.updateItemEffects('node', [], ok, failed);
    store.addRelation('a', 'b', 'REQUIRES', ok, failed);
    store.updateRelation('relation', { label: null, visible: true }, ok, failed);
    store.removeRelation('relation', ok, failed);
    store.addActivity('unit', { name: 'Nodo', type: 'theory', isMandatory: true }, ok, {
      onError: failed,
    });

    expect(failed).toHaveBeenCalledTimes(9);
    expect(ok).not.toHaveBeenCalled();
  });

  it('open(COURSE_SEED_ID) loads its roadmap, like any other course screen', () => {
    store.open(COURSE_SEED_ID);

    expect(store.courseCohortId()).toBe(COURSE_SEED_ID);
    expect(store.roadmap()?.courseCohortId).toBe(COURSE_SEED_ID);
    expect(store.sections().length).toBeGreaterThan(0);
  });

  it('opens an already loaded roadmap without issuing another read', () => {
    store.open(COURSE_SEED_ID);
    const roadmap = store.roadmap();
    expect(roadmap).not.toBeNull();
    const getRoadmap = vi.spyOn(port, 'getRoadmap');
    store.openWithRoadmap(COURSE_SEED_ID, roadmap!);

    expect(store.roadmap()).toBe(roadmap);
    expect(store.roadmapStatus()).toBe('ready');
    expect(getRoadmap).not.toHaveBeenCalled();
  });

  it('reads the roadmap quietly for a teacher too: each screen shows a missing or failed read', () => {
    const getRoadmap = vi.spyOn(port, 'getRoadmap');

    store.open(OTHER_COURSE);

    expect(getRoadmap).toHaveBeenCalledWith(OTHER_COURSE, undefined, { quiet: true });
  });

  it('keeps the current roadmap visible while reopening the same course refreshes it', () => {
    store.open(COURSE_SEED_ID);
    const previous = store.roadmap();
    const refresh = new Subject<Roadmap>();
    vi.spyOn(port, 'getRoadmap').mockReturnValue(refresh);

    store.open(COURSE_SEED_ID);

    expect(store.roadmap()).toBe(previous);
    expect(store.sections().length).toBeGreaterThan(0);
    refresh.next({ ...previous!, name: 'Refreshed roadmap' });
    expect(store.roadmap()?.name).toBe('Refreshed roadmap');
  });

  it('persists selected item effects after creating a challenge node', () => {
    store.open(COURSE_SEED_ID);
    const sectionId = store.sections()[0].id;
    const effects = vi.spyOn(port, 'updateItemEffects');

    store.addActivityAfterPrevious(sectionId, {
      name: 'With items',
      type: 'practical-challenge',
      isMandatory: true,
      challengeId: 'challenge-1',
      allowedItemEffects: ['ABSORB_FAILURE'],
    });

    expect(effects).toHaveBeenCalledWith(COURSE_SEED_ID, expect.any(String), ['ABSORB_FAILURE']);
    expect(store.sectionById(sectionId)?.activities.at(-1)?.allowedItemEffects).toEqual([
      'ABSORB_FAILURE',
    ]);
  });

  it('persists an empty item list after creating a challenge node, so it allows no item', () => {
    store.open(COURSE_SEED_ID);
    const sectionId = store.sections()[0].id;
    const effects = vi.spyOn(port, 'updateItemEffects');

    store.addActivityAfterPrevious(sectionId, {
      name: 'Without items',
      type: 'practical-challenge',
      isMandatory: true,
      challengeId: 'challenge-1',
      allowedItemEffects: [],
    });

    // Leaving the field out would mean no override, which the Motor reads as every item allowed.
    expect(effects).toHaveBeenCalledWith(COURSE_SEED_ID, expect.any(String), []);
    expect(store.sectionById(sectionId)?.activities.at(-1)?.allowedItemEffects).toEqual([]);
  });

  it('leaves a new node without an item override when it brings no list', () => {
    store.open(COURSE_SEED_ID);
    const sectionId = store.sections()[0].id;
    const effects = vi.spyOn(port, 'updateItemEffects');

    store.addActivityAfterPrevious(sectionId, {
      name: 'Reading',
      type: 'theory',
      isMandatory: true,
    });

    expect(effects).not.toHaveBeenCalled();
  });

  it('loadCourses() lists the courses with the real size of their roadmap', async () => {
    store.open(COURSE_SEED_ID);
    await firstValueFrom(port.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

    store.loadCourses();

    const seed = store.courses().find(c => c.courseCohortId === COURSE_SEED_ID);
    const other = store.courses().find(c => c.courseCohortId === OTHER_COURSE);
    expect(seed?.sections).toBe(store.sections().length);
    expect(seed?.nodes).toBe(countableActivityCountOf(store.sections()));
    expect(other).toMatchObject({ sections: 1, nodes: 0 });
  });

  it('loadCourses() flags a course whose roadmap cannot be read instead of faking 0 units', async () => {
    store.open(COURSE_SEED_ID);
    const feedback = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
    const real = port.getRoadmap.bind(port);
    vi.spyOn(port, 'getRoadmap').mockImplementation((id, ...rest) =>
      id === OTHER_COURSE
        ? throwError(() => Object.assign(new Error('boom'), { status: 500 }))
        : real(id, ...rest),
    );
    await firstValueFrom(port.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

    store.loadCourses();

    expect(store.courses().find(c => c.courseCohortId === OTHER_COURSE)?.loadFailed).toBe(true);
    expect(store.courses().find(c => c.courseCohortId === COURSE_SEED_ID)?.loadFailed).toBeFalsy();
    expect(feedback).toHaveBeenCalledWith(
      expect.stringContaining('No pudimos cargar la estructura'),
    );
  });

  it('loadCourses() keeps a course without a roadmap yet (404) as really empty, with no warning', async () => {
    store.open(COURSE_SEED_ID);
    const feedback = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
    const real = port.getRoadmap.bind(port);
    vi.spyOn(port, 'getRoadmap').mockImplementation((id, ...rest) =>
      id === OTHER_COURSE
        ? throwError(() => Object.assign(new Error('missing'), { status: 404 }))
        : real(id, ...rest),
    );
    await firstValueFrom(port.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

    store.loadCourses();

    expect(store.courses().find(c => c.courseCohortId === OTHER_COURSE)).toMatchObject({
      sections: 0,
      nodes: 0,
    });
    expect(feedback).not.toHaveBeenCalled();
  });

  describe('editBoundaryText (HU-64)', () => {
    it('sends only the name and the text of the start or end node, then confirms', () => {
      store.open(COURSE_SEED_ID);
      const sent = vi
        .spyOn(port, 'updateBoundaryText')
        .mockReturnValue(of({ id: 'start', name: 'Arranque', boundary: 'start' } as Activity));
      const onOk = vi.fn();

      store.editBoundaryText('unit', 'start', { name: 'Arranque', description: 'Hola' }, onOk);

      expect(sent).toHaveBeenCalledWith(COURSE_SEED_ID, 'unit', 'start', {
        name: 'Arranque',
        description: 'Hola',
      });
      expect(onOk).toHaveBeenCalledOnce();
    });

    it('leaves the failure to the screen that shows it inline', () => {
      store.open(COURSE_SEED_ID);
      vi.spyOn(port, 'updateBoundaryText').mockReturnValue(throwError(() => new Error('refused')));
      const toast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();

      store.editBoundaryText(
        'unit',
        'start',
        { name: 'Arranque', description: '' },
        vi.fn(),
        onError,
        { inlineError: true },
      );

      expect(onError).toHaveBeenCalledOnce();
      expect(toast).not.toHaveBeenCalled();
    });
  });

  describe('restoreBoundaries (HU-64)', () => {
    it('asks the backend for the missing start and end of the unit, then confirms', () => {
      store.open(COURSE_SEED_ID);
      const restore = vi.spyOn(port, 'restoreBoundaries').mockReturnValue(of([]));
      const onOk = vi.fn();

      store.restoreBoundaries('unit', onOk);

      expect(restore).toHaveBeenCalledWith(COURSE_SEED_ID, 'unit');
      expect(onOk).toHaveBeenCalledOnce();
    });
  });

  describe('failed operations tell the teacher what happened and what to do (audit ERR-241)', () => {
    function failRemoval(error: object): MockInstance<SaveFeedbackService['error']> {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      vi.spyOn(port, 'removeActivity').mockReturnValue(
        throwError(() => Object.assign(new Error('failed'), error)),
      );
      const feedback = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      store.removeActivity(section.id, section.activities[0].id);
      return feedback;
    }

    it('explains a business rejection', () => {
      const feedback = failRemoval({ status: 409, backendCode: 'ROADMAP_NODE_HAS_PROGRESS' });

      expect(feedback).toHaveBeenCalledWith(
        expect.stringContaining('hay estudiantes con progreso'),
      );
    });

    it('explains a permission denial', () => {
      const feedback = failRemoval({ status: 403 });

      expect(feedback).toHaveBeenCalledWith(
        expect.stringContaining('consultalo con un docente o un administrador'),
      );
    });

    it('asks to check the connection on a network failure', () => {
      const feedback = failRemoval({ status: 0 });

      expect(feedback).toHaveBeenCalledWith(expect.stringContaining('Revisá tu conexión'));
    });

    it('keeps the actionable operation message for an unmapped rejection', () => {
      const feedback = failRemoval({ status: 422 });

      expect(feedback).toHaveBeenCalledWith(
        expect.stringContaining('No se pudo eliminar el contenido. Actualizá el roadmap'),
      );
    });
  });

  it('createCourse() creates the course, reloads the list and returns it', () => {
    let created = '';

    store.createCourse('Álgebra', course => (created = course.courseCohortId));

    expect(created).not.toBe('');
    expect(store.courses().find(c => c.courseCohortId === created)).toMatchObject({
      name: 'Álgebra',
      sections: 0,
      nodes: 0,
    });
  });

  it('removeCourse() removes it from the list, but never the seed course', () => {
    let created = '';
    store.createCourse('Álgebra', course => (created = course.courseCohortId));

    store.removeCourse(created);
    store.removeCourse(COURSE_SEED_ID);

    const ids = store.courses().map(c => c.courseCohortId);
    expect(ids).not.toContain(created);
    expect(ids).toContain(COURSE_SEED_ID);
  });

  it('open() switches the roadmap and the later mutations target that course', async () => {
    await firstValueFrom(port.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

    store.open(OTHER_COURSE);
    store.addSection({ name: 'Segunda', xpThreshold: 0 });

    expect(store.courseCohortId()).toBe(OTHER_COURSE);
    expect(store.sections().map(s => s.name)).toEqual(['Intro', 'Segunda']);
    const seed = await firstValueFrom(port.getRoadmap(COURSE_SEED_ID));
    expect(seed.sections.some(s => s.name === 'Segunda')).toBe(false);
  });

  it('open() of a course without roadmap leaves it empty instead of showing the previous one', () => {
    store.open(COURSE_SEED_ID);
    expect(store.sections().length).toBeGreaterThan(0);

    store.open(OTHER_COURSE);

    expect(store.courseCohortId()).toBe(OTHER_COURSE);
    expect(store.roadmap()).toBeNull();
    expect(store.sections()).toEqual([]);
  });

  it('the first section added to an empty course creates its roadmap and shows it', () => {
    store.open(OTHER_COURSE);

    store.addSection({ name: 'Intro', xpThreshold: 0 });

    expect(store.roadmap()?.courseCohortId).toBe(OTHER_COURSE);
    expect(store.sections().map(s => s.name)).toEqual(['Intro']);
  });

  it('going back to the seed course shows it again', () => {
    store.open(OTHER_COURSE);
    store.open(COURSE_SEED_ID);

    expect(store.roadmap()?.courseCohortId).toBe(COURSE_SEED_ID);
    expect(store.sections().length).toBeGreaterThan(0);
  });

  it('flags a course without roadmap (404)', () => {
    store.open(OTHER_COURSE);
    expect(store.roadmap()).toBeNull();
    expect(store.roadmapMissing()).toBe(true);
  });

  it('does not offer the template when the roadmap fails for another reason', () => {
    vi.spyOn(port, 'getRoadmap').mockReturnValue(
      throwError(() => Object.assign(new Error('down'), { status: 503 })),
    );

    store.open(OTHER_COURSE);

    expect(store.roadmapMissing()).toBe(false);
  });

  it('flags a student who is not enrolled (403) while keeping the error status the other screens read', () => {
    vi.spyOn(port, 'getRoadmap').mockReturnValue(
      throwError(() => ({ status: 403, code: 'ROADMAP_STUDENT_NOT_ENROLLED' })),
    );

    store.open(OTHER_COURSE);

    expect(store.roadmapStatus()).toBe('error');
    expect(store.roadmapDenied()).toBe('not-enrolled');
    expect(store.roadmapMissing()).toBe(false);
  });

  it("does not call a commission that is not the student's (403 group.not-member) «not enrolled»", () => {
    vi.spyOn(port, 'getRoadmap').mockReturnValue(
      throwError(() => ({ status: 403, code: 'ROADMAP_GROUP_NOT_MEMBER' })),
    );

    store.open(OTHER_COURSE);

    expect(store.roadmapStatus()).toBe('error');
    expect(store.roadmapDenied()).toBe('other');
  });

  it('drops the refusal once another course reads fine, and never flags a 503 as refused', () => {
    const getRoadmap = vi.spyOn(port, 'getRoadmap');
    getRoadmap.mockReturnValueOnce(throwError(() => ({ status: 403 })));
    store.open(OTHER_COURSE);
    expect(store.roadmapDenied()).toBe('other');

    getRoadmap.mockRestore();
    store.open(COURSE_SEED_ID);
    expect(store.roadmapStatus()).toBe('ready');
    expect(store.roadmapDenied()).toBeNull();

    vi.spyOn(port, 'getRoadmap').mockReturnValue(throwError(() => ({ status: 503 })));
    store.open(OTHER_COURSE);
    expect(store.roadmapStatus()).toBe('error');
    expect(store.roadmapDenied()).toBeNull();
  });

  describe('addActivityAfterPrevious() (a new node starts without prerequisites)', () => {
    const reading: NewActivity = {
      name: 'Lectura nueva',
      type: 'theory',
      isMandatory: true,
      allowedRetries: 1,
    };

    it('does not make the new node require the one that was last in its unit', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];

      store.addActivityAfterPrevious(section.id, reading);

      const created = store.sectionById(section.id)?.activities.at(-1);
      expect(created?.name).toBe('Lectura nueva');
      expect(store.connections().some(c => c.nodeDestinationId === created?.id)).toBe(false);
    });

    it('leaves the first node of a unit open from the start', () => {
      store.open(OTHER_COURSE);
      store.addSection({ name: 'Intro', xpThreshold: 0 });
      const unit = store.sections()[0];

      store.addActivityAfterPrevious(unit.id, reading);

      const created = store.sectionById(unit.id)?.activities[0];
      expect(store.connections().some(c => c.nodeDestinationId === created?.id)).toBe(false);
    });

    it('creates nothing and says so when its own rule is refused, since both are one create', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const before = section.activities.length;
      vi.spyOn(port, 'updateRuleTree').mockReturnValue(throwError(() => new Error('rules down')));
      const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      let closed = false;
      let failed = false;
      const rule = {
        op: 'AND' as const,
        operands: [{ elementId: section.activities[0].id }],
      };

      store.addActivityAt(
        section.id,
        reading,
        '__end',
        () => (closed = true),
        () => (failed = true),
        rule,
      );

      expect(store.sectionById(section.id)?.activities.length).toBe(before);
      expect(error).toHaveBeenCalled();
      expect(closed).toBe(false);
      expect(failed).toBe(true);
    });

    it('keeps the node and says so when the rule of the node that follows cannot be saved', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const before = section.activities.length;
      vi.spyOn(port, 'updateRules').mockReturnValue(throwError(() => new Error('rules down')));
      const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      let closed = false;

      // In the middle of the unit: the node after it has to be chained to the new one.
      store.addActivityAt(section.id, reading, section.activities[0].id, () => (closed = true));

      expect(store.sectionById(section.id)?.activities.length).toBe(before + 1);
      expect(error).toHaveBeenCalled();
      expect(closed).toBe(true);
    });
  });

  describe('addActivityAt() awaitReload (several nodes in a row at the end)', () => {
    const reading: NewActivity = {
      name: 'Lectura nueva',
      type: 'theory',
      isMandatory: true,
      allowedRetries: 1,
    };

    it('calls onOk only after the reload finishes, so the next add gets the next sort_order', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const realGetRoadmap = port.getRoadmap.bind(port);
      const reloadAnswer = new Subject<Roadmap>();
      const getRoadmap = vi.spyOn(port, 'getRoadmap').mockReturnValue(reloadAnswer);
      const addActivity = vi.spyOn(port, 'addActivity');
      const events: string[] = [];

      const second = (): void =>
        store.addActivityAt(
          section.id,
          { ...reading, name: 'Segunda' },
          '__end',
          () => events.push('second ok'),
          () => events.push('second error'),
          undefined,
          { silent: true, awaitReload: true },
        );
      store.addActivityAt(
        section.id,
        { ...reading, name: 'Primera' },
        '__end',
        () => {
          events.push('first ok');
          second();
        },
        () => events.push('first error'),
        undefined,
        { silent: true, awaitReload: true },
      );

      // The reload of the first add has not answered: nobody was told, and the second did not start.
      expect(getRoadmap).toHaveBeenCalledTimes(1);
      expect(events).toEqual([]);
      expect(addActivity).toHaveBeenCalledTimes(1);

      getRoadmap.mockImplementation(realGetRoadmap);
      realGetRoadmap(COURSE_SEED_ID).subscribe(roadmap => reloadAnswer.next(roadmap));

      expect(events).toEqual(['first ok', 'second ok']);
      const orders = addActivity.mock.calls.map(call => call[3]!);
      expect(orders[1]).toBe(orders[0] + 1);
      const names = (store.sectionById(section.id)?.activities ?? []).map(a => a.name);
      expect(names.slice(-2)).toEqual(['Primera', 'Segunda']);
    });

    it('still reports the node when the reload fails', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      vi.spyOn(port, 'getRoadmap').mockReturnValue(throwError(() => new Error('down')));
      let closed = false;

      store.addActivityAt(
        section.id,
        reading,
        '__end',
        () => (closed = true),
        undefined,
        undefined,
        { awaitReload: true },
      );

      expect(closed).toBe(true);
    });

    it('without the option does not wait for the reload', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      vi.spyOn(port, 'getRoadmap').mockReturnValue(new Subject<Roadmap>());
      let closed = false;

      store.addActivityAt(section.id, reading, '__end', () => (closed = true));

      expect(closed).toBe(true);
    });
  });

  describe('addActivityAt() (choose the position of a new node)', () => {
    const reading: NewActivity = {
      name: 'Lectura nueva',
      type: 'theory',
      isMandatory: true,
      allowedRetries: 1,
    };

    it('inserts at the start and makes the old first node require it', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const oldFirst = section.activities[0];

      store.addActivityAt(section.id, reading, '__start');

      const after = store.sectionById(section.id)?.activities ?? [];
      const created = after[0];
      expect(created.name).toBe('Lectura nueva');
      expect(
        store
          .connections()
          .filter(c => c.nodeDestinationId === oldFirst.id)
          .map(c => c.nodeOriginId),
      ).toEqual([created.id]);
      // A node with nothing before it opens from the start.
      expect(store.connections().some(c => c.nodeDestinationId === created.id)).toBe(false);
    });

    it('inserts after a chosen node in the middle and chains only the following one', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const target = section.activities[0];
      const following = section.activities[1];

      store.addActivityAt(section.id, reading, target.id);

      const after = store.sectionById(section.id)?.activities ?? [];
      const created = after[1];
      expect(created.name).toBe('Lectura nueva');
      // The new node starts without prerequisites; the node after it still follows it.
      expect(store.connections().some(c => c.nodeDestinationId === created.id)).toBe(false);
      expect(
        store
          .connections()
          .filter(c => c.nodeDestinationId === following.id)
          .map(c => c.nodeOriginId),
      ).toEqual([created.id]);
    });

    it('preserves other prerequisites and OR mode of the following node when inserting in the middle', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const target = section.activities[0];
      const following = section.activities[1];
      const otherSection = store.sections()[1];
      const extraPrereq = otherSection.activities[0];

      // Give the following node multiple prerequisites with OR mode
      store.updateRules(following.id, 'OR', [target.id, extraPrereq.id]);

      store.addActivityAt(section.id, reading, target.id);

      const after = store.sectionById(section.id)?.activities ?? [];
      const created = after[1];
      const updatedFollowing = after[2];

      expect(created.name).toBe('Lectura nueva');
      expect(updatedFollowing.id).toBe(following.id);
      expect(updatedFollowing.prerequisiteMode).toBe('OR');
      expect(
        store
          .connections()
          .filter(c => c.nodeDestinationId === updatedFollowing.id)
          .map(c => c.nodeOriginId),
      ).toEqual([created.id, extraPrereq.id]);
    });

    it('appends at the end without prerequisites', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];

      store.addActivityAt(section.id, reading, '__end');

      const created = store.sectionById(section.id)?.activities.at(-1);
      expect(created?.name).toBe('Lectura nueva');
      expect(store.connections().some(c => c.nodeDestinationId === created?.id)).toBe(false);
    });

    it('creates a recovery node in the middle without chaining any rule to it', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const target = section.activities[0];
      const update = vi.spyOn(port, 'updateRules');
      const tree = vi.spyOn(port, 'updateRuleTree');
      const recovery: NewActivity = {
        name: 'Recuperación',
        type: 'practical-challenge',
        isMandatory: true,
        challengeId: 'challenge-1',
        livesPolicy: 'RECOVERY',
      };

      store.addActivityAt(section.id, recovery, target.id);

      const created = store.sectionById(section.id)?.activities[1];
      expect(created?.livesPolicy).toBe('RECOVERY');
      // Neither the node nor the one after it can carry a recovery prerequisite.
      expect(update).not.toHaveBeenCalled();
      expect(tree).not.toHaveBeenCalled();
    });

    it('re-chains the node after a recovery one, never the recovery node itself', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const [first, second] = section.activities;
      store.addActivityAt(
        section.id,
        {
          name: 'Recuperación',
          type: 'practical-challenge',
          isMandatory: true,
          challengeId: 'challenge-1',
          livesPolicy: 'RECOVERY',
        },
        first.id,
      );
      const recovery = store.sectionById(section.id)?.activities[1];
      expect(recovery?.livesPolicy).toBe('RECOVERY');

      store.addActivityAt(section.id, reading, first.id);

      const created = store.sectionById(section.id)?.activities[1];
      // The new node starts without prerequisites; the recovery node cannot own one, and the node
      // that follows both of them still keeps the order.
      expect(store.connections().some(c => c.nodeDestinationId === created?.id)).toBe(false);
      expect(store.connections().some(c => c.nodeDestinationId === recovery?.id)).toBe(false);
      expect(
        store
          .connections()
          .filter(c => c.nodeDestinationId === second.id)
          .map(c => c.nodeOriginId),
      ).toEqual([created?.id]);
    });

    it('appends after a recovery node without chaining either of them', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      store.addActivityAt(
        section.id,
        {
          name: 'Recuperación',
          type: 'practical-challenge',
          isMandatory: true,
          challengeId: 'challenge-1',
          livesPolicy: 'RECOVERY',
        },
        '__end',
      );
      const recovery = store.sectionById(section.id)?.activities.at(-1);

      store.addActivityAt(section.id, reading, '__end');

      const created = store.sectionById(section.id)?.activities.at(-1);
      expect(recovery?.livesPolicy).toBe('RECOVERY');
      expect(store.connections().some(c => c.nodeDestinationId === created?.id)).toBe(false);
    });

    it('saves the wizard rule as a tree with the create, never flattened', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      const [a, b] = first.activities;
      const other = second.activities[0];
      const tree = vi.spyOn(port, 'updateRuleTree');
      const flat = vi.spyOn(port, 'updateRules');
      const rule = {
        op: 'AND' as const,
        operands: [
          { elementId: a.id },
          { op: 'OR' as const, operands: [{ elementId: b.id }, { elementId: other.id }] },
        ],
        minXp: 100,
      };
      let closed = false;

      store.addActivityAt(first.id, reading, '__end', () => (closed = true), undefined, rule);

      const created = store.sectionById(first.id)?.activities.at(-1);
      expect(created?.name).toBe('Lectura nueva');
      expect(tree).toHaveBeenCalledWith(COURSE_SEED_ID, created?.id, rule);
      // The wizard rule travels in the create, never as a second request.
      expect(flat).not.toHaveBeenCalledWith(COURSE_SEED_ID, created?.id, 'AND', expect.anything());
      expect(closed).toBe(true);
    });

    it('sends a flat wizard rule in the create itself and an empty one not at all', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      const other = second.activities[0];
      const create = vi.spyOn(port, 'addActivity');
      const flat = vi.spyOn(port, 'updateRules');
      const rule = { op: 'AND' as const, operands: [{ elementId: other.id }] };

      store.addActivityAt(first.id, reading, '__end', undefined, undefined, rule);
      const created = store.sectionById(first.id)?.activities.at(-1);
      expect(create).toHaveBeenCalledWith(
        COURSE_SEED_ID,
        first.id,
        reading,
        expect.any(Number),
        rule,
      );
      expect(flat).not.toHaveBeenCalledWith(COURSE_SEED_ID, created?.id, 'AND', expect.anything());
      expect(
        store
          .connections()
          .filter(c => c.nodeDestinationId === created?.id)
          .map(c => c.nodeOriginId),
      ).toEqual([other.id]);

      const tree = vi.spyOn(port, 'updateRuleTree');
      flat.mockClear();
      // The previous save left its own edge. Compare the whole set so an existing connection of
      // another node is not mistaken for a rule saved for this empty one.
      const connectionsBeforeEmpty = store.connections().map(connection => ({ ...connection }));
      store.addActivityAt(first.id, reading, '__end', undefined, undefined, {
        op: 'AND',
        operands: [],
      });
      const empty = store.sectionById(first.id)?.activities.at(-1);
      expect(flat).not.toHaveBeenCalledWith(COURSE_SEED_ID, empty?.id, 'AND', expect.anything());
      expect(tree).not.toHaveBeenCalled();
      expect(store.connections()).toEqual(connectionsBeforeEmpty);
    });
  });

  it('addActivity() drops the wizard rule of a recovery node and keeps it for a normal one', () => {
    store.open(COURSE_SEED_ID);
    const section = store.sections()[0];
    const rule: RuleGroup = {
      op: 'AND',
      operands: [{ elementId: section.activities[0].id }],
    };
    const add = vi.spyOn(port, 'addActivity');
    const recovery: NewActivity = {
      name: 'Recuperación',
      type: 'practical-challenge',
      isMandatory: true,
      challengeId: 'challenge-1',
      livesPolicy: 'RECOVERY',
    };

    store.addActivity(section.id, recovery, () => undefined, { rule });

    expect(add.mock.calls.at(-1)?.[4]).toBeUndefined();

    store.addActivity(
      section.id,
      { name: 'Lectura', type: 'theory', isMandatory: true },
      () => undefined,
      { rule },
    );

    expect(add.mock.calls.at(-1)?.[4]).toEqual(rule);
  });

  describe('updateSectionRules() (unit rules)', () => {
    it('saves the units a unit requires and shows them after the reload', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      let closed = false;

      store.updateSectionRules(second.id, 'AND', [first.id], () => (closed = true));

      expect(store.sectionById(second.id)?.prerequisiteSectionIds).toEqual([first.id]);
      expect(store.sectionById(second.id)?.prerequisiteMode).toBe('AND');
      expect(closed).toBe(true);
    });

    it('rejects a rule that would close a cycle between units and keeps the editor open', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      store.updateSectionRules(second.id, 'AND', [first.id]);
      let failed: unknown = null;

      store.updateSectionRules(first.id, 'AND', [second.id], undefined, err => (failed = err));

      expect(failed).not.toBeNull();
      expect(store.sectionById(first.id)?.prerequisiteSectionIds ?? []).toEqual([]);
    });
  });

  describe('saveUnitRules() (unit rules with a minimum XP, HU-58)', () => {
    it('sends a rule with XP as a tree, shows it after the reload and reports it', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      const rule: RuleGroup = { op: 'AND', operands: [{ elementId: first.id }], minXp: 500 };
      const tree = vi.spyOn(port, 'updateSectionRuleTree');
      const flat = vi.spyOn(port, 'updateSectionRules');
      const onOk = vi.fn();

      store.saveUnitRules(second.id, { mode: 'AND', prerequisiteIds: [first.id], rule }, onOk);

      expect(tree).toHaveBeenCalledWith(COURSE_SEED_ID, second.id, rule);
      expect(flat).not.toHaveBeenCalled();
      expect(onOk).toHaveBeenCalledOnce();
      expect(store.sectionById(second.id)?.rule).toEqual(rule);
    });

    it('sends a rule without XP in the flat shape, as always', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      const tree = vi.spyOn(port, 'updateSectionRuleTree');
      const flat = vi.spyOn(port, 'updateSectionRules');

      store.saveUnitRules(second.id, { mode: 'OR', prerequisiteIds: [first.id] });

      expect(flat).toHaveBeenCalledWith(COURSE_SEED_ID, second.id, 'OR', [first.id]);
      expect(tree).not.toHaveBeenCalled();
    });

    it('calls onError and keeps the unit as it was when the rule is rejected', () => {
      store.open(COURSE_SEED_ID);
      const [first, second] = store.sections();
      const onError = vi.fn();
      const onOk = vi.fn();

      store.updateSectionRuleTree(
        second.id,
        { op: 'AND', operands: [{ elementId: first.id }], minXp: -5 },
        onOk,
        onError,
      );

      expect(onError).toHaveBeenCalledOnce();
      expect(onOk).not.toHaveBeenCalled();
      expect(store.sectionById(second.id)?.rule).toBeUndefined();
    });

    it('does nothing without an open course', () => {
      const tree = vi.spyOn(port, 'updateSectionRuleTree');

      store.updateSectionRuleTree('s-1', { op: 'AND', operands: [], minXp: 1 });

      expect(tree).not.toHaveBeenCalled();
    });
  });

  describe('unitOfCourseSection() (HU-36)', () => {
    it('finds the unit named after a Courses section, ignoring case and spaces', () => {
      store.open(COURSE_SEED_ID);
      const unit = store.sections()[0];

      expect(store.unitOfCourseSection(`  ${unit.name.toUpperCase()} `)?.id).toBe(unit.id);
    });

    it('guesses nothing when no unit or more than one shares the name', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: [
            current.sections[0],
            { ...current.sections[1], name: current.sections[0].name },
          ],
        }),
      );
      store.syncSections();

      expect(store.unitOfCourseSection('Una sección que no existe')).toBeUndefined();
      expect(store.unitOfCourseSection(current.sections[0].name)).toBeUndefined();
    });
  });

  describe('syncSections() (HU-37, T-37.2)', () => {
    function failWith(status: number, code?: string): void {
      vi.spyOn(port, 'syncSections').mockReturnValue(
        throwError(() => Object.assign(new Error('sync failed'), { status, code })),
      );
    }

    it('replaces the open roadmap with the one Courses reconciled, without reading it again', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const synced: Roadmap = {
        ...current,
        sections: [{ ...current.sections[0], name: 'Renombrada en Cursos' }],
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(of(synced));
      const read = vi.spyOn(port, 'getRoadmap');

      store.syncSections();

      expect(store.sections().map(s => s.name)).toEqual(['Renombrada en Cursos']);
      expect(store.sectionSync()).toEqual({ status: 'idle' });
      expect(read).not.toHaveBeenCalled();
    });

    it('shows a course without roadmap once the sync builds it from Courses', () => {
      store.open(COURSE_SEED_ID);
      const seed = store.roadmap();
      if (!seed) throw new Error('The seed course has no roadmap');
      store.open(OTHER_COURSE);
      expect(store.roadmapMissing()).toBe(true);
      vi.spyOn(port, 'syncSections').mockReturnValue(of({ ...seed, courseCohortId: OTHER_COURSE }));

      store.syncSections();

      expect(store.roadmap()?.courseCohortId).toBe(OTHER_COURSE);
      expect(store.roadmapMissing()).toBe(false);
    });

    it('waits for the answer before sending a second request asked meanwhile', () => {
      store.open(COURSE_SEED_ID);
      const pending = new Subject<Roadmap>();
      const sync = vi.spyOn(port, 'syncSections').mockReturnValue(pending.asObservable());

      store.syncSections();
      store.syncSections();

      expect(store.sectionSync()).toEqual({ status: 'syncing' });
      expect(sync).toHaveBeenCalledTimes(1);
    });

    it('syncs once more after the running sync, so a change made meanwhile reaches the roadmap', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const unit = current.sections[0];
      const zone = {
        ...unit,
        id: 'zona-1',
        name: 'Zona',
        parentSectionId: unit.id,
        activities: [],
      };
      const beforeHiding: Roadmap = {
        ...current,
        sections: [{ ...unit, subsections: [{ ...zone, visible: true }] }],
      };
      const afterHiding: Roadmap = {
        ...current,
        sections: [{ ...unit, subsections: [{ ...zone, visible: false }] }],
      };
      const first = new Subject<Roadmap>();
      const second = new Subject<Roadmap>();
      const sync = vi
        .spyOn(port, 'syncSections')
        .mockReturnValueOnce(first.asObservable())
        .mockReturnValueOnce(second.asObservable());
      const firstOk = vi.fn();
      const okAfterHiding = vi.fn();
      const errorAfterHiding = vi.fn();

      // The page opens and syncs; the professor hides the zone before that sync answers.
      store.syncSections({ quiet: true, onOk: firstOk });
      store.syncSections({ quiet: true, onOk: okAfterHiding, onError: errorAfterHiding });
      first.next(beforeHiding);
      first.complete();

      expect(firstOk).toHaveBeenCalledTimes(1);
      expect(sync).toHaveBeenCalledTimes(2);
      expect(store.sectionSync()).toEqual({ status: 'syncing' });
      expect(okAfterHiding).not.toHaveBeenCalled();

      second.next(afterHiding);
      second.complete();

      expect(store.sections()[0].subsections?.[0].visible).toBe(false);
      expect(store.sectionSync()).toEqual({ status: 'idle' });
      expect(okAfterHiding).toHaveBeenCalledTimes(1);
      expect(errorAfterHiding).not.toHaveBeenCalled();
    });

    it('folds every request asked meanwhile into a single follow-up sync', () => {
      store.open(COURSE_SEED_ID);
      const first = new Subject<Roadmap>();
      const sync = vi.spyOn(port, 'syncSections').mockReturnValueOnce(first.asObservable());
      const ok = vi.fn();

      store.syncSections({ quiet: true });
      store.syncSections({ quiet: true, onOk: ok });
      store.syncSections({ quiet: true, onOk: ok });
      first.error(Object.assign(new Error('Courses is down'), { status: 503 }));

      // The in-memory port answers the follow-up right away.
      expect(sync).toHaveBeenCalledTimes(2);
      expect(ok).toHaveBeenCalledTimes(2);
      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });

    it('sends the queued sync only after a secondary roadmap is read again', () => {
      store.open(COURSE_SEED_ID);
      const seed = store.roadmap();
      if (!seed) throw new Error('The seed course has no roadmap');
      const reread = new Subject<Roadmap>();
      const read = vi
        .spyOn(port, 'getRoadmap')
        .mockReturnValueOnce(of(seed))
        .mockReturnValueOnce(reread.asObservable())
        .mockReturnValue(of(seed));
      store.open(COURSE_SEED_ID, 'secundario');
      const first = new Subject<Roadmap>();
      const sync = vi
        .spyOn(port, 'syncSections')
        .mockReturnValueOnce(first.asObservable())
        .mockReturnValue(of(seed));
      const firstOk = vi.fn();
      const queuedOk = vi.fn();

      store.syncSections({ quiet: true, includeSecondary: true, onOk: firstOk });
      store.syncSections({ quiet: true, includeSecondary: true, onOk: queuedOk });
      first.next(seed);
      first.complete();

      // The secondary roadmap is still being read: the queued sync waits for it.
      expect(read).toHaveBeenCalledTimes(2);
      expect(sync).toHaveBeenCalledTimes(1);
      expect(store.sectionSync()).toEqual({ status: 'syncing' });
      expect(firstOk).not.toHaveBeenCalled();

      reread.next(seed);
      reread.complete();

      expect(firstOk).toHaveBeenCalledTimes(1);
      expect(sync).toHaveBeenCalledTimes(2);
      expect(queuedOk).toHaveBeenCalledTimes(1);
      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });

    it('drops the queued sync, telling its caller, when another course opens meanwhile', () => {
      store.open(COURSE_SEED_ID);
      const first = new Subject<Roadmap>();
      const sync = vi.spyOn(port, 'syncSections').mockReturnValueOnce(first.asObservable());
      const ok = vi.fn();
      const error = vi.fn();

      store.syncSections({ quiet: true });
      store.syncSections({ quiet: true, onOk: ok, onError: error });
      store.open(OTHER_COURSE);
      first.complete();

      expect(error).toHaveBeenCalledTimes(1);
      expect(ok).not.toHaveBeenCalled();
      expect(sync).toHaveBeenCalledTimes(1);
    });

    it('keeps the units and offers a retry when Courses is down, and recovers on the retry', () => {
      store.open(COURSE_SEED_ID);
      const before = store.sections();
      failWith(503);

      store.syncSections();

      expect(store.sectionSync()).toMatchObject({ status: 'error', retryable: true });
      expect(store.sections()).toEqual(before);

      vi.mocked(port.syncSections).mockRestore();
      store.syncSections();

      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });

    it.each([409, 404, 403])('does not offer a retry on a %i, which would fail again', status => {
      store.open(COURSE_SEED_ID);
      failWith(status);

      store.syncSections();

      expect(store.sectionSync()).toMatchObject({ status: 'error', retryable: false });
    });

    it('tells the teacher to ask the responsible professor when the sync is forbidden (403)', () => {
      store.open(COURSE_SEED_ID);
      failWith(403);

      store.syncSections();

      const state = store.sectionSync();
      if (state.status !== 'error') throw new Error('expected an error state');
      expect(state.retryable).toBe(false);
      expect(state.message).toContain('Pedile al profesor a cargo');
    });

    it('tells the teacher what to check when there are no units to add (404)', () => {
      store.open(COURSE_SEED_ID);
      failWith(404);

      store.syncSections();

      const state = store.sectionSync();
      if (state.status !== 'error') throw new Error('expected an error state');
      expect(state.retryable).toBe(false);
      expect(state.message).toContain('No hay unidades para agregar al roadmap');
      expect(state.message).toContain('actualización del roadmap');
    });

    it('offers a retry on an unexpected answer (500)', () => {
      store.open(COURSE_SEED_ID);
      failWith(500);

      store.syncSections();

      expect(store.sectionSync()).toMatchObject({ status: 'error', retryable: true });
    });

    it('confirms a successful sync with a toast when it is not quiet', () => {
      store.open(COURSE_SEED_ID);
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');

      store.syncSections();

      expect(ok).toHaveBeenCalledWith('Unidades sincronizadas con Materias');
    });

    it('explains an inconsistent answer from Courses without jargon and without a retry (400)', () => {
      store.open(COURSE_SEED_ID);
      failWith(400, 'ROADMAP_COURSES_SECTION_ORDER_INVALID');

      store.syncSections();

      const state = store.sectionSync();
      if (state.status !== 'error') throw new Error('expected an error state');
      expect(state.retryable).toBe(false);
      expect(state.message).toContain('inconsistente');
    });

    it('does not blame the subject for a 400 that is not the invalid section order', () => {
      store.open(COURSE_SEED_ID);
      failWith(400, 'VALIDATION_ERROR');

      store.syncSections();

      const state = store.sectionSync();
      if (state.status !== 'error') throw new Error('expected an error state');
      expect(state.retryable).toBe(false);
      expect(state.message).not.toContain('inconsistente');
    });

    it.each([400, 403, 404, 409, 500, 503])(
      'never names the backend services in the message of a failed sync (%i)',
      status => {
        store.open(COURSE_SEED_ID);
        failWith(status);

        store.syncSections();

        const state = store.sectionSync();
        if (state.status !== 'error') throw new Error('expected an error state');
        expect(state.message).not.toMatch(/Materias|Motor|backend/i);
      },
    );

    it('tells the teacher to wait and try again when the course contents do not answer (503)', () => {
      store.open(COURSE_SEED_ID);
      failWith(503);

      store.syncSections();

      const state = store.sectionSync();
      if (state.status !== 'error') throw new Error('expected an error state');
      expect(state.message).toContain('Intentá de nuevo más tarde');
    });

    it('logs the backend trace id of a rejected sync, to correlate it with support', () => {
      store.open(COURSE_SEED_ID);
      const logger = TestBed.inject(LoggerService);
      const logError = vi.spyOn(logger, 'error');
      vi.spyOn(port, 'syncSections').mockReturnValue(
        throwError(() =>
          Object.assign(new Error('sync failed'), {
            status: 400,
            traceId: '9f5c0b7527da15548cc678675730acd1',
          }),
        ),
      );

      store.syncSections();

      expect(logError).toHaveBeenCalledWith(
        expect.any(String),
        expect.objectContaining({ traceId: '9f5c0b7527da15548cc678675730acd1' }),
      );
    });

    it('a quiet sync says nothing on success and takes a 404 as nothing to sync', () => {
      store.open(COURSE_SEED_ID);
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');

      store.syncSections({ quiet: true });

      expect(ok).not.toHaveBeenCalled();
      expect(store.sectionSync()).toEqual({ status: 'idle' });

      failWith(404);
      store.syncSections({ quiet: true });

      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });

    it('a quiet sync still reports Courses down, with a retry', () => {
      store.open(COURSE_SEED_ID);
      failWith(503);

      store.syncSections({ quiet: true });

      expect(store.sectionSync()).toMatchObject({ status: 'error', retryable: true });
    });

    it('a quiet sync still shows an inconsistent answer from Courses, without a retry', () => {
      store.open(COURSE_SEED_ID);
      failWith(400, 'ROADMAP_COURSES_SECTION_ORDER_INVALID');

      store.syncSections({ quiet: true });

      expect(store.sectionSync()).toMatchObject({ status: 'error', retryable: false });
    });

    it('forgets a failed sync when another course is opened', () => {
      store.open(COURSE_SEED_ID);
      failWith(503);
      store.syncSections();

      store.open(OTHER_COURSE);

      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });

    it('ignores a late answer for a course that is no longer open', () => {
      store.open(COURSE_SEED_ID);
      const late = new Subject<Roadmap>();
      vi.spyOn(port, 'syncSections').mockReturnValue(late.asObservable());
      store.syncSections();
      const seed = store.roadmap();
      if (!seed) throw new Error('The seed course has no roadmap');

      store.open(OTHER_COURSE);
      late.next(seed);

      expect(store.roadmap()).toBeNull();
      expect(store.sectionSync()).toEqual({ status: 'idle' });
    });
  });

  describe('units retired in Courses (HU-37, T-37.3)', () => {
    /** Opens the seed course and returns it with at least two units, the last one with nodes. */
    function openSeed(): Roadmap {
      store.open(COURSE_SEED_ID);
      const seed = store.roadmap();
      if (!seed || seed.sections.length < 2) throw new Error('The seed course needs two units');
      return seed;
    }

    function syncAnswers(roadmap: Roadmap): void {
      vi.spyOn(port, 'syncSections').mockReturnValue(of(roadmap));
      store.syncSections();
    }

    it('notices the units with nodes that the sync took out', () => {
      const seed = openSeed();
      const [kept, ...gone] = seed.sections;

      syncAnswers({ ...seed, sections: [kept] });

      expect(store.retiredUnits()).toEqual(
        gone
          .filter(s => s.activities.length > 0)
          .map(s => ({ id: s.id, name: s.name, nodeCount: s.activities.length })),
      );
      expect(store.retiredUnits().length).toBeGreaterThan(0);
    });

    it('says nothing about a unit that left without nodes', () => {
      const seed = openSeed();
      const empty = { ...seed.sections[1], id: 'empty-unit', name: 'Vacía', activities: [] };
      syncAnswers({ ...seed, sections: [...seed.sections, empty] });

      syncAnswers(seed);

      expect(store.retiredUnits()).toEqual([]);
    });

    it('says nothing when the sync only renames, reorders or adds units', () => {
      const seed = openSeed();
      const renamed = seed.sections.map(s => ({ ...s, name: `${s.name} (Cursos)` })).reverse();

      syncAnswers({ ...seed, sections: renamed });

      expect(store.retiredUnits()).toEqual([]);
    });

    it('keeps the notice through a later sync, until the teacher dismisses it', () => {
      const seed = openSeed();
      const synced = { ...seed, sections: [seed.sections[0]] };
      syncAnswers(synced);
      const noticed = store.retiredUnits();

      syncAnswers(synced);
      expect(store.retiredUnits()).toEqual(noticed);

      store.dismissRetiredUnits();
      expect(store.retiredUnits()).toEqual([]);
    });

    it('drops the notice of a unit that Courses reactivated', () => {
      const seed = openSeed();
      syncAnswers({ ...seed, sections: [seed.sections[0]] });
      expect(store.retiredUnits().length).toBeGreaterThan(0);

      syncAnswers(seed);

      expect(store.retiredUnits()).toEqual([]);
    });

    it('keeps the notice when a later sync fails', () => {
      const seed = openSeed();
      syncAnswers({ ...seed, sections: [seed.sections[0]] });
      const noticed = store.retiredUnits();
      vi.spyOn(port, 'syncSections').mockReturnValue(
        throwError(() => Object.assign(new Error('sync failed'), { status: 503 })),
      );

      store.syncSections();

      expect(store.retiredUnits()).toEqual(noticed);
    });

    it('forgets the notice when another course is opened', () => {
      const seed = openSeed();
      syncAnswers({ ...seed, sections: [seed.sections[0]] });

      store.open(OTHER_COURSE);

      expect(store.retiredUnits()).toEqual([]);
    });
  });

  it('ignores a late answer for a course that is no longer open', () => {
    const late = new Subject<Roadmap>();
    const real = port.getRoadmap.bind(port);
    vi.spyOn(port, 'getRoadmap').mockImplementation(id =>
      id === OTHER_COURSE ? late.asObservable() : real(id),
    );

    store.open(OTHER_COURSE);
    store.open(COURSE_SEED_ID);
    late.next({ courseCohortId: OTHER_COURSE, name: 'Tarde', sections: [], connections: [] });

    expect(store.roadmap()?.courseCohortId).toBe(COURSE_SEED_ID);
  });

  it('saveRules sends a rule with groups as a tree and a flat one as mode + ids', () => {
    store.open(COURSE_SEED_ID);
    const ids = store.sections().flatMap(s => s.activities.map(a => a.id));
    const [a, b, c, target] = ids.slice(-4);
    const rule: RuleGroup = {
      op: 'AND',
      operands: [{ elementId: a }, { op: 'OR', operands: [{ elementId: b }, { elementId: c }] }],
    };
    const tree = vi.spyOn(port, 'updateRuleTree');
    const flat = vi.spyOn(port, 'updateRules');
    const onOk = vi.fn();

    store.saveRules(target, { mode: 'AND', prerequisiteIds: [a, b, c], rule }, onOk);

    expect(tree).toHaveBeenCalledWith(COURSE_SEED_ID, target, rule);
    expect(flat).not.toHaveBeenCalled();
    expect(onOk).toHaveBeenCalledOnce();
    const saved = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === target);
    expect(saved?.rule).toEqual(rule);

    store.saveRules(target, { mode: 'OR', prerequisiteIds: [a, b] });

    expect(flat).toHaveBeenCalledWith(COURSE_SEED_ID, target, 'OR', [a, b]);
  });

  it('keeps the groups of the next node when a node is inserted before it', () => {
    store.open(COURSE_SEED_ID);
    const section = store.sections()[0];
    const [first, second, third] = section.activities;
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: second.id },
        { op: 'OR', operands: [{ elementId: first.id }, { elementId: second.id }] },
      ],
    };
    store.saveRules(third.id, { mode: 'AND', prerequisiteIds: [second.id, first.id], rule });

    store.addActivityAt(
      section.id,
      { name: 'Nuevo', type: 'theory', isMandatory: true, allowedRetries: 0 },
      second.id,
    );

    const after = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === third.id);
    const created = store.sectionById(section.id)?.activities[2];
    expect(created?.name).toBe('Nuevo');
    expect(after?.rule).toEqual({
      op: 'AND',
      operands: [
        { elementId: created?.id },
        { op: 'OR', operands: [{ elementId: first.id }, { elementId: created?.id }] },
      ],
    });
  });

  it('updateRules saves the rule, reloads and calls onOk', () => {
    store.open(COURSE_SEED_ID);
    const ids = store.sections().flatMap(s => s.activities.map(a => a.id));
    const [a, b, target] = ids.slice(-3);
    const onOk = vi.fn();

    store.updateRules(target, 'OR', [a, b], onOk);

    expect(onOk).toHaveBeenCalledOnce();
    const node = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === target);
    expect(node?.prerequisiteMode).toBe('OR');
    const prerequisites = store
      .connections()
      .filter(c => c.nodeDestinationId === target)
      .map(c => c.nodeOriginId);
    expect(prerequisites.sort()).toEqual([a, b].sort());
  });

  it('updateRules reports the rejection (cycle) through onError and keeps the roadmap', () => {
    store.open(COURSE_SEED_ID);
    const ids = store.sections().flatMap(s => s.activities.map(a => a.id));
    const [a, b] = ids.slice(-2);
    store.updateRules(b, 'AND', [a]);
    const before = store.roadmap();
    const onOk = vi.fn();
    const onError = vi.fn();

    store.updateRules(a, 'AND', [b], onOk, onError);

    expect(onOk).not.toHaveBeenCalled();
    expect(onError).toHaveBeenCalledWith(expect.objectContaining({ status: 409 }));
    expect(store.roadmap()).toEqual(before);
  });

  describe('a save whose screen shows the failure inline (inlineError)', () => {
    it('adds no toast and hands the error to the screen, which words it with failureMessage', () => {
      store.open(COURSE_SEED_ID);
      const ids = store.sections().flatMap(s => s.activities.map(a => a.id));
      const [a, b] = ids.slice(-2);
      store.updateRules(b, 'AND', [a]);
      const toast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();

      store.saveRules(a, { mode: 'AND', prerequisiteIds: [b] }, undefined, onError, {
        inlineError: true,
      });

      expect(toast).not.toHaveBeenCalled();
      const err: unknown = onError.mock.calls[0][0];
      expect(err).toEqual(expect.objectContaining({ status: 409 }));
      expect(store.failureMessage(err, 'La regla no se guardó.')).not.toBe('');
    });

    it('leaves a failed unit rule to the screen too', () => {
      store.open(COURSE_SEED_ID);
      const unit = store.sections()[0];
      vi.spyOn(port, 'updateSectionRules').mockReturnValue(
        throwError(() => Object.assign(new Error('cycle'), { status: 409 })),
      );
      const toast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();

      store.saveUnitRules(unit.id, { mode: 'AND', prerequisiteIds: [] }, undefined, onError, {
        inlineError: true,
      });

      expect(toast).not.toHaveBeenCalled();
      expect(onError).toHaveBeenCalledWith(expect.objectContaining({ status: 409 }));
    });

    it('keeps the toast by default, and for a node edit without inlineError', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const node = section.activities[0];
      vi.spyOn(port, 'updateActivity').mockReturnValue(
        throwError(() => Object.assign(new Error('down'), { status: 500 })),
      );
      const toast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();
      const edit: NewActivity = { name: 'Otro nombre', type: 'theory', isMandatory: false };

      store.editActivity(section.id, node.id, edit, undefined, onError);
      expect(toast).toHaveBeenCalledOnce();

      store.editActivity(section.id, node.id, edit, undefined, onError, { inlineError: true });
      expect(toast).toHaveBeenCalledOnce();
      expect(onError).toHaveBeenCalledTimes(2);
    });
  });

  it('updateAvailability saves the flag, reloads and calls onOk (T-41.3)', () => {
    store.open(COURSE_SEED_ID);
    const target = store.sections().flatMap(s => s.activities.map(a => a.id))[0];
    const onOk = vi.fn();

    store.updateAvailability(target, false, onOk);

    expect(onOk).toHaveBeenCalledOnce();
    const node = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === target);
    expect(node?.available).toBe(false);
  });

  describe('turnOff', () => {
    it('rewrites flat and grouped requirers as tree bodies before turning the node off', () => {
      store.open(COURSE_SEED_ID);
      const [first, second, third, fourth] = store.sections()[0].activities;
      const grouped: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: first.id },
          { op: 'OR', operands: [{ elementId: second.id }, { elementId: third.id }] },
        ],
      };
      store.saveRules(fourth.id, {
        mode: 'AND',
        prerequisiteIds: [first.id, second.id, third.id],
        rule: grouped,
      });
      expect(store.requirersOf(first.id).map(node => node.id)).toEqual([second.id, fourth.id]);
      const order: string[] = [];
      const saveTree = port.updateRuleTree.bind(port);
      const tree = vi.spyOn(port, 'updateRuleTree').mockImplementation((...args) => {
        order.push(args[1]);
        return saveTree(...args);
      });
      const flat = vi.spyOn(port, 'updateRules');
      const saveAvailability = port.updateAvailability.bind(port);
      const availability = vi.spyOn(port, 'updateAvailability').mockImplementation((...args) => {
        order.push('availability');
        return saveAvailability(...args);
      });
      const onOk = vi.fn();

      store.turnOff(first.id, onOk);

      expect(tree).toHaveBeenCalledWith(COURSE_SEED_ID, second.id, {
        op: 'AND',
        operands: [],
      });
      expect(tree).toHaveBeenCalledWith(COURSE_SEED_ID, fourth.id, {
        op: 'AND',
        operands: [{ op: 'OR', operands: [{ elementId: second.id }, { elementId: third.id }] }],
      });
      expect(flat).not.toHaveBeenCalled();
      expect(order).toEqual([second.id, fourth.id, 'availability']);
      expect(availability).toHaveBeenCalledWith(COURSE_SEED_ID, first.id, false);
      expect(onOk).toHaveBeenCalledOnce();
    });

    it('waits for the rule write and keeps the node on when a write fails', () => {
      store.open(COURSE_SEED_ID);
      const [first] = store.sections()[0].activities;
      const ruleWrite = new Subject<NodeRules>();
      vi.spyOn(port, 'updateRuleTree').mockReturnValue(ruleWrite);
      const availability = vi.spyOn(port, 'updateAvailability');
      const reload = vi.spyOn(store, 'reload');
      const failed = vi.fn();

      store.turnOff(first.id, vi.fn(), failed);
      expect(availability).not.toHaveBeenCalled();

      ruleWrite.error(new Error('rules down'));

      expect(availability).not.toHaveBeenCalled();
      expect(reload).toHaveBeenCalledOnce();
      expect(failed).toHaveBeenCalledOnce();
      expect(store.sections()[0].activities[0].available ?? true).toBe(true);
    });
  });

  it('updateAiUsage saves the AI flag of the node, reloads and calls onOk', () => {
    store.open(COURSE_SEED_ID);
    const target = store.sections().flatMap(s => s.activities.map(a => a.id))[0];
    const onOk = vi.fn();

    store.updateAiUsage(target, true, onOk);

    expect(onOk).toHaveBeenCalledOnce();
    const node = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === target);
    expect(node?.usesAi).toBe(true);
  });

  it('updateAiUsage saves how the AI helps and the level of the agent', () => {
    store.open(COURSE_SEED_ID);
    const target = store.sections().flatMap(s => s.activities.map(a => a.id))[0];

    store.updateAiUsage(target, true, undefined, undefined, {
      aiMode: 'AGENT',
      agentLevel: 'AGENTIC',
    });

    const node = store
      .sections()
      .flatMap(s => s.activities)
      .find(x => x.id === target);
    expect(node).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
  });

  it('nodeAiModeOf only carries a mode for a node that uses the AI', () => {
    expect(nodeAiModeOf({ usesAi: false, aiMode: 'AGENT', agentLevel: 'ASSISTED' })).toEqual({
      aiMode: null,
      agentLevel: null,
    });
    expect(nodeAiModeOf({ usesAi: null })).toEqual({ aiMode: null, agentLevel: null });
    expect(nodeAiModeOf({ usesAi: true, aiMode: 'TUTOR', agentLevel: 'ASSISTED' })).toEqual({
      aiMode: 'TUTOR',
      agentLevel: null,
    });
    expect(nodeAiModeOf({ usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' })).toEqual({
      aiMode: 'AGENT',
      agentLevel: 'ASSISTED',
    });
    // Created with the tutor on and never asked how: it stays the tutor.
    expect(nodeAiModeOf({ usesAi: true })).toEqual({ aiMode: 'TUTOR', agentLevel: null });
  });

  it('makes no AI request for a created node that carries no AI flag (a theoretical node)', () => {
    store.open(COURSE_SEED_ID);
    const section = store.sections()[0];
    const spy = vi.spyOn(port, 'updateAiUsage');

    // What the node page sends for a theoretical node, whose `uses_ai: true` it leaves out.
    store.addActivityAfterPrevious(section.id, {
      name: 'Teórico',
      type: 'theoretical-challenge',
      isMandatory: true,
      aiRoles: ['CORRECTOR'],
    });

    expect(spy).not.toHaveBeenCalled();
  });

  it('would fall back to the tutor for uses_ai true without a mode, which a theoretical node must not get', () => {
    // Why the page leaves the flag out instead of relying on this fallback.
    expect(nodeAiModeOf({ usesAi: true })).toEqual({ aiMode: 'TUTOR', agentLevel: null });
  });

  it('updateAiUsage still closes when the backend has no AI endpoint yet (404)', () => {
    store.open(COURSE_SEED_ID);
    const target = store.sections().flatMap(s => s.activities.map(a => a.id))[0];
    vi.spyOn(port, 'updateAiUsage').mockReturnValue(throwError(() => ({ status: 404 })));
    const onOk = vi.fn();
    const onError = vi.fn();

    store.updateAiUsage(target, true, onOk, onError);

    // The rest of the node is already saved: only the AI flag waits for the backend.
    expect(onOk).toHaveBeenCalledOnce();
    expect(onError).not.toHaveBeenCalled();
  });

  it('level() loads the backend level of the open course (HU-38)', () => {
    const level = {
      level: 2,
      totalXp: 600,
      currentLevelXp: 500,
      nextLevelXp: 1200,
      xpToNextLevel: 600,
      maxLevel: false,
    };
    const spy = vi.spyOn(port, 'getMyLevel').mockReturnValue(of(level));
    TestBed.inject(AuthService).currentUser.set({
      id: 'student-1',
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
    });

    expect(store.level()).toBeUndefined(); // nothing is fetched before a screen opens a course
    store.open(OTHER_COURSE);
    TestBed.tick();

    expect(spy).toHaveBeenCalledWith(OTHER_COURSE);
    expect(store.level()).toEqual(level);
  });

  it('does not ask a teacher for the student-only level and progress', () => {
    const getMyLevel = vi.spyOn(port, 'getMyLevel');
    const getProgress = vi.spyOn(port, 'getProgress');
    TestBed.inject(AuthService).currentUser.set({
      id: 'prof-1',
      email: '',
      firstName: '',
      lastName: '',
      role: 'teacher',
    });

    store.open(OTHER_COURSE);
    TestBed.tick();

    expect(getMyLevel).not.toHaveBeenCalled();
    expect(getProgress).not.toHaveBeenCalled();
    expect(store.level()).toBeUndefined();
    expect(store.progress()).toBeUndefined();
  });

  it('reads every roadmap quietly, a teacher included: each screen explains its own failure', () => {
    const getRoadmap = vi.spyOn(port, 'getRoadmap');
    TestBed.inject(AuthService).currentUser.set({
      id: 'prof-1',
      email: '',
      firstName: '',
      lastName: '',
      role: 'teacher',
    });

    store.open(OTHER_COURSE);
    TestBed.tick();

    expect(getRoadmap).toHaveBeenLastCalledWith(OTHER_COURSE, undefined, { quiet: true });
  });

  it('level() stays empty when the backend refuses it (teacher, or student not enrolled)', () => {
    vi.spyOn(port, 'getMyLevel').mockReturnValue(throwError(() => ({ status: 403 })));
    // Only a student asks for the level (`LevelController.myLevel` is `hasRole('STUDENT')`).
    TestBed.inject(AuthService).currentUser.set({
      id: 'stu-demo',
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
    });

    store.open(OTHER_COURSE);
    TestBed.tick();

    expect(store.level()).toBeUndefined();
    expect(store.levelFailed()).toBe(false);
  });

  it('exposes a failed level read and retries it without reopening the course', () => {
    const read = vi.spyOn(port, 'getMyLevel').mockReturnValue(throwError(() => ({ status: 503 })));
    // Only a student asks for the level (`LevelController.myLevel` is `hasRole('STUDENT')`).
    TestBed.inject(AuthService).currentUser.set({
      id: 'stu-demo',
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
    });
    store.open(OTHER_COURSE);
    TestBed.tick();
    expect(store.levelFailed()).toBe(true);

    read.mockReturnValue(
      of({
        level: 2,
        totalXp: 600,
        currentLevelXp: 500,
        nextLevelXp: 1200,
        xpToNextLevel: 600,
        maxLevel: false,
      }),
    );
    store.retryLevel();
    TestBed.tick();
    expect(read).toHaveBeenCalledTimes(2);
    expect(store.levelFailed()).toBe(false);
    expect(store.level()?.totalXp).toBe(600);
  });

  describe('failed progress read', () => {
    const asStudent = (): void => {
      TestBed.inject(AuthService).currentUser.set({
        id: 'stu-demo',
        email: '',
        firstName: '',
        lastName: '',
        role: 'student',
      });
    };

    it('exposes a server failure so the HUD can offer a retry', () => {
      vi.spyOn(port, 'getProgress').mockReturnValue(throwError(() => ({ status: 503 })));
      asStudent();

      store.open(OTHER_COURSE);
      TestBed.tick();

      expect(store.progress()).toBeUndefined();
      expect(store.progressFailed()).toBe(true);
    });

    it('stays quiet when the student has no progress yet or is not enrolled', () => {
      vi.spyOn(port, 'getProgress').mockReturnValue(throwError(() => ({ status: 403 })));
      asStudent();

      store.open(OTHER_COURSE);
      TestBed.tick();

      expect(store.progressFailed()).toBe(false);
      // An expected 403 settles the read: the screens waiting on it must stop showing "loading".
      expect(store.progressLoading()).toBe(false);
    });

    it('reads as loading while the read is in flight and settles when it answers', () => {
      const answer = new Subject<never>();
      vi.spyOn(port, 'getProgress').mockReturnValue(answer);
      asStudent();

      store.open(OTHER_COURSE);
      TestBed.tick();
      expect(store.progressLoading()).toBe(true);

      answer.error({ status: 404 });
      expect(store.progressLoading()).toBe(false);
    });
  });

  it('completedNodeIds() keeps only the nodes the backend reports as completed', () => {
    vi.spyOn(port, 'getProgress').mockReturnValue(
      of({
        studentId: 'stu-demo',
        courseCohortId: OTHER_COURSE,
        xpTotal: 120,
        currentLives: 3,
        currentStreak: 0,
        maxStreak: 0,
        nodes: [
          { nodeId: 'read-content', status: 'completed' },
          { nodeId: 'approved-challenge', status: 'completed' },
          { nodeId: 'next-challenge', status: 'enabled' },
          { nodeId: 'far-challenge', status: 'locked' },
        ],
      }),
    );

    const auth = TestBed.inject(AuthService);
    auth.currentUser.set({
      id: 'stu-demo',
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
    });
    store.open(OTHER_COURSE);
    TestBed.tick();

    expect([...store.completedNodeIds()]).toEqual(['read-content', 'approved-challenge']);
  });

  describe('group of the student (HU-44, T-33.1)', () => {
    const GROUPS = [
      { id: 'g-1', name: '2W1' },
      { id: 'g-2', name: '2W2' },
    ];

    it('asks the student to pick a group when the backend needs one', () => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => ({ status: 400, code: 'about:blank', availableGroups: GROUPS })),
      );

      store.open(OTHER_COURSE);

      expect(store.roadmapStatus()).toBe('group-required');
      expect(store.availableGroups()).toEqual(GROUPS);
      expect(store.roadmap()).toBeNull();
    });

    it('treats a plain 400 roadmap response as a malformed id, not a retryable failure', () => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => ({ status: 400, code: 'BAD_REQUEST' })),
      );

      store.open(OTHER_COURSE);

      expect(store.roadmapStatus()).toBe('missing');
      expect(store.roadmapMissing()).toBe(true);
      expect(store.roadmap()).toBeNull();
    });

    it('does not request progress without a group while the roadmap is still resolving', () => {
      const roadmapResponse = new Subject<Roadmap>();
      const getRoadmap = vi.spyOn(port, 'getRoadmap').mockReturnValue(roadmapResponse);
      const getProgress = vi.spyOn(port, 'getProgress');
      vi.spyOn(port, 'getMyLevel').mockReturnValue(
        of({
          level: 1,
          totalXp: 0,
          currentLevelXp: 0,
          nextLevelXp: 100,
          xpToNextLevel: 100,
          maxLevel: false,
        }),
      );
      TestBed.inject(AuthService).currentUser.set({
        id: 'student-pending-group',
        email: '',
        firstName: '',
        lastName: '',
        role: 'student',
      });

      store.open(OTHER_COURSE);
      TestBed.tick();
      expect(getRoadmap).toHaveBeenCalledWith(OTHER_COURSE, undefined, { quiet: true });
      expect(getProgress).not.toHaveBeenCalled();

      roadmapResponse.error({ status: 400, availableGroups: GROUPS });
      TestBed.tick();
      expect(store.roadmapStatus()).toBe('group-required');
      expect(getProgress).not.toHaveBeenCalled();
    });

    it('reads the roadmap and the progress of the group the student picks, with the same XP', () => {
      const getRoadmap = vi
        .spyOn(port, 'getRoadmap')
        .mockImplementation((courseCohortId: string, groupId?: string) =>
          groupId
            ? of({
                courseCohortId,
                name: 'Curso',
                sections: [],
                connections: [],
                groupSelection: { availableGroups: GROUPS, selectedGroupId: groupId },
              })
            : throwError(() => ({ status: 400, availableGroups: GROUPS })),
        );
      const getProgress = vi
        .spyOn(port, 'getProgress')
        .mockImplementation((studentId, courseCohortId) =>
          of({
            studentId,
            courseCohortId,
            xpTotal: 900,
            currentLives: 3,
            currentStreak: 0,
            maxStreak: 0,
            nodes: [],
          }),
        );
      vi.spyOn(port, 'getMyLevel').mockReturnValue(throwError(() => new Error('not under test')));
      TestBed.inject(AuthService).currentUser.set({
        id: 'student-g',
        email: '',
        firstName: '',
        lastName: '',
        role: 'student',
      });

      store.open(OTHER_COURSE);
      store.selectGroup('g-2');
      TestBed.tick();

      // A student read: the screen shows the picker or the error itself, without the global toast.
      expect(getRoadmap).toHaveBeenLastCalledWith(OTHER_COURSE, 'g-2', { quiet: true });
      expect(getProgress).toHaveBeenLastCalledWith('student-g', OTHER_COURSE, 'g-2');
      expect(store.roadmapStatus()).toBe('ready');
      expect(store.selectedGroupId()).toBe('g-2');
      expect(store.progress()?.xpTotal).toBe(900);
    });

    it('keeps the chosen group when the same course opens again, as the unit page does', () => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => ({ status: 400, availableGroups: GROUPS })),
      );
      store.open(OTHER_COURSE);
      store.selectGroup('g-2');

      store.open(OTHER_COURSE);

      expect(store.selectedGroupId()).toBe('g-2');
    });

    it('forgets the group when another course opens', () => {
      vi.spyOn(port, 'getRoadmap').mockReturnValue(
        throwError(() => ({ status: 400, availableGroups: GROUPS })),
      );
      store.open(OTHER_COURSE);
      store.selectGroup('g-2');

      store.open(COURSE_SEED_ID);

      expect(store.selectedGroupId()).toBeNull();
    });

    it('keeps the units of the last group chosen when an earlier answer arrives late', () => {
      const answers = new Map<string, Subject<Roadmap>>([
        ['g-1', new Subject<Roadmap>()],
        ['g-2', new Subject<Roadmap>()],
      ]);
      vi.spyOn(port, 'getRoadmap').mockImplementation((_course: string, groupId?: string) =>
        groupId
          ? answers.get(groupId)!
          : throwError(() => ({ status: 400, availableGroups: GROUPS })),
      );
      const roadmapOf = (groupId: string): Roadmap => ({
        courseCohortId: OTHER_COURSE,
        name: 'Curso',
        sections: [{ id: `unit-of-${groupId}`, name: groupId, activities: [] } as never],
        connections: [],
        groupSelection: { availableGroups: GROUPS, selectedGroupId: groupId },
      });

      store.open(OTHER_COURSE);
      store.selectGroup('g-1');
      store.selectGroup('g-2');
      answers.get('g-2')!.next(roadmapOf('g-2'));
      answers.get('g-1')!.next(roadmapOf('g-1'));

      expect(store.sections().map(s => s.id)).toEqual(['unit-of-g-2']);
      expect(store.selectedGroupId()).toBe('g-2');
    });

    it('does not ask to pick a group from an empty or malformed list of groups', () => {
      expect(groupChoicesOf({ status: 400, availableGroups: [] })).toBeNull();
      expect(groupChoicesOf({ status: 400, availableGroups: [{ id: 3 }, 'x'] })).toBeNull();
      expect(groupChoicesOf({ status: 400, availableGroups: GROUPS })).toEqual(GROUPS);
      expect(groupChoicesOf({ status: 404, availableGroups: GROUPS })).toBeNull();
    });

    it('does not refetch the level, which is the cohort one, when the group changes', () => {
      vi.spyOn(port, 'getRoadmap').mockImplementation((courseCohortId: string, groupId?: string) =>
        of({
          courseCohortId,
          name: 'Curso',
          sections: [],
          connections: [],
          groupSelection: { availableGroups: GROUPS, selectedGroupId: groupId ?? 'g-1' },
        }),
      );
      const getMyLevel = vi
        .spyOn(port, 'getMyLevel')
        .mockReturnValue(throwError(() => new Error('not under test')));
      store.open(OTHER_COURSE);
      TestBed.tick();
      const callsBefore = getMyLevel.mock.calls.length;

      store.selectGroup('g-2');
      TestBed.tick();

      expect(getMyLevel.mock.calls.length).toBe(callsBefore);
    });

    describe('staff filter by commission', () => {
      const roadmapFor = (courseCohortId: string, groupId?: string): Roadmap => ({
        courseCohortId,
        name: 'Curso',
        sections: [{ id: groupId ? `unit-of-${groupId}` : 'every-unit', activities: [] } as never],
        connections: [],
      });

      it('reads the roadmap with only the units of the commission, and the whole one when cleared', () => {
        const getRoadmap = vi
          .spyOn(port, 'getRoadmap')
          .mockImplementation((courseCohortId: string, groupId?: string) =>
            of(roadmapFor(courseCohortId, groupId)),
          );
        store.open(OTHER_COURSE);
        expect(store.sections().map(s => s.id)).toEqual(['every-unit']);

        store.filterByGroup('g-2');

        expect(getRoadmap).toHaveBeenLastCalledWith(OTHER_COURSE, 'g-2', { quiet: true });
        expect(store.sections().map(s => s.id)).toEqual(['unit-of-g-2']);
        expect(store.roadmapStatus()).toBe('ready');

        store.filterByGroup(null);

        expect(getRoadmap).toHaveBeenLastCalledWith(OTHER_COURSE, undefined, { quiet: true });
        expect(store.sections().map(s => s.id)).toEqual(['every-unit']);
      });

      it('does not read again when the commission is the same, nor when an empty one is cleared', () => {
        const getRoadmap = vi
          .spyOn(port, 'getRoadmap')
          .mockImplementation((courseCohortId: string, groupId?: string) =>
            of(roadmapFor(courseCohortId, groupId)),
          );
        store.open(OTHER_COURSE);
        const callsAfterOpen = getRoadmap.mock.calls.length;

        store.filterByGroup(null);
        store.filterByGroup('');
        expect(getRoadmap.mock.calls.length).toBe(callsAfterOpen);

        store.filterByGroup('g-1');
        store.filterByGroup('g-1');
        expect(getRoadmap.mock.calls.length).toBe(callsAfterOpen + 1);
      });

      it('keeps the units on screen while the filtered roadmap loads', () => {
        const filtered = new Subject<Roadmap>();
        vi.spyOn(port, 'getRoadmap').mockImplementation(
          (courseCohortId: string, groupId?: string) =>
            groupId ? filtered : of(roadmapFor(courseCohortId)),
        );
        store.open(OTHER_COURSE);

        store.filterByGroup('g-1');

        expect(store.roadmapStatus()).toBe('ready');
        expect(store.sections().map(s => s.id)).toEqual(['every-unit']);
        filtered.next(roadmapFor(OTHER_COURSE, 'g-1'));
        expect(store.sections().map(s => s.id)).toEqual(['unit-of-g-1']);
      });

      it('remembers the commission without reading while no course is open', () => {
        const getRoadmap = vi.spyOn(port, 'getRoadmap');

        store.filterByGroup('g-1');

        expect(getRoadmap).not.toHaveBeenCalled();
        expect(store.selectedGroupId()).toBe('g-1');
      });
    });
  });

  it('refetches progress when the signed-in student changes', () => {
    const getProgress = vi
      .spyOn(port, 'getProgress')
      .mockImplementation((studentId, courseCohortId) =>
        of({
          studentId,
          courseCohortId,
          xpTotal: 0,
          currentLives: 3,
          currentStreak: 0,
          maxStreak: 0,
          nodes: [],
        }),
      );
    // The in-memory getMyLevel reads progress itself; keep it out of the getProgress calls.
    vi.spyOn(port, 'getMyLevel').mockReturnValue(throwError(() => new Error('not under test')));
    const auth = TestBed.inject(AuthService);
    const user = { email: '', firstName: '', lastName: '', role: 'student' };

    auth.currentUser.set({ ...user, id: 'student-a' });
    store.open(OTHER_COURSE);
    TestBed.tick();
    auth.currentUser.set({ ...user, id: 'student-b' });
    TestBed.tick();

    expect(getProgress).toHaveBeenLastCalledWith('student-b', OTHER_COURSE, undefined);
    expect(store.progress()?.studentId).toBe('student-b');
  });

  it('uses the logged-in student id for different students on progress and reading (T-14.1)', () => {
    const dummyProgress = {
      studentId: 'student-a',
      courseCohortId: COURSE_SEED_ID,
      xpTotal: 100,
      currentLives: 3,
      currentStreak: 0,
      maxStreak: 0,
      nodes: [],
    };
    const registerSpy = vi.spyOn(port, 'registerProgress').mockReturnValue(of(dummyProgress));
    const readSpy = vi.spyOn(port, 'markContentRead').mockReturnValue(of(dummyProgress));
    const auth = TestBed.inject(AuthService);
    const user = { email: '', firstName: '', lastName: '', role: 'student' };

    store.open(COURSE_SEED_ID);
    auth.currentUser.set({ ...user, id: 'student-a' });
    store.addProgress(50);
    expect(registerSpy).toHaveBeenLastCalledWith(
      'student-a',
      expect.any(String),
      50,
      undefined,
      undefined,
    );

    store.markContentRead('node-1');
    expect(readSpy).toHaveBeenLastCalledWith('student-a', expect.any(String), 'node-1');

    auth.currentUser.set({ ...user, id: 'student-b' });
    store.addProgress(75);
    expect(registerSpy).toHaveBeenLastCalledWith(
      'student-b',
      expect.any(String),
      75,
      undefined,
      undefined,
    );

    store.markContentRead('node-2');
    expect(readSpy).toHaveBeenLastCalledWith('student-b', expect.any(String), 'node-2');
  });

  it('refuses mutations without a session and announces error via SaveFeedbackService (T-14.1)', () => {
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const registerSpy = vi.spyOn(port, 'registerProgress');
    const readSpy = vi.spyOn(port, 'markContentRead');
    const feedback = TestBed.inject(SaveFeedbackService);
    const feedbackErrorSpy = vi.spyOn(feedback, 'error');
    const auth = TestBed.inject(AuthService);

    auth.currentUser.set(null);

    let errorCallbackCalled = false;
    store.addProgress(
      50,
      undefined,
      undefined,
      () => undefined,
      () => {
        errorCallbackCalled = true;
      },
    );

    expect(registerSpy).not.toHaveBeenCalled();
    expect(errorCallbackCalled).toBe(true);
    expect(feedbackErrorSpy).toHaveBeenCalledWith(expect.stringContaining('Iniciá sesión'));

    feedbackErrorSpy.mockClear();
    store.markContentRead('node-1');

    expect(readSpy).not.toHaveBeenCalled();
    expect(feedbackErrorSpy).toHaveBeenCalledWith(expect.stringContaining('Iniciá sesión'));
    expect(navigate).toHaveBeenCalledTimes(2);
    expect(navigate).toHaveBeenLastCalledWith(['/login'], {
      queryParams: { returnUrl: router.url },
    });
  });

  it('refreshProgress() re-reads the student progress without reopening the course', () => {
    TestBed.inject(AuthService).currentUser.set({
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
      id: 'stu',
    });
    // The in-memory getMyLevel reads progress itself; keep it out of the getProgress calls.
    vi.spyOn(port, 'getMyLevel').mockReturnValue(throwError(() => new Error('not under test')));
    const getProgress = vi.spyOn(port, 'getProgress').mockReturnValue(
      of({
        studentId: 'stu',
        courseCohortId: OTHER_COURSE,
        xpTotal: 0,
        currentLives: 3,
        currentStreak: 0,
        maxStreak: 0,
        nodes: [],
      }),
    );
    // Progress is read for the signed-in student, so the store needs a session to fetch it.
    TestBed.inject(AuthService).currentUser.set({
      id: 'stu',
      email: '',
      firstName: '',
      lastName: '',
      role: 'student',
    });
    store.open(OTHER_COURSE);
    TestBed.tick();
    const afterOpen = getProgress.mock.calls.length;

    store.refreshProgress();
    TestBed.tick();

    expect(getProgress.mock.calls.length).toBe(afterOpen + 1);
  });

  it('a roadmap_updated broadcast reloads the graph and refreshes progress', () => {
    const reload = vi.spyOn(store, 'reload');
    const refresh = vi.spyOn(store, 'refreshProgress');

    TestBed.inject(SyncChannelService).broadcast({ type: 'roadmap_updated' });

    expect(reload).toHaveBeenCalled();
    expect(refresh).toHaveBeenCalled();
  });

  describe('materials of Courses (T-04.3)', () => {
    it('offers the files of a unit once loaded, and their titles', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;

      expect(store.materialChoicesOf(sectionId).status).toBe('loading');
      store.loadMaterials();

      const choices = store.materialChoicesOf(sectionId);
      expect(choices.status).toBe('ready');
      expect(choices.materials).toHaveLength(2);
      expect(store.materialTitle(sectionId, choices.materials[0].contentId)).toBe(
        choices.materials[0].title,
      );
      expect(store.materialTitle(sectionId, 'unknown')).toBeUndefined();
    });

    it('reports a unit that has no Courses section as unmatched', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;
      vi.spyOn(port, 'listSectionMaterials').mockReturnValue(
        of({ [sectionId]: { matched: false, materials: [] } }),
      );

      store.loadMaterials();

      expect(store.materialChoicesOf(sectionId).status).toBe('unmatched');
    });

    it('reports a Courses failure as an error and recovers on retry', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;
      const list = vi
        .spyOn(port, 'listSectionMaterials')
        .mockReturnValueOnce(throwError(() => new Error('Courses down')));

      store.loadMaterials();
      expect(store.materialChoicesOf(sectionId).status).toBe('error');

      list.mockRestore();
      store.loadMaterials();
      expect(store.materialChoicesOf(sectionId).status).toBe('ready');
    });

    it('logs structured material diagnostics without rendering server text', () => {
      store.open(COURSE_SEED_ID);
      const log = vi.spyOn(TestBed.inject(LoggerService), 'error');
      vi.spyOn(port, 'listSectionMaterials').mockReturnValue(
        throwError(() => ({
          status: 503,
          code: 'SERVICE_UNAVAILABLE',
          traceId: 'trace-material',
          detail: 'SQL secret',
        })),
      );
      store.loadMaterials();
      expect(log).toHaveBeenCalledWith('Roadmap materials load failed', {
        status: 503,
        code: 'SERVICE_UNAVAILABLE',
        traceId: 'trace-material',
      });
    });

    it('forgets the materials of the previous course when another one is opened', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;
      store.loadMaterials();

      store.open(OTHER_COURSE);

      expect(store.materialChoicesOf(sectionId).status).toBe('loading');
    });
  });

  describe('node saved but material not linked (T-04.3)', () => {
    const linkFailure = (): Error =>
      Object.assign(new Error('material rejected'), { code: CONTENT_LINK_FAILED });
    const reading = { name: 'Lectura', type: 'theory', isMandatory: true, allowedRetries: 0 };

    it('reports the created id to the optional callback', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const created = vi.fn();
      store.addActivity(section.id, reading as NewActivity, () => undefined, {
        onCreated: created,
      });
      expect(created).toHaveBeenCalledOnce();
      expect(typeof created.mock.calls[0][0]).toBe('string');
    });

    it('reports a failed creation to the optional callback', () => {
      store.open(COURSE_SEED_ID);
      const error = new Error('failed');
      vi.spyOn(port, 'addActivity').mockReturnValue(throwError(() => error));
      const failed = vi.fn();
      store.addActivity(store.sections()[0].id, reading as NewActivity, () => undefined, {
        onError: failed,
      });
      expect(failed).toHaveBeenCalledWith(error);
    });

    it('preserves the confirmed save and explains why the material was rejected', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const failure = Object.assign(new Error('SQL secret'), {
        status: 409,
        code: CONTENT_LINK_FAILED,
        backendCode: 'ROADMAP_NODE_CONTENT_NOT_PUBLISHED',
      });
      vi.spyOn(port, 'addActivity').mockReturnValue(throwError(() => failure));
      const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const closed = vi.fn();
      store.addActivity(section.id, reading as NewActivity, closed);
      expect(error).toHaveBeenCalledWith(expect.stringContaining('El nodo ya se creó'));
      expect(error).toHaveBeenCalledWith(
        expect.stringContaining('ya no está disponible o publicado'),
      );
      expect(error).not.toHaveBeenCalledWith(expect.stringContaining('SQL'));
      expect(closed).toHaveBeenCalledOnce();
    });

    it('shows the node that was created and closes the form, so saving again cannot duplicate it', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;
      const before = store.sectionById(sectionId)?.activities.length ?? 0;
      const create = port.addActivity.bind(port);
      vi.spyOn(port, 'addActivity').mockImplementation((course, section, dto) =>
        create(course, section, dto).pipe(switchMap(() => throwError(linkFailure))),
      );
      const closed = vi.fn();

      store.addActivity(sectionId, { ...reading, contentId: 'mat-1' } as NewActivity, closed);

      const activities = store.sectionById(sectionId)?.activities ?? [];
      expect(activities.length).toBe(before + 1);
      expect(activities.at(-1)?.name).toBe('Lectura');
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('shows the edit that was saved and keeps the form open to pick the material again', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const node = section.activities.find(isEditableActivity);
      if (!node) throw new Error('the seed has no editable node');
      const update = port.updateActivity.bind(port);
      vi.spyOn(port, 'updateActivity').mockImplementation((course, sectionId, nodeId, dto) =>
        update(course, sectionId, nodeId, dto).pipe(switchMap(() => throwError(linkFailure))),
      );
      const closed = vi.fn();

      store.editActivity(section.id, node.id, { ...node, name: 'Renombrado' }, closed);

      expect(store.sectionById(section.id)?.activities[0].name).toBe('Renombrado');
      expect(closed).not.toHaveBeenCalled();
    });

    it('keeps the form open and the list as it was when the node itself is not created', () => {
      store.open(COURSE_SEED_ID);
      const sectionId = store.sections()[0].id;
      const before = store.sectionById(sectionId)?.activities.length ?? 0;
      vi.spyOn(port, 'addActivity').mockReturnValue(throwError(() => new Error('rejected')));
      const read = vi.spyOn(port, 'getRoadmap');
      const closed = vi.fn();

      store.addActivity(sectionId, reading as NewActivity, closed);

      expect(store.sectionById(sectionId)?.activities.length).toBe(before);
      expect(read).not.toHaveBeenCalled();
      expect(closed).not.toHaveBeenCalled();
    });
  });

  describe('a node turned into recovery', () => {
    it('clears its own prerequisites and removes it from the rules of other nodes', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const [, second, third] = section.activities.filter(isEditableActivity);
      // The seed chains its nodes: second requires the first, third requires second.
      expect(store.connections().filter(c => c.nodeDestinationId === second.id)).toHaveLength(1);
      expect(store.connections().filter(c => c.nodeDestinationId === third.id)).toHaveLength(1);

      const onOk = vi.fn();
      const order: string[] = [];
      const rules = port.updateRuleTree.bind(port);
      vi.spyOn(port, 'updateRuleTree').mockImplementation((...args) => {
        order.push('rules');
        return rules(...args);
      });
      const update = port.updateActivity.bind(port);
      vi.spyOn(port, 'updateActivity').mockImplementation((...args) => {
        order.push('node');
        return update(...args);
      });
      store.editActivity(section.id, second.id, { ...second, livesPolicy: 'RECOVERY' }, onOk);

      const saved = store.sectionById(section.id)?.activities.find(a => a.id === second.id);
      expect(saved?.livesPolicy).toBe('RECOVERY');
      expect(store.connections().some(c => c.nodeDestinationId === second.id)).toBe(false);
      expect(store.connections().some(c => c.nodeDestinationId === third.id)).toBe(false);
      // The backend refuses the profile change while the node is still a prerequisite: the rules
      // are cleared first, and then the node is updated.
      expect(order.filter(step => step === 'rules').length).toBeGreaterThan(0);
      expect(order.at(-1)).toBe('node');
      expect(onOk).toHaveBeenCalledOnce();
    });

    it('writes no rules when the node has none and nothing requires it', () => {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      let addedId = '';
      store.addActivity(
        section.id,
        {
          name: 'Nodo suelto',
          type: 'theoretical-challenge',
          isMandatory: true,
          challengeId: 'challenge-1',
        },
        () => undefined,
        { onCreated: id => (addedId = id) },
      );
      const added = store.sectionById(section.id)?.activities.find(node => node.id === addedId);
      if (!added) throw new Error('the node was not created');
      const rules = vi.spyOn(port, 'updateRuleTree');

      store.editActivity(section.id, addedId, {
        name: added.name,
        type: 'theoretical-challenge',
        isMandatory: added.isMandatory,
        challengeId: 'challenge-1',
        livesPolicy: 'RECOVERY',
      });

      expect(rules).not.toHaveBeenCalled();
      expect(
        store.sectionById(section.id)?.activities.find(node => node.id === addedId)?.livesPolicy,
      ).toBe('RECOVERY');
    });
  });

  describe('moveActivityTo() preserves prerequisite rules', () => {
    function openUnit(): { section: Section; first: Activity; second: Activity; third: Activity } {
      store.open(COURSE_SEED_ID);
      const section = store.sections()[0];
      const [first, second, third] = section.activities;
      store.saveRules(second.id, { mode: 'AND', prerequisiteIds: [first.id] });
      store.saveRules(third.id, { mode: 'AND', prerequisiteIds: [first.id, second.id] });
      return { section, first, second, third };
    }

    it('preserves prerequisites without reloading stale order', () => {
      const { section, first, third } = openUnit();
      const flat = vi.spyOn(port, 'updateRules');
      const reload = vi.spyOn(store, 'reload');
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');

      store.moveActivityTo(section.id, first.id, third.id, false);

      expect(flat).not.toHaveBeenCalled();
      expect(reload).not.toHaveBeenCalled();
      expect(ok).toHaveBeenCalledOnce();
      expect(store.connections().some(c => c.nodeOriginId === first.id)).toBe(true);
    });

    it('swaps two siblings by order only, never their rules (R05)', () => {
      const { section, first, second } = openUnit();
      const flat = vi.spyOn(port, 'updateRules');
      const tree = vi.spyOn(port, 'updateRuleTree');
      const before = store.connections().map(c => [c.nodeOriginId, c.nodeDestinationId]);
      const ok = vi.fn();

      store.swapSiblingOrder(section.id, first.id, second.id, ok);

      expect(ok).toHaveBeenCalledOnce();
      expect(flat).not.toHaveBeenCalled();
      expect(tree).not.toHaveBeenCalled();
      expect(store.connections().map(c => [c.nodeOriginId, c.nodeDestinationId])).toEqual(before);
      const order = store.sectionById(section.id)?.activities.map(activity => activity.id) ?? [];
      expect(order.indexOf(second.id)).toBeLessThan(order.indexOf(first.id));
    });

    it('shows the new activity order immediately while the server request is pending', () => {
      const { section, first, second, third } = openUnit();
      const request = new Subject<void>();
      vi.spyOn(port, 'reorderActivity').mockReturnValue(request);

      store.moveActivityTo(section.id, first.id, third.id, false);

      expect(store.sectionById(section.id)?.activities.map(activity => activity.id)).toEqual([
        second.id,
        third.id,
        first.id,
        ...section.activities.slice(3).map(activity => activity.id),
      ]);
      request.complete();
    });

    it('moves a node down by exactly one position before the server responds', () => {
      const { section, first, second, third } = openUnit();
      const request = new Subject<void>();
      vi.spyOn(port, 'reorderActivity').mockReturnValue(request);

      store.moveActivity(section.id, first.id, 'down');

      expect(store.sectionById(section.id)?.activities.map(activity => activity.id)).toEqual([
        second.id,
        first.id,
        third.id,
        ...section.activities.slice(3).map(activity => activity.id),
      ]);
      request.complete();
    });

    it('restores the original activity order when the reorder request fails', () => {
      const { section, first, second, third } = openUnit();
      const request = new Subject<void>();
      vi.spyOn(port, 'reorderActivity').mockReturnValue(request);

      store.moveActivityTo(section.id, first.id, third.id, false);
      expect(store.sectionById(section.id)?.activities.map(activity => activity.id)).toEqual([
        second.id,
        third.id,
        first.id,
        ...section.activities.slice(3).map(activity => activity.id),
      ]);

      request.error(new Error('down'));

      expect(store.sectionById(section.id)?.activities.map(activity => activity.id)).toEqual([
        first.id,
        second.id,
        third.id,
        ...section.activities.slice(3).map(activity => activity.id),
      ]);
    });

    it('serializes consecutive moves without changing rules', () => {
      const { section, first, second, third } = openUnit();
      const firstRequest = new Subject<void>();
      const secondRequest = new Subject<void>();
      const reorder = vi
        .spyOn(port, 'reorderActivity')
        .mockReturnValueOnce(firstRequest)
        .mockReturnValueOnce(secondRequest);
      const saveRules = vi.spyOn(port, 'updateRules');
      const reload = vi.spyOn(store, 'reload');

      store.moveActivityTo(section.id, first.id, third.id, false);
      store.moveActivityTo(section.id, third.id, second.id, true);

      expect(reorder).toHaveBeenCalledTimes(1);
      expect(
        store
          .sectionById(section.id)
          ?.activities.slice(0, 3)
          .map(node => node.id),
      ).toEqual([third.id, second.id, first.id]);
      firstRequest.next();
      firstRequest.complete();
      expect(reorder).toHaveBeenCalledTimes(2);
      secondRequest.next();
      secondRequest.complete();

      expect(saveRules).not.toHaveBeenCalled();
      expect(store.connections().some(connection => connection.nodeOriginId === first.id)).toBe(
        true,
      );
      expect(reload).not.toHaveBeenCalled();
    });

    it('preserves a nested rule when its prerequisite moves after the owner', () => {
      const { section, first, second, third } = openUnit();
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: second.id },
          { op: 'OR', operands: [{ elementId: first.id }, { elementId: second.id }] },
        ],
      };
      store.saveRules(third.id, { mode: 'AND', prerequisiteIds: [second.id, first.id], rule });
      const tree = vi.spyOn(port, 'updateRuleTree');

      store.moveActivityTo(section.id, first.id, third.id, false);

      expect(tree).not.toHaveBeenCalled();
      expect(
        store.sectionById(section.id)?.activities.find(node => node.id === third.id)?.rule,
      ).toEqual(rule);
    });

    it('touches no rule when the move breaks nothing', () => {
      const { section, first, second } = openUnit();
      const flat = vi.spyOn(port, 'updateRules');
      const tree = vi.spyOn(port, 'updateRuleTree');

      store.moveActivityTo(section.id, first.id, second.id, true);

      expect(flat).not.toHaveBeenCalled();
      expect(tree).not.toHaveBeenCalled();
    });

    it('keeps every nested leaf when moving the owner before its prerequisites', () => {
      const { section, first, second, third } = openUnit();
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: first.id },
          { op: 'OR', operands: [{ elementId: first.id }, { elementId: second.id }] },
        ],
      };
      store.saveRules(third.id, { mode: 'AND', prerequisiteIds: [first.id, second.id], rule });
      const flat = vi.spyOn(port, 'updateRules');
      const tree = vi.spyOn(port, 'updateRuleTree');

      store.moveActivityTo(section.id, third.id, first.id, true);

      expect(flat).not.toHaveBeenCalled();
      expect(tree).not.toHaveBeenCalled();
    });

    it('does not flatten a grouped rule after an order change', () => {
      const { section, first, second, third } = openUnit();
      const fourth = section.activities[3];
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: first.id },
          { op: 'OR', operands: [{ elementId: second.id }, { elementId: third.id }] },
        ],
      };
      store.saveRules(fourth.id, {
        mode: 'AND',
        prerequisiteIds: [first.id, second.id, third.id],
        rule,
      });
      const flat = vi.spyOn(port, 'updateRules');
      const tree = vi.spyOn(port, 'updateRuleTree');

      store.moveActivityTo(section.id, fourth.id, second.id, true);

      expect(flat).not.toHaveBeenCalled();
      expect(tree).not.toHaveBeenCalled();
    });

    it('confirms the order without claiming dependencies were removed', () => {
      const { section, second, third } = openUnit();
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');

      store.moveActivityTo(section.id, third.id, second.id, true);

      expect(ok).toHaveBeenCalledWith(TestBed.inject(I18nPort).t('roadmapStore.orderSaved'));
    });

    it('does not call rule writes even if that endpoint is unavailable', () => {
      const { section, first, third } = openUnit();
      vi.spyOn(port, 'updateRules').mockReturnValue(throwError(() => new Error('down')));
      const reload = vi.spyOn(store, 'reload');
      const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onOk = vi.fn();

      store.moveActivityTo(section.id, first.id, third.id, false, onOk);

      expect(reload).not.toHaveBeenCalled();
      expect(error).not.toHaveBeenCalled();
      expect(onOk).toHaveBeenCalledOnce();
    });
  });

  describe('typed relations (HU-65)', () => {
    function openTwoNodes(): { origin: string; target: string } {
      store.open(COURSE_SEED_ID);
      const nodes = store.sections().flatMap(section => section.activities);
      return { origin: nodes[0].id, target: nodes[1].id };
    }

    it('saves the chosen type through the port, reloads and confirms it', () => {
      const { origin, target } = openTwoNodes();
      const addRelation = vi.spyOn(port, 'addRelation');
      const reload = vi.spyOn(store, 'reload');
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');
      const onOk = vi.fn();

      store.addRelation(origin, target, 'RECOMMENDS', onOk);

      expect(addRelation).toHaveBeenCalledWith(COURSE_SEED_ID, {
        sourceId: origin,
        targetId: target,
        relationType: 'RECOMMENDS',
      });
      expect(reload).toHaveBeenCalledTimes(1);
      expect(ok).toHaveBeenCalledWith(expect.any(String));
      expect(onOk).toHaveBeenCalledOnce();
      expect(store.roadmap()?.relations?.[0]?.relationType).toBe('RECOMMENDS');
    });

    it('keeps the map usable and warns when the type is refused', () => {
      const { origin, target } = openTwoNodes();
      vi.spyOn(port, 'addRelation').mockReturnValue(throwError(() => new Error('duplicate')));
      const reload = vi.spyOn(store, 'reload');
      const error = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();

      store.addRelation(origin, target, 'PART_OF', undefined, onError);

      expect(reload).not.toHaveBeenCalled();
      expect(error).toHaveBeenCalledWith(expect.any(String));
      expect(onError).toHaveBeenCalledOnce();
    });

    it('removes a relation by its id and confirms it', () => {
      const { origin, target } = openTwoNodes();
      store.addRelation(origin, target, 'RELATED_TO');
      const relationId = store.roadmap()?.relations?.[0]?.id ?? '';
      const removeRelation = vi.spyOn(port, 'removeRelation');
      const ok = vi.spyOn(TestBed.inject(SaveFeedbackService), 'ok');

      store.removeRelation(relationId);

      expect(removeRelation).toHaveBeenCalledWith(COURSE_SEED_ID, relationId);
      expect(ok).toHaveBeenCalledWith(expect.any(String));
      expect(store.roadmap()?.relations).toEqual([]);
    });
  });

  describe('removeSection() and the recovery node', () => {
    it('refuses to delete the unit that keeps the last recovery node', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const unit = current.sections[0];
      const recovery: Activity = {
        ...unit.activities[0],
        livesPolicy: 'RECOVERY',
        challengeId: 'challenge-recovery',
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({ ...current, sections: [{ ...unit, activities: [recovery] }] }),
      );
      store.syncSections();
      const remove = vi.spyOn(port, 'removeSection');
      const failure = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
      const onError = vi.fn();

      store.removeSection(unit.id, vi.fn(), onError);

      expect(remove).not.toHaveBeenCalled();
      expect(onError).toHaveBeenCalled();
      expect(failure.mock.calls[0][0]).toContain('recuperación');
    });
  });

  describe('removeActivity() and the recovery node', () => {
    function openWithOnlyRecovery(challengeId: string | undefined): {
      unitId: string;
      nodeId: string;
    } {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const unit = current.sections[0];
      const recovery: Activity = {
        ...unit.activities[0],
        livesPolicy: 'RECOVERY',
        challengeId,
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({ ...current, sections: [{ ...unit, activities: [recovery] }] }),
      );
      store.syncSections();
      return { unitId: unit.id, nodeId: recovery.id };
    }

    it('lets the teacher remove the last recovery node', () => {
      const { unitId, nodeId } = openWithOnlyRecovery('challenge-recovery');
      const remove = vi.spyOn(port, 'removeActivity').mockReturnValue(of(undefined));
      const failure = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');

      expect(store.isLastRecoveryNode(nodeId)).toBe(true);

      store.removeActivity(unitId, nodeId);

      expect(remove).toHaveBeenCalled();
      expect(failure).not.toHaveBeenCalled();
    });

    it('keeps the only usable recovery node as the way back while an empty one remains', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const unit = current.sections[0];
      const usable: Activity = {
        ...unit.activities[0],
        id: 'usable',
        livesPolicy: 'RECOVERY',
        challengeId: 'challenge-recovery',
      };
      const empty: Activity = {
        ...unit.activities[0],
        id: 'empty',
        livesPolicy: 'RECOVERY',
        challengeId: undefined,
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({ ...current, sections: [{ ...unit, activities: [usable, empty] }] }),
      );
      store.syncSections();

      expect(store.isLastRecoveryNode('usable')).toBe(false);
      expect(store.isLastRecoveryWayBack('usable')).toBe(true);
      expect(store.isLastRecoveryWayBack('empty')).toBe(false);
    });

    it('counts an empty recovery node as a recovery node, as the backend does', () => {
      const { nodeId } = openWithOnlyRecovery(undefined);

      expect(store.isLastRecoveryNode(nodeId)).toBe(true);
    });
  });

  describe('sectionsMissingRecovery (one per unit)', () => {
    it('asks for a recovery node in every top-level unit, not once per roadmap', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      expect(store.sectionsMissingRecovery().map(section => section.id)).toEqual(
        store.sections().map(section => section.id),
      );

      const recovery = {
        ...current.sections[0].activities[0],
        livesPolicy: 'RECOVERY' as const,
        challengeId: 'challenge-recovery',
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: current.sections.map((section, index) =>
            index === 0 ? { ...section, activities: [recovery] } : section,
          ),
        }),
      );
      store.syncSections();

      // The first unit is covered; the rest still owe theirs.
      expect(store.sectionsMissingRecovery().map(section => section.id)).not.toContain(
        current.sections[0].id,
      );
      expect(store.sectionsMissingRecovery().length).toBe(store.sections().length - 1);
      expect(store.needsRecoveryNode()).toBe(true);
    });

    it('stays quiet until the roadmap has a challenge that can spend a life', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const theory = {
        ...current.sections[0].activities[0],
        type: 'theory' as const,
        challengeId: undefined,
        livesPolicy: undefined,
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: current.sections.map(section => ({ ...section, activities: [theory] })),
        }),
      );
      store.syncSections();

      expect(store.hasLifeSpendingChallenge()).toBe(false);
      expect(store.needsRecoveryNode()).toBe(false);
      expect(store.sectionsMissingRecovery().length).toBe(store.sections().length);
    });

    it('counts a life-spending challenge in a subsection', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const theory = {
        ...current.sections[0].activities[0],
        type: 'theory' as const,
        challengeId: undefined,
        livesPolicy: undefined,
      };
      const challenge = {
        ...theory,
        type: 'practical-challenge' as const,
        challengeId: 'challenge-standard',
        livesPolicy: 'STANDARD' as const,
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: current.sections.map((section, index) =>
            index === 0
              ? {
                  ...section,
                  activities: [theory],
                  subsections: [{ ...section, id: 'zone-life', activities: [challenge] }],
                }
              : { ...section, activities: [theory] },
          ),
        }),
      );
      store.syncSections();

      expect(store.hasLifeSpendingChallenge()).toBe(true);
      expect(store.needsRecoveryNode()).toBe(true);
    });

    it('does not count an exam, a recovery or a no-life profile as spending a life', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const base = {
        ...current.sections[0].activities[0],
        challengeId: 'challenge-any',
      };
      const nodes = [
        { ...base, type: 'boss' as const, livesPolicy: undefined },
        { ...base, type: 'practical-challenge' as const, livesPolicy: 'RECOVERY' as const },
        { ...base, type: 'theoretical-challenge' as const, livesPolicy: 'LLM' as const },
      ];
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: current.sections.map(section => ({ ...section, activities: nodes })),
        }),
      );
      store.syncSections();

      expect(store.hasLifeSpendingChallenge()).toBe(false);
      expect(store.needsRecoveryNode()).toBe(false);
    });

    it('does not count a recovery node that lives in a subsection of the unit', () => {
      store.open(COURSE_SEED_ID);
      const current = store.roadmap();
      if (!current) throw new Error('The seed course has no roadmap');
      const recovery = {
        ...current.sections[0].activities[0],
        livesPolicy: 'RECOVERY' as const,
        challengeId: 'challenge-recovery',
      };
      vi.spyOn(port, 'syncSections').mockReturnValue(
        of({
          ...current,
          sections: current.sections.map((section, index) =>
            index === 0
              ? {
                  ...section,
                  subsections: [{ ...section, id: 'zone-1', activities: [recovery] }],
                }
              : section,
          ),
        }),
      );
      store.syncSections();

      expect(store.sectionsMissingRecovery().map(section => section.id)).toContain(
        current.sections[0].id,
      );
    });
  });
});
