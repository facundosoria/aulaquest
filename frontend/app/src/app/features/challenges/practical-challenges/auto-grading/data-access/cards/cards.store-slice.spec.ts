import '@angular/compiler';
import { Injector, signal } from '@angular/core';

import { signalStore } from '@ngrx/signals';

import { vi } from 'vitest';

import { HttpGenericService } from '../../../../../../core/http';

import { GradingProfile, GradingProfilesWire } from '../auto-grading.models';
import { AutoGradingStore } from '../auto-grading.store';

import { MAX_TESTS } from '../totals/grading-totals';

import { TEST_CARD_UID_FACTORY, withTestCards } from './cards.store-slice';
import { TestCardDraft } from './test-card.model';

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

const PROFILE: GradingProfile = {
  id: 'java21-junit',
  displayName: 'Java 21 + JUnit 5',
  desktopToolchainImage: null,
  cardTypes: [
    { id: 'methods', label: 'Métodos específicos', selectors: [] },
    { id: 'class', label: 'Clase completa', selectors: [] },
  ],
  limits: {
    defaultTimeoutSec: 60,
    maxTimeoutSec: 60,
    timeoutOptionsSec: [60],
    defaultMemoryMb: 512,
    maxMemoryMb: 512,
    memoryOptionsMb: [512],
  },
};

const selectedProfile = signal<GradingProfile | null>(PROFILE);

const LOADED_DRAFT: TestCardDraft = {
  typeId: 'methods',
  name: 'Casos base',
  id: 'base-tests',
  idEdited: true,
  points: 30,
  scoring: 'proportional',
  visibility: 'tests',
  className: 'a.B',
  methods: ['testOne'],
  collapsed: false,
};

const CardsHostStore = signalStore(withTestCards(selectedProfile.asReadonly()));

describe('withTestCards (without TestBed)', () => {
  let store: InstanceType<typeof CardsHostStore>;

  beforeEach(() => {
    selectedProfile.set(PROFILE);
    let next = 0;
    const injector = Injector.create({
      providers: [
        CardsHostStore,
        { provide: TEST_CARD_UID_FACTORY, useValue: (): string => `uid-${++next}` },
      ],
    });
    store = injector.get(CardsHostStore);
  });

  it('starts without cards and allows adding', () => {
    expect(store.cards()).toEqual([]);
    expect(store.canAddCard()).toBe(true);
    expect(store.cardErrors()).toEqual({});
  });

  it('addCardAppendsWithDefaults', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('methods', 'Prueba 2');

    expect(store.cards()).toEqual([
      {
        uid: 'uid-1',
        typeId: 'class',
        name: 'Prueba 1',
        id: 'prueba-1',
        idEdited: false,
        points: null,
        scoring: 'proportional',
        visibility: 'tests',
        className: '',
        methods: [],
        collapsed: false,
      },
      {
        uid: 'uid-2',
        typeId: 'methods',
        name: 'Prueba 2',
        id: 'prueba-2',
        idEdited: false,
        points: null,
        scoring: 'proportional',
        visibility: 'tests',
        className: '',
        methods: [],
        collapsed: false,
      },
    ]);
  });

  it('addCard gives a unique id when the name slug is taken', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'PRUEBA 1');

    expect(store.cards().map(card => card.id)).toEqual(['prueba-1', 'prueba-1-2']);
  });

  it('uses a random uid by default', () => {
    const injector = Injector.create({ providers: [CardsHostStore] });
    const defaultStore = injector.get(CardsHostStore);

    defaultStore.addCard('class', 'Prueba 1');
    defaultStore.addCard('class', 'Prueba 2');

    const [first, second] = defaultStore.cards().map(card => card.uid);
    expect(first).toMatch(/\S+/);
    expect(second).not.toBe(first);
  });

  it('addCardIsRefusedAt100', () => {
    for (let index = 1; index <= MAX_TESTS; index++) {
      store.addCard('class', `Prueba ${index}`);
    }

    expect(MAX_TESTS).toBe(100);
    expect(store.cards().length).toBe(100);
    expect(store.canAddCard()).toBe(false);

    store.addCard('class', 'Prueba 101');
    store.duplicateCard('uid-1', ' (copia)');

    expect(store.cards().length).toBe(100);
    expect(store.cards().some(card => card.name === 'Prueba 101')).toBe(false);
    expect(store.cards().some(card => card.name === 'Prueba 1 (copia)')).toBe(false);
  });

  it('duplicateInsertsRightAfterWithUniqueId', () => {
    store.addCard('methods', 'Prueba 1');
    store.addCard('class', 'Prueba 2');
    store.updateCard('uid-1', {
      id: 'custom',
      points: 25,
      scoring: 'all_or_nothing',
      visibility: 'score',
      className: 'ar.edu.utn.FooTest',
      methods: ['a', 'b'],
    });
    store.toggleCollapsed('uid-1');

    store.duplicateCard('uid-1', ' (copia)');

    expect(store.cards().map(card => card.uid)).toEqual(['uid-1', 'uid-3', 'uid-2']);
    expect(store.cards()[1]).toEqual({
      uid: 'uid-3',
      typeId: 'methods',
      name: 'Prueba 1 (copia)',
      id: 'prueba-1-copia',
      idEdited: false,
      points: 25,
      scoring: 'all_or_nothing',
      visibility: 'score',
      className: 'ar.edu.utn.FooTest',
      methods: ['a', 'b'],
      collapsed: true,
    });

    store.duplicateCard('uid-1', ' (copia)');

    expect(store.cards().map(card => card.id)).toEqual([
      'custom',
      'prueba-1-copia-2',
      'prueba-1-copia',
      'prueba-2',
    ]);
  });

  it('setVisibility changes only the visibility of that card, keeping the order', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'Prueba 2');
    const before = store.cards();

    store.setVisibility('uid-2', 'status');

    expect(store.cards().map(card => card.uid)).toEqual(['uid-1', 'uid-2']);
    expect(store.cards()[0]).toBe(before[0]);
    expect(store.cards()[1]).toEqual({ ...before[1], visibility: 'status' });
    expect(before[1].visibility).toBe('tests');

    store.setVisibility('uid-2', 'score');
    expect(store.cards()[1].visibility).toBe('score');
  });

  it('setVisibility of an unknown uid is a no-op', () => {
    store.addCard('class', 'Prueba 1');
    const before = store.cards();

    store.setVisibility('missing', 'score');

    expect(store.cards()).toEqual(before);
  });

  it('duplicateCopiesTheVisibility', () => {
    store.addCard('class', 'Prueba 1');
    store.setVisibility('uid-1', 'status');

    store.duplicateCard('uid-1', ' (copia)');

    expect(store.cards().map(card => card.visibility)).toEqual(['status', 'status']);
  });

  it('duplicateCard of an unknown uid is a no-op', () => {
    store.addCard('class', 'Prueba 1');
    const before = store.cards();

    store.duplicateCard('missing', ' (copia)');

    expect(store.cards()).toBe(before);
  });

  it('removeCard', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'Prueba 2');
    store.addCard('class', 'Prueba 3');

    store.removeCard('uid-2');

    expect(store.cards().map(card => card.uid)).toEqual(['uid-1', 'uid-3']);
    expect(store.canAddCard()).toBe(true);
  });

  it('doesNotExposeMoveCard', () => {
    expect((store as unknown as Record<string, unknown>)['moveCard']).toBeUndefined();
  });

  it('starts with empty retiredIds', () => {
    expect(store.retiredIds()).toEqual([]);
  });

  it('removes a saved card and adds its id to retiredIds', () => {
    store.loadCards([LOADED_DRAFT]);
    expect(store.retiredIds()).toEqual([]);

    store.removeCard('uid-1');

    expect(store.cards()).toEqual([]);
    expect(store.retiredIds()).toEqual(['base-tests']);
  });

  it('removes an unsaved card without adding its id to retiredIds', () => {
    store.addCard('class', 'Prueba nueva');
    const [added] = store.cards();
    expect(added.id).toBe('prueba-nueva');

    store.removeCard(added.uid);

    expect(store.cards()).toEqual([]);
    expect(store.retiredIds()).toEqual([]);
  });

  it('retiresTheOldIdWhenASavedCardIsRenamed', () => {
    store.loadCards([LOADED_DRAFT]);

    store.updateCard('uid-1', { id: 'renamed-tests' });

    expect(store.cards()[0].id).toBe('renamed-tests');
    expect(store.retiredIds()).toEqual(['base-tests']);
  });

  it('freesTheSavedIdAgainWhenTheCardGoesBackToIt', () => {
    store.loadCards([LOADED_DRAFT]);
    store.updateCard('uid-1', { id: 'renamed-tests' });

    store.updateCard('uid-1', { id: 'Base-Tests' });

    expect(store.retiredIds()).toEqual([]);
  });

  it('doesNotRetireTheTypedStepsBetweenTwoIdsOfTheSameCard', () => {
    store.loadCards([LOADED_DRAFT]);

    store.updateCard('uid-1', { id: 'base-test' });
    store.updateCard('uid-1', { id: 'base-tes' });

    expect(store.retiredIds()).toEqual(['base-tests']);
  });

  it('doesNotRetireAnIdThatAnotherCardStillUses', () => {
    store.loadCards([LOADED_DRAFT, { ...LOADED_DRAFT, id: 'base-tests-2' }]);
    store.updateCard('uid-2', { id: 'base-tests' });

    store.updateCard('uid-1', { id: 'renamed-tests' });

    expect(store.retiredIds()).toEqual(['base-tests-2']);
  });

  it('retiresTheSavedIdWhenTheNameMovesTheIdOfACardAddedAndSavedInTheSession', () => {
    store.addCard('class', 'Prueba nueva');
    store.markSaved(store.cards().map(card => card.id));

    store.updateCard('uid-1', { name: 'Otro nombre' });

    expect(store.cards()[0].id).toBe('otro-nombre');
    expect(store.retiredIds()).toEqual(['prueba-nueva']);
  });

  it('retiresTheSentIdOfACardRenamedWhileTheSaveWasInFlight', () => {
    store.addCard('class', 'Prueba nueva');
    const sent = store.cards().map(card => card.id);

    store.updateCard('uid-1', { id: 'renamed-tests' });
    store.markSaved(sent);

    expect(store.retiredIds()).toEqual(['prueba-nueva']);
  });

  it('retiresTheSentIdOfACardRemovedWhileTheSaveWasInFlight', () => {
    store.addCard('class', 'Prueba nueva');
    const sent = store.cards().map(card => card.id);

    store.removeCard(store.cards()[0].uid);
    store.markSaved(sent);

    expect(store.retiredIds()).toEqual(['prueba-nueva']);
  });

  it('doesNotRetireASentIdThatACardStillUsesOrThatIsAlreadyRetired', () => {
    store.loadCards([LOADED_DRAFT], ['old-one']);

    store.markSaved(['base-tests', 'old-one']);

    expect(store.retiredIds()).toEqual(['old-one']);
  });

  it('marksAsSavedTheIdsItIsGivenNotTheOnesOfTheMoment', () => {
    store.addCard('class', 'Enviada');
    const sent = store.cards().map(card => card.id);
    store.addCard('class', 'Despues');

    store.markSaved(sent);
    store.removeCard(store.cards()[1].uid);
    store.removeCard(store.cards()[0].uid);

    expect(store.retiredIds()).toEqual(['enviada']);
  });

  it('countsALoadAndASaveAsANewRevision', () => {
    const initial = store.revision();

    store.loadCards([LOADED_DRAFT]);
    const afterLoad = store.revision();
    store.markSaved(['base-tests']);

    expect(afterLoad).toBeGreaterThan(initial);
    expect(store.revision()).toBeGreaterThan(afterLoad);
  });

  it('retiresTheIdOfACardAddedThenSavedThenRemovedInTheSameSession', () => {
    store.addCard('class', 'Prueba nueva');
    store.markSaved(store.cards().map(card => card.id));

    store.removeCard(store.cards()[0].uid);

    expect(store.retiredIds()).toEqual(['prueba-nueva']);
  });

  it('doesNotRetireTheIdOfACardAddedAfterTheLastSave', () => {
    store.addCard('class', 'Primera');
    store.markSaved(store.cards().map(card => card.id));
    store.addCard('class', 'Segunda');

    store.removeCard(store.cards()[1].uid);

    expect(store.retiredIds()).toEqual([]);
  });

  it('addCard and duplicateCard never generate a retired id (case-insensitive)', () => {
    store.loadCards([], ['prueba-1', 'PRUEBA-1-2']);

    store.addCard('class', 'Prueba 1');
    expect(store.cards()[0].id).toBe('prueba-1-3');

    store.loadCards([], ['prueba-1-copia']);
    store.addCard('class', 'Prueba 1');
    store.duplicateCard(store.cards()[0].uid, ' (copia)');
    expect(store.cards()[1].id).toBe('prueba-1-copia-2');
  });

  it('toggleCollapsed', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'Prueba 2');

    store.toggleCollapsed('uid-1');
    expect(store.cards().map(card => card.collapsed)).toEqual([true, false]);

    store.toggleCollapsed('uid-1');
    expect(store.cards().map(card => card.collapsed)).toEqual([false, false]);
  });

  it('idFollowsNameUntilEdited', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'Prueba 2');
    const identity = (index: number): [string, string, boolean] => {
      const card = store.cards()[index];
      return [card.name, card.id, card.idEdited];
    };

    store.updateCard('uid-1', { name: 'Árboles ñandú' });
    expect(identity(0)).toEqual(['Árboles ñandú', 'arboles-nandu', false]);

    store.updateCard('uid-1', { name: 'Prueba 2' });
    expect(identity(0)).toEqual(['Prueba 2', 'prueba-2-2', false]);

    store.updateCard('uid-1', { id: 'mi-id' });
    expect(identity(0)).toEqual(['Prueba 2', 'mi-id', true]);

    store.updateCard('uid-1', { name: 'Otro nombre' });
    expect(identity(0)).toEqual(['Otro nombre', 'mi-id', true]);
    expect(identity(1)).toEqual(['Prueba 2', 'prueba-2', false]);
  });

  it('keeps the id following the name when a patch repeats the current id', () => {
    store.addCard('class', 'Prueba 1');

    store.updateCard('uid-1', { id: 'prueba-1' });
    store.updateCard('uid-1', { name: 'Grafos' });

    const [card] = store.cards();
    expect([card.id, card.idEdited]).toEqual(['grafos', false]);
  });

  it('sets the points of every card in order in one update', () => {
    store.addCard('class', 'Uno');
    store.addCard('class', 'Dos');
    store.addCard('class', 'Tres');
    const before = store.cards();

    store.setPoints([34, 33, 33]);

    expect(store.cards().map(card => card.points)).toEqual([34, 33, 33]);
    expect(store.cards().map(card => card.uid)).toEqual(before.map(card => card.uid));
  });

  it('exposes the local errors of each card', () => {
    store.addCard('class', 'Prueba 1');
    store.addCard('class', 'Prueba 2');

    expect(store.cardErrors()).toEqual({
      'uid-1': { points: 'required' },
      'uid-2': { points: 'required' },
    });

    store.updateCard('uid-1', { points: 0, id: 'prueba-2' });

    expect(store.cardErrors()).toEqual({
      'uid-1': { id: 'duplicate', points: 'min' },
      'uid-2': { id: 'duplicate', points: 'required' },
    });
  });

  it('flags a card whose type is not available in the selected profile without removing it', () => {
    store.addCard('methods', 'Prueba 1');
    store.updateCard('uid-1', { points: 10 });
    expect(store.cardErrors()['uid-1']).toEqual({});

    selectedProfile.set({ ...PROFILE, cardTypes: [PROFILE.cardTypes[1]] });

    expect(store.cards().length).toBe(1);
    expect(store.cardErrors()['uid-1']).toEqual({ typeId: 'unavailable' });
  });

  it('loadCardsReplacesTheCards', () => {
    store.addCard('class', 'Prueba 1');

    store.loadCards([LOADED_DRAFT, { ...LOADED_DRAFT, id: 'other', name: 'Otra' }]);

    expect(store.cards()).toEqual([
      { ...LOADED_DRAFT, uid: 'uid-2' },
      { ...LOADED_DRAFT, uid: 'uid-3', id: 'other', name: 'Otra' },
    ]);
  });

  it('loadedCardsKeepTheirIdWhenRenamed', () => {
    store.loadCards([LOADED_DRAFT]);

    store.updateCard('uid-1', { name: 'Nuevo nombre' });

    expect(store.cards()[0].name).toBe('Nuevo nombre');
    expect(store.cards()[0].id).toBe('base-tests');
  });

  it('is part of AutoGradingStore and uses its selected profile', () => {
    const wire: GradingProfilesWire = {
      profiles: [
        {
          id: 'java21-junit',
          display_name: 'Java 21 + JUnit 5',
          image: 'image@sha256:1',
          desktop_toolchain_image: null,
          card_types: [{ id: 'class', label: 'Clase completa', selectors: [] }],
          limits: {
            default_timeout_sec: 60,
            max_timeout_sec: 60,
            timeout_options_sec: [60],
            default_memory_mb: 512,
            max_memory_mb: 512,
            memory_options_mb: [512],
          },
        },
      ],
    };
    const injector = Injector.create({
      providers: [
        AutoGradingStore,
        {
          provide: HttpGenericService,
          // The store reads the profiles through a resource that is already loaded here.
          useValue: {
            resource: (): Record<string, () => unknown> => ({
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              hasValue: (): boolean => true,
              value: (): GradingProfilesWire => wire,
              reload: (): boolean => true,
            }),
          },
        },
      ],
    });
    const gradingStore = injector.get(AutoGradingStore);
    gradingStore.loadProfiles();

    gradingStore.addCard('class', 'Prueba 1');
    gradingStore.addCard('methods', 'Prueba 2');

    expect(gradingStore.cards().length).toBe(2);
    expect(gradingStore.cardErrors()).toEqual({
      [gradingStore.cards()[0].uid]: { points: 'required' },
      [gradingStore.cards()[1].uid]: { points: 'required', typeId: 'unavailable' },
    });

    gradingStore.reset();

    expect(gradingStore.cards()).toEqual([]);
  });

  it('restores snapshot of cards and retiredIds', () => {
    store.addCard('class', 'Prueba 1');
    const snapshotCards = store.cards();
    const snapshotRetired = ['old-id'];

    store.addCard('class', 'Prueba 2');
    expect(store.cards().length).toBe(2);

    store.restoreSnapshot(snapshotCards, snapshotRetired);
    expect(store.cards()).toEqual(snapshotCards);
    expect(store.retiredIds()).toEqual(snapshotRetired);
  });

  it('bulk applies scoring and visibility to target card uids', () => {
    store.addCard('class', 'Uno');
    store.addCard('class', 'Dos');
    store.addCard('class', 'Tres');
    const [c1, _c2, c3] = store.cards();

    store.bulkApply([c1.uid, c3.uid], { scoring: 'all_or_nothing', visibility: 'score' });

    const updated = store.cards();
    expect(updated[0].scoring).toBe('all_or_nothing');
    expect(updated[0].visibility).toBe('score');
    expect(updated[1].scoring).toBe('proportional');
    expect(updated[1].visibility).toBe('tests');
    expect(updated[2].scoring).toBe('all_or_nothing');
    expect(updated[2].visibility).toBe('score');
  });

  it('batch adds cards up to 100 limit', () => {
    store.batchAddCards([LOADED_DRAFT, { ...LOADED_DRAFT, name: 'Copia' }]);
    expect(store.cards().length).toBe(2);
    expect(store.cards()[0].name).toBe(LOADED_DRAFT.name);
    expect(store.cards()[1].name).toBe('Copia');
  });

  it('batch add gives every new card a unique id that is neither taken, retired nor repeated in the batch', () => {
    store.loadCards([LOADED_DRAFT], ['old']);

    store.batchAddCards([
      { ...LOADED_DRAFT, name: 'Casos base', id: '', idEdited: false },
      { ...LOADED_DRAFT, name: 'Old', id: '', idEdited: false },
      { ...LOADED_DRAFT, name: 'Casos base', id: '', idEdited: false },
      { ...LOADED_DRAFT, name: 'Otra', id: 'base-tests', idEdited: true },
    ]);

    expect(store.cards().map(card => card.id)).toEqual([
      'base-tests',
      'casos-base',
      'old-2',
      'casos-base-2',
      'base-tests-2',
    ]);
  });

  it('batch add keeps the id of a draft when it is free', () => {
    store.batchAddCards([{ ...LOADED_DRAFT, id: 'libre', idEdited: true }]);

    expect(store.cards()[0].id).toBe('libre');
  });

  it('batch updates cards by uid', () => {
    store.addCard('class', 'Original 1');
    store.addCard('class', 'Original 2');
    const [c1] = store.cards();

    store.batchUpdateCards([{ uid: c1.uid, patch: { name: 'Modificada', points: 40 } }]);

    expect(store.cards()[0].name).toBe('Modificada');
    expect(store.cards()[0].points).toBe(40);
    expect(store.cards()[1].name).toBe('Original 2');
  });

  it('loads a valid 100-point grading file when randomUUID is unavailable', () => {
    const wire: GradingProfilesWire = {
      profiles: [
        {
          id: 'java21-junit',
          display_name: 'Java 21 + JUnit 5',
          image: 'image@sha256:1',
          desktop_toolchain_image: null,
          card_types: [{ id: 'class', label: 'Clase completa', selectors: [] }],
          limits: {
            default_timeout_sec: 60,
            max_timeout_sec: 60,
            timeout_options_sec: [60],
            default_memory_mb: 512,
            max_memory_mb: 512,
            memory_options_mb: [512],
          },
        },
      ],
    };
    const injector = Injector.create({
      providers: [
        AutoGradingStore,
        {
          provide: HttpGenericService,
          useValue: {
            resource: (): Record<string, () => unknown> => ({
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              hasValue: (): boolean => true,
              value: (): GradingProfilesWire => wire,
              reload: (): boolean => true,
            }),
          },
        },
      ],
    });
    const gradingStore = injector.get(AutoGradingStore);
    gradingStore.loadProfiles();

    vi.stubGlobal('crypto', {
      getRandomValues: (array: Uint8Array<ArrayBuffer>): Uint8Array<ArrayBuffer> =>
        array.fill(0x2a),
    });
    try {
      gradingStore.applyGradingYaml(`schemaVersion: 1
profile: java21-junit
suites:
  - id: example
    name: Example test
    points: 100
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.hidden.MainTest
`);
    } finally {
      vi.unstubAllGlobals();
    }

    expect(gradingStore.cards().length).toBe(1);
    expect(gradingStore.cards()[0].uid).toMatch(UUID_V4);
    expect(gradingStore.canSaveGradingConfig()).toBe(true);
  });
});
