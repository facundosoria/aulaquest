import { ValueProvider } from '@angular/core';
import { describe, expect, it } from 'vitest';

import {
  DraftBlankForm,
  DraftQuestionForm,
  changeBlankType,
  editOf,
  formPointsTotal,
  parseDecimal,
  resizeBlanks,
  resizeGaps,
  sumPoints,
  toQuestionEdit,
  validateQuestionEdit as validateQuestionEditRule,
} from './draft-review.rules';
import { DraftQuestion } from './question-generator.models';

import { FakeI18nPort, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

const i18n = (provideSpanishI18n() as ValueProvider).useValue as FakeI18nPort;
const validateQuestionEdit: typeof validateQuestionEditRule = (...args) =>
  validateQuestionEditRule(args[0], args[1], (key, params) => i18n.t(key, params));

const STATEMENT = 'Completá con lo que corresponde.';

const question = (overrides: Partial<DraftQuestion>): DraftQuestion => ({
  id: 'q-1',
  position: 1,
  type: 'MATCHING',
  difficulty: 'MEDIUM',
  statement: STATEMENT,
  reviewStatus: 'PENDING',
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  ...overrides,
});

const pairs = [
  { left: 'Pila', right: 'El último en entrar es el primero en salir' },
  { left: 'Cola', right: 'El primero en entrar es el primero en salir' },
];

const items = [
  'Calcular el valor hash de la clave',
  'Ubicar la posición que corresponde a ese valor',
  'Agregar la clave a la lista de esa posición',
];

const clozeText =
  'Una tabla hash se ___ cuando el factor de carga supera ___; para resolver colisiones usa ___.';

const clozeBlanks: DraftBlankForm[] = [
  { type: 'SHORT_ANSWER', points: '1', expectedAnswer: 'redimensiona' },
  { type: 'NUMERIC', points: '1', expectedValue: '0,75', tolerance: '0' },
  {
    type: 'MULTIPLE_CHOICE',
    points: '2',
    options: ['encadenamiento', 'recursión', 'ordenamiento', 'herencia'],
    correctOptionIndex: 0,
  },
];

describe('parseDecimal', () => {
  it.each([
    ['2', 2],
    [' 0,75 ', 0.75],
    ['0.75', 0.75],
    ['-3', -3],
    ['.5', 0.5],
  ])('reads %j as %d', (text, value) => {
    expect(parseDecimal(text)).toBe(value);
  });

  it.each(['', ' ', 'abc', '1e3', '1,2,3', '0x10'])('does not take %j for a number', text => {
    expect(parseDecimal(text)).toBeUndefined();
  });

  it('does not take a number too long to hold, which would travel as null', () => {
    expect(parseDecimal('9'.repeat(309))).toBeUndefined();
    expect(
      validateQuestionEdit('NUMERIC', {
        statement: STATEMENT,
        expectedValue: '9'.repeat(309),
        tolerance: '9'.repeat(309),
      }),
    ).toEqual([
      'El valor esperado tiene que ser un número.',
      'El margen tiene que ser un número mayor o igual a 0.',
    ]);
  });
});

describe('sumPoints and formPointsTotal', () => {
  it('rounds the sum to two decimals, so 0.1 + 0.2 is 0.3', () => {
    expect(sumPoints([0.1, 0.2])).toBe(0.3);
  });

  it('leaves out the blanks whose points are not a positive number yet', () => {
    expect(
      formPointsTotal([
        { type: 'SHORT_ANSWER', points: '1,5' },
        { type: 'SHORT_ANSWER', points: '' },
        { type: 'SHORT_ANSWER', points: '-1' },
      ]),
    ).toBe(1.5);
  });
});

describe('validateQuestionEdit, MATCHING', () => {
  const edit = (value: Partial<DraftQuestionForm>): DraftQuestionForm => ({
    statement: STATEMENT,
    pairs,
    ...value,
  });

  it('accepts two complete pairs', () => {
    expect(validateQuestionEdit('MATCHING', edit({}))).toEqual([]);
  });

  it('asks for 2 to 8 pairs', () => {
    expect(validateQuestionEdit('MATCHING', edit({ pairs: [pairs[0]] }))).toContain(
      'Tiene que haber entre 2 y 8 pares.',
    );
    const nine = Array.from({ length: 9 }, (_, i) => ({ left: `L${i}`, right: `R${i}` }));
    expect(validateQuestionEdit('MATCHING', edit({ pairs: nine }))).toContain(
      'Tiene que haber entre 2 y 8 pares.',
    );
  });

  it('asks for both sides of every pair', () => {
    expect(
      validateQuestionEdit('MATCHING', edit({ pairs: [pairs[0], { left: 'Cola', right: ' ' }] })),
    ).toContain('Completá los dos lados de cada par.');
  });

  it('does not take the same item twice on one side, without telling capitals apart', () => {
    expect(
      validateQuestionEdit(
        'MATCHING',
        edit({ pairs: [pairs[0], { left: 'pila', right: 'Otra definición' }] }),
      ),
    ).toContain('Los elementos de cada lado tienen que ser distintos entre sí.');
  });

  it('caps each side at 200 characters', () => {
    expect(
      validateQuestionEdit(
        'MATCHING',
        edit({ pairs: [pairs[0], { left: 'Cola', right: 'x'.repeat(201) }] }),
      ),
    ).toContain('Cada elemento admite hasta 200 caracteres.');
  });
});

describe('validateQuestionEdit, ORDERING', () => {
  it('accepts three different items', () => {
    expect(validateQuestionEdit('ORDERING', { statement: STATEMENT, orderedItems: items })).toEqual(
      [],
    );
  });

  it('asks for 3 to 8 items, all of them complete and different', () => {
    const errors = validateQuestionEdit('ORDERING', {
      statement: STATEMENT,
      orderedItems: ['Uno', ' uno '],
    });

    expect(errors).toContain('Tiene que haber entre 3 y 8 elementos para ordenar.');
    expect(errors).toContain('Los elementos tienen que ser distintos entre sí.');
    expect(
      validateQuestionEdit('ORDERING', { statement: STATEMENT, orderedItems: [...items, ''] }),
    ).toContain('Completá todos los elementos.');
  });
});

describe('validateQuestionEdit, MISSING_WORD', () => {
  const text = 'Las operaciones básicas de una pila son apilar y ___.';
  const gaps = [{ options: ['desapilar', 'encolar', 'ordenar'], correctIndex: 0 }];

  it('accepts one gap with its options and the correct one', () => {
    expect(validateQuestionEdit('MISSING_WORD', { statement: STATEMENT, text, gaps })).toEqual([]);
  });

  it('counts long underscores and isolated double underscores as one blank, leaving _id as plain text', () => {
    const customText = 'El campo ______ se llama _id y vale __.';
    const customGaps = [
      { options: ['nombre', 'clave'], correctIndex: 0 },
      { options: ['1', '2'], correctIndex: 0 },
    ];

    expect(
      validateQuestionEdit('MISSING_WORD', {
        statement: STATEMENT,
        text: customText,
        gaps: customGaps,
      }),
    ).toEqual([]);
  });

  it('asks for the text length and at least one ___', () => {
    const errors = validateQuestionEdit('MISSING_WORD', {
      statement: STATEMENT,
      text: 'Corto',
      gaps: [],
    });

    expect(errors).toContain('El texto tiene que tener entre 10 y 500 caracteres.');
    expect(errors).toContain('El texto tiene que tener entre 1 y 5 espacios marcados con ___.');
  });

  it('says when the text and the gaps do not match', () => {
    expect(
      validateQuestionEdit('MISSING_WORD', {
        statement: STATEMENT,
        text: `${text} Y también ___.`,
        gaps,
      }),
    ).toContain('El texto tiene 2 espacios marcados con ___ y hay 1 definidos.');
  });

  it('names the gap of each problem', () => {
    const errors = validateQuestionEdit('MISSING_WORD', {
      statement: STATEMENT,
      text,
      gaps: [{ options: ['desapilar', 'Desapilar'] }],
    });

    expect(errors).toContain('Espacio 1: Las opciones tienen que ser distintas entre sí.');
    expect(errors).toContain('Espacio 1: Marcá cuál es la opción correcta.');
  });

  it('asks for 2 to 4 complete options in a gap', () => {
    expect(
      validateQuestionEdit('MISSING_WORD', {
        statement: STATEMENT,
        text,
        gaps: [{ options: ['desapilar'], correctIndex: 0 }],
      }),
    ).toContain('Espacio 1: Tiene que tener entre 2 y 4 opciones completas.');
  });
});

describe('validateQuestionEdit, NUMERIC', () => {
  it('accepts a value with a comma and a margin of 0', () => {
    expect(
      validateQuestionEdit('NUMERIC', {
        statement: STATEMENT,
        expectedValue: '0,75',
        tolerance: '0',
      }),
    ).toEqual([]);
  });

  it('asks for a number and a margin that is not negative', () => {
    const errors = validateQuestionEdit('NUMERIC', {
      statement: STATEMENT,
      expectedValue: 'dos',
      tolerance: '-1',
    });

    expect(errors).toEqual([
      'El valor esperado tiene que ser un número.',
      'El margen tiene que ser un número mayor o igual a 0.',
    ]);
  });
});

describe('validateQuestionEdit, CLOZE', () => {
  const edit = (blanks: DraftBlankForm[], text = clozeText): DraftQuestionForm => ({
    statement: STATEMENT,
    text,
    blanks,
  });

  it('accepts a word, a number and a multiple choice blank', () => {
    expect(validateQuestionEdit('CLOZE', edit(clozeBlanks))).toEqual([]);
  });

  it('counts long underscores and isolated double underscores as one blank, leaving _id as plain text', () => {
    const customText = 'El campo ______ se llama _id y vale __.';

    expect(
      validateQuestionEdit('CLOZE', edit([clozeBlanks[0], clozeBlanks[1]], customText)),
    ).toEqual([]);
  });

  it('asks for 2 to 5 blanks', () => {
    expect(
      validateQuestionEdit(
        'CLOZE',
        edit([clozeBlanks[0]], 'Una tabla hash se ___ cuando se llena.'),
      ),
    ).toContain('El texto tiene que tener entre 2 y 5 espacios marcados con ___.');
  });

  it('checks each blank by its own type and names it', () => {
    const errors = validateQuestionEdit(
      'CLOZE',
      edit([
        { type: 'SHORT_ANSWER', points: '1', expectedAnswer: 'dos palabras' },
        { type: 'NUMERIC', points: '0', expectedValue: '', tolerance: '0' },
        { type: 'MULTIPLE_CHOICE', points: '1,555', options: ['a', 'b'], correctOptionIndex: 0 },
      ]),
    );

    expect(errors).toEqual([
      'Espacio 1: La respuesta tiene que ser una sola palabra, sin espacios.',
      'Espacio 2: Los puntos tienen que ser un número mayor que 0, con hasta 2 decimales.',
      'Espacio 2: El valor esperado tiene que ser un número.',
      'Espacio 3: Los puntos tienen que ser un número mayor que 0, con hasta 2 decimales.',
      'Espacio 3: Completá las 4 opciones.',
    ]);
  });

  it.each(['0.000000000001', '1,001', '0.105'])(
    'does not take %j points, with more than two decimals',
    points => {
      expect(
        validateQuestionEdit(
          'CLOZE',
          edit([{ ...clozeBlanks[0], points }, clozeBlanks[1]], 'Se ___ cuando supera ___.'),
        ),
      ).toContain(
        'Espacio 1: Los puntos tienen que ser un número mayor que 0, con hasta 2 decimales.',
      );
    },
  );

  it.each(['0,5', '2', '1.25'])('takes %j points', points => {
    expect(
      validateQuestionEdit(
        'CLOZE',
        edit([{ ...clozeBlanks[0], points }, clozeBlanks[1]], 'Se ___ cuando supera ___.'),
      ),
    ).toEqual([]);
  });
});

describe('editOf and toQuestionEdit for the new types', () => {
  it('MATCHING copies the pairs and trims them when sending', () => {
    const source = question({ type: 'MATCHING', pairs });
    const form = editOf(source);
    form.pairs![0].left = '  Pila  ';

    expect(source.pairs![0].left).toBe('Pila');
    expect(toQuestionEdit('MATCHING', form)).toEqual({ statement: STATEMENT, pairs });
  });

  it('ORDERING keeps the right order', () => {
    expect(
      toQuestionEdit('ORDERING', editOf(question({ type: 'ORDERING', orderedItems: items }))),
    ).toEqual({ statement: STATEMENT, orderedItems: items });
  });

  it('MISSING_WORD sends the text and the gaps', () => {
    const gaps = [{ options: ['desapilar', 'encolar'], correctIndex: 1 }];

    expect(
      toQuestionEdit(
        'MISSING_WORD',
        editOf(question({ type: 'MISSING_WORD', text: 'Apilar y ___ son básicas.', gaps })),
      ),
    ).toEqual({ statement: STATEMENT, text: 'Apilar y ___ son básicas.', gaps });
  });

  it('MISSING_WORD normalizes typed blanks to canonical ___ when sending the edit', () => {
    const gaps = [{ options: ['desapilar', 'encolar'], correctIndex: 1 }];

    expect(
      toQuestionEdit(
        'MISSING_WORD',
        editOf(
          question({
            type: 'MISSING_WORD',
            text: 'Apilar y ______ son básicas en _id.',
            gaps,
          }),
        ),
      ),
    ).toEqual({ statement: STATEMENT, text: 'Apilar y ___ son básicas en _id.', gaps });
  });

  it('NUMERIC edits the numbers as text and sends them as numbers', () => {
    const form = editOf(question({ type: 'NUMERIC', expectedValue: 2, tolerance: 0 }));

    expect(form).toEqual({ statement: STATEMENT, expectedValue: '2', tolerance: '0' });
    expect(toQuestionEdit('NUMERIC', { ...form, expectedValue: '0,5' })).toEqual({
      statement: STATEMENT,
      expectedValue: 0.5,
      tolerance: 0,
    });
  });

  it.each([0.0000001, 1e21, -2.5, 1e-21, 1.2345e-25, -3.5e22, 0.1])(
    'NUMERIC edits %d in plain digits and an unchanged edition stays valid',
    value => {
      const form = editOf(
        question({ type: 'NUMERIC', expectedValue: value, tolerance: 0.0000001 }),
      );

      expect(form.expectedValue).not.toContain('e');
      expect(validateQuestionEdit('NUMERIC', form)).toEqual([]);
      expect(toQuestionEdit('NUMERIC', form)).toMatchObject({
        expectedValue: value,
        tolerance: 0.0000001,
      });
    },
  );

  it('CLOZE sends every blank with its type, its points and only the fields of its type', () => {
    const edit = toQuestionEdit('CLOZE', {
      statement: STATEMENT,
      text: clozeText,
      blanks: [
        { ...clozeBlanks[0], options: ['sobra'] },
        clozeBlanks[1],
        { ...clozeBlanks[2], expectedAnswer: 'sobra' },
      ],
    });

    expect(edit.blanks).toEqual([
      { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'redimensiona' },
      { type: 'NUMERIC', points: 1, expectedValue: 0.75, tolerance: 0 },
      {
        type: 'MULTIPLE_CHOICE',
        points: 2,
        options: ['encadenamiento', 'recursión', 'ordenamiento', 'herencia'],
        correctOptionIndex: 0,
      },
    ]);
  });

  it('CLOZE normalizes typed blanks to canonical ___ when sending the edit', () => {
    const edit = toQuestionEdit('CLOZE', {
      statement: STATEMENT,
      text: 'Una lista ______ se identifica con _id y tiene __ nodos.',
      blanks: [clozeBlanks[0], clozeBlanks[1]],
    });

    expect(edit.text).toBe('Una lista ___ se identifica con _id y tiene ___ nodos.');
  });

  it('CLOZE starts editing from the blanks of the draft, with the numbers as text', () => {
    const form = editOf(
      question({
        type: 'CLOZE',
        text: clozeText,
        blanks: [
          { type: 'NUMERIC', points: 1, expectedValue: 0.75, tolerance: 0 },
          { type: 'SHORT_ANSWER', points: 1.5, expectedAnswer: 'redimensiona' },
        ],
      }),
    );

    expect(form.blanks).toEqual([
      { type: 'NUMERIC', points: '1', expectedValue: '0.75', tolerance: '0' },
      { type: 'SHORT_ANSWER', points: '1.5', expectedAnswer: 'redimensiona' },
    ]);
  });

  it('a question that could not be generated starts with empty lists, not undefined', () => {
    expect(editOf(question({ type: 'CLOZE', generationFailed: true }))).toEqual({
      statement: STATEMENT,
      text: '',
      blanks: [],
    });
  });
});

describe('gaps and blanks follow the ___ of the text', () => {
  it('keeps the gaps there are, adds empty ones and drops the last ones', () => {
    const first = { options: ['a', 'b'], correctIndex: 1 };

    expect(resizeGaps([first], 'Uno ___ y dos ___.')).toEqual([first, { options: ['', ''] }]);
    expect(resizeGaps([first, { options: ['c', 'd'] }], 'Solo ___.')).toEqual([first]);
  });

  it('counts long underscores and isolated double underscores as one blank, leaving _id as plain text', () => {
    const text = 'El campo ______ se llama _id y vale __.';

    expect(resizeGaps([], text)).toHaveLength(2);
    expect(resizeBlanks([], text)).toHaveLength(2);
  });

  it('a new blank is a single word worth 1 point, as the generator writes them', () => {
    expect(resizeBlanks([clozeBlanks[0]], 'Uno ___ y dos ___.')).toEqual([
      clozeBlanks[0],
      { type: 'SHORT_ANSWER', points: '1', expectedAnswer: '' },
    ]);
  });

  it('changing the type of a blank keeps its points and empties the new fields', () => {
    expect(changeBlankType(clozeBlanks[0], 'MULTIPLE_CHOICE')).toEqual({
      type: 'MULTIPLE_CHOICE',
      points: '1',
      options: ['', '', '', ''],
    });
    expect(changeBlankType(clozeBlanks[2], 'NUMERIC')).toEqual({
      type: 'NUMERIC',
      points: '2',
      expectedValue: '',
      tolerance: '0',
    });
    expect(changeBlankType(clozeBlanks[1], 'NUMERIC')).toBe(clozeBlanks[1]);
  });
});
