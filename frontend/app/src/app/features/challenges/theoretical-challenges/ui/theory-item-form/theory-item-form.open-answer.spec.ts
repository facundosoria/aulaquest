import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  OpenAnswerCriterion,
  OpenAnswerGradingCriterion,
  OpenAnswerPenalty,
  TheoryItem,
  TheoryItemType,
} from '../../data-access/theory-bank.models';
import { SavedLibraryService } from '../../data-access/saved-library.service';
import { OpenAnswerCriteriaEditorComponent } from '../open-answer-criteria-editor/open-answer-criteria-editor.component';
import { provideOpenAnswerRubricStub } from '../open-answer-criterion/open-answer-criterion.testing';
import { TheoryItemFormComponent } from './theory-item-form.component';

/** The question as the backend returns it when AI or an import made it (HU13, D19). */
const aiOpenAnswer = (): TheoryItem => ({
  itemId: 1,
  itemVersionId: 10,
  versionNumber: 1,
  totalVersions: 1,
  statement: 'Explain dependency inversion',
  type: 'OPEN_ANSWER',
  authorId: 'prof-1',
  createdAt: '2026-09-01T10:00:00Z',
  payload: { instructions: 'Explain it with an example of your own' },
  criterion: {
    rubric: 'Look at the example',
    gradingInstructions: 'Mentions abstractions',
  },
});

describe('TheoryItemFormComponent open answer (D-C, HU13)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([]), ...provideOpenAnswerRubricStub()],
    });
  });

  // The AI switch is available by default; manual correction still uses the same rubric editor.
  const render = (
    type: TheoryItemType,
    item: TheoryItem | null = null,
    courseHasAi = true,
  ): ComponentFixture<TheoryItemFormComponent> => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', type);
    fixture.componentRef.setInput('item', item);
    fixture.componentRef.setInput('courseHasAi', courseHasAi);
    fixture.detectChanges();
    return fixture;
  };

  const element = (fixture: ComponentFixture<TheoryItemFormComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  describe('rubrics with or without AI correction', () => {
    const criterionOf = (fixture: ComponentFixture<TheoryItemFormComponent>): Element | null =>
      element(fixture).querySelector('app-open-answer-criterion');

    it('shows what the AI looks at only while the AI corrects the question', () => {
      const fixture = render('OPEN_ANSWER');
      expect(criterionOf(fixture)).toBeNull();

      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();
      expect(criterionOf(fixture)).not.toBeNull();
      const block = fixture.debugElement.query(By.css('app-open-answer-criterion'));
      expect((block.componentInstance as { view: () => string }).view()).toBe('instruction');

      fixture.componentInstance.aiCorrection.set(false);
      fixture.detectChanges();
      expect(criterionOf(fixture)).toBeNull();
      expect(element(fixture).querySelector('app-open-answer-criteria-library')).toBeNull();
    });

    it('offers the default rubric once: turning the AI off and on does not fill it again', () => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();
      interface Block {
        applyDefault: () => boolean;
        defaultApplied: { emit: () => void };
      }
      const block = (): Block =>
        fixture.debugElement.query(By.css('app-open-answer-criterion')).componentInstance as Block;
      expect(block().applyDefault()).toBe(true);
      block().defaultApplied.emit();

      fixture.componentInstance.aiCorrection.set(false);
      fixture.detectChanges();
      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();

      expect(block().applyDefault()).toBe(false);
    });

    it('shows no AI rubric and no switch in a course without AI', () => {
      const fixture = render('OPEN_ANSWER', null, false);

      expect(criterionOf(fixture)).toBeNull();
      expect(element(fixture).querySelector('generic-switch')).toBeNull();
    });

    it('keeps the rubric while switching correction modes and sends manual edits', () => {
      const fixture = render('OPEN_ANSWER', { ...aiOpenAnswer(), aiCorrection: true });
      const form = fixture.componentInstance;
      form.aiCorrection.set(false);
      fixture.detectChanges();

      expect(form.buildRequest().criterion).toEqual(
        expect.objectContaining({ gradingInstructions: 'Mentions abstractions' }),
      );

      form.openCriteria.set([
        { key: 'concept', name: 'Concept', description: 'Explains it', weight: 100 },
      ]);
      expect(form.buildRequest()).toMatchObject({
        aiCorrection: false,
        criterion: {
          criteria: [{ key: 'concept', name: 'Concept', description: 'Explains it', weight: 100 }],
        },
      });

      form.aiCorrection.set(true);
      fixture.detectChanges();
      expect(criterionOf(fixture)).not.toBeNull();
      expect(form.openGradingInstructions()).toBe('Mentions abstractions');
      expect(form.openCriteria()[0].key).toBe('concept');
    });

    for (const savedAiCorrection of [true, false]) {
      it(`restores the saved AI switch (${savedAiCorrection}) when reopening a question with criteria`, () => {
        const saved: TheoryItem = {
          ...aiOpenAnswer(),
          aiCorrection: savedAiCorrection,
          criterion: {
            criteria: [
              { key: 'concept', name: 'Concept', description: 'Explains it', weight: 100 },
            ],
          },
        };
        const fixture = render('OPEN_ANSWER', saved);
        fixture.componentInstance.aiCorrection.set(!savedAiCorrection);
        fixture.componentInstance.openCriteria.set([]);
        fixture.componentRef.setInput('item', { ...saved });
        fixture.detectChanges();

        const control = fixture.debugElement.query(By.css('generic-switch'));
        expect((control.componentInstance as { checked: () => boolean }).checked()).toBe(
          savedAiCorrection,
        );
        expect(fixture.componentInstance.buildRequest()).toMatchObject({
          aiCorrection: savedAiCorrection,
          criterion: saved.criterion,
        });
      });
    }
  });

  describe('made by hand', () => {
    it('shows the statement as the only prompt: no folded corrector section, and the criterion stays', () => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.statement.set('Explain dependency inversion');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();

      expect(element(fixture).querySelector('.corrector-section')).toBeNull();
      expect(element(fixture).querySelector('app-open-answer-criterion')).not.toBeNull();
      expect(element(fixture).querySelector('.open-hint')?.textContent).toContain(
        'El enunciado es la consigna',
      );
    });

    it('is complete with the statement alone, since the instructions are optional', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');

      expect(form.isComplete()).toBe(true);
    });

    it('sends no instructions key when the professor did not write any', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');
      const request = form.buildRequest();

      expect(request.payload).toEqual({});
      expect(request.payload).not.toHaveProperty('instructions');
      expect(request).not.toHaveProperty('criterion');
    });

    it('keeps the statement above the answer section', () => {
      const fixture = render('OPEN_ANSWER');
      const statement = element(fixture).querySelector('.statement-section');
      const answer = element(fixture).querySelector('.open-section');

      expect(statement).not.toBeNull();
      expect(answer).not.toBeNull();
      expect(
        statement!.compareDocumentPosition(answer!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });
  });

  describe('model answer', () => {
    const MODEL_ANSWER_LABEL = 'Respuesta modelo (opcional)';

    const hasModelAnswer = (fixture: ComponentFixture<TheoryItemFormComponent>): boolean =>
      (element(fixture).textContent ?? '').includes(MODEL_ANSWER_LABEL);

    it('is asked on a question made by hand, outside the folded corrector section', () => {
      const fixture = render('OPEN_ANSWER');

      expect(hasModelAnswer(fixture)).toBe(true);
      expect(element(fixture).querySelector('.corrector-section')).toBeNull();
    });

    it('is asked with the AI correction on and off, and in a course without AI', () => {
      const fixture = render('OPEN_ANSWER');
      expect(fixture.componentInstance.aiCorrection()).toBe(false);
      expect(hasModelAnswer(fixture)).toBe(true);

      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();
      expect(hasModelAnswer(fixture)).toBe(true);

      expect(hasModelAnswer(render('OPEN_ANSWER', null, false))).toBe(true);
    });

    it('says the lexical corrector uses it, with a help that explains the corrector', () => {
      const note = element(render('OPEN_ANSWER')).querySelector('.lexical-note');

      expect(note?.textContent).toContain(
        'Esta respuesta modelo será utilizada por el corrector léxico.',
      );
      expect(note?.querySelector('button[aria-label="Ayuda: Corrector léxico"]')).not.toBeNull();
    });

    it('sends the text trimmed as the rubric of the criterion', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');
      form.openRubric.set('  High-level modules depend on abstractions.  ');

      expect(form.buildRequest().criterion).toEqual(
        expect.objectContaining({ rubric: 'High-level modules depend on abstractions.' }),
      );
    });

    it('sends no criterion when it is left empty or blank', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');

      expect(form.buildRequest()).not.toHaveProperty('criterion');

      form.openRubric.set('   ');
      expect(form.buildRequest()).not.toHaveProperty('criterion');
    });

    it('does not fold a question that only has a model answer into the corrector section', () => {
      const fixture = render('OPEN_ANSWER', {
        ...aiOpenAnswer(),
        payload: {},
        criterion: { rubric: 'Look at the example' },
      });

      expect(fixture.componentInstance.hasCorrectorData()).toBe(false);
      expect(element(fixture).querySelector('.corrector-section')).toBeNull();
      expect(element(fixture).querySelector('.open-hint')).not.toBeNull();
      expect(hasModelAnswer(fixture)).toBe(true);
      expect(fixture.componentInstance.openRubric()).toBe('Look at the example');
    });
  });

  describe('made by AI or by an import', () => {
    it('shows the folded corrector section with the saved texts', () => {
      const fixture = render('OPEN_ANSWER', aiOpenAnswer());
      const form = fixture.componentInstance;
      const section = element(fixture).querySelector('.corrector-section');

      expect(section).not.toBeNull();
      expect(section?.textContent).toContain('Para el corrector (IA)');
      expect(form.openInstructions()).toBe('Explain it with an example of your own');
      expect(form.openRubric()).toBe('Look at the example');
      expect(form.openGradingInstructions()).toBe('Mentions abstractions');
    });

    it('starts the folded section closed', () => {
      const fixture = render('OPEN_ANSWER', aiOpenAnswer());
      const disclosure = fixture.debugElement.query(By.css('generic-disclosure'));
      const state = disclosure.componentInstance as { open: () => boolean };

      expect(state.open()).toBe(false);
    });

    it('keeps the saved instructions in the request when they are not changed', () => {
      const form = render('OPEN_ANSWER', aiOpenAnswer()).componentInstance;

      expect(form.buildRequest().payload).toEqual({
        instructions: 'Explain it with an example of your own',
      });
    });

    it('omits the instructions when the professor clears them', () => {
      const form = render('OPEN_ANSWER', aiOpenAnswer()).componentInstance;
      form.openInstructions.set('   ');

      expect(form.buildRequest().payload).toEqual({});
    });
  });

  describe('structure of the criterion block', () => {
    const aiForm = (): ComponentFixture<TheoryItemFormComponent> => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();
      return fixture;
    };

    it('tells what the AI looks at, and sums the criteria once there are some', () => {
      const fixture = aiForm();
      const state = (): string =>
        element(fixture).querySelector('app-open-answer-criterion .state')?.textContent ?? '';
      expect(state()).toContain('Sin criterio de corrección');

      fixture.componentInstance.openCriteria.set([
        { key: 'a', name: 'A', description: 'a', weight: 40 },
        { key: 'b', name: 'B', description: 'b', weight: 40 },
      ]);
      fixture.detectChanges();

      expect(state()).toContain('2 criterios · 80 %');
    });

    it('shows the rubric reference problem of the back in the criterion, with no "Más opciones"', () => {
      const fixture = aiForm();
      fixture.componentRef.setInput('fieldErrors', {
        'criterion.rubric_ref': 'La rúbrica no existe',
      });
      fixture.detectChanges();

      const criterion = element(fixture).querySelector('app-open-answer-criterion');
      expect(criterion?.querySelector('generic-disclosure')).toBeNull();
      expect(criterion?.textContent).toContain('La rúbrica no existe');
    });

    it('has no "Cargar una rúbrica guardada" outside a course', () => {
      expect(element(aiForm()).querySelector('app-open-answer-criterion .load-rubric')).toBeNull();
    });

    it('puts "Cargar una rúbrica guardada" beside "Agregar un criterio guardado" inside a course', () => {
      TestBed.overrideProvider(ActivatedRoute, {
        useValue: { pathFromRoot: [{ paramMap: of(convertToParamMap({ cohortId: 'course-1' })) }] },
      });
      TestBed.overrideProvider(SavedLibraryService, {
        useValue: { searchRubrics: () => of({ content: [], totalElements: 0 }) },
      });
      const form = element(aiForm());
      const load = form.querySelector('app-open-answer-criterion .library-actions .load-rubric');

      expect(load?.textContent).toContain('Cargar una rúbrica guardada');
      expect(load?.nextElementSibling?.classList).toContain('add-saved-criterion');
    });
  });

  describe('weighted criteria of the rubric (D24)', () => {
    const CRITERIA: OpenAnswerGradingCriterion[] = [
      { key: 'concept', name: 'Concept', description: 'Explains the principle', weight: 33.3 },
      { key: 'example', name: 'Example', description: 'Gives an example of its own', weight: 33.3 },
      { key: 'clarity', name: 'Clarity', description: 'Writes clearly', weight: 33.4 },
    ];

    const withCriteria = (over: Partial<OpenAnswerCriterion> = {}): TheoryItem => ({
      ...aiOpenAnswer(),
      aiCorrection: true,
      criterion: { criteria: CRITERIA.map(each => ({ ...each })), ...over },
    });

    it('sends the criteria in the criterion and keeps their decimals', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');
      form.openCriteria.set(CRITERIA.map(each => ({ ...each, name: `  ${each.name}  ` })));

      const criterion = form.buildRequest().criterion as OpenAnswerCriterion;

      expect(criterion).toEqual({ criteria: CRITERIA });
      expect(criterion.criteria?.map(each => each.weight)).toEqual([33.3, 33.3, 33.4]);
      expect(criterion).not.toHaveProperty('savedRubricRef');
    });

    describe('course library references (T-R4)', () => {
      const FROM_LIBRARY = CRITERIA.map((each, i) => ({
        ...each,
        savedCriterionRef: { id: `sc-${i}`, version: 1 },
      }));

      it('opens a question with where its criteria came from, and sends it back unchanged', () => {
        const form = render(
          'OPEN_ANSWER',
          withCriteria({ criteria: FROM_LIBRARY, savedRubricRef: { id: 'r-1', version: 3 } }),
        ).componentInstance;

        expect(form.openSavedRubricRef()).toEqual({ id: 'r-1', version: 3 });
        expect(form.dirty()).toBe(false);
        expect(form.buildRequest().criterion).toEqual({
          criteria: FROM_LIBRARY,
          savedRubricRef: { id: 'r-1', version: 3 },
        });
      });

      it('does not send the saved rubric once the question has no criteria', () => {
        const form = render('OPEN_ANSWER').componentInstance;
        form.statement.set('Explain dependency inversion');
        form.openGradingInstructions.set('Mentions abstractions');
        form.openSavedRubricRef.set({ id: 'r-1', version: 3 });

        expect(form.buildRequest().criterion).toEqual({
          gradingInstructions: 'Mentions abstractions',
        });
      });

      it('counts loading another saved rubric as an edit', () => {
        const form = render(
          'OPEN_ANSWER',
          withCriteria({ savedRubricRef: { id: 'r-1', version: 3 } }),
        ).componentInstance;

        form.openSavedRubricRef.set({ id: 'r-2', version: 1 });

        expect(form.dirty()).toBe(true);
      });
    });

    it('leaves the criteria key out when there are none, never an empty array', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');
      form.openGradingInstructions.set('Mentions abstractions');

      const criterion = form.buildRequest().criterion as OpenAnswerCriterion;

      expect(criterion).toEqual({ gradingInstructions: 'Mentions abstractions' });
      expect(criterion).not.toHaveProperty('criteria');
    });

    it('sends the criteria and the general instruction together', () => {
      const form = render('OPEN_ANSWER').componentInstance;
      form.statement.set('Explain dependency inversion');
      form.openCriteria.set(CRITERIA);
      form.openGradingInstructions.set('  Be lenient with spelling  ');

      expect(form.buildRequest().criterion).toEqual({
        gradingInstructions: 'Be lenient with spelling',
        criteria: CRITERIA,
      });
    });

    it('loads the criteria of a saved question and keeps their keys when they are renamed', () => {
      const fixture = render('OPEN_ANSWER', withCriteria());
      const form = fixture.componentInstance;
      const editor = fixture.debugElement.query(By.directive(OpenAnswerCriteriaEditorComponent))
        .componentInstance as OpenAnswerCriteriaEditorComponent;

      expect(form.openCriteria()).toEqual(CRITERIA);
      editor.rename(0, 'Main idea');
      fixture.detectChanges();

      const sent = (form.buildRequest().criterion as OpenAnswerCriterion).criteria;
      expect(sent?.map(each => each.key)).toEqual(['concept', 'example', 'clarity']);
      expect(sent?.[0].name).toBe('Main idea');
    });

    it('relabels the text as the optional general instruction while there are criteria', () => {
      const fixture = render('OPEN_ANSWER', withCriteria());

      expect(element(fixture).querySelector('app-open-answer-criterion')?.textContent).toContain(
        'Instrucción general (opcional)',
      );
    });

    it('shows a problem of one criterion on its row and a problem of all of them on the block', () => {
      const fixture = render('OPEN_ANSWER', withCriteria());
      fixture.componentRef.setInput('fieldErrors', {
        'criterion.criteria[1].weight': 'El peso tiene que ser mayor que 0 y hasta 100',
        'criterion.criteria': 'Los pesos tienen que sumar 100',
      });
      fixture.detectChanges();

      const rows = element(fixture).querySelectorAll('.criterion-row');
      expect(rows[1].textContent).toContain('El peso tiene que ser mayor que 0 y hasta 100');
      expect(rows[0].textContent).not.toContain('El peso tiene que ser mayor que 0 y hasta 100');
      const textarea = element(fixture).querySelector(
        'app-open-answer-criterion > .part > generic-textarea',
      );
      expect(textarea?.textContent).toContain('Los pesos tienen que sumar 100');
    });
  });

  describe('weights of the criteria before saving', () => {
    const stepped = (): ComponentFixture<TheoryItemFormComponent> => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.componentInstance.statement.set('Explain inheritance');
      fixture.detectChanges();
      return fixture;
    };
    const criterion = (
      over: Partial<OpenAnswerGradingCriterion> = {},
    ): OpenAnswerGradingCriterion => ({
      key: 'concept',
      name: 'Concept',
      description: 'Explains the principle',
      weight: 100,
      ...over,
    });

    it('does not let the question be saved while the weights do not add up to 100', () => {
      const fixture = stepped();
      const form = fixture.componentInstance;
      form.openCriteria.set([
        criterion({ weight: 70 }),
        criterion({ key: 'example', name: 'Example', weight: 40 }),
      ]);

      expect(form.isComplete()).toBe(false);
      expect(form.problems()).toContain(
        'Los pesos de los criterios suman 110 y tienen que sumar 100. Corregilos para guardar la pregunta.',
      );
      expect(form.validationError()).toContain('suman 110');

      form.openCriteria.set([criterion({ weight: 60 }), criterion({ key: 'b', weight: 40 })]);
      expect(form.isComplete()).toBe(true);
      expect(form.validationError()).toBeNull();
    });

    it('accepts three criteria of 33,33 as 100, within the 0,05 tolerance', () => {
      const fixture = stepped();
      const form = fixture.componentInstance;
      form.openCriteria.set([
        criterion({ weight: 33.33 }),
        criterion({ key: 'example', name: 'Example', weight: 33.33 }),
        criterion({ key: 'b', name: 'B', weight: 33.33 }),
      ]);

      expect(form.problems()).not.toContain(
        'Los pesos de los criterios suman 99,99 y tienen que sumar 100. Corregilos para guardar la pregunta.',
      );
      expect(form.validationError()).toBeNull();
    });

    it('still refuses criteria that add up to 99,9', () => {
      const fixture = stepped();
      const form = fixture.componentInstance;
      form.openCriteria.set([
        criterion({ weight: 33.3 }),
        criterion({ key: 'example', name: 'Example', weight: 33.3 }),
        criterion({ key: 'b', name: 'B', weight: 33.3 }),
      ]);

      expect(form.validationError()).toContain('suman 99,9');
    });

    it('asks for the name and what is expected of a criterion half written', () => {
      const fixture = stepped();
      fixture.componentInstance.openCriteria.set([criterion({ description: '' })]);

      expect(fixture.componentInstance.problems()).toContain(
        'Al criterio 1 le falta el nombre o lo que se espera.',
      );
    });

    it('still blocks invalid criteria hidden with the AI off, saying where to fix them', () => {
      // They are still sent, and the backend checks them with the AI off too.
      const fixture = stepped();
      fixture.componentInstance.openCriteria.set([criterion({ weight: 70 })]);
      expect(fixture.componentInstance.validationError()).toContain('suman 70');

      fixture.componentInstance.aiCorrection.set(false);

      expect(fixture.componentInstance.isComplete()).toBe(false);
      expect(fixture.componentInstance.criteriaProblems()).toEqual([
        'Los criterios de la corrección con IA tienen errores. Activá «Corregir con IA» para revisarlos antes de guardar la pregunta.',
      ]);
      expect(fixture.componentInstance.validationError() ?? '').not.toContain('suman 70');
    });

    it('shows saved criteria to fix in a course without AI, naming each problem', () => {
      const saved = { ...aiOpenAnswer(), aiCorrection: false };
      saved.criterion = {
        ...(saved.criterion as OpenAnswerCriterion),
        criteria: [criterion({ weight: 70 })],
      };
      const fixture = render('OPEN_ANSWER', saved, false);

      expect(element(fixture).querySelector('generic-switch')).toBeNull();
      const block = fixture.debugElement.query(By.css('app-open-answer-criterion'));
      expect(block).not.toBeNull();
      expect((block.componentInstance as { view: () => string }).view()).toBe('all');
      expect(fixture.componentInstance.isComplete()).toBe(false);
      expect(fixture.componentInstance.criteriaProblems().join(' ')).toContain('suman 70');
      expect(fixture.componentInstance.criteriaProblems().join(' ')).not.toContain(
        'Corregir con IA',
      );

      fixture.componentInstance.openCriteria.set([criterion({ weight: 100 })]);
      fixture.detectChanges();
      expect(fixture.componentInstance.criteriaProblems()).toEqual([]);
      expect(element(fixture).querySelector('app-open-answer-criterion')).not.toBeNull();
    });

    it('does not block on valid criteria hidden with the AI off', () => {
      const fixture = stepped();
      fixture.componentInstance.openCriteria.set([criterion({ weight: 100 })]);

      fixture.componentInstance.aiCorrection.set(false);

      expect(fixture.componentInstance.criteriaProblems()).toEqual([]);
    });
  });

  describe('steps of a question the AI corrects', () => {
    const stepped = (
      statement = 'Explain inheritance',
    ): ComponentFixture<TheoryItemFormComponent> => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.componentInstance.statement.set(statement);
      fixture.detectChanges();
      return fixture;
    };
    const go = (fixture: ComponentFixture<TheoryItemFormComponent>, steps: number): void => {
      for (let i = 0; i < steps; i++) {
        fixture.componentInstance.nextStep();
        fixture.detectChanges();
      }
    };

    it('is a single step, with no stepper, while the AI does not correct it', () => {
      const fixture = render('OPEN_ANSWER');

      expect(fixture.componentInstance.hasSteps()).toBe(false);
      expect(fixture.componentInstance.onLastStep()).toBe(true);
      expect(element(fixture).querySelector('generic-stepper')).toBeNull();
      expect(element(fixture).getAttribute('data-step')).toBeNull();
    });

    it('shows the question, what the AI looks at, the criteria and the penalties as four steps', () => {
      const fixture = stepped();
      const labels = [...element(fixture).querySelectorAll('generic-stepper li')].map(each =>
        each.textContent?.trim(),
      );

      expect(fixture.componentInstance.hasSteps()).toBe(true);
      expect(labels.join(' ')).toContain('Pregunta');
      expect(labels.join(' ')).toContain('Qué mira la IA');
      expect(labels.join(' ')).toContain('Criterios con peso');
      expect(labels.join(' ')).toContain('Penalizaciones');
      expect(element(fixture).getAttribute('data-step')).toBe('1');
      expect(fixture.componentInstance.onLastStep()).toBe(false);
    });

    it('does not leave the first step without a statement, and says why', () => {
      const fixture = stepped('');

      go(fixture, 1);

      expect(fixture.componentInstance.stepIndex()).toBe(0);
      expect(element(fixture).querySelector('.statement-input')?.textContent).toContain(
        'Falta el enunciado',
      );
    });

    it('shows what the AI looks at on the second step, apart from the criteria', () => {
      const fixture = stepped();

      go(fixture, 1);

      expect(element(fixture).getAttribute('data-step')).toBe('2');
      const block = fixture.debugElement.query(By.css('app-open-answer-criterion'));
      expect((block.componentInstance as { view: () => string }).view()).toBe('instruction');
    });

    it('starts the criteria step with one criterion to fill in, worth 100', () => {
      const fixture = stepped();

      go(fixture, 2);

      expect(fixture.componentInstance.onLastStep()).toBe(false);
      expect(fixture.componentInstance.openCriteria()).toEqual([
        { key: '', name: '', description: '', weight: 100 },
      ]);
      const block = fixture.debugElement.query(By.css('app-open-answer-criterion'));
      expect((block.componentInstance as { view: () => string }).view()).toBe('criteria');
    });

    it('ends with the penalties step, apart from the criteria', () => {
      const fixture = stepped();

      go(fixture, 3);

      expect(element(fixture).getAttribute('data-step')).toBe('4');
      expect(fixture.componentInstance.onLastStep()).toBe(true);
      expect(
        element(fixture).querySelector('.step-penalties app-open-answer-criteria-library'),
      ).not.toBeNull();
      expect(
        element(fixture).querySelector('.step-ai app-open-answer-criteria-library'),
      ).not.toBeNull();
    });

    it('starts the penalties step with one blank penalty, its discount empty, that blocks nothing', () => {
      const fixture = stepped();

      go(fixture, 3);

      const [penalty] = fixture.componentInstance.openPenalties();
      expect(fixture.componentInstance.openPenalties()).toHaveLength(1);
      expect(penalty).toMatchObject({ key: '', name: '', description: '' });
      expect(penalty.weight).toBeNaN();
      const weight = element(fixture).querySelector<HTMLSelectElement>(
        '.step-penalties .criterion-weight select',
      );
      expect(weight?.value).toBe('');
      expect(element(fixture).querySelector('.step-penalties')?.textContent).not.toContain(
        'El descuento tiene que ser',
      );
      expect(fixture.componentInstance.penaltiesProblems()).toEqual([]);
      expect(JSON.stringify(fixture.componentInstance.buildRequest())).not.toContain('penalties');
    });

    it('keeps the penalties a question already has when it reaches their step', () => {
      const fixture = stepped();
      const saved = { key: 'no_code', name: 'No code', description: 'No code', weight: 20 };
      fixture.componentInstance.openPenalties.set([saved]);

      go(fixture, 3);

      expect(fixture.componentInstance.openPenalties()).toEqual([saved]);
    });

    it('starts the criteria step with the rubric text of the question as its description', () => {
      const fixture = render('OPEN_ANSWER', { ...aiOpenAnswer(), aiCorrection: true });

      go(fixture, 2);

      expect(fixture.componentInstance.openCriteria()).toEqual([
        { key: '', name: '', description: 'Look at the example', weight: 100 },
      ]);
    });

    it('cuts the rubric text it starts the criterion with to what the description takes', () => {
      const fixture = render('OPEN_ANSWER', {
        ...aiOpenAnswer(),
        aiCorrection: true,
        criterion: { rubric: 'a'.repeat(1200) },
      });

      go(fixture, 2);

      expect(fixture.componentInstance.openCriteria()[0].description).toHaveLength(1000);
    });

    it('drops the criterion left blank: no problem, no change and nothing sent', () => {
      const fixture = render('OPEN_ANSWER', {
        ...aiOpenAnswer(),
        aiCorrection: true,
        criterion: null,
      });

      go(fixture, 2);
      const form = fixture.componentInstance;

      expect(form.openCriteria()).toHaveLength(1);
      expect(form.problems()).toEqual([]);
      expect(form.dirty()).toBe(false);
      expect(
        (form.buildRequest().criterion as OpenAnswerCriterion | undefined)?.criteria,
      ).toBeUndefined();
    });

    it('goes back a step, and to the first when the AI is turned off', () => {
      const fixture = stepped();
      go(fixture, 2);

      fixture.componentInstance.previousStep();
      fixture.detectChanges();
      expect(fixture.componentInstance.stepIndex()).toBe(1);

      fixture.componentInstance.aiCorrection.set(false);
      fixture.detectChanges();
      expect(fixture.componentInstance.hasSteps()).toBe(false);
      expect(fixture.componentInstance.stepIndex()).toBe(0);
    });
  });

  describe('the skeleton of every type', () => {
    const types: TheoryItemType[] = [
      'MULTIPLE_CHOICE',
      'TRUE_FALSE',
      'MATCHING',
      'ORDERING',
      'SHORT_ANSWER',
      'NUMERIC',
      'MISSING_WORD',
      'OPEN_ANSWER',
      'CLOZE',
      'CALCULATED',
    ];

    it.each(types)('%s: statement on top, then the answer under the same heading', type => {
      const fixture = render(type);
      const statement = element(fixture).querySelector('.statement-section');
      const answer = element(fixture).querySelector('.answer-section');

      expect(statement?.querySelector(':scope > legend.section-legend')).not.toBeNull();
      // A choice editor shares its row with the way of grading: the heading sits in `.answers-head`.
      expect(
        answer?.querySelector(
          ':scope > legend.section-legend, :scope > .answers-head .section-legend',
        ),
      ).not.toBeNull();
      expect(
        statement!.compareDocumentPosition(answer!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it.each([
      'TRUE_FALSE',
      'SHORT_ANSWER',
      'NUMERIC',
      'MISSING_WORD',
      'OPEN_ANSWER',
      'CALCULATED',
    ] as TheoryItemType[])('%s: the answer heading is the shared question header', type => {
      const fixture = render(type);
      const header = element(fixture).querySelector(
        '.answer-section > legend.section-legend > app-question-header',
      );

      expect(header).not.toBeNull();
      expect(header?.querySelector('.legend-text')?.textContent?.trim()).not.toBe('');
    });

    it('the statement heading is the shared question header too', () => {
      const fixture = render('SHORT_ANSWER');
      const header = element(fixture).querySelector(
        '.statement-section > legend.section-legend > app-question-header',
      );

      expect(header?.querySelector('.legend-text')?.textContent?.trim()).toBe('Enunciado');
    });
  });
  describe('penalties', () => {
    const PENALTIES: OpenAnswerPenalty[] = [
      { key: 'no_code', name: 'No code', description: 'Does not paste code', weight: 30 },
      { key: 'length', name: 'Length', description: 'Up to 200 words', weight: 12.5 },
    ];

    const withAi = (item: TheoryItem | null = null): TheoryItemFormComponent => {
      const fixture = render('OPEN_ANSWER', item);
      const form = fixture.componentInstance;
      form.aiCorrection.set(true);
      form.statement.set('Explain dependency inversion');
      fixture.detectChanges();
      return form;
    };

    it('sends the penalties trimmed while the AI corrects, with or without weighted criteria', () => {
      const form = withAi();
      form.openGradingInstructions.set('Mentions abstractions');
      form.openPenalties.set(PENALTIES.map(each => ({ ...each, name: ` ${each.name} ` })));

      expect(form.buildRequest().criterion).toEqual({
        gradingInstructions: 'Mentions abstractions',
        penalties: PENALTIES,
      });
    });

    it('does not send them while the AI does not correct the question, and they block nothing', () => {
      const form = withAi();
      form.openPenalties.set([{ ...PENALTIES[0], weight: 150 }]);
      form.aiCorrection.set(false);

      expect(form.buildRequest().criterion).toBeUndefined();
      expect(form.problems().join(' ')).not.toContain('penalizaci');
    });

    it('drops a blank row and leaves the key out when there are none, never an empty array', () => {
      const form = withAi();
      form.openGradingInstructions.set('Mentions abstractions');
      form.openPenalties.set([{ key: '', name: ' ', description: '', weight: 10 }]);

      expect(form.buildRequest().criterion).not.toHaveProperty('penalties');
    });

    it('opens a question with its penalties and where they came from, and sends them back unchanged', () => {
      const fromLibrary = PENALTIES.map((each, i) => ({
        ...each,
        savedPenaltyRef: { id: `sp-${i}`, version: 1 },
      }));
      const form = withAi({
        ...aiOpenAnswer(),
        aiCorrection: true,
        criterion: {
          gradingInstructions: 'Mentions abstractions',
          penalties: fromLibrary,
          savedPenaltySetRef: { id: 'ps-1', version: 2 },
        },
      });

      expect(form.openPenalties()).toEqual(fromLibrary);
      expect(form.buildRequest().criterion).toMatchObject({
        penalties: fromLibrary,
        savedPenaltySetRef: { id: 'ps-1', version: 2 },
      });
    });

    it('does not let the question be saved while the penalties take off more than 100', () => {
      const form = withAi();
      form.openPenalties.set([
        { ...PENALTIES[0], weight: 60 },
        { ...PENALTIES[1], weight: 50 },
      ]);

      expect(form.isComplete()).toBe(false);
      expect(form.problems()).toContain(
        'Las penalizaciones descuentan 110 % en total y pueden descontar hasta 100. Corregilas para guardar la pregunta.',
      );

      form.openPenalties.set(PENALTIES.map(each => ({ ...each })));
      expect(form.isComplete()).toBe(true);
    });

    it('asks for the name and the rule of a penalty half written', () => {
      const form = withAi();
      form.openPenalties.set([{ ...PENALTIES[0], description: '' }]);

      expect(form.problems()).toContain('A la penalización 1 le falta el nombre o la regla.');
    });

    it('shows the penalties editor beside the criteria only while the AI corrects', () => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.detectChanges();
      const editors = (): string[] =>
        fixture.debugElement
          .queryAll(By.directive(OpenAnswerCriteriaEditorComponent))
          .map(each => (each.componentInstance as OpenAnswerCriteriaEditorComponent).kind());

      expect(editors()).toEqual(['criteria', 'penalties']);

      fixture.componentInstance.aiCorrection.set(false);
      fixture.detectChanges();
      expect(editors()).toEqual([]);
    });

    it('shows a problem of all the penalties from the back under them', () => {
      const fixture = render('OPEN_ANSWER');
      fixture.componentInstance.aiCorrection.set(true);
      fixture.componentRef.setInput('fieldErrors', {
        'criterion.penalties': 'Las penalizaciones pueden descontar hasta 100 en total',
      });
      fixture.detectChanges();

      expect(element(fixture).textContent).toContain(
        'Las penalizaciones pueden descontar hasta 100 en total',
      );
    });
  });
});
