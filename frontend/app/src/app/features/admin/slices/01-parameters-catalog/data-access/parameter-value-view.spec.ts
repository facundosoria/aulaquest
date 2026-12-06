import '@angular/compiler';
import { describe, expect, it } from 'vitest';
import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PARAMETER_VALUE_DISPLAY } from './parameter-value-labels';
import {
  buildParameterValueView as buildWith,
  orderKeys,
  ParameterValueView,
} from './parameter-value-view';

/** The view in Spanish, which is what most of these cases assert. */
function buildParameterValueView(parameterKey: string | null, value: unknown): ParameterValueView {
  return buildWith(parameterKey, value, spanishI18n());
}

/** Texts of an `entries` view as "label text", in display order. */
function entryTexts(view: ParameterValueView): string[] {
  if (view.kind !== 'entries') {
    throw new Error(`Expected an entries view but got ${view.kind}`);
  }
  return view.entries.map(
    entry => `${entry.label} ${entry.text}${entry.unit ? ` ${entry.unit}` : ''}`,
  );
}

describe('buildParameterValueView', () => {
  describe('missing values', () => {
    it('should be empty for null', () => {
      expect(buildParameterValueView('PAR-03', null)).toEqual({ kind: 'empty' });
    });

    it('should be empty for undefined', () => {
      expect(buildParameterValueView('PAR-03', undefined)).toEqual({ kind: 'empty' });
    });
  });

  describe('single values', () => {
    it('should add the sign and unit of the parameter to a number', () => {
      expect(buildParameterValueView('PAR-04', 15)).toEqual({
        kind: 'scalar',
        text: '±15',
        unit: '%',
      });
    });

    it('should add only the unit when the parameter has no sign', () => {
      expect(buildParameterValueView('PAR-16', 5)).toEqual({
        kind: 'scalar',
        text: '5',
        unit: 'años',
      });
    });

    it('should show a bare number when the parameter has no documented unit', () => {
      expect(buildParameterValueView('PAR-99', 7)).toEqual({ kind: 'scalar', text: '7' });
    });

    it('should show a bare number when the key is unknown', () => {
      expect(buildParameterValueView(null, 7)).toEqual({ kind: 'scalar', text: '7' });
    });

    it('should show a text as it is, without unit', () => {
      expect(buildParameterValueView('PAR-15', 'mensual')).toEqual({
        kind: 'scalar',
        text: 'mensual',
      });
    });

    it('should show a boolean as Sí or No', () => {
      expect(buildParameterValueView('PAR-99', true)).toEqual({ kind: 'scalar', text: 'Sí' });
      expect(buildParameterValueView('PAR-99', false)).toEqual({ kind: 'scalar', text: 'No' });
    });

    it('should show zero, not an empty value', () => {
      expect(buildParameterValueView('PAR-08', 0)).toEqual({
        kind: 'scalar',
        text: '0',
        unit: 'XP',
      });
    });

    it('should show a negative number with its sign', () => {
      expect(buildParameterValueView('PAR-99', -3)).toEqual({ kind: 'scalar', text: '-3' });
    });

    it('should format big numbers with the Argentine locale', () => {
      expect(buildParameterValueView('PAR-08', 10000)).toEqual({
        kind: 'scalar',
        text: (10000).toLocaleString('es-AR'),
        unit: 'XP',
      });
    });
  });

  describe('object values', () => {
    it('should label PAR-01 in Spanish', () => {
      const view = buildParameterValueView('PAR-01', { easy: 100, medium: 250, hard: 500 });

      expect(entryTexts(view)).toEqual(['Fácil 100 XP', 'Medio 250 XP', 'Difícil 500 XP']);
    });

    it('should follow the dictionary order even when jsonb reorders the keys', () => {
      // PostgreSQL jsonb returns the keys sorted by length and then alphabetically.
      const view = buildParameterValueView('PAR-01', { easy: 100, hard: 500, medium: 250 });

      expect(entryTexts(view)).toEqual(['Fácil 100 XP', 'Medio 250 XP', 'Difícil 500 XP']);
    });

    it('should label the levels of PAR-09 in order', () => {
      const view = buildParameterValueView('PAR-09', {
        level_5: 10000,
        level_1: 0,
        level_3: 2500,
      });

      expect(entryTexts(view)).toEqual([
        'Nivel 1 0 XP',
        'Nivel 3 ' + `${(2500).toLocaleString('es-AR')} XP`,
        'Nivel 5 ' + `${(10000).toLocaleString('es-AR')} XP`,
      ]);
    });

    it('should show the lives of PAR-12 without a unit', () => {
      const view = buildParameterValueView('PAR-12', { initial_lives: 3, max_lives: 3 });

      expect(entryTexts(view)).toEqual(['Vidas iniciales 3', 'Vidas máximas 3']);
    });

    it('should still label the legacy camelCase keys of PAR-12', () => {
      const view = buildParameterValueView('PAR-12', { initialLives: 3, maxLives: 3 });

      expect(entryTexts(view)).toEqual(['Vidas iniciales 3', 'Vidas máximas 3']);
    });

    it('should show the tolerance of PAR-14 with its sign', () => {
      const view = buildParameterValueView('PAR-14', { average: 5, dimension: 10 });

      expect(entryTexts(view)).toEqual(['Promedio ±5', 'Por dimensión ±10']);
    });

    it('should still label the legacy promedio key of PAR-14', () => {
      const view = buildParameterValueView('PAR-14', { promedio: 5, dimension: 10 });

      expect(entryTexts(view)).toEqual(['Promedio ±5', 'Por dimensión ±10']);
    });

    it('should humanize the keys of a parameter without a dictionary', () => {
      const view = buildParameterValueView('PAR-99', { initialLives: 3, max_lives: 5 });

      expect(entryTexts(view)).toEqual(['Initial lives 3', 'Max lives 5']);
    });

    it('should keep unknown keys after the known ones, in arrival order', () => {
      const view = buildParameterValueView('PAR-03', {
        zeta: 1,
        optional: 50,
        alfa: 2,
        mandatory: 100,
      });

      expect(entryTexts(view)).toEqual([
        'Obligatorio 100 monedas',
        'Opcional 50 monedas',
        'Zeta 1 monedas',
        'Alfa 2 monedas',
      ]);
    });

    it('should list the difficulties from the lowest XP to the highest', () => {
      const view = buildParameterValueView('PAR-01', {
        hard: 500,
        ultra: 900,
        tiny: 50,
        easy: 100,
        medium: 250,
      });

      expect(entryTexts(view)).toEqual([
        'Tiny 50 XP',
        'Fácil 100 XP',
        'Medio 250 XP',
        'Difícil 500 XP',
        'Ultra 900 XP',
      ]);
    });

    it('should show a null property as a dash', () => {
      const view = buildParameterValueView('PAR-03', { mandatory: null, optional: 50 });

      expect(entryTexts(view)).toEqual(['Obligatorio —', 'Opcional 50 monedas']);
    });

    it('should split the unit from the number of every entry', () => {
      const view = buildParameterValueView('PAR-01', { easy: 100, medium: 250 });

      expect(
        view.kind === 'entries' && view.entries.map(entry => [entry.text, entry.unit]),
      ).toEqual([
        ['100', 'XP'],
        ['250', 'XP'],
      ]);
    });

    it('should give a null property no unit', () => {
      const view = buildParameterValueView('PAR-03', { mandatory: null, optional: 50 });

      expect(view.kind === 'entries' && view.entries.map(entry => entry.unit)).toEqual([
        undefined,
        'monedas',
      ]);
    });

    it('should keep the original key of every entry', () => {
      const view = buildParameterValueView('PAR-01', { easy: 100 });

      expect(view.kind === 'entries' && view.entries[0].key).toBe('easy');
    });

    it('should not break with a key that exists in Object.prototype', () => {
      const view = buildParameterValueView('PAR-01', { constructor: 1 });

      expect(entryTexts(view)).toEqual(['Constructor 1 XP']);
    });

    it('should not break when the parameter key exists in Object.prototype', () => {
      expect(buildParameterValueView('constructor', 3)).toEqual({ kind: 'scalar', text: '3' });
    });
  });

  describe('shapes that are not flat objects', () => {
    it('should fall back to pretty JSON for an empty object', () => {
      expect(buildParameterValueView('PAR-99', {})).toEqual({ kind: 'raw', json: '{}' });
    });

    it('should fall back to pretty JSON for an array', () => {
      expect(buildParameterValueView('PAR-99', [1, 2])).toEqual({
        kind: 'raw',
        json: '[\n  1,\n  2\n]',
      });
    });

    it('should fall back to pretty JSON for a nested object', () => {
      const view = buildParameterValueView('PAR-99', { limits: { daily: 3 } });

      expect(view).toEqual({
        kind: 'raw',
        json: '{\n  "limits": {\n    "daily": 3\n  }\n}',
      });
    });

    it('should leave the entity ids out of the folded JSON', () => {
      const view = buildParameterValueView('PAR-99', {
        courseId: '3fa85f64-5717-4562-b3fc-2c963f66afa6',
        updated_by: '8c9e6679-7425-40de-944b-e07fc1f90ae7',
        limits: { id: 7, daily: 3 },
        owners: ['8c9e6679-7425-40de-944b-e07fc1f90ae7', 'admin'],
      });

      expect(view).toEqual({
        kind: 'raw',
        json: JSON.stringify({ limits: { daily: 3 }, owners: ['admin'] }, null, 2),
      });
    });

    it('should fall back to pretty JSON when a property holds an array', () => {
      const view = buildParameterValueView('PAR-99', { tags: ['a'] });

      expect(view.kind).toBe('raw');
    });
  });
});

describe('orderKeys', () => {
  it('should put the known keys in dictionary order, whatever order jsonb returned them', () => {
    const ordered = orderKeys(['easy', 'hard', 'medium'], PARAMETER_VALUE_DISPLAY['PAR-01']);

    expect(ordered).toEqual(['easy', 'medium', 'hard']);
  });

  it('should keep the incoming order when the parameter has no label dictionary', () => {
    expect(orderKeys(['b', 'a'], {})).toEqual(['b', 'a']);
  });

  it('should send unknown keys after the known ones', () => {
    const ordered = orderKeys(['extra', 'hard', 'easy'], PARAMETER_VALUE_DISPLAY['PAR-01']);

    expect(ordered).toEqual(['easy', 'hard', 'extra']);
  });
});

describe('buildParameterValueView in English', () => {
  const english = (key: string, value: unknown): ParameterValueView =>
    buildWith(key, value, englishI18n());

  it('translates the labels and the unit of the defaults', () => {
    expect(entryTexts(english('PAR-03', { mandatory: 100, optional: 50 }))).toEqual([
      'Mandatory 100 coins',
      'Optional 50 coins',
    ]);
  });

  it('shows an option a user added with the name they typed, not translated', () => {
    expect(entryTexts(english('PAR-01', { easy: 100, muy_fácil: 50 }))).toEqual([
      'Muy fácil 50 XP',
      'Easy 100 XP',
    ]);
  });

  it('writes the numbers and the booleans of the language', () => {
    expect(english('PAR-08', 10000)).toEqual({ kind: 'scalar', text: '10,000', unit: 'XP' });
    expect(english('PAR-99', true)).toEqual({ kind: 'scalar', text: 'Yes' });
  });
});
