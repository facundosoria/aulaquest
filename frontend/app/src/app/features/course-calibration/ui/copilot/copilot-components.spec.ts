import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, beforeEach } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CopilotAssistantPanelComponent } from './copilot-assistant-panel.component';
import { CopilotDraftItemsComponent } from './copilot-draft-items.component';
import {
  CopilotDimensionRow,
  CopilotItemEvent,
  CopilotItemsView,
  CopilotLevelRow,
  LEVEL_TEXT_MAX,
} from './copilot-items.models';
import { CopilotJourneyMapComponent } from './copilot-journey-map.component';
import { buildPhases, buildTasks, CopilotTaskView } from './copilot-journey';
import { CopilotPhaseBarComponent } from './copilot-phase-bar.component';
import { CopilotSummaryComponent } from './copilot-summary.component';
import { CopilotTaskListComponent } from './copilot-task-list.component';
import { sessionView } from '../../data-access/copilot/copilot.testing';
import { CopilotLevelName } from '../../data-access/copilot/copilot.models';

/** The root element of a fixture, typed (the test reads the DOM through it). */
function root(fixture: ComponentFixture<unknown>): HTMLElement {
  return fixture.nativeElement as HTMLElement;
}

/** The text of an element, without the whitespace the templates add. */
const textOf = (element: Element | null | undefined): string =>
  (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

/** Every button of the fixture whose text is a translation key (the fake i18n returns the key). */
function buttonByKey(fixture: ComponentFixture<unknown>, key: string): HTMLButtonElement | null {
  const buttons = fixture.debugElement
    .queryAll(By.css('button'))
    .map(item => item.nativeElement as HTMLButtonElement);
  return buttons.find(button => textOf(button).includes(key)) ?? null;
}

describe('copilot presentational pieces', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
  });

  describe('phase bar', () => {
    it('shows the three phases with "N de M" or "Completa", and emits the one picked', () => {
      const tasks = buildTasks(sessionView({ stage: 'CASES' }));
      const fixture = TestBed.createComponent(CopilotPhaseBarComponent);
      fixture.componentRef.setInput('phases', buildPhases(tasks, 'trials'));
      fixture.detectChanges();

      const counts = root(fixture).querySelectorAll<HTMLElement>('.phase-count');
      expect([...counts].map(count => textOf(count))).toEqual([
        'calibrationCopilot.phase.complete',
        'calibrationCopilot.phase.progress',
        'calibrationCopilot.phase.progress',
      ]);

      let picked: string | null = null;
      fixture.componentInstance.phaseSelect.subscribe(key => (picked = key));
      root(fixture).querySelectorAll<HTMLButtonElement>('button.phase')[0]?.click();
      expect(picked).toBe('define');
    });

    it('disables the phases nobody has reached', () => {
      const fixture = TestBed.createComponent(CopilotPhaseBarComponent);
      fixture.componentRef.setInput(
        'phases',
        buildPhases(buildTasks(sessionView({ stage: 'FOCUS' })), 'define'),
      );
      fixture.detectChanges();
      const buttons = root(fixture).querySelectorAll<HTMLButtonElement>('button.phase');
      expect([...buttons].map(button => button.disabled)).toEqual([false, true, true]);
    });
  });

  describe('task list', () => {
    function setUp(
      complete: boolean,
      canBack: boolean,
      missingKey: string | null = null,
    ): ComponentFixture<CopilotTaskListComponent> {
      const tasks: readonly CopilotTaskView[] = buildTasks(sessionView({ stage: 'FOCUS' })).filter(
        task => task.phase === 'define',
      );
      const fixture = TestBed.createComponent(CopilotTaskListComponent);
      fixture.componentRef.setInput('tasks', tasks);
      fixture.componentRef.setInput('checklist', [{ code: 'WEIGHTS_SUM_100', done: complete }]);
      fixture.componentRef.setInput('complete', complete);
      fixture.componentRef.setInput('canBack', canBack);
      fixture.componentRef.setInput('missingKey', missingKey);
      fixture.componentRef.setInput('summaries', { SCOPE: 'calibrationCopilot.done.scopeCourse' });
      fixture.detectChanges();
      return fixture;
    }

    it('keeps "Continuar" disabled until the server says the checklist is complete', () => {
      const fixture = setUp(false, true, 'calibrationCopilot.weights.hint');
      expect(buttonByKey(fixture, 'calibrationCopilot.actions.continue')?.disabled).toBe(true);
      expect(textOf(root(fixture).querySelector('.hint'))).toContain(
        'calibrationCopilot.weights.hint',
      );
    });

    it('enables "Continuar" and emits next once the stage is complete', () => {
      const fixture = setUp(true, true);
      const next = buttonByKey(fixture, 'calibrationCopilot.actions.continue');
      expect(next?.disabled).toBe(false);
      let emitted = false;
      fixture.componentInstance.next.subscribe(() => (emitted = true));
      next?.click();
      expect(emitted).toBe(true);
    });

    it('disables "Atrás" on the first stage and emits back elsewhere', () => {
      expect(buttonByKey(setUp(false, false), 'calibrationCopilot.actions.back')?.disabled).toBe(
        true,
      );
      const fixture = setUp(false, true);
      let emitted = false;
      fixture.componentInstance.back.subscribe(() => (emitted = true));
      buttonByKey(fixture, 'calibrationCopilot.actions.back')?.click();
      expect(emitted).toBe(true);
    });

    it('shows the current task open with its checklist, and the done one in a line', () => {
      const fixture = setUp(false, true);
      const current = root(fixture).querySelector<HTMLElement>('.task.is-current')!;
      expect(textOf(current)).toContain('calibrationCopilot.checklist.WEIGHTS_SUM_100');
      expect(root(fixture).querySelector('.task.is-done')).toBeTruthy();
    });
  });

  describe('draft items', () => {
    /** Grades of "Claridad": two written (one by the copilot), one still pending. */
    const GRADES: readonly CopilotLevelRow[] = [
      {
        level: 'low',
        behavior: 'Pide ayuda sin probar nada.',
        example: 'Escribe «no sé».',
        pending: false,
        source: null,
      },
      {
        level: 'medium',
        behavior: 'Prueba una idea y pide una pista.',
        example: 'Dice «probé validar la lista».',
        pending: false,
        source: 'copilot',
      },
      { level: 'high', behavior: '', example: '', pending: true, source: null },
    ];
    /** Grades of "Autonomía": none written yet. */
    const PENDING_GRADES: readonly CopilotLevelRow[] = (['low', 'medium', 'high'] as const).map(
      (level: CopilotLevelName) => ({
        level,
        behavior: '',
        example: '',
        pending: true,
        source: null,
      }),
    );
    const ROWS: CopilotDimensionRow[] = [
      {
        key: 'claridad',
        name: 'Claridad',
        weight: 60,
        description: 'Explica.',
        source: null,
        levels: GRADES,
      },
      {
        key: 'autonomia',
        name: 'Autonomía',
        weight: 35,
        description: 'Prueba.',
        source: 'teacher',
        levels: PENDING_GRADES,
      },
    ];
    const dimensions: CopilotItemsView = { kind: 'dimensions', rows: ROWS };

    function setUp(view: CopilotItemsView): ComponentFixture<CopilotDraftItemsComponent> {
      const fixture = TestBed.createComponent(CopilotDraftItemsComponent);
      fixture.componentRef.setInput('view', view);
      fixture.detectChanges();
      return fixture;
    }

    it('shows how much each criterion counts, without asking the weights to add up to 100', () => {
      const fixture = setUp(dimensions);
      expect(fixture.componentInstance.weightSum()).toBe(95);
      expect(fixture.componentInstance.weightsOk()).toBe(true);
      expect(fixture.componentInstance.shares()).toBe('Claridad 63 %, Autonomía 37 %');
      expect(root(fixture).querySelector('.sum .pill.good')).toBeTruthy();
    });

    it('updates the live sum while the teacher types a weight', () => {
      const fixture = setUp(dimensions);
      fixture.componentInstance.editDimension(ROWS[0]);
      fixture.componentInstance.editWeight.set('40');
      expect(fixture.componentInstance.weightSum()).toBe(75);
      fixture.componentInstance.editWeight.set('65');
      expect(fixture.componentInstance.weightSum()).toBe(100);
      expect(fixture.componentInstance.weightsOk()).toBe(true);
      fixture.componentInstance.editWeight.set('0');
      expect(fixture.componentInstance.weightsOk()).toBe(false);
    });

    it('does not save a weight outside 1 to 100 and says why', () => {
      const fixture = setUp(dimensions);
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      const row = ROWS[0];
      fixture.componentInstance.editDimension(row);
      fixture.componentInstance.editWeight.set('0');
      fixture.componentInstance.saveDimension(row);
      expect(emitted).toEqual([]);
      expect(fixture.componentInstance.editError()).toBe('calibrationCopilot.edit.invalidWeight');
    });

    it('saves a valid dimension edit as one event, with the new name and weight', () => {
      const fixture = setUp(dimensions);
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      const row = ROWS[0];
      fixture.componentInstance.editDimension(row);
      fixture.componentInstance.editName.set('Claridad del texto');
      fixture.componentInstance.editWeight.set('40');
      fixture.componentInstance.saveDimension(row);
      expect(emitted).toEqual([
        {
          type: 'saveDimension',
          key: 'claridad',
          name: 'Claridad del texto',
          weight: 40,
          onSuccess: expect.any(Function) as unknown,
        },
      ]);
      expect(fixture.componentInstance.editing()).toBe('dim:claridad');
      const saved = emitted[0];
      if (saved.type === 'saveDimension') saved.onSuccess?.();
      expect(fixture.componentInstance.editing()).toBeNull();
    });

    it('asks for a change with the path of the element and a label', () => {
      const fixture = setUp(dimensions);
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      buttonByKey(fixture, 'calibrationCopilot.edit.askChange')?.click();
      expect(emitted[0]).toMatchObject({ type: 'ask', path: 'dimensions[claridad].name' });
    });

    it('marks who edited a dimension last, in text', () => {
      const fixture = setUp(dimensions);
      expect(textOf(root(fixture))).toContain('calibrationCopilot.edit.editedByYou');
    });

    it('confirms the notes of one conversation by its index', () => {
      const fixture = setUp({
        kind: 'cases',
        canGenerate: true,
        rows: [
          {
            index: 2,
            name: 'Caso',
            confirmed: false,
            rehearsal: 'NONE',
            notes: [],
            evaluator: null,
            doubtful: [],
          },
        ],
      });
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      buttonByKey(fixture, 'calibrationCopilot.edit.confirmNotes')?.click();
      expect(emitted).toEqual([{ type: 'confirmNotes', index: 2 }]);
    });

    it('shows the skills task for the skills stage and passes its events up', () => {
      const fixture = setUp({
        kind: 'skills',
        decision: 'PENDING',
        challenge: false,
        selected: [],
        inlineChars: 0,
        catalog: [],
        catalogState: 'ready',
        inherited: [],
        inheritedState: 'ready',
        addProblem: null,
        looseProblem: null,
        busy: false,
      });
      expect(root(fixture).querySelector('app-copilot-skills-task')).toBeTruthy();
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      buttonByKey(fixture, 'calibrationCopilot.edit.skillsSkip')?.click();
      expect(emitted).toEqual([{ type: 'skillsNone' }]);
    });

    /** The text of the grade rows of the open criterion, one entry per grade. */
    const gradeRows = (fixture: ComponentFixture<unknown>): HTMLElement[] => [
      ...root(fixture).querySelectorAll<HTMLElement>('.levels .level'),
    ];

    it('folds the three grades under each criterion, shut at first', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      expect(root(fixture).querySelector('.levels')).toBeNull();
      const fold = buttonByKey(fixture, 'calibrationCopilot.edit.noteFor');
      expect(fold?.getAttribute('aria-expanded')).toBe('false');

      fold?.click();
      fixture.detectChanges();
      expect(fold?.getAttribute('aria-expanded')).toBe('true');
      expect(gradeRows(fixture)).toHaveLength(3);
      expect(textOf(gradeRows(fixture)[0])).toContain('calibrationCopilot.levels.low');
      expect(textOf(gradeRows(fixture)[0])).toContain('Pide ayuda sin probar nada.');
    });

    it('shows a grade with no text as pending, and a written one with its behavior and example', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      fixture.componentInstance.toggleLevels(ROWS[0]);
      fixture.detectChanges();

      const [low, medium, high] = gradeRows(fixture);
      expect(textOf(low)).not.toContain('calibrationCopilot.levels.pending');
      expect(textOf(medium)).toContain('Prueba una idea y pide una pista.');
      expect(textOf(high)).toContain('calibrationCopilot.levels.pending');
      expect(textOf(high)).not.toContain('calibrationCopilot.levels.exampleLabel');
    });

    it('opens one grade in place from its Editar and saves its behavior and example as one saveLevel event', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      fixture.componentInstance.toggleLevels(ROWS[0]);
      fixture.detectChanges();
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));

      root(fixture)
        .querySelector<HTMLButtonElement>(
          'button[aria-label="calibrationCopilot.edit.edit: calibrationCopilot.levels.medium · Claridad"]',
        )
        ?.click();
      fixture.detectChanges();
      expect(gradeRows(fixture)[1]?.querySelector('.edit')).toBeTruthy();
      expect(fixture.componentInstance.editBehavior()).toBe('Prueba una idea y pide una pista.');

      fixture.componentInstance.editBehavior.set('  Explica algunos pasos con sus palabras.  ');
      fixture.componentInstance.editExample.set('Dice «el bucle recorre la lista».');
      const save = [...(gradeRows(fixture)[1]?.querySelectorAll('button') ?? [])].find(button =>
        textOf(button).includes('calibrationCopilot.edit.save'),
      );
      save?.click();

      expect(emitted).toEqual([
        {
          type: 'saveLevel',
          key: 'claridad',
          level: 'medium',
          behavior: 'Explica algunos pasos con sus palabras.',
          example: 'Dice «el bucle recorre la lista».',
          onSuccess: expect.any(Function) as unknown,
        },
      ]);
    });

    it('does not save a grade without its behavior or its example, and says why', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      fixture.componentInstance.editLevel(ROWS[0], GRADES[0]);
      fixture.componentInstance.editExample.set('   ');
      fixture.componentInstance.saveLevel(ROWS[0], GRADES[0]);

      expect(emitted).toEqual([]);
      expect(fixture.componentInstance.editError()).toBe('calibrationCopilot.edit.emptyLevel');
    });

    it('does not save a grade over the length the contract allows', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      fixture.componentInstance.editLevel(ROWS[0], GRADES[0]);
      fixture.componentInstance.editBehavior.set('a'.repeat(LEVEL_TEXT_MAX + 1));
      fixture.componentInstance.saveLevel(ROWS[0], GRADES[0]);

      expect(emitted).toEqual([]);
      expect(fixture.componentInstance.editError()).toBe('calibrationCopilot.edit.tooLong');
    });

    it('asks for a change on one grade with the path of that grade and its label', () => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideFakeI18n({
            'calibrationCopilot.levels.medium': 'Nota media',
            'calibrationCopilot.levels.askLabel': '{{ level }} de {{ name }}',
          }),
        ],
      });
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      const emitted: CopilotItemEvent[] = [];
      fixture.componentInstance.itemEvent.subscribe(event => emitted.push(event));
      fixture.componentInstance.toggleLevels(ROWS[0]);
      fixture.detectChanges();

      root(fixture)
        .querySelector<HTMLButtonElement>(
          'button[aria-label="calibrationCopilot.edit.askChange: Nota media · Claridad"]',
        )
        ?.click();

      expect(emitted).toEqual([
        {
          type: 'ask',
          path: 'dimensions[claridad].levels.medium',
          label: 'Nota media de Claridad',
        },
      ]);
    });

    it('shows the grades without their reference score, the numbers 25, 60 or 90, nor the word anchor', () => {
      const fixture = setUp({ kind: 'criteria', rows: ROWS });
      fixture.componentInstance.toggleLevels(ROWS[0]);
      fixture.componentInstance.toggleLevels(ROWS[1]);
      fixture.detectChanges();

      const shown = textOf(root(fixture));
      expect(shown).toContain('Pide ayuda sin probar nada.');
      expect(shown).not.toMatch(/\b(25|60|90)\b/);
      expect(shown.toLowerCase()).not.toContain('ancla');
    });
  });

  describe('journey map', () => {
    it('groups the tasks by phase and leaves the pending ones out of reach', () => {
      const fixture = TestBed.createComponent(CopilotJourneyMapComponent);
      fixture.componentRef.setInput('tasks', buildTasks(sessionView({ stage: 'FOCUS' })));
      fixture.componentRef.setInput('open', false);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      expect(component.tasksOf('define').map(task => task.stage)).toEqual([
        'SCOPE',
        'FOCUS',
        'CRITERIA',
        'SKILLS',
      ]);
      expect(component.tasksOf('trials').every(task => !task.reached)).toBe(true);
    });
  });

  describe('summary', () => {
    function setUp(
      approved: boolean,
      canApprove: boolean,
    ): ComponentFixture<CopilotSummaryComponent> {
      const fixture = TestBed.createComponent(CopilotSummaryComponent);
      fixture.componentRef.setInput('dimensions', [{ name: 'Claridad', weight: 60 }]);
      fixture.componentRef.setInput('caseCount', 4);
      fixture.componentRef.setInput('notesReviewed', 3);
      fixture.componentRef.setInput('approved', approved);
      fixture.componentRef.setInput('canApprove', canApprove);
      fixture.detectChanges();
      return fixture;
    }

    it('keeps the handoff disabled until the summary is approved', () => {
      const fixture = setUp(false, true);
      expect(buttonByKey(fixture, 'calibrationCopilot.actions.handoff')?.disabled).toBe(true);
      expect(buttonByKey(fixture, 'calibrationCopilot.summary.approve')?.disabled).toBe(false);
    });

    it('emits approve, and shows the approval once it is made', () => {
      const fixture = setUp(false, true);
      let approved = false;
      fixture.componentInstance.approve.subscribe(() => (approved = true));
      buttonByKey(fixture, 'calibrationCopilot.summary.approve')?.click();
      expect(approved).toBe(true);
      fixture.componentRef.setInput('approved', true);
      fixture.detectChanges();
      expect(buttonByKey(fixture, 'calibrationCopilot.actions.handoff')?.disabled).toBe(false);
    });

    it('states the sentence with the conversations and the reviewed notes', () => {
      const fixture = setUp(false, true);
      expect(textOf(root(fixture).querySelector('.sentence'))).toBe(
        'calibrationCopilot.summary.sentence',
      );
    });
  });

  describe('summary, challenge notices', () => {
    it('says nothing of the challenge in a course', () => {
      const fixture = TestBed.createComponent(CopilotSummaryComponent);
      fixture.detectChanges();
      expect(root(fixture).querySelector('.why')?.textContent).not.toContain('challengeRules');
      expect(root(fixture).textContent).not.toContain('calibrationCopilot.summary.challengeRules');
    });

    it('says it rules from the next attempt, and warns when the challenge is frozen', () => {
      const fixture = TestBed.createComponent(CopilotSummaryComponent);
      fixture.componentRef.setInput('challenge', true);
      fixture.detectChanges();
      expect(root(fixture).textContent).toContain('calibrationCopilot.summary.challengeRules');
      expect(root(fixture).textContent).not.toContain('calibrationCopilot.summary.challengeFrozen');
      fixture.componentRef.setInput('frozen', true);
      fixture.detectChanges();
      expect(root(fixture).textContent).toContain('calibrationCopilot.summary.challengeFrozen');
    });
  });

  describe('summary, doubtful rehearsals', () => {
    it('asks to review the conversations far from the target, and says nothing otherwise', () => {
      const fixture = TestBed.createComponent(CopilotSummaryComponent);
      fixture.detectChanges();
      expect(root(fixture).querySelector('.why.warn')).toBeNull();
      fixture.componentRef.setInput('doubtfulCases', ['Caso uno']);
      fixture.detectChanges();
      expect(textOf(root(fixture).querySelector('.why.warn'))).toBe(
        'calibrationCopilot.summary.doubtful',
      );
    });
  });

  describe('assistant panel', () => {
    const target = {
      id: 'copilot',
      label: 'Asistente',
      title: 'Asistente de calibración',
      legend: '',
      author: 'Asistente',
      icon: 'book' as const,
      emptyTitle: 'Vacío',
      emptyBody: 'Cuerpo',
      placeholder: 'Escribí',
      maxLength: 2000,
      available: true,
    };

    function setUp(
      overrides: Record<string, unknown> = {},
    ): ComponentFixture<CopilotAssistantPanelComponent> {
      const fixture = TestBed.createComponent(CopilotAssistantPanelComponent);
      fixture.componentRef.setInput('target', target);
      fixture.componentRef.setInput('canSend', true);
      for (const [name, value] of Object.entries(overrides))
        fixture.componentRef.setInput(name, value);
      fixture.detectChanges();
      return fixture;
    }

    it('asks how to guide only when asked, and emits the chosen mode', () => {
      const none = setUp();
      expect(root(none).querySelector('.mode-card')).toBeNull();
      const asking = setUp({ askGuideMode: true, canChooseMode: true });
      expect(textOf(root(asking).querySelector('.mode-card h2'))).toContain(
        'calibrationCopilot.guideMode.title',
      );
      const chosen: string[] = [];
      asking.componentInstance.chooseMode.subscribe(mode => chosen.push(mode));
      const firstTimeBtn = buttonByKey(asking, 'calibrationCopilot.guideMode.firstTime');
      expect(firstTimeBtn?.querySelector('.recommended')).toBeTruthy();
      firstTimeBtn?.click();
      buttonByKey(asking, 'calibrationCopilot.guideMode.direct')?.click();
      expect(chosen).toEqual(['FIRST_TIME', 'DIRECT']);
    });

    it('with a mode it hides the question and offers the other mode', () => {
      const fixture = setUp({ askGuideMode: true, guideMode: 'DIRECT', canChooseMode: true });
      expect(root(fixture).querySelector('.mode-card')).toBeNull();
      expect(textOf(root(fixture).querySelector('.mode-line'))).toContain(
        'calibrationCopilot.guideMode.currentDirect',
      );
      const chosen: string[] = [];
      fixture.componentInstance.chooseMode.subscribe(mode => chosen.push(mode));
      buttonByKey(fixture, 'calibrationCopilot.guideMode.switchToFirstTime')?.click();
      expect(chosen).toEqual(['FIRST_TIME']);
    });

    it('does not take a choice while a turn runs', () => {
      const fixture = setUp({ askGuideMode: true, canChooseMode: false });
      expect(buttonByKey(fixture, 'calibrationCopilot.guideMode.direct')?.disabled).toBe(true);
    });

    it('shows the quick options above the composer only when the chat takes a message', () => {
      const open = setUp({ quickOptions: ['Sí', 'No'] });
      expect(root(open).querySelectorAll('.chip').length).toBe(2);
      const closed = setUp({ quickOptions: ['Sí'], canSend: false });
      expect(root(closed).querySelectorAll('.chip').length).toBe(0);
    });

    it('shows the advance action only with a label and when the chat takes a message', () => {
      const none = setUp();
      expect(root(none).querySelector('.advance')).toBeNull();
      const open = setUp({ advanceLabel: 'Pasar a Criterios' });
      expect(textOf(root(open).querySelector('.advance button'))).toBe('Pasar a Criterios');
      const closed = setUp({ advanceLabel: 'Pasar a Criterios', canSend: false });
      expect(root(closed).querySelector('.advance')).toBeNull();
    });

    it('emits advance when the action is touched', () => {
      const fixture = setUp({ advanceLabel: 'Pasar a Criterios' });
      let count = 0;
      fixture.componentInstance.advance.subscribe(() => count++);
      root(fixture).querySelector<HTMLButtonElement>('.advance button')?.click();
      expect(count).toBe(1);
    });

    it('sends the text of a chip as it is', () => {
      const fixture = setUp({ quickOptions: ['Todo el curso'] });
      const emitted: string[] = [];
      fixture.componentInstance.chip.subscribe(text => emitted.push(text));
      root(fixture).querySelector<HTMLButtonElement>('.chip')?.click();
      expect(emitted).toEqual(['Todo el curso']);
    });

    it('tells the change request in text and lets it be removed', () => {
      const fixture = setUp({ focusLabel: 'Criterio · Claridad' });
      expect(textOf(root(fixture).querySelector('.focus'))).toContain(
        'calibrationCopilot.focus.label',
      );
      let removed = false;
      fixture.componentInstance.unfocus.subscribe(() => (removed = true));
      root(fixture).querySelector<HTMLButtonElement>('.focus button')?.click();
      expect(removed).toBe(true);
    });

    it('shows the failure under the chat once, with the actions it allows', () => {
      const fixture = setUp({
        failure: {
          tone: 'danger',
          text: 'errors.byCode.COPILOT_PROVIDER_UNAVAILABLE',
          retry: true,
          otherMethod: true,
          reload: false,
        },
      });
      const texts = root(fixture).textContent ?? '';
      expect(texts.split('errors.byCode.COPILOT_PROVIDER_UNAVAILABLE').length - 1).toBe(1);
      expect(buttonByKey(fixture, 'calibrationCopilot.actions.retry')).toBeTruthy();
      expect(buttonByKey(fixture, 'calibrationCopilot.chat.otherMethod')).toBeTruthy();
    });

    it('shows the counter and the warning near the limit', () => {
      const fixture = setUp({ counter: 'Mensaje 36 de 40', nearLimit: 'Quedan 4 mensajes' });
      expect(textOf(root(fixture).querySelector('.counter'))).toContain('Mensaje 36 de 40');
      expect(root(fixture).querySelector('.counter.is-near')).toBeTruthy();
    });

    it('shows the phase of the turn in progress as a status', () => {
      const fixture = setUp({ progress: 'calibrationCopilot.phases.drafting' });
      expect(textOf(root(fixture).querySelector('.progress'))).toContain(
        'calibrationCopilot.phases.drafting',
      );
    });
  });
});
