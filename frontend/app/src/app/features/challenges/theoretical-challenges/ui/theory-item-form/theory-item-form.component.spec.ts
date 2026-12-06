import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TheoryItem, TheoryItemType } from '../../data-access/theory-bank.models';
import { TheoryItemFormComponent, rebalanceWeights } from './theory-item-form.component';

describe('TheoryItemFormComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (
    type: TheoryItemType,
    item: TheoryItem | null = null,
  ): { fixture: ComponentFixture<TheoryItemFormComponent>; component: TheoryItemFormComponent } => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', type);
    fixture.componentRef.setInput('item', item);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance };
  };

  const clozeItem = (text: string, blankCount: number, points: number[]): TheoryItem => ({
    itemId: 7,
    itemVersionId: 70,
    versionNumber: 1,
    statement: 'Completá el texto',
    type: 'CLOZE',
    authorId: 'teacher-1',
    totalVersions: 1,
    createdAt: '2026-10-01T10:00:00Z',
    payload: {
      text,
      blanks: Array.from({ length: blankCount }, () => ({ payload: {} })),
    },
    criterion: {
      totalPoints: 100,
      blanks: points.map(value => ({
        type: 'TRUE_FALSE',
        points: value,
        criterion: { correctValue: true },
      })),
    },
  });

  /** Writes the text and the subtype, points and key of each blank of a new CLOZE. */
  const fillJavaCloze = (component: TheoryItemFormComponent): void => {
    component.statement.set('Sobre Java');
    component.setClozeText('Java corre sobre la ___ y lo creó ___.');
    component.updateClozeBlank(0, {
      type: 'MULTIPLE_CHOICE',
      points: '60',
      options: ['JVM', 'CLR', 'V8'],
      correctIndex: 0,
    });
    component.updateClozeBlank(1, {
      type: 'SHORT_ANSWER',
      points: '40',
      answers: ['James Gosling'],
    });
  };

  it('builds the payload and criterion of a CLOZE as the service expects them', () => {
    const { component } = render('CLOZE');
    fillJavaCloze(component);

    const request = component.buildRequest();

    expect(request.type).toBe('CLOZE');
    expect(request.payload).toEqual({
      text: 'Java corre sobre la ___ y lo creó ___.',
      blanks: [{ payload: { options: ['JVM', 'CLR', 'V8'] } }, { payload: {} }],
    });
    expect(request.criterion).toEqual({
      totalPoints: 100,
      blanks: [
        { type: 'MULTIPLE_CHOICE', points: 60, criterion: { correctIndex: 0 } },
        { type: 'SHORT_ANSWER', points: 40, criterion: { answers: ['James Gosling'] } },
      ],
    });
    expect(component.validationError()).toBeNull();
  });

  it('sends the key of a true/false and a numeric blank, and drops blank accepted answers', () => {
    const { component } = render('CLOZE');
    component.statement.set('Números');
    component.setClozeText('La Tierra tiene ___ lunas y el agua hierve a ___ grados.');
    component.updateClozeBlank(0, { type: 'TRUE_FALSE', points: '50', correctValue: false });
    component.updateClozeBlank(1, {
      type: 'NUMERIC',
      points: '50',
      expectedValue: '100',
      tolerance: '2.5',
    });

    expect(component.buildRequest().criterion).toEqual({
      totalPoints: 100,
      blanks: [
        { type: 'TRUE_FALSE', points: 50, criterion: { correctValue: false } },
        { type: 'NUMERIC', points: 50, criterion: { expectedValue: 100, tolerance: 2.5 } },
      ],
    });
    expect(component.buildRequest().payload).toEqual({
      text: 'La Tierra tiene ___ lunas y el agua hierve a ___ grados.',
      blanks: [{ payload: {} }, { payload: {} }],
    });
  });

  it('names empty options as empty, never as repeated, for a multiple choice and a missing word', () => {
    const choice = render('MULTIPLE_CHOICE');
    choice.component.statement.set('¿Cuál es la capital?');
    expect(choice.component.validationError()).toBe('Las opciones no pueden estar vacías.');
    choice.component.updateMcOption(0, 'Lima');
    choice.component.updateMcOption(1, 'Quito');
    expect(choice.component.validationError()).toBeNull();

    const gap = render('MISSING_WORD');
    gap.component.setMwText('La capital es ___.');
    gap.component.updateMwGapOption(0, 0, 'Lima');
    expect(gap.component.validationError()).toBe(
      'Las opciones de cada espacio no pueden estar vacías.',
    );
    gap.component.updateMwGapOption(0, 1, 'Quito');
    expect(gap.component.validationError()).toBeNull();
  });

  it('does not let a numeric question go without its expected value, which would be sent as 0', () => {
    const { component } = render('NUMERIC');
    component.statement.set('¿Cuántos bits tiene un byte?');

    expect(component.validationError()).toBe('Ingresá un número como valor esperado.');

    component.numExpectedValue.set('8');
    expect(component.validationError()).toBeNull();

    component.numTolerance.set('-1');
    expect(component.validationError()).toBe('La tolerancia no puede ser negativa.');
  });

  it('rejects an infinite expected value or tolerance, which would be sent as null', () => {
    const { component } = render('NUMERIC');
    component.statement.set('¿Cuántos bits tiene un byte?');

    component.numExpectedValue.set('Infinity');
    expect(component.validationError()).toBe('Ingresá un número como valor esperado.');

    component.numExpectedValue.set('8');
    component.numTolerance.set('1e999');
    expect(component.validationError()).not.toBeNull();
  });

  it('reads the points of a blank with a decimal comma: 33,33 and 66,67 add up to 100', () => {
    const { component } = render('CLOZE');
    fillJavaCloze(component);
    component.updateClozeBlank(0, { points: '33,33' });
    component.updateClozeBlank(1, { points: '66,67' });

    expect(component.validationError() ?? '').not.toContain('Los espacios suman');
    expect(component.validationError() ?? '').not.toContain('cantidad de puntos');
  });

  it('rejects blanks whose points do not add up to 100', () => {
    const { component } = render('CLOZE');
    fillJavaCloze(component);
    component.updateClozeBlank(1, { points: '30' });

    expect(component.validationError()).toContain(
      'Los espacios suman 90 puntos y tienen que sumar 100.',
    );
  });

  it('rejects a text whose blanks do not match the blanks configured', () => {
    const { component } = render('CLOZE', clozeItem('Uno ___ dos', 2, [50, 50]));

    expect(component.validationError()).toContain(
      'Espacios en el texto: 1; espacios configurados: 2',
    );
  });

  it('takes a lone underscore as a blank and sends the canonical marker', () => {
    const { component } = render('CLOZE');
    component.setClozeText('Java corre sobre la _ y lo creó __ en null_answer.');

    expect(component.clozeBlanks().length).toBe(2);
    expect(component.buildRequest().payload).toMatchObject({
      text: 'Java corre sobre la ___ y lo creó ___ en null_answer.',
    });
  });

  it('rejects a text without any blank, and a blank without points', () => {
    const { component } = render('CLOZE');
    component.statement.set('Sin espacios');
    component.setClozeText('Un texto sin espacios');

    expect(component.validationError()).toContain(
      'El texto no tiene espacios: escribí ___ donde va cada espacio.',
    );

    component.setClozeText('Un texto con ___');
    component.updateClozeBlank(0, { points: '' });
    expect(component.validationError()).toContain(
      'El espacio 1 tiene que valer una cantidad de puntos mayor que 0',
    );
  });

  it('R3-M7: automatically splits 100 points evenly when ___ markers are typed', () => {
    const { component } = render('CLOZE');

    component.setClozeText('Uno ___ y dos ___');
    expect(component.clozeBlanks().map(blank => blank.points)).toEqual(['50', '50']);
    expect(component.clozePointsSum()).toBe(100);

    component.setClozeText('Uno ___, dos ___ y tres ___');
    expect(component.clozeBlanks().map(blank => blank.points)).toEqual([
      '33.33333',
      '33.33333',
      '33.33334',
    ]);
    expect(component.clozePointsSum()).toBe(100);
  });

  it('R3-M7: preserves manually edited blank points when ___ markers are added or removed', () => {
    const { component } = render('CLOZE');
    component.setClozeText('Uno ___ y dos ___');
    component.updateClozeBlank(0, { points: '70' });
    component.updateClozeBlank(1, { points: '30' });

    component.setClozeText('Uno ___ y dos ___ y tres ___');
    expect(component.clozeBlanks().map(blank => blank.points)).toEqual(['70', '30', '']);

    component.setClozeText('Uno ___ y tres ___');
    expect(component.clozeBlanks().map(blank => blank.points)).toEqual(['70', '']);
  });

  it('keeps one blank for each ___ as the text changes, and the blanks already typed', () => {
    const { component } = render('CLOZE');
    component.setClozeText('a ___ b');
    component.updateClozeBlank(0, { points: '100', answers: ['x'], type: 'SHORT_ANSWER' });

    component.setClozeText('a ___ b ___ c');
    expect(component.clozeBlanks().length).toBe(2);
    expect(component.clozeBlanks()[0].points).toBe('100');
    expect(component.clozeBlanks()[1].points).toBe('');

    component.setClozeText('sin espacios');
    expect(component.clozeBlanks()).toEqual([]);
  });

  it('HU122: keeps the points of each blank with its own ___ when one is typed before them', () => {
    const { component } = render('CLOZE');
    component.setClozeText('a ___ b ___');
    component.updateClozeBlank(0, { points: '30' });
    component.updateClozeBlank(1, { points: '70' });

    component.setClozeText('___ a ___ b ___');

    expect(component.clozeBlanks().map(blank => blank.points)).toEqual(['', '30', '70']);
  });

  it('HU122: keeps the options and the correct one of each gap with its own ___', () => {
    const { component } = render('MISSING_WORD');
    component.setMwText('La ___ corre sobre la ___.');
    component.updateMwGapOption(0, 0, 'JVM');
    component.updateMwGapOption(0, 1, 'CLR');
    component.setMwGapCorrectIndex(0, 1);
    component.updateMwGapOption(1, 0, 'nube');
    component.updateMwGapOption(1, 1, 'red');

    component.setMwText('___ La ___ corre sobre la ___.');

    expect(component.mwGaps()).toMatchObject([
      { options: ['', ''], correctIndex: 0 },
      { options: ['JVM', 'CLR'], correctIndex: 1 },
      { options: ['nube', 'red'], correctIndex: 0 },
    ]);
  });

  it('HU122: a gap deleted from the middle of the paragraph takes its own options, not the last gap', () => {
    const { component } = render('MISSING_WORD');
    component.setMwText('a ___ b ___ c ___');
    component.updateMwGapOption(0, 0, 'uno');
    component.updateMwGapOption(1, 0, 'dos');
    component.updateMwGapOption(2, 0, 'tres');

    component.setMwText('a ___ b c ___');

    expect(component.mwGaps().map(gap => gap.options[0])).toEqual(['uno', 'tres']);
  });

  it('starts from a saved CLOZE and sends it back unchanged', () => {
    const item = clozeItem('Uno ___ dos ___', 2, [70, 30]);
    const { component } = render('CLOZE', item);

    expect(component.validationError()).toBeNull();
    expect(component.buildRequest().payload).toEqual(item.payload);
    expect(component.buildRequest().criterion).toEqual(item.criterion);
  });

  it('shows one card per blank, next to the text', () => {
    const { component, fixture } = render('CLOZE');
    fillJavaCloze(component);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.row-list > .sub-card').length).toBe(2);
    expect(el.textContent).toContain('Puntos: 100 de 100');
  });

  describe('calculated questions (HU38)', () => {
    const renderCalc = (
      type: TheoryItemType,
      item: TheoryItem | null = null,
      fieldErrors: Record<string, string> = {},
    ): {
      fixture: ComponentFixture<TheoryItemFormComponent>;
      component: TheoryItemFormComponent;
    } => {
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', type);
      fixture.componentRef.setInput('item', item);
      fixture.componentRef.setInput('fieldErrors', fieldErrors);
      fixture.detectChanges();
      return { fixture, component: fixture.componentInstance };
    };

    const storedCalculated = (
      type: TheoryItemType,
      payload: unknown,
      criterion: unknown,
    ): TheoryItem => ({
      itemId: 9,
      itemVersionId: 90,
      versionNumber: 1,
      statement: 'El doble de {b}',
      type,
      authorId: 'teacher-1',
      totalVersions: 1,
      createdAt: '2026-10-01T10:00:00Z',
      payload,
      criterion,
    });

    /** Two integer variables, b and h, from 1 to 10, with the area as the key. */
    const fillArea = (component: TheoryItemFormComponent): void => {
      component.statement.set('Un rectángulo de base {b} y altura {h}: ¿cuál es su área?');
      component.updateCalcVariable(0, { name: 'b', min: '1', max: '10', type: 'INTEGER' });
      component.addCalcVariable();
      component.updateCalcVariable(1, { name: 'h', min: '1', max: '10', type: 'INTEGER' });
      component.calcFormula.set('b * h');
      component.calcTolerance.set('0.5');
    };

    it('sends the variables, the formula and the tolerance of a CALCULATED question', () => {
      const { component } = renderCalc('CALCULATED');
      fillArea(component);

      const request = component.buildRequest();

      expect(request.type).toBe('CALCULATED');
      expect(request.payload).toEqual({
        variables: [
          { name: 'b', min: 1, max: 10, type: 'INTEGER' },
          { name: 'h', min: 1, max: 10, type: 'INTEGER' },
        ],
      });
      expect(request.payload).not.toHaveProperty('formula');
      expect(request.criterion).toEqual({ formula: 'b * h', tolerance: 0.5 });
      expect(component.validationError()).toBeNull();
      expect(component.isComplete()).toBe(true);
    });

    it('sends a CALCULATED_SIMPLE with one variable, a linear formula and a tolerance', () => {
      const { fixture, component } = renderCalc('CALCULATED_SIMPLE');
      component.statement.set('Si x vale {x}, ¿cuánto vale 3 * x + 2?');
      component.updateCalcVariable(0, { name: 'x', min: '1', max: '10', type: 'DECIMAL' });
      component.calcFormula.set('3 * x + 2');
      component.calcTolerance.set('0.01');

      expect(component.buildRequest().payload).toEqual({
        variables: [{ name: 'x', min: 1, max: 10, type: 'DECIMAL' }],
      });
      expect(component.buildRequest().criterion).toEqual({ formula: '3 * x + 2', tolerance: 0.01 });
      expect(component.validationError()).toBeNull();
      // The simple form keeps one variable: there is no button to add another.
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Agregar variable');
    });

    it('sends the distractor count of a CALCULATED_MULTIPLE_CHOICE, and no tolerance', () => {
      const { component } = renderCalc('CALCULATED_MULTIPLE_CHOICE');
      component.statement.set('¿Cuál es el doble de {b}?');
      component.updateCalcVariable(0, { name: 'b', min: '1', max: '10', type: 'INTEGER' });
      component.calcFormula.set('b * 2');

      const criterion = component.buildRequest().criterion;
      expect(criterion).toEqual({ formula: 'b * 2', distractorCount: 3 });
      expect(Object.keys(criterion as object)).toEqual(['formula', 'distractorCount']);

      component.calcDistractors.set('5');
      expect(component.buildRequest().criterion).toEqual({ formula: 'b * 2', distractorCount: 5 });
      expect(component.validationError()).toBeNull();
    });

    it('starts from a saved calculated question and sends it back unchanged', () => {
      const payload = { variables: [{ name: 'b', min: 1, max: 10, type: 'INTEGER' }] };
      const criterion = { formula: 'b * 2', distractorCount: 3 };
      const { component } = renderCalc(
        'CALCULATED_MULTIPLE_CHOICE',
        storedCalculated('CALCULATED_MULTIPLE_CHOICE', payload, criterion),
      );

      expect(component.validationError()).toBeNull();
      expect(component.buildRequest().payload).toEqual(payload);
      expect(component.buildRequest().criterion).toEqual(criterion);
    });

    it('rejects a variable name the formula cannot read, or one that repeats', () => {
      const reserved = renderCalc('CALCULATED').component;
      reserved.statement.set('Raíz de {sqrt}');
      reserved.updateCalcVariable(0, { name: 'sqrt', min: '1', max: '10', type: 'INTEGER' });
      reserved.calcFormula.set('sqrt * 2');
      expect(reserved.validationError()).toContain('usa un nombre reservado de la fórmula (sqrt)');

      const invalid = renderCalc('CALCULATED').component;
      invalid.updateCalcVariable(0, { name: '2x', min: '1', max: '10', type: 'INTEGER' });
      expect(invalid.validationError()).toContain('tiene que tener un nombre válido');

      const repeated = renderCalc('CALCULATED').component;
      repeated.updateCalcVariable(0, { name: 'b', min: '1', max: '10', type: 'INTEGER' });
      repeated.addCalcVariable();
      repeated.updateCalcVariable(1, { name: 'b', min: '1', max: '10', type: 'INTEGER' });
      expect(repeated.validationError()).toContain('La variable 2 repite el nombre b.');
    });

    it('rejects a range whose minimum is not below its maximum, or whose bounds the type cannot take', () => {
      const inverted = renderCalc('CALCULATED').component;
      inverted.updateCalcVariable(0, { name: 'b', min: '10', max: '1', type: 'INTEGER' });
      expect(inverted.validationError()).toContain('mínimo menor que su máximo');

      const integerBounds = renderCalc('CALCULATED').component;
      integerBounds.updateCalcVariable(0, { name: 'b', min: '1', max: '2.5', type: 'INTEGER' });
      expect(integerBounds.validationError()).toContain('La variable 1 es entera');

      const decimalBounds = renderCalc('CALCULATED').component;
      decimalBounds.updateCalcVariable(0, { name: 'b', min: '0.123', max: '5', type: 'DECIMAL' });
      expect(decimalBounds.validationError()).toContain('admiten hasta 2 decimales');
    });

    it('rejects a formula that uses an undeclared name, and a variable the formula does not use', () => {
      const { component } = renderCalc('CALCULATED');
      fillArea(component);
      component.calcFormula.set('b * c');

      expect(component.validationError()).toContain('«c», que no es una variable declarada');
      expect(component.validationError()).toContain('«h» no se usa en la fórmula');
    });

    it('rejects a {name} in the statement that is not a declared variable', () => {
      const { component } = renderCalc('CALCULATED');
      fillArea(component);
      component.statement.set('Base {b} y altura {z}');

      expect(component.validationError()).toContain('El enunciado usa {z}');
    });

    it('rejects a negative tolerance, a distractor count out of 2 to 5, and too many variables', () => {
      const tolerance = renderCalc('CALCULATED').component;
      fillArea(tolerance);
      tolerance.calcTolerance.set('-1');
      expect(tolerance.validationError()).toContain('mayor o igual que 0');

      const distractors = renderCalc('CALCULATED_MULTIPLE_CHOICE').component;
      fillArea(distractors);
      distractors.calcDistractors.set('6');
      expect(distractors.validationError()).toContain('un número entero de 2 a 5');

      const tooMany = renderCalc('CALCULATED').component;
      tooMany.calcVariables.set(
        Array.from({ length: 11 }, (_, i) => ({
          name: `v${i}`,
          min: '1',
          max: '2',
          type: 'INTEGER' as const,
          id: `test-${i}`,
        })),
      );
      expect(tooMany.validationError()).toContain('Puede tener como máximo 10 variables');
    });

    it('rejects a simple calculated question with more than one variable', () => {
      const { component } = renderCalc('CALCULATED_SIMPLE');
      fillArea(component);
      component.calcFormula.set('b * h');
      component.calcTolerance.set('0');

      expect(component.validationError()).toContain('La calculada simple tiene una sola variable.');
    });

    it('shows the message the backend sends for a variable next to that variable', () => {
      const message = 'El nombre de la variable no es válido: letras, números o guion bajo';
      const { fixture, component } = renderCalc('CALCULATED', null, {
        'payload.variables[1].name': message,
        'criterion.formula': 'La fórmula no es válida',
      });
      fillArea(component);
      fixture.componentRef.setInput('fieldErrors', {
        'payload.variables[1].name': message,
        'criterion.formula': 'La fórmula no es válida',
      });
      fixture.detectChanges();

      expect(component.getCalcVariableError(1)).toBe(message);
      expect(component.getCalcVariableError(0)).toBe('');
      expect(component.getFieldError('criterion.formula')).toBe('La fórmula no es válida');
    });

    it('draws one row per variable, with the add button while there is room', () => {
      const { fixture, component } = renderCalc('CALCULATED');
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelectorAll('.calc-variable-row').length).toBe(1);

      component.addCalcVariable();
      fixture.detectChanges();
      expect(el.querySelectorAll('.calc-variable-row').length).toBe(2);
      expect(el.textContent).toContain('Agregar variable');
    });
  });

  describe('two columns (question editor)', () => {
    const renderColumns = (type: TheoryItemType, columns: boolean): HTMLElement => {
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', type);
      fixture.componentRef.setInput('columns', columns);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    it('keeps the statement apart from the answer of the question type', () => {
      const el = renderColumns('MULTIPLE_CHOICE', true);

      expect(el.classList.contains('columns')).toBe(true);
      expect(el.querySelector('.item-form-lead generic-textarea')).not.toBeNull();
      expect(el.querySelector('.item-form-lead .options-list')).toBeNull();
      expect(el.querySelector('.item-form-answer .options-list')).not.toBeNull();
    });

    it('puts the variables of a calculated question with its answer', () => {
      const el = renderColumns('CALCULATED_SIMPLE', true);

      const answer = el.querySelector('.item-form-answer')?.textContent;
      expect(answer).toContain('Variables');
      expect(answer).toContain('Fórmula');
    });

    it('stays in one column unless asked, as the quiz composition uses it', () => {
      const el = renderColumns('MULTIPLE_CHOICE', false);

      expect(el.classList.contains('columns')).toBe(false);
    });

    it('drops the explanations that only repeat what the fields show', () => {
      expect(renderColumns('MATCHING', true).textContent).not.toContain('Ingrese los conceptos');
      expect(renderColumns('MATCHING', true).textContent).not.toContain('Asocie cada concepto');
      expect(renderColumns('SHORT_ANSWER', true).textContent).not.toContain(
        'Ingrese las variantes',
      );
      expect(renderColumns('ORDERING', true).textContent).not.toContain('Ingrese los elementos');
    });

    it('keeps the explanations that teach a rule, in the help beside their section', () => {
      const helpOf = (element: HTMLElement): (string | null)[] =>
        Array.from(element.querySelectorAll('app-help-hint button[aria-haspopup]'), button =>
          button.getAttribute('aria-label'),
        );
      expect(renderColumns('MISSING_WORD', true).textContent).toContain('___');
      expect(helpOf(renderColumns('NUMERIC', true))).toContain('Ayuda: Respuesta');
      expect(helpOf(renderColumns('ORDERING', true))).toContain('Ayuda: Orden correcto');
    });
  });

  describe('weights per option, automatic or fixed', () => {
    const weightedItem = (weights: number[]): TheoryItem => ({
      itemId: 5,
      itemVersionId: 50,
      versionNumber: 1,
      statement: '¿Cuáles son principios SOLID?',
      type: 'MULTIPLE_CHOICE',
      authorId: 'teacher-1',
      totalVersions: 1,
      createdAt: '2026-10-01T10:00:00Z',
      payload: { options: ['A', 'B', 'C', 'D'], multipleAnswers: true },
      criterion: { weights, scoring: { mode: 'WEIGHTED', floor: 0 } },
    });

    it('splits what the fixed correct options leave among the automatic ones', () => {
      expect(rebalanceWeights([0, 0, 0, -20], [])).toEqual([0, 0, 0, -20]);
      expect(rebalanceWeights([1, 1, 1, -20], [])).toEqual([33.33333, 33.33333, 33.33334, -20]);
      expect(rebalanceWeights([50, 1, 1, 0], [0])).toEqual([50, 25, 25, 0]);
      expect(rebalanceWeights([60, 1, 1, 0], [0])).toEqual([60, 20, 20, 0]);
      expect(rebalanceWeights([70, 30, 1, 0], [0, 1])).toEqual([70, 30, 1, 0]);
    });

    it('leaves the automatic ones as they are when the fixed ones take the whole 100 %', () => {
      expect(rebalanceWeights([100, 33, 33, 0], [0])).toEqual([100, 33, 33, 0]);
    });

    it('fixes a typed weight and splits the rest of the correct options', () => {
      const { component } = render('MULTIPLE_CHOICE');
      component.setMcKind('WEIGHTED');
      component.toggleMcCorrectOption(1);
      component.toggleMcCorrectOption(2);
      expect(component.mcWeights().slice(0, 3)).toEqual([33.33333, 33.33333, 33.33334]);

      component.updateMcWeight(0, 50);

      expect(component.mcWeights().slice(0, 3)).toEqual([50, 25, 25]);
      expect(component.mcWeightLocks()).toEqual([0]);
      expect(component.mcWeightsValid()).toBe(true);
    });

    it('keeps a wrong option out of the 100 % and out of the fixed ones', () => {
      const { component } = render('MULTIPLE_CHOICE');
      component.setMcKind('WEIGHTED');
      component.toggleMcCorrectOption(1);

      component.updateMcWeight(2, -25);

      expect(component.mcWeights().slice(0, 3)).toEqual([50, 50, -25]);
      expect(component.mcWeightLocks()).toEqual([]);
    });

    it('splits evenly again and drops every fixed weight', () => {
      const { component } = render('MULTIPLE_CHOICE');
      component.setMcKind('WEIGHTED');
      component.toggleMcCorrectOption(1);
      component.updateMcWeight(0, 80);

      component.splitMcWeightsEvenly();

      expect(component.mcWeightLocks()).toEqual([]);
      expect(component.mcWeights().slice(0, 2)).toEqual([50, 50]);
    });

    it('opens a saved question with uneven weights fixed, so they do not move', () => {
      const { component } = render('MULTIPLE_CHOICE', weightedItem([60, 40, 0, -10]));

      expect(component.mcWeightLocks()).toEqual([0, 1]);
      component.toggleMcCorrectOption(2);

      expect(component.mcWeights()).toEqual([60, 40, 1, -10]);
      expect(component.mcWeightsValid()).toBe(false);
    });

    it('opens a saved question with an even split all automatic', () => {
      const { component } = render('MULTIPLE_CHOICE', weightedItem([50, 50, 0, 0]));

      expect(component.mcWeightLocks()).toEqual([]);
      component.toggleMcCorrectOption(2);

      expect(component.mcWeights()).toEqual([33.33333, 33.33333, 33.33334, 0]);
    });

    it('accepts three even shares of 33,33333 as 100 and sends them as they are', () => {
      const { component } = render(
        'MULTIPLE_CHOICE',
        weightedItem([33.33333, 33.33333, 33.33333, 0]),
      );

      expect(component.mcPositiveWeightsSum()).toBe(99.99999);
      expect(component.mcWeightsValid()).toBe(true);
      expect(component.validationError() ?? '').not.toContain('suman');
      expect(component.buildRequest().criterion).toMatchObject({
        weights: [33.33333, 33.33333, 33.33333, 0],
      });
    });

    it('accepts three shares of 33,33 (99,99) as 100, within the 0,05 tolerance', () => {
      const { component } = render('MULTIPLE_CHOICE', weightedItem([33.33, 33.33, 33.33, 0]));

      expect(component.mcWeightsValid()).toBe(true);
      expect(component.validationError() ?? '').not.toContain('suman');
    });

    it('rejects correct weights that add up to 99,9', () => {
      const { component } = render('MULTIPLE_CHOICE', weightedItem([33.3, 33.3, 33.3, 0]));

      expect(component.mcWeightsValid()).toBe(false);
      expect(component.validationError()).toContain('Las opciones correctas suman 99,9 %');
    });

    it('HU122: shows each weight with its unit and no fixed or automatic toggle', () => {
      const { fixture, component } = render('MULTIPLE_CHOICE');
      component.setMcKind('WEIGHTED');
      component.toggleMcCorrectOption(1);
      component.updateMcWeight(0, 70);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      const weights = Array.from(el.querySelectorAll('.weight-input-wrapper'));
      expect(weights).toHaveLength(2);
      expect(el.querySelectorAll('.weight-input-wrapper generic-select')).toHaveLength(2);
      expect(el.querySelector('.weight-lock')).toBeNull();
    });
  });

  describe('the ways a multiple choice question is graded', () => {
    const legacyItem = (mode: 'ALL_OR_NOTHING' | 'PARTIAL_WRONG_CANCELS'): TheoryItem => ({
      itemId: 6,
      itemVersionId: 60,
      versionNumber: 1,
      statement: '¿Cuáles son lenguajes compilados?',
      type: 'MULTIPLE_CHOICE',
      authorId: 'teacher-1',
      totalVersions: 1,
      createdAt: '2026-10-01T10:00:00Z',
      payload: { options: ['A', 'B', 'C', 'D'], multipleAnswers: true },
      criterion: { correctIndexes: [0, 2], scoring: { mode } },
    });

    const labels = (component: TheoryItemFormComponent): string[] =>
      component.mcModeOptions().map(option => option.label);

    it('offers two ways to a new question: one correct, or several with a score per option', () => {
      const { component } = render('MULTIPLE_CHOICE');

      expect(component.mcModeOptions().map(option => option.value)).toEqual(['SINGLE', 'WEIGHTED']);
      expect(labels(component)).toEqual(['Una sola correcta', 'Varias correctas']);
    });

    it('sends "Varias correctas" as the weighted mode, with its weights', () => {
      const { component } = render('MULTIPLE_CHOICE');
      component.setMcKind('WEIGHTED');
      component.toggleMcCorrectOption(1);

      const criterion = component.buildRequest().criterion as {
        weights: number[];
        scoring: { mode: string };
      };
      expect(criterion.scoring.mode).toBe('WEIGHTED');
      expect(criterion.weights.slice(0, 2)).toEqual([50, 50]);
    });

    it.each(['ALL_OR_NOTHING', 'PARTIAL_WRONG_CANCELS'] as const)(
      'opens an older %s question with a third option for its old mode, selected',
      mode => {
        const { component } = render('MULTIPLE_CHOICE', legacyItem(mode));

        expect(component.mcModeOptions().map(option => option.value)).toEqual([
          'SINGLE',
          'MULTIPLE',
          'WEIGHTED',
        ]);
        expect(labels(component)).toEqual([
          'Una sola correcta',
          'Varias correctas (modo anterior)',
          'Varias correctas',
        ]);
        expect(component.mcKind()).toBe('MULTIPLE');
        expect(component.mcMode()).toBe(mode);
      },
    );

    it.each(['ALL_OR_NOTHING', 'PARTIAL_WRONG_CANCELS'] as const)(
      'saves an older %s question as it was',
      mode => {
        const { component } = render('MULTIPLE_CHOICE', legacyItem(mode));

        expect(component.buildRequest().criterion).toMatchObject({
          correctIndexes: [0, 2],
          scoring: { mode },
        });
      },
    );

    it('keeps the partial score toggle of an older question, and its option', () => {
      const { component } = render('MULTIPLE_CHOICE', legacyItem('PARTIAL_WRONG_CANCELS'));

      component.setMcPartial(false);

      expect(component.mcMode()).toBe('ALL_OR_NOTHING');
      expect(component.mcModeOptions().map(option => option.value)).toContain('MULTIPLE');
    });

    it('drops the old mode from the options once an older question is switched away', () => {
      const { component } = render('MULTIPLE_CHOICE', legacyItem('ALL_OR_NOTHING'));

      component.setMcKind('SINGLE');

      expect(component.mcModeOptions().map(option => option.value)).toEqual(['SINGLE', 'WEIGHTED']);
    });
  });

  describe('code the student reads to answer', () => {
    const codeItem: TheoryItem = {
      itemId: 9,
      itemVersionId: 90,
      versionNumber: 1,
      statement: '¿Qué imprime?\n\n```java\nint x = 3;\nSystem.out.println(x * 2);\n```',
      type: 'NUMERIC',
      authorId: 'teacher-1',
      totalVersions: 1,
      createdAt: '2026-10-01T10:00:00Z',
      payload: {},
      criterion: { correctValue: 6, tolerance: 0 },
    };

    const buttons = (el: HTMLElement, text: string): HTMLButtonElement[] =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).filter(button =>
        button.textContent?.includes(text),
      );

    it('offers a code block under the statement, without a code field until asked', () => {
      const { fixture, component } = render('SHORT_ANSWER');
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('.statement-code')).toBeNull();

      buttons(el, 'Agregar bloque de código')[0].click();
      fixture.detectChanges();

      expect(component.hasCode()).toBe(true);
      expect(el.querySelector('.statement-code textarea')).not.toBeNull();
      expect(el.querySelector('.statement-code generic-select')).not.toBeNull();
      // The block replaces its button until it is removed.
      expect(buttons(el, 'Agregar bloque de código')).toEqual([]);
    });

    it('sends the code inside the statement, as a fence the backend stores as text', () => {
      const { component } = render('NUMERIC', codeItem);
      component.statement.set('¿Qué imprime?');
      component.codeLanguage.set('python');
      component.codeSource.set('print(2 * 3)');

      expect(component.buildRequest().statement).toBe(
        '¿Qué imprime?\n\n```python\nprint(2 * 3)\n```',
      );
    });

    it('loads the code of a question being edited apart from its text', () => {
      const { fixture, component } = render('NUMERIC', codeItem);
      const el = fixture.nativeElement as HTMLElement;

      expect(component.statement()).toBe('¿Qué imprime?');
      expect(component.hasCode()).toBe(true);
      expect(component.codeLanguage()).toBe('java');
      expect(component.codeSource()).toBe('int x = 3;\nSystem.out.println(x * 2);');
      expect(el.querySelector<HTMLTextAreaElement>('.statement-code textarea')?.value).toContain(
        'System.out.println',
      );
    });

    it('drops the code when the professor removes it', () => {
      const { fixture, component } = render('NUMERIC', codeItem);
      const el = fixture.nativeElement as HTMLElement;

      buttons(el, 'Quitar código')[0].click();
      fixture.detectChanges();

      expect(component.hasCode()).toBe(false);
      expect(el.querySelector('.statement-code')).toBeNull();
      expect(component.buildRequest().statement).toBe('¿Qué imprime?');
      // The button that adds it comes back in its place.
      expect(buttons(el, 'Agregar bloque de código').length).toBe(1);
    });

    it('keeps the focus on the form when the block opens and when it is removed', async () => {
      const { fixture } = render('SHORT_ANSWER');
      const el = fixture.nativeElement as HTMLElement;
      // Focus needs the form in the document.
      document.body.appendChild(el);

      buttons(el, 'Agregar bloque de código')[0].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(el.querySelector('.statement-code textarea'));

      buttons(el, 'Quitar código')[0].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(el.querySelector('.add-code button'));
      el.remove();
    });

    it('counts an open block as a change only once it has code', () => {
      const { fixture, component } = render('NUMERIC', {
        ...codeItem,
        statement: '¿Qué imprime?',
      });
      expect(component.dirty()).toBe(false);

      component.addCode();
      fixture.detectChanges();
      // Left blank it is not saved, so the question is still the saved one.
      expect(component.dirty()).toBe(false);

      component.codeSource.set('print(1)');
      expect(component.dirty()).toBe(true);
    });

    it('keeps the code with the statement, in the left column of the editor', () => {
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', 'NUMERIC');
      fixture.componentRef.setInput('item', codeItem);
      fixture.componentRef.setInput('columns', true);
      fixture.detectChanges();

      const lead = (fixture.nativeElement as HTMLElement).querySelector('.item-form-lead');
      expect(lead?.querySelector('.statement-code')).not.toBeNull();
    });
  });

  describe('icon-only buttons', () => {
    const namesOf = (el: HTMLElement): string[] =>
      Array.from(el.querySelectorAll('.row-list > .row button')).map(
        button => button.getAttribute('aria-label') ?? '',
      );

    it('names the move and remove buttons of each ordering row by its position', () => {
      const { fixture, component } = render('ORDERING');
      component.addOrderingItem();
      fixture.detectChanges();

      const names = namesOf(fixture.nativeElement as HTMLElement);
      expect(names).toContain('Subir el elemento 2');
      expect(names).toContain('Bajar el elemento 1');
      expect(names).toContain('Eliminar el elemento 3');
      expect(names.every(name => name !== '')).toBe(true);
    });

    it('draws no character as the icon of a remove button', () => {
      const { fixture, component } = render('SHORT_ANSWER');
      component.addSaAnswer();
      fixture.detectChanges();

      const el = fixture.nativeElement as HTMLElement;
      expect(el.textContent).not.toContain('✕');
      expect(el.querySelector('[aria-label="Eliminar la respuesta 2"]')).not.toBeNull();
    });
  });

  describe('R2-3, R2-M2, R2-M4 validation rules', () => {
    it('rejects braced variables and syntax errors in calculated formulas without duplicate errors', () => {
      const braced = render('CALCULATED').component;
      braced.statement.set('Resultado con {pasos}');
      braced.updateCalcVariable(0, { name: 'pasos', min: '1', max: '10', type: 'INTEGER' });
      braced.calcFormula.set('{pasos} * 2');
      expect(braced.problems()).toEqual([
        'Escribí las variables sin llaves, por ejemplo pasos * 2.',
      ]);
      expect(braced.validationError()).toBe(
        'Escribí las variables sin llaves, por ejemplo pasos * 2.',
      );

      const bracketed = render('CALCULATED').component;
      bracketed.statement.set('Resultado con {x}');
      bracketed.updateCalcVariable(0, { name: 'x', min: '1', max: '10', type: 'INTEGER' });
      bracketed.calcFormula.set('[x] * 2');
      expect(bracketed.validationError()).toBe(
        'Escribí las variables sin llaves, por ejemplo pasos * 2.',
      );

      const syntax = render('CALCULATED').component;
      syntax.statement.set('Resultado con {pasos}');
      syntax.updateCalcVariable(0, { name: 'pasos', min: '1', max: '10', type: 'INTEGER' });
      syntax.calcFormula.set('pasos -');
      expect(syntax.problems()).toEqual([
        'La fórmula tiene un error de sintaxis. Revisá operadores y paréntesis.',
      ]);
      expect(syntax.validationError()).toBe(
        'La fórmula tiene un error de sintaxis. Revisá operadores y paréntesis.',
      );

      const unknownFn = render('CALCULATED').component;
      unknownFn.statement.set('Resultado con {pasos}');
      unknownFn.updateCalcVariable(0, { name: 'pasos', min: '1', max: '10', type: 'INTEGER' });
      unknownFn.calcFormula.set('foo(pasos)');
      expect(unknownFn.problems()).toEqual([
        'La fórmula usa «foo», que no es una variable declarada.',
      ]);
    });

    it('rejects non-finite formulas, out-of-limit variable bounds, and non-linear CALCULATED_SIMPLE formulas', () => {
      const divZero = render('CALCULATED').component;
      divZero.statement.set('Inverso de {x}');
      divZero.updateCalcVariable(0, { name: 'x', min: '0', max: '5', type: 'DECIMAL' });
      divZero.calcFormula.set('1 / x');
      divZero.calcTolerance.set('0.1');
      expect(divZero.problems()).toEqual([
        'La fórmula no da un número válido con algunos valores de las variables (por ejemplo, divide por cero).',
      ]);
      expect(divZero.validationError()).toContain('no da un número válido');

      const outOfBounds = render('CALCULATED').component;
      outOfBounds.statement.set('Doble de {x}');
      outOfBounds.updateCalcVariable(0, {
        name: 'x',
        min: '1',
        max: '2000000000',
        type: 'INTEGER',
      });
      outOfBounds.calcFormula.set('x * 2');
      expect(outOfBounds.problems()).toEqual([
        'Los límites de la variable 1 son demasiado grandes (hasta 1.000.000.000).',
      ]);

      const nonLinear = render('CALCULATED_SIMPLE').component;
      nonLinear.statement.set('Cuadrado de {pasos}');
      nonLinear.updateCalcVariable(0, { name: 'pasos', min: '1', max: '10', type: 'INTEGER' });
      nonLinear.calcFormula.set('pasos * pasos');
      expect(nonLinear.problems()).toEqual([
        'En la calculada simple la fórmula tiene que ser lineal (por ejemplo, 2 * x + 1).',
      ]);
      expect(nonLinear.validationError()).toBe(
        'En la calculada simple la fórmula tiene que ser lineal (por ejemplo, 2 * x + 1).',
      );

      const linear = render('CALCULATED_SIMPLE').component;
      linear.statement.set('Lineal con {pasos}');
      linear.updateCalcVariable(0, { name: 'pasos', min: '1', max: '10', type: 'INTEGER' });
      linear.calcFormula.set('2 * pasos + 1');
      expect(linear.problems()).toEqual([]);
      expect(linear.validationError()).toBeNull();
    });

    it('detects normalized duplicate concepts in MATCHING in both problems() and validationError()', () => {
      const { component } = render('MATCHING');
      component.statement.set('Emparejá');
      // Empty concepts must not trigger duplicate errors or block question-editor-page backend checks.
      expect(component.validationError()).toBeNull();

      component.matchingLeft.set(['  TCP  ', 'tcp']);
      component.matchingRight.set(['Confiable', 'También confiable']);
      expect(component.problems()).toContain('Hay conceptos repetidos.');
      expect(component.validationError()).toBe('Hay conceptos repetidos.');

      component.matchingLeft.set(['TCP  IP', 'tcp ip']);
      expect(component.validationError()).toBe('Hay conceptos repetidos.');

      component.matchingLeft.set(['TCP', 'UDP']);
      expect(component.problems()).toEqual([]);
      expect(component.validationError()).toBeNull();
    });

    it('detects normalized duplicate items in ORDERING in both problems() and validationError()', () => {
      const { component } = render('ORDERING');
      component.statement.set('Ordená');
      expect(component.validationError()).toBeNull();

      component.orderingItems.set(['Paso 1', '  paso   1  ']);
      expect(component.problems()).toContain('Hay elementos repetidos.');
      expect(component.validationError()).toBe('Hay elementos repetidos.');

      component.orderingItems.set(['Paso 1', 'Paso 2']);
      expect(component.problems()).toEqual([]);
      expect(component.validationError()).toBeNull();
    });

    it('detects SHORT_ANSWER duplicates using case, accent, and edge-space normalization without collapsing internal spaces', () => {
      const { component } = render('SHORT_ANSWER');
      component.statement.set('Respondé');
      expect(component.validationError()).toBeNull();

      component.saAnswers.set(['Saga', 'saga']);
      expect(component.problems()).toContain(
        'Hay respuestas repetidas (no se distinguen mayúsculas ni tildes).',
      );
      expect(component.validationError()).toBe(
        'Hay respuestas repetidas (no se distinguen mayúsculas ni tildes).',
      );

      component.saAnswers.set(['  Diseño  ', 'diseno']);
      expect(component.validationError()).toContain('Hay respuestas repetidas');

      component.saAnswers.set(['Pingüino', 'pinguino']);
      expect(component.validationError()).toContain('Hay respuestas repetidas');

      // Internal whitespace is significant in backend ShortAnswerCorrector.normalize.
      component.saAnswers.set(['hola  mundo', 'hola mundo']);
      expect(component.problems()).toEqual([]);
      expect(component.validationError()).toBeNull();
    });

    it('keeps ñ distinct from n when editing a SHORT_ANSWER with preserve_enye: true', () => {
      const itemWithPreserveEnye: TheoryItem = {
        itemId: 33,
        itemVersionId: 330,
        versionNumber: 1,
        statement: 'Palabra',
        type: 'SHORT_ANSWER',
        authorId: 'prof-1',
        totalVersions: 1,
        createdAt: '2026-10-01T10:00:00Z',
        payload: {},
        criterion: { answers: ['diseño', 'diseno'], preserve_enye: true },
      };
      const { component } = render('SHORT_ANSWER', itemWithPreserveEnye);
      expect(component.problems()).toEqual([]);
      expect(component.validationError()).toBeNull();

      component.saAnswers.set(['Diseño', 'diseño']);
      expect(component.validationError()).toContain('Hay respuestas repetidas');

      component.saAnswers.set(['Pingüino', 'pinguino']);
      expect(component.validationError()).toContain('Hay respuestas repetidas');
    });

    it('detects duplicate answers in CLOZE SHORT_ANSWER blanks in both problems() and validationError()', () => {
      const { component } = render('CLOZE');
      component.statement.set('Completá');
      component.setClozeText('La respuesta es ___');
      component.updateClozeBlank(0, {
        type: 'SHORT_ANSWER',
        points: '100',
        answers: ['Diseño', 'diseno'],
      });
      expect(component.problems()).toContain(
        'Espacio 1: Hay respuestas repetidas (no se distinguen mayúsculas ni tildes).',
      );
      expect(component.validationError()).toContain(
        'Espacio 1: Hay respuestas repetidas (no se distinguen mayúsculas ni tildes).',
      );

      component.updateClozeBlank(0, { answers: ['hola  mundo', 'hola mundo'] });
      expect(component.problems()).toEqual([]);
      expect(component.validationError()).toBeNull();
    });

    it('renders the visible comparison rule hint in SHORT_ANSWER', () => {
      const { fixture } = render('SHORT_ANSWER');
      const hint = (fixture.nativeElement as HTMLElement).querySelector('.answer-hint');
      expect(hint?.textContent?.trim()).toBe(
        'No distingue mayúsculas ni tildes; se ignoran los espacios al principio y al final.',
      );
    });
  });
});
