import { describe, expect, it } from 'vitest';

import {
  codePointLength,
  criteriaTextLength,
  criterionKey,
  criterionProblem,
  formatWeight,
  penaltiesFit,
  weightFitsHundredths,
  weightsAddUp,
} from './open-answer-criteria.rules';
import { OpenAnswerGradingCriterion } from './theory-bank.models';

const KEY_PATTERN = /^[\p{Ll}\p{Nd}_]{1,40}$/u;

const weighted = (...weights: number[]): OpenAnswerGradingCriterion[] =>
  weights.map((weight, i) => ({ key: `c${i}`, name: 'n', description: 'd', weight }));

describe('open answer criteria rules (D24)', () => {
  describe('formatWeight', () => {
    it('formats with the locale and at most two decimals', () => {
      expect(formatWeight(33.333, 'en-US')).toBe('33.33');
      expect(formatWeight(33.5, 'es-AR')).toBe('33,5');
      expect(formatWeight(100, 'en-US')).toBe('100');
    });
  });

  describe('criterionKey', () => {
    it('lowercases, drops accents and turns everything else into _', () => {
      expect(criterionKey('Aplicación del Patrón (MVC)', [])).toBe('aplicacion_del_patron_mvc');
    });

    it('adds _2, _3... when the key is taken', () => {
      expect(criterionKey('Claridad', ['claridad'])).toBe('claridad_2');
      expect(criterionKey('Claridad', ['claridad', 'claridad_2'])).toBe('claridad_3');
    });

    it('keeps at most 40 code points, suffix included', () => {
      const long = 'a'.repeat(60);

      expect(criterionKey(long, [])).toHaveLength(40);
      expect(criterionKey(long, ['a'.repeat(40)])).toBe(`${'a'.repeat(38)}_2`);
    });

    it('always matches the pattern of the back, even for a name with nothing usable', () => {
      for (const name of ['¿¡!?', '🙂🙂', 'Ñandú 2', '  ']) {
        expect(criterionKey(name, [])).toMatch(KEY_PATTERN);
      }
    });
  });

  describe('weightsAddUp', () => {
    it('adds in hundredths: 33.3 + 33.3 + 33.4 is 100', () => {
      expect(weightsAddUp(weighted(33.3, 33.3, 33.4))).toBe(true);
      // In this order plain floating point gives 99.99999999999999.
      expect(33.4 + 33.3 + 33.3).not.toBe(100);
      expect(weightsAddUp(weighted(33.4, 33.3, 33.3))).toBe(true);
    });

    it('accepts three shares of 33,33 as 100, within the 0,05 the back accepts', () => {
      expect(weightsAddUp(weighted(33.33, 33.33, 33.33))).toBe(true);
      expect(weightsAddUp(weighted(50, 49.95))).toBe(true);
    });

    it('rejects 99,90 and a weight that is not a number', () => {
      expect(weightsAddUp(weighted(50, 49.9))).toBe(false);
      expect(weightsAddUp(weighted(33.3, 33.3, 33.3))).toBe(false);
      expect(weightsAddUp(weighted(100, Number.NaN))).toBe(true);
      expect(weightsAddUp(weighted(Number.NaN))).toBe(false);
    });
  });

  describe('lengths in code points', () => {
    it('counts an emoji as 1', () => {
      expect('🙂'.length).toBe(2);
      expect(codePointLength('🙂')).toBe(1);
    });

    it('adds names, descriptions and the general instruction, trimmed', () => {
      const criteria = [{ key: 'a', name: ' 🙂 ', description: 'ab', weight: 100 }];

      expect(criteriaTextLength(criteria, ' xyz ')).toBe(6);
    });

    it('warns about a name of 101 code points but not of 100 emojis', () => {
      const base = { key: 'a', description: 'd', weight: 100 };

      expect(criterionProblem({ ...base, name: 'x'.repeat(101) }, 'name')).toBe(
        'criteria_name_too_long',
      );
      expect(criterionProblem({ ...base, name: '🙂'.repeat(100) }, 'name')).toBeNull();
    });

    it('leaves an empty name to the back, so a new row is not red', () => {
      expect(criterionProblem({ key: '', name: '', description: '', weight: 100 }, 'name')).toBe(
        null,
      );
    });
  });

  describe('weight scale (CI-69)', () => {
    it.each([50, 50.1, 12.5, 33.33, 0.01, 100])('takes %s, which fits in hundredths', weight => {
      expect(weightFitsHundredths(weight)).toBe(true);
    });

    it.each([33.333, 0.001, 50.005])('rejects %s, with more than 2 decimals', weight => {
      expect(weightFitsHundredths(weight)).toBe(false);
    });

    it('names the scale only for a weight that is otherwise in range', () => {
      const criterion = { key: 'a', name: 'n', description: 'd', weight: 33.333 };

      expect(criterionProblem(criterion, 'weight')).toBe('criteria_weight_scale');
      expect(criterionProblem({ ...criterion, weight: 100.001 }, 'weight')).toBe(
        'criteria_weight_invalid',
      );
    });
  });
  describe('penalties', () => {
    it('fit while their weights add up to at most 100, compared in hundredths', () => {
      expect(penaltiesFit(weighted(30, 30))).toBe(true);
      expect(penaltiesFit(weighted(33.33, 33.33, 33.34))).toBe(true);
      expect(penaltiesFit(weighted(60, 40.01))).toBe(false);
      expect(penaltiesFit([])).toBe(true);
    });

    it('name their problems with the penalty codes', () => {
      const penalty = { key: 'a', name: 'n'.repeat(101), description: 'd', weight: 0 };

      expect(criterionProblem(penalty, 'name', 'penalties')).toBe('penalties_name_too_long');
      expect(criterionProblem(penalty, 'weight', 'penalties')).toBe('penalties_weight_invalid');
      expect(criterionProblem({ ...penalty, weight: 10.001 }, 'weight', 'penalties')).toBe(
        'penalties_weight_scale',
      );
    });

    it('count towards the same 4000 code points as the criteria', () => {
      const criteria = [{ key: 'c', name: 'ab', description: 'cd', weight: 100 }];
      const penalties = [{ key: 'p', name: '😀', description: ' ef ', weight: 10 }];

      expect(criteriaTextLength(criteria, 'g', penalties)).toBe(8);
    });
  });
});
