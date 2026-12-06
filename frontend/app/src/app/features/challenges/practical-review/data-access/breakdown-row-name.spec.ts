import { describe, expect, it } from 'vitest';

import { englishI18n, spanishI18n, type FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import type { BreakdownRow } from './attempt-feedback.rules';
import {
  breakdownRowName,
  humanizeCriterionId,
  rowNamers,
  type RowNamers,
} from './breakdown-row-name';

const row = (patch: Partial<BreakdownRow>): BreakdownRow =>
  ({ id: 'x', label: null, ...patch }) as BreakdownRow;

const dimensionName = (dimension: string): string => `dim:${dimension}`;
const stubNamers: RowNamers = { dimensionName, criterionName: () => null };

describe('breakdownRowName', () => {
  it('keeps a name somebody gave the row', () => {
    expect(breakdownRowName(row({ id: 'quality', label: 'Calidad' }), stubNamers)).toBe('Calidad');
  });

  it('names an engine dimension row through the dictionary', () => {
    expect(breakdownRowName(row({ id: 'STYLE', dimension: 'STYLE' }), stubNamers)).toBe(
      'dim:STYLE',
    );
  });

  it('names a plan item that is an engine dimension through the dictionary', () => {
    expect(breakdownRowName(row({ id: 'correctness', label: 'correctness' }), stubNamers)).toBe(
      'dim:CORRECTNESS',
    );
  });

  it('says any other bare id in words', () => {
    expect(
      breakdownRowName(
        row({ id: 'inheritance_polymorphism', label: 'inheritance_polymorphism' }),
        stubNamers,
      ),
    ).toBe('Inheritance polymorphism');
  });

  describe('with the real dictionaries', () => {
    const name = (port: FakeI18nPort, id: string, label: string | null = id): string =>
      breakdownRowName(row({ id, label }), rowNamers(port));

    it('names every built-in criterion in Spanish', () => {
      const es = spanishI18n();
      expect(name(es, 'short_functions')).toBe('Funciones cortas y simples');
      expect(name(es, 'clear_naming')).toBe('Nombres claros y convenciones');
      expect(name(es, 'inheritance_polymorphism')).toBe('Herencia y polimorfismo');
      expect(name(es, 'project_structure')).toBe('Estructura del proyecto');
      expect(name(es, 'student_tests')).toBe('Pruebas escritas por el alumno');
    });

    it('names a built-in criterion in English under the English language', () => {
      const en = englishI18n();
      expect(name(en, 'short_functions')).toBe('Short and simple functions');
      expect(name(en, 'no_debug_code')).toBe('No debugging code');
    });

    it('keeps naming an engine dimension through the dimension dictionary', () => {
      expect(name(spanishI18n(), 'correctness')).toBe('Correctitud');
    });

    it('falls back to the humanized id for a criterion the teacher defined', () => {
      expect(name(spanishI18n(), 'deteccion_de_la_palabra_bombazo')).toBe(
        'Deteccion de la palabra bombazo',
      );
    });

    it('resolves an upper-case or hyphenated id to the catalog name', () => {
      expect(name(spanishI18n(), 'Short-Functions')).toBe('Funciones cortas y simples');
      expect(name(spanishI18n(), 'NO_DEBUG_CODE')).toBe('Sin código de depuración');
    });

    it('lets a name the correction gave win over the dictionary', () => {
      expect(name(spanishI18n(), 'short_functions', 'Mis funciones')).toBe('Mis funciones');
    });
  });
});

describe('humanizeCriterionId', () => {
  it('turns separators into spaces and capitalizes the first word', () => {
    expect(humanizeCriterionId('short_functions')).toBe('Short functions');
    expect(humanizeCriterionId('quiero-queque')).toBe('Quiero queque');
    expect(humanizeCriterionId('')).toBe('');
  });
});
