import { describe, expect, it, vi } from 'vitest';

import { TestCard } from '../cards/test-card.model';
import {
  freeMethodsByClass,
  generateSampleCsv,
  generateSampleJson,
  parseImportText,
} from './parse-import';

const MOCK_CLASSES: Record<string, readonly string[]> = {
  'ar.edu.utn.SumaTest': ['testSumaPositivos', 'testSumaCero', 'testSumaNegativos'],
  'ar.edu.utn.RestaTest': ['testRestaPositivos', 'testRestaNegativos'],
};

function createExistingCard(overrides: Partial<TestCard> = {}): TestCard {
  return {
    uid: 'c-1',
    typeId: 'methods',
    name: 'Suma existente',
    id: 'suma-existente',
    idEdited: false,
    points: 30,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'ar.edu.utn.SumaTest',
    methods: ['testSumaPositivos'],
    collapsed: false,
    ref: 'ref-suma',
    ...overrides,
  };
}

describe('parseImportText', () => {
  it('does not treat an incomplete methods card with empty methods as claiming the whole class', () => {
    const existing = [
      createExistingCard({
        typeId: 'methods',
        className: 'ar.edu.utn.SumaTest',
        methods: [],
      }),
    ];

    const json = JSON.stringify({
      pruebas: [
        {
          nombre: 'Importada',
          clase: 'ar.edu.utn.SumaTest',
          metodos: ['testSumaPositivos'],
          puntos: 10,
        },
      ],
    });

    const result = parseImportText(json, MOCK_CLASSES, existing);
    expect(result.errorCount).toBe(0);
    expect(result.validCount).toBe(1);
    expect(freeMethodsByClass(MOCK_CLASSES, existing)['ar.edu.utn.SumaTest']).toEqual([
      'testSumaPositivos',
      'testSumaCero',
      'testSumaNegativos',
    ]);
  });

  it('does not unclaim methods of an existing card if the update row fails with overlap', () => {
    const cardA = createExistingCard({
      uid: 'c-a',
      typeId: 'class',
      name: 'Card A Whole Class',
      className: 'ar.edu.utn.SumaTest',
      methods: [],
      ref: 'ref-a',
    });
    const cardB = createExistingCard({
      uid: 'c-b',
      typeId: 'methods',
      name: 'Card B Other Class',
      className: 'ar.edu.utn.RestaTest',
      methods: ['testRestaPositivos'],
      ref: 'ref-b',
    });

    const json = JSON.stringify([
      {
        ref: 'ref-a',
        nombre: 'Fila 1 Actualiza A hacia metodo ocupado de B',
        clase: 'ar.edu.utn.RestaTest',
        metodos: ['testRestaPositivos'],
        puntos: 10,
      },
      {
        nombre: 'Fila 2 Nueva prueba usando metodo de SumaTest',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaCero'],
        puntos: 10,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [cardA, cardB]);
    expect(result.rows[0].errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.overlaps',
      params: { owner: 'Card B Other Class', methods: 'testRestaPositivos' },
    });
    expect(result.rows[1].errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.overlaps',
      params: { owner: 'Card A Whole Class', methods: 'testSumaCero' },
    });
  });

  it('rejects binary file containing null character', () => {
    const result = parseImportText('nombre,clase\0bad', MOCK_CLASSES, []);
    expect(result.parseError).toEqual({ key: 'autoGrading.listTools.importErrors.notText' });
    expect(result.rows).toHaveLength(0);
  });

  it('rejects empty text or whitespace with BOM', () => {
    const result = parseImportText('\uFEFF   \n\r\n', MOCK_CLASSES, []);
    expect(result.parseError).toEqual({ key: 'autoGrading.listTools.importErrors.fileEmpty' });
  });

  it('rejects invalid JSON syntax', () => {
    const result = parseImportText('{ pruebas: [ }', MOCK_CLASSES, []);
    expect(result.parseError?.key).toBe('autoGrading.listTools.importErrors.jsonInvalid');
    expect(result.parseError?.params?.['detail']).toBeUndefined();
  });

  it('tells the line and column where an invalid JSON breaks', () => {
    const result = parseImportText('{\n  "pruebas": [\n    {oops', MOCK_CLASSES, []);

    expect(result.parseError).toEqual({
      key: 'autoGrading.listTools.importErrors.jsonInvalid',
      params: { line: 3, column: 6 },
    });
  });

  it('adjusts column correctly in Firefox regex when line 1 has leading spaces', () => {
    const parse = vi.spyOn(JSON, 'parse').mockImplementation(() => {
      throw new Error(
        'JSON.parse: unexpected non-whitespace character after JSON data at line 1 column 6 of the JSON data',
      );
    });

    const result = parseImportText('    { oops', MOCK_CLASSES, []);
    parse.mockRestore();

    expect(result.parseError).toEqual({
      key: 'autoGrading.listTools.importErrors.jsonInvalid',
      params: { line: 1, column: 10 },
    });
  });

  it('never passes the message of the browser to the person when the position is unknown', () => {
    const parse = vi.spyOn(JSON, 'parse').mockImplementation(() => {
      throw new Error('Unexpected token in the browser language');
    });

    const result = parseImportText('{ "pruebas": [] }', MOCK_CLASSES, []);
    parse.mockRestore();

    expect(result.parseError).toEqual({
      key: 'autoGrading.listTools.importErrors.jsonInvalidNoPosition',
    });
  });

  it('rejects JSON without array or pruebas key', () => {
    const result = parseImportText('{"foo": "bar"}', MOCK_CLASSES, []);
    expect(result.parseError).toEqual({ key: 'autoGrading.listTools.importErrors.wrongShape' });
  });

  it('rejects JSON with empty list', () => {
    const result = parseImportText('{"pruebas": []}', MOCK_CLASSES, []);
    expect(result.parseError).toEqual({ key: 'autoGrading.listTools.importErrors.noTests' });
  });

  it('reportsAClassNamedLikeAnObjectPropertyAsMissingInsteadOfFailing', () => {
    for (const className of ['constructor', '__proto__', 'toString']) {
      const csv = `nombre,clase,metodos,puntos\nPrueba,${className},testSumaCero,20`;

      const result = parseImportText(csv, MOCK_CLASSES, []);

      expect(result.parseError).toBeNull();
      expect(result.rows[0].errors[0]).toEqual({
        key: 'autoGrading.listTools.importErrors.classMissing',
        params: { classLabel: 'Clase de test', className },
      });
    }
  });

  it('readsTheClassNameColumnOfACsvWhateverItsCase', () => {
    const csv = 'name,className,methods,points\nPrueba,ar.edu.utn.SumaTest,testSumaCero,20';

    const result = parseImportText(csv, MOCK_CLASSES, []);

    expect(result.rows[0].errors).toEqual([]);
    expect(result.rows[0].className).toBe('ar.edu.utn.SumaTest');
  });

  it('rejects CSV without nombre in header', () => {
    const csv = 'clase,metodos,puntos\nar.edu.utn.SumaTest,testSumaPositivos,20';
    const result = parseImportText(csv, MOCK_CLASSES, []);
    expect(result.parseError).toEqual({
      key: 'autoGrading.listTools.importErrors.csvNoNameColumn',
    });
  });

  it('correctly parses valid JSON with pruebas wrapper', () => {
    const json = JSON.stringify({
      pruebas: [
        {
          ref: 'p1',
          nombre: 'Prueba de suma',
          clase: 'ar.edu.utn.SumaTest',
          metodos: ['testSumaCero'],
          puntos: 20,
          puntaje: 'proporcional',
          visibilidad: 'detalle',
        },
      ],
    });
    const result = parseImportText(json, MOCK_CLASSES, []);
    expect(result.parseError).toBeNull();
    expect(result.rows).toHaveLength(1);
    expect(result.rows[0].errors).toHaveLength(0);
    expect(result.rows[0].name).toBe('Prueba de suma');
    expect(result.rows[0].points).toBe(20);
    expect(result.rows[0].scoring).toBe('proportional');
    expect(result.rows[0].visibility).toBe('tests');
    expect(result.validCount).toBe(1);
    expect(result.newCount).toBe(1);
    expect(result.updateCount).toBe(0);
  });

  it('accepts a weight from 1 to 100 and rejects 101 as a bad weight', () => {
    const row = (puntos: number): Record<string, unknown> => ({
      nombre: 'Prueba',
      clase: 'ar.edu.utn.SumaTest',
      metodos: ['testSumaCero'],
      puntos,
    });
    const parse = (puntos: number): readonly unknown[] =>
      parseImportText(JSON.stringify([row(puntos)]), MOCK_CLASSES, []).rows[0].errors;

    expect(parse(100)).toHaveLength(0);
    expect(parse(101)).toContainEqual({ key: 'autoGrading.listTools.importErrors.badPoints' });
  });

  it('accepts up to 5 decimals in a weight and rejects more, 0 and non-numbers', () => {
    const parse = (puntos: unknown): readonly unknown[] =>
      parseImportText(
        JSON.stringify([
          { nombre: 'Prueba', clase: 'ar.edu.utn.SumaTest', metodos: ['testSumaCero'], puntos },
        ]),
        MOCK_CLASSES,
        [],
      ).rows[0].errors;
    const bad = { key: 'autoGrading.listTools.importErrors.badPoints' };

    expect(parse(33.33)).toHaveLength(0);
    expect(parse(20)).toHaveLength(0);
    expect(parse(33.33333)).toHaveLength(0);
    expect(parse(33.333333)).toContainEqual(bad);
    expect(parse(0)).toContainEqual(bad);
    expect(parse(101)).toContainEqual(bad);
    expect(parse('abc')).toContainEqual(bad);
  });

  it('correctly parses valid JSON with array at root', () => {
    const json = JSON.stringify([
      {
        nombre: 'Prueba resta',
        clase: 'ar.edu.utn.RestaTest',
        metodos: ['testRestaPositivos'],
        puntos: 50,
      },
    ]);
    const result = parseImportText(json, MOCK_CLASSES, []);
    expect(result.parseError).toBeNull();
    expect(result.validCount).toBe(1);
    expect(result.rows[0].scoring).toBe('proportional');
    expect(result.rows[0].visibility).toBe('tests');
  });

  it('parses CSV with quotes, commas in name, BOM, and CRLF', () => {
    const csv =
      '\uFEFF"ref","nombre","clase","metodos","puntos","puntaje","visibilidad"\r\n' +
      '"ref-1","Suma, básica con ""comillas""","ar.edu.utn.SumaTest","testSumaCero;testSumaNegativos","30","todo_o_nada","estado"\r\n';
    const result = parseImportText(csv, MOCK_CLASSES, []);
    expect(result.parseError).toBeNull();
    expect(result.rows).toHaveLength(1);
    const row = result.rows[0];
    expect(row.errors).toHaveLength(0);
    expect(row.ref).toBe('ref-1');
    expect(row.name).toBe('Suma, básica con "comillas"');
    expect(row.methods).toEqual(['testSumaCero', 'testSumaNegativos']);
    expect(row.scoring).toBe('all_or_nothing');
    expect(row.visibility).toBe('status');
  });

  it('validates invalid row fields and produces clear errors', () => {
    const json = JSON.stringify([
      {
        ref: 'r1',
        nombre: '',
        clase: 'ClaseInexistente',
        metodos: [],
        puntos: 0,
        puntaje: 'invalido',
        visibilidad: 'invalida',
      },
      {
        ref: 'r1',
        nombre: 'Repetida',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testNoExiste'],
        puntos: 2.555555,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [], 'Clase de test');
    expect(result.rows).toHaveLength(2);

    const r1 = result.rows[0];
    expect(r1.errors).toContainEqual({ key: 'autoGrading.listTools.importErrors.missingName' });
    expect(r1.errors).toContainEqual({ key: 'autoGrading.listTools.importErrors.badPoints' });
    expect(r1.errors).toContainEqual({ key: 'autoGrading.listTools.importErrors.badScoring' });
    expect(r1.errors).toContainEqual({ key: 'autoGrading.listTools.importErrors.badVisibility' });
    expect(r1.errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.classMissing',
      params: { classLabel: 'Clase de test', className: 'ClaseInexistente' },
    });

    const r2 = result.rows[1];
    expect(r2.errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.repeatedRef',
      params: { ref: 'r1' },
    });
    expect(r2.errors).toContainEqual({ key: 'autoGrading.listTools.importErrors.badPoints' });
    expect(r2.errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.unknownMethods',
      params: { className: 'ar.edu.utn.SumaTest', methods: 'testNoExiste' },
    });
  });

  it('detects method overlaps with existing tests in the repo', () => {
    const existing = createExistingCard({
      name: 'Existente',
      className: 'ar.edu.utn.SumaTest',
      methods: ['testSumaPositivos'],
    });

    const json = JSON.stringify([
      {
        nombre: 'Nueva suma',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaPositivos', 'testSumaCero'],
        puntos: 10,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [existing]);
    expect(result.rows[0].errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.overlaps',
      params: { owner: 'Existente', methods: 'testSumaPositivos' },
    });
  });

  it('refuses methods of a class that an existing whole-class test already selects', () => {
    const wholeClass = createExistingCard({
      typeId: 'class',
      name: 'Toda la suma',
      className: 'ar.edu.utn.SumaTest',
      methods: [],
      ref: undefined,
    });
    const json = JSON.stringify([
      { nombre: 'Un metodo', clase: 'ar.edu.utn.SumaTest', metodos: ['testSumaCero'], puntos: 10 },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [wholeClass]);

    expect(result.rows[0].errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.overlaps',
      params: { owner: 'Toda la suma', methods: 'testSumaCero' },
    });
    expect(result.validCount).toBe(0);
  });

  it('lets a row update the whole-class test it points to with its own methods', () => {
    const wholeClass = createExistingCard({
      typeId: 'class',
      className: 'ar.edu.utn.SumaTest',
      methods: [],
    });
    const json = JSON.stringify([
      {
        ref: 'ref-suma',
        nombre: 'Ahora por metodos',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaCero'],
        puntos: 10,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [wholeClass]);

    expect(result.rows[0].errors).toEqual([]);
    expect(result.updateCount).toBe(1);
  });

  it('detects method overlaps between two rows in the same file', () => {
    const json = JSON.stringify([
      {
        nombre: 'Primera',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaCero'],
        puntos: 10,
      },
      {
        nombre: 'Segunda',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaCero', 'testSumaNegativos'],
        puntos: 10,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, []);
    expect(result.rows[0].errors).toHaveLength(0);
    expect(result.rows[1].errors).toContainEqual({
      key: 'autoGrading.listTools.importErrors.overlaps',
      params: { owner: 'Primera', methods: 'testSumaCero' },
    });
  });

  it('allows idempotent reimporting when matching existing card by ref', () => {
    const existing = createExistingCard({
      ref: 'ref-suma',
      name: 'Suma antigua',
      className: 'ar.edu.utn.SumaTest',
      methods: ['testSumaPositivos', 'testSumaCero'],
    });

    const json = JSON.stringify([
      {
        ref: 'ref-suma',
        nombre: 'Suma actualizada',
        clase: 'ar.edu.utn.SumaTest',
        metodos: ['testSumaPositivos'],
        puntos: 50,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, [existing]);
    expect(result.rows[0].errors).toHaveLength(0);
    expect(result.rows[0].existingCardUid).toBe('c-1');
    expect(result.updateCount).toBe(1);
    expect(result.newCount).toBe(0);
  });

  it('enforces 100 test cap', () => {
    const existingCards = Array.from({ length: 99 }, (_, i) =>
      createExistingCard({ uid: `c-${i}`, id: `test-${i}`, ref: `r-${i}` }),
    );

    const json = JSON.stringify([
      {
        nombre: 'Prueba 100',
        clase: 'ar.edu.utn.RestaTest',
        metodos: ['testRestaPositivos'],
        puntos: 10,
      },
      {
        nombre: 'Prueba 101',
        clase: 'ar.edu.utn.RestaTest',
        metodos: ['testRestaNegativos'],
        puntos: 10,
      },
    ]);

    const result = parseImportText(json, MOCK_CLASSES, existingCards);
    expect(result.parseError).toEqual({
      key: 'autoGrading.listTools.importErrors.tooMany',
      params: { total: 101, max: 100 },
    });
  });

  it('generates downloadable JSON and CSV templates', () => {
    const jsonTpl = generateSampleJson(MOCK_CLASSES);
    const parsed = JSON.parse(jsonTpl) as { pruebas: unknown[] };
    expect(parsed.pruebas.length).toBeGreaterThan(0);

    const csvTpl = generateSampleCsv(MOCK_CLASSES);
    expect(csvTpl).toContain('ref,nombre,clase,metodos,puntos,puntaje,visibilidad');
  });

  it('omits ref suma-basica in template if an existing card already uses ref or id suma-basica', () => {
    const existingWithRef = [createExistingCard({ ref: 'suma-basica', id: 'otra-cosa' })];
    const jsonWithRef = JSON.parse(generateSampleJson(MOCK_CLASSES, existingWithRef)) as {
      pruebas: { ref?: string }[];
    };
    expect(jsonWithRef.pruebas[0].ref).toBeUndefined();

    const csvWithRef = generateSampleCsv(MOCK_CLASSES, existingWithRef);
    expect(csvWithRef).not.toContain('suma-basica,Suma básica');
    expect(csvWithRef).toContain(',Suma básica');

    const existingWithId = [createExistingCard({ ref: undefined, id: 'suma-basica' })];
    const jsonWithId = JSON.parse(generateSampleJson(MOCK_CLASSES, existingWithId)) as {
      pruebas: { ref?: string }[];
    };
    expect(jsonWithId.pruebas[0].ref).toBeUndefined();

    const csvWithId = generateSampleCsv(MOCK_CLASSES, existingWithId);
    expect(csvWithId).not.toContain('suma-basica,Suma básica');
    expect(csvWithId).toContain(',Suma básica');
  });

  it('fills the templates with methods that no test uses yet, so they import without errors', () => {
    const existing = [
      createExistingCard({
        typeId: 'class',
        className: 'ar.edu.utn.SumaTest',
        methods: [],
        ref: undefined,
      }),
      createExistingCard({
        uid: 'c-2',
        className: 'ar.edu.utn.RestaTest',
        methods: ['testRestaPositivos'],
        ref: undefined,
      }),
    ];

    for (const template of [
      generateSampleJson(MOCK_CLASSES, existing),
      generateSampleCsv(MOCK_CLASSES, existing),
    ]) {
      const result = parseImportText(template, MOCK_CLASSES, existing);
      expect(result.errorCount).toBe(0);
      expect(result.validCount).toBeGreaterThan(0);
      expect(result.rows.every(row => row.className === 'ar.edu.utn.RestaTest')).toBe(true);
    }
  });

  it('lists the classes that still have a method no test uses', () => {
    const existing = [
      createExistingCard({
        typeId: 'class',
        className: 'ar.edu.utn.SumaTest',
        methods: [],
      }),
      createExistingCard({
        uid: 'c-2',
        className: 'ar.edu.utn.RestaTest',
        methods: ['testRestaPositivos'],
      }),
    ];

    expect(freeMethodsByClass(MOCK_CLASSES, existing)).toEqual({
      'ar.edu.utn.RestaTest': ['testRestaNegativos'],
    });
    expect(
      freeMethodsByClass(MOCK_CLASSES, [
        ...existing,
        createExistingCard({
          uid: 'c-3',
          className: 'ar.edu.utn.RestaTest',
          methods: ['testRestaNegativos'],
        }),
      ]),
    ).toEqual({});
  });
});
