import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { GradingProfilesWire } from '../../data-access/auto-grading.models';
import { AutoGradingStore } from '../../data-access/auto-grading.store';
import { ImportRow } from '../../data-access/import/parse-import';
import { TestCardsSectionComponent, UNDO_NOTICE_DURATION_MS } from './test-cards-section.component';

const PROFILES: GradingProfilesWire = {
  profiles: [
    {
      id: 'java21-junit',
      display_name: 'Java 21 + JUnit 5',
      desktop_toolchain_image: null,
      card_types: [{ id: 'methods', label: 'Métodos específicos', selectors: [] }],
      limits: {
        default_timeout_sec: 120,
        max_timeout_sec: 120,
        timeout_options_sec: [30, 60, 120],
        default_memory_mb: 1024,
        max_memory_mb: 1024,
        memory_options_mb: [256, 512, 1024],
      },
    },
  ],
};

const TEST_FILES = [
  {
    path: 'tests/src/test/java/ej/SumaTest.java',
    content: 'class SumaTest { @Test void suma() {} @Test void sumaCero() {} }',
  },
  {
    path: 'tests/src/test/java/ej/RestaTest.java',
    content: 'class RestaTest { @Test void resta() {} }',
  },
  {
    path: 'tests/src/test/java/ej/ColaTest.java',
    content: 'class ColaTest { @Test void encolar() {} @Test void desencolar() {} }',
  },
];

describe('TestCardsSectionComponent list tools', () => {
  let fixture: ComponentFixture<TestCardsSectionComponent>;
  let component: TestCardsSectionComponent;
  let host: HTMLElement;
  let store: InstanceType<typeof AutoGradingStore>;
  let http: HttpTestingController;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [TestCardsSectionComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(spanishSubset('autoGrading', 'grading', 'core.helpHint')),
      ],
    });
    store = TestBed.inject(AutoGradingStore);
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TestCardsSectionComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('testFiles', TEST_FILES);

    store.loadProfiles();
    store.profilesStatus();
    TestBed.tick();
    http.expectOne(request => request.url.endsWith('/grading/profiles')).flush(PROFILES);
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();
  });

  afterEach(() => {
    store.reset();
  });

  const names = (): string[] => store.cards().map(card => card.name);
  const shownNames = (): string[] =>
    Array.from(host.querySelectorAll('app-test-card .card-name')).map(
      element => element.textContent?.trim() ?? '',
    );
  const text = (): string => host.textContent ?? '';

  const SEED = [
    { name: 'Suma', className: 'ej.SumaTest', methods: ['suma'], points: 30 },
    { name: 'Resta', className: 'ej.RestaTest', methods: ['resta'], points: 30 },
    { name: 'Cola', className: 'ej.ColaTest', methods: ['encolar'], points: 40 },
  ];

  /** Adds the first `count` seed tests, each with a class, a method and its points. */
  function seed(count = 3): void {
    SEED.slice(0, count).forEach((item, index) => {
      store.addCard('methods', item.name);
      store.updateCard(store.cards()[index].uid, {
        className: item.className,
        methods: item.methods,
        points: item.points,
      });
    });
    fixture.detectChanges();
  }

  it('hides the search while there are no tests and offers three ways to begin', () => {
    expect(host.querySelector('app-test-list-filter')).toBeNull();
    expect(text()).toContain('Todavía no hay pruebas.');
    expect(text()).toContain('Crear una prueba por cada clase del repo');
    expect(text()).toContain('Agregar una prueba');
    expect(text()).toContain('Importar desde archivo');
  });

  it('shows the search as soon as there is one test and has no validate button', () => {
    seed(1);

    expect(host.querySelector('app-test-list-filter')).not.toBeNull();
    expect(host.querySelector('[data-testid="validate"]')).toBeNull();
  });

  it('keeps only the tests that match the search, by name, class or method', () => {
    seed(3);

    component.onSearchChange('resta');
    fixture.detectChanges();
    expect(shownNames()).toEqual(['Resta']);

    component.onSearchChange('EJ.COLATEST');
    fixture.detectChanges();
    expect(shownNames()).toEqual(['Cola']);

    component.onSearchChange('');
    fixture.detectChanges();
    expect(shownNames().length).toBe(3);
  });

  it('keeps only the tests with errors when asked', () => {
    seed(3);
    store.updateCard(store.cards()[1].uid, { name: '' });
    fixture.detectChanges();

    component.onOnlyErrorsChange(true);
    fixture.detectChanges();

    expect(shownNames().length).toBe(1);
  });

  it('says nothing matches and brings every test back with "Limpiar filtros"', () => {
    seed(3);
    component.onSearchChange('zzz');
    fixture.detectChanges();

    expect(shownNames()).toEqual([]);
    expect(text()).toContain('Ninguna prueba coincide.');

    component.clearFilters();
    fixture.detectChanges();

    expect(shownNames().length).toBe(3);
  });

  it('opens and closes each test on its own: several can be open at once', () => {
    seed(3);
    const [a, b, c] = store.cards();
    store.toggleCollapsed(a.uid);
    store.toggleCollapsed(b.uid);
    store.toggleCollapsed(c.uid);
    expect(store.cards().every(card => card.collapsed)).toBe(true);

    component.onToggleCollapsed(a.uid);
    component.onToggleCollapsed(b.uid);
    expect(store.cards().map(card => card.collapsed)).toEqual([false, false, true]);

    component.onToggleCollapsed(a.uid);
    expect(store.cards().map(card => card.collapsed)).toEqual([true, false, true]);
  });

  describe('asking before a test is removed', () => {
    it('asks first, keeps the test if the teacher cancels, and removes it once confirmed', () => {
      seed(3);
      store.loadCards(
        store.cards().map(({ uid: _uid, ...draft }) => draft),
        [],
      );
      fixture.detectChanges();
      const second = store.cards()[1];

      component.askRemove(second.uid);
      fixture.detectChanges();

      expect(component.removalUid()).toBe(second.uid);
      expect(names()).toEqual(['Suma', 'Resta', 'Cola']);

      component.cancelRemove();
      expect(component.removalUid()).toBeNull();
      expect(names()).toEqual(['Suma', 'Resta', 'Cola']);

      component.askRemove(second.uid);
      component.confirmRemove();
      fixture.detectChanges();

      expect(component.removalUid()).toBeNull();
      expect(names()).toEqual(['Suma', 'Cola']);
      expect(text()).toContain('Prueba «Resta» eliminada.');
    });

    it('asks nothing for a test that is no longer there', () => {
      seed(1);
      fixture.detectChanges();

      component.askRemove('inexistente');

      expect(component.removalUid()).toBeNull();
    });
  });

  describe('undo', () => {
    it('removing a test offers to undo it: the test returns in its place and its id is free again', () => {
      seed(3);
      store.loadCards(
        store.cards().map(({ uid: _uid, ...draft }) => draft),
        [],
      );
      fixture.detectChanges();
      const second = store.cards()[1];

      component.onRemove(second.uid);
      fixture.detectChanges();

      expect(names()).toEqual(['Suma', 'Cola']);
      expect(store.retiredIds()).toContain(second.id);
      expect(text()).toContain('Prueba «Resta» eliminada.');

      component.undo();
      fixture.detectChanges();

      expect(names()).toEqual(['Suma', 'Resta', 'Cola']);
      expect(store.retiredIds()).not.toContain(second.id);
      expect(text()).not.toContain('eliminada.');
    });

    it('two removals can be undone one after the other, the last one first', () => {
      seed(3);

      component.onRemove(store.cards()[0].uid);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();
      expect(names()).toEqual(['Cola']);
      expect(text()).toContain('1 en espera');

      component.undo();
      expect(names()).toEqual(['Resta', 'Cola']);
      component.undo();
      expect(names()).toEqual(['Suma', 'Resta', 'Cola']);
    });

    it('stopsOfferingToUndoOnceAnotherEditChangedTheTests', () => {
      seed(3);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();
      expect(text()).toContain('eliminada.');

      store.updateCard(store.cards()[0].uid, { points: 55 });
      fixture.detectChanges();

      expect(text()).not.toContain('eliminada.');
      component.undo();
      expect(names()).toEqual(['Resta', 'Cola']);
      expect(store.cards()[0].points).toBe(55);
    });

    it('stopsOfferingToUndoOnceTheTestsWereSaved', () => {
      seed(3);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();
      expect(text()).toContain('eliminada.');

      store.markSaved(store.cards().map(card => card.id));
      fixture.detectChanges();

      expect(text()).not.toContain('eliminada.');
      component.undo();
      expect(names()).toEqual(['Resta', 'Cola']);
    });

    it('stopsOfferingToUndoWhenAnotherChallengeLoadsWithNoTests', () => {
      seed(1);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();
      expect(text()).toContain('eliminada.');

      store.reset();
      fixture.detectChanges();

      component.undo();
      expect(names()).toEqual([]);
    });

    it('stopsOfferingToUndoWhenTheFileIsReloaded', () => {
      seed(2);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();

      store.loadCards(
        store.cards().map(({ uid: _uid, ...draft }) => draft),
        [],
      );
      fixture.detectChanges();

      expect(text()).not.toContain('eliminada.');
    });

    it('keepsOfferingToUndoWhenACardIsOnlyCollapsedOrOpened', () => {
      seed(3);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();

      store.toggleCollapsed(store.cards()[0].uid);
      fixture.detectChanges();

      expect(text()).toContain('eliminada.');
    });

    it('the notice only offers to undo, with no close button', () => {
      seed(2);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();

      const buttons = Array.from(
        host.querySelectorAll<HTMLElement>('[data-testid="undo-notice"] generic-button'),
      );

      expect(buttons.map(button => button.textContent?.trim())).toEqual(['Deshacer']);
      expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-secondary')).toBe(
        true,
      );
    });

    describe('closing by itself', () => {
      beforeEach(() => {
        vi.useFakeTimers();
      });

      afterEach(() => {
        vi.useRealTimers();
      });

      const notice = (): HTMLElement | null =>
        host.querySelector<HTMLElement>('[data-testid="undo-notice"]');

      it('closes after the platform toast duration and then there is nothing to undo', () => {
        seed(2);
        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();

        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS - 1);
        fixture.detectChanges();
        expect(text()).toContain('eliminada.');

        vi.advanceTimersByTime(1);
        fixture.detectChanges();
        expect(notice()).toBeNull();
        component.undo();
        expect(names()).toEqual(['Resta']);
      });

      it('lasts as long as the platform toasts', () => {
        expect(UNDO_NOTICE_DURATION_MS).toBe(6000);
      });

      it('waits while the pointer is on the notice', () => {
        seed(2);
        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();

        notice()?.dispatchEvent(new MouseEvent('mouseenter'));
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS * 2);
        fixture.detectChanges();
        expect(text()).toContain('eliminada.');

        notice()?.dispatchEvent(new MouseEvent('mouseleave'));
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS);
        fixture.detectChanges();
        expect(notice()).toBeNull();
      });

      it('waits while the focus is inside the notice', () => {
        seed(2);
        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();

        notice()?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS * 2);
        fixture.detectChanges();
        expect(text()).toContain('eliminada.');

        notice()?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS);
        fixture.detectChanges();
        expect(notice()).toBeNull();
      });

      it('keeps waiting while the focus stays inside after the pointer leaves', () => {
        seed(2);
        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();

        notice()?.dispatchEvent(new MouseEvent('mouseenter'));
        notice()?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        notice()?.dispatchEvent(new MouseEvent('mouseleave'));
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS * 2);
        fixture.detectChanges();

        expect(text()).toContain('eliminada.');
      });

      it('a new undoable action starts the countdown again', () => {
        seed(3);
        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS - 1000);

        component.onRemove(store.cards()[0].uid);
        fixture.detectChanges();
        vi.advanceTimersByTime(UNDO_NOTICE_DURATION_MS - 1000);
        fixture.detectChanges();

        expect(text()).toContain('eliminada.');
        component.undo();
        expect(names()).toEqual(['Resta', 'Cola']);
      });
    });

    it('the notice can be closed and then there is nothing to undo', () => {
      seed(2);
      component.onRemove(store.cards()[0].uid);
      fixture.detectChanges();

      component.dismissUndo();
      fixture.detectChanges();

      expect(text()).not.toContain('eliminada.');
      component.undo();
      expect(names()).toEqual(['Resta']);
    });
  });

  describe('apply to all', () => {
    it('applies the scoring mode only to the tests the filter shows, and can be undone', () => {
      seed(3);
      component.onSearchChange('a');
      fixture.detectChanges();
      const visible = component.visibleCards().map(card => card.name);

      component.onBulkApplied({ kind: 'mode', value: 'all_or_nothing' });
      fixture.detectChanges();

      for (const card of store.cards()) {
        expect(card.scoring).toBe(visible.includes(card.name) ? 'all_or_nothing' : 'proportional');
      }
      expect(text()).toContain('Cambiaste el modo de puntaje en');

      component.undo();
      expect(store.cards().every(card => card.scoring === 'proportional')).toBe(true);
    });

    it('applies what the student sees to every test when nothing is filtered', () => {
      seed(3);

      component.onBulkApplied({ kind: 'vis', value: 'score' });

      expect(store.cards().every(card => card.visibility === 'score')).toBe(true);
    });
  });

  describe('one test per class', () => {
    it('creates a test for each marked class with its free methods and shares the missing points', () => {
      seed(1);
      store.updateCard(store.cards()[0].uid, {
        points: 40,
        className: 'ej.SumaTest',
        methods: ['suma'],
      });

      component.onByClassCreated(['ej.RestaTest', 'ej.ColaTest']);
      fixture.detectChanges();

      const created = store.cards().slice(1);
      // The new tests follow the order of the list of classes, not the order they were marked in.
      expect(created.map(card => card.className)).toEqual(['ej.ColaTest', 'ej.RestaTest']);
      expect(created.map(card => card.points)).toEqual([30, 30]);
      expect(created.every(card => card.scoring === 'proportional')).toBe(true);
      expect(created.every(card => card.visibility === 'tests')).toBe(true);
      expect(created[0].methods).toEqual(['encolar', 'desencolar']);
      expect(new Set(store.cards().map(card => card.id)).size).toBe(3);
      expect(text()).toContain('Se crearon 2 pruebas.');
    });

    it('clears the filters so the new tests are visible, and undo removes them', () => {
      seed(1);
      component.onSearchChange('zzz');

      component.onByClassCreated(['ej.RestaTest']);

      expect(component.query()).toBe('');
      expect(names().length).toBe(2);

      component.undo();
      expect(names().length).toBe(1);
    });

    it('lists only the classes that still have methods no test uses', () => {
      seed(1);
      store.updateCard(store.cards()[0].uid, {
        className: 'ej.SumaTest',
        methods: ['suma', 'sumaCero'],
      });

      const available = component.availableClasses().map(item => item.className);

      expect(available).toEqual(['ej.ColaTest', 'ej.RestaTest']);
    });
  });

  describe('import from a file', () => {
    const importItem = () => component.moreItems().find(item => item.id === 'import');

    it('is offered when the repo has test classes', () => {
      expect(importItem()?.disabled).toBe(false);
    });

    it('is disabled, with the reason in its label, when the repo has no test classes', () => {
      fixture.componentRef.setInput('testFiles', []);
      fixture.detectChanges();

      expect(importItem()?.disabled).toBe(true);
      expect(importItem()?.label).toContain('el repo no tiene tests para leer');
    });

    it('is not offered in the empty state when the repo has no test classes', () => {
      fixture.componentRef.setInput('testFiles', []);
      fixture.detectChanges();

      const empty = host.querySelector('[data-testid="empty-start"]');
      expect(empty?.textContent).not.toContain('Importar desde archivo');
    });
  });

  describe('import', () => {
    const row = (over: Partial<ImportRow>): ImportRow => ({
      rowNumber: 1,
      ref: '',
      name: 'Importada',
      className: 'ej.RestaTest',
      methods: ['resta'],
      points: 10,
      scoring: 'all_or_nothing',
      visibility: 'status',
      existingCardUid: null,
      existingCardName: null,
      errors: [],
      ...over,
    });

    it('adds the new rows as tests with their values and keeps the ref for the next import', () => {
      seed(1);

      component.onImported([row({ ref: 'r-1' })]);
      fixture.detectChanges();

      const added = store.cards()[1];
      expect(added.name).toBe('Importada');
      expect(added.ref).toBe('r-1');
      expect(added.scoring).toBe('all_or_nothing');
      expect(added.visibility).toBe('status');
      expect(text()).toContain('Importación lista (nuevas: 1, actualizadas: 0).');
    });

    it('updates the existing test of a row instead of adding another one', () => {
      seed(2);
      const target = store.cards()[1];

      component.onImported([
        row({
          name: 'Resta v2',
          existingCardUid: target.uid,
          existingCardName: target.name,
          points: 55,
        }),
      ]);

      expect(store.cards().length).toBe(2);
      expect(store.cards()[1].name).toBe('Resta v2');
      expect(store.cards()[1].points).toBe(55);
      expect(store.cards()[1].uid).toBe(target.uid);
    });

    it('sets typeId to methods when updating an existing class test', () => {
      store.addCard('class', 'Clase completa');
      const target = store.cards()[0];
      expect(target.typeId).toBe('class');

      component.onImported([
        row({
          name: 'Clase actualizada a metodos',
          existingCardUid: target.uid,
          existingCardName: target.name,
          className: 'ej.SumaTest',
          methods: ['suma'],
          points: 50,
        }),
      ]);

      expect(store.cards()[0].typeId).toBe('methods');
    });

    it('can be undone as one step', () => {
      seed(2);
      const before = JSON.stringify(store.cards());

      component.onImported([
        row({}),
        row({ rowNumber: 2, name: 'Otra', methods: ['desencolar'], className: 'ej.ColaTest' }),
      ]);
      expect(store.cards().length).toBe(4);

      component.undo();

      expect(JSON.stringify(store.cards())).toBe(before);
    });
  });
});
