import { describe, expect, it } from 'vitest';

import {
  CALCULATED_MAX_FORMULA_LENGTH,
  CALCULATED_RESERVED_NAMES,
} from '../../data-access/theory-bank.models';

import {
  CALCULATED_FORMULA_CONSTANTS,
  CALCULATED_FORMULA_FUNCTIONS,
  CALCULATED_MAX_VARIABLE_BOUND,
  FormulaVariable,
  evaluateFormulaAst,
  hasFormulaBraces,
  isValidCalculatedVariableName,
  parseCalculatedFormula,
  validateCalculatedFormula,
} from './calculated-formula.util';

const varX = (
  min = 1,
  max = 10,
  type: FormulaVariable['type'] = 'DECIMAL',
  name = 'x',
): FormulaVariable => ({ name, min, max, type });

const varInt = (name: string, min = 1, max = 10): FormulaVariable => ({
  name,
  min,
  max,
  type: 'INTEGER',
});

describe('calculated-formula.util', () => {
  describe('reserved names parity with theory-bank.models', () => {
    it('matches CALCULATED_RESERVED_NAMES exactly across functions and constants', () => {
      const expected = [...CALCULATED_FORMULA_FUNCTIONS, ...CALCULATED_FORMULA_CONSTANTS];
      expect(expected.length).toBe(CALCULATED_RESERVED_NAMES.length);
      expect(new Set(expected)).toEqual(new Set(CALCULATED_RESERVED_NAMES));
    });
  });

  describe('parseCalculatedFormula & evaluateFormulaAst', () => {
    it('respects exp4j precedence, right-associativity of ^, and unary operators', () => {
      const cases: readonly [string, Record<string, number>, number][] = [
        ['2 + 3 * 4', {}, 14],
        ['(2 + 3) * 4', {}, 20],
        ['2 * 3 ^ 2', {}, 18],
        ['2 ^ 3 ^ 2', {}, 512],
        ['-2 ^ 2', {}, 4],
        ['-3 ^ 2', {}, 9],
        ['-x ^ 2', { x: 3 }, 9],
        ['-(3 ^ 2)', {}, -9],
        ['(-3) ^ 2', {}, 9],
        ['2 ^ -3', {}, 0.125],
        ['--5', {}, 5],
        ['+5 + -2', {}, 3],
        ['10 % 3 * 2', {}, 2],
        ['10 * 3 % 4', {}, 2],
        ['-7 % 3', {}, -1],
        ['.5 * x + 1e2', { x: 4 }, 102],
        ['2.5e-1 * x', { x: 8 }, 2],
      ];

      for (const [formula, values, expected] of cases) {
        const parsed = parseCalculatedFormula(formula);
        expect(parsed.ok, formula).toBe(true);
        if (parsed.ok) {
          expect(evaluateFormulaAst(parsed.ast, values)).toBeCloseTo(expected, 10);
        }
      }
    });

    it('evaluates all supported constants and built-in functions accurately', () => {
      const cases: readonly [string, Record<string, number>, number][] = [
        ['pi', {}, Math.PI],
        ['π', {}, Math.PI],
        ['e', {}, Math.E],
        ['φ', {}, (1 + Math.sqrt(5)) / 2],
        ['sin(pi / 6)', {}, 0.5],
        ['cos(0)', {}, 1],
        ['tan(0)', {}, 0],
        ['cot(pi / 4)', {}, 1],
        ['asin(1)', {}, Math.PI / 2],
        ['acos(1)', {}, 0],
        ['atan(1)', {}, Math.PI / 4],
        ['sinh(0)', {}, 0],
        ['cosh(0)', {}, 1],
        ['tanh(0)', {}, 0],
        ['abs(-7.5)', {}, 7.5],
        ['sqrt(9)', {}, 3],
        ['cbrt(-8)', {}, -2],
        ['floor(3.9)', {}, 3],
        ['ceil(3.1)', {}, 4],
        ['log(e)', {}, 1],
        ['log10(100)', {}, 2],
        ['log2(8)', {}, 3],
        ['log1p(0)', {}, 0],
        ['exp(0)', {}, 1],
        ['expm1(0)', {}, 0],
        ['signum(-4)', {}, -1],
        ['signum(0)', {}, 0],
        ['signum(5)', {}, 1],
        ['pow(2, 5)', {}, 32],
        ['pow(x, 2) + sqrt(y)', { x: 3, y: 16 }, 13],
      ];

      for (const [formula, values, expected] of cases) {
        const parsed = parseCalculatedFormula(formula);
        expect(parsed.ok, formula).toBe(true);
        if (parsed.ok) {
          expect(evaluateFormulaAst(parsed.ast, values)).toBeCloseTo(expected, 10);
        }
      }
    });

    it('supports exp4j implicit multiplication and distinguishes scientific notation from Euler e', () => {
      const cases: readonly [string, Record<string, number>, number][] = [
        ['2x', { x: 5 }, 10],
        ['3(x+1)', { x: 4 }, 15],
        ['2pi', {}, 2 * Math.PI],
        ['2π', {}, 2 * Math.PI],
        ['2e', {}, 2 * Math.E],
        ['2e + 1', {}, 2 * Math.E + 1],
        ['2e - 1', {}, 2 * Math.E - 1],
        ['2e3', {}, 2000],
        ['1.5e-2', {}, 0.015],
        ['(x+1)(x-1)', { x: 5 }, 24],
        ['(x+1)y', { x: 3, y: 2 }, 8],
        ['(x+1)2', { x: 3 }, 8],
        ['2sin(x)', { x: Math.PI / 6 }, 1],
        ['x(y+1)', { x: 3, y: 4 }, 15],
        ['pi(x+1)', { x: 2 }, 3 * Math.PI],
        ['2x^2', { x: 3 }, 18],
        ['-2x^2', { x: 3 }, -18],
      ];

      for (const [formula, values, expected] of cases) {
        const parsed = parseCalculatedFormula(formula);
        expect(parsed.ok, formula).toBe(true);
        if (parsed.ok) {
          expect(evaluateFormulaAst(parsed.ast, values), formula).toBeCloseTo(expected, 10);
        }
      }
    });

    it('does not confuse prototype keys like toString or constructor with built-in functions', () => {
      const callParsed = parseCalculatedFormula('toString(x)');
      expect(callParsed.ok).toBe(true);
      if (callParsed.ok) {
        expect(callParsed.ast.kind).toBe('binary');
        expect(callParsed.usedVariables).toEqual(['toString', 'x']);
        expect(evaluateFormulaAst(callParsed.ast, { x: 2 })).toBeNaN();
      }
      expect(validateCalculatedFormula('toString(x)', [varX()], false)).toBe('undeclaredVariable');

      const varParsed = parseCalculatedFormula('constructor + 1');
      expect(varParsed.ok).toBe(true);
      if (varParsed.ok) {
        expect(varParsed.usedVariables).toEqual(['constructor']);
        expect(evaluateFormulaAst(varParsed.ast, {})).toBeNaN();
        expect(evaluateFormulaAst(varParsed.ast, { constructor: 4 })).toBe(5);
      }
    });
  });

  describe('braces and syntax errors', () => {
    it('rejects curly braces and square brackets with "braces", distinct from syntax', () => {
      const braced = [
        '{pasos} * {pasos}',
        '{pasos} + 1',
        '{pasos} -',
        '[x] * 2',
        '2 * (x + [1])',
        '{}',
        '[]',
      ];
      for (const formula of braced) {
        expect(hasFormulaBraces(formula), formula).toBe(true);
        expect(validateCalculatedFormula(formula, [varInt('pasos'), varX()], false), formula).toBe(
          'braces',
        );
      }
    });

    it('rejects empty and over-limit formulas', () => {
      expect(validateCalculatedFormula('', [varX()], false)).toBe('empty');
      expect(validateCalculatedFormula('   \t\n ', [varX()], false)).toBe('empty');

      const exact500 = `x${' + 0'.repeat(124)} +0`;
      expect(exact500.length).toBe(CALCULATED_MAX_FORMULA_LENGTH);
      expect(validateCalculatedFormula(exact500, [varX()], false)).toBeNull();

      const over500 = `${exact500}1`;
      expect(over500.length).toBe(CALCULATED_MAX_FORMULA_LENGTH + 1);
      expect(validateCalculatedFormula(over500, [varX()], false)).toBe('tooLong');
    });

    it('rejects malformed expressions as "syntax", including QA case "pasos -"', () => {
      const invalidFormulas = [
        'pasos -',
        '2 *',
        '+',
        '* pasos',
        'pasos + * 2',
        '2 * / pasos',
        '()',
        '(pasos + 1',
        'pasos + 1)',
        '1..2 * pasos',
        '1.2.3 * pasos',
        '. + pasos',
        '1e+',
        '1,5 * pasos',
        '1, 2',
        'foo()',
        'foo(pasos, 2)',
        'sin + pasos',
        'sin()',
        'sin(pasos, 2)',
        'pow(pasos)',
        'pow(pasos, 2, 3)',
        'pow(pasos, )',
        'pow(, pasos)',
        'pasos = 1',
        'pasos!',
        'pasos & 1',
      ];

      for (const formula of invalidFormulas) {
        expect(validateCalculatedFormula(formula, [varInt('pasos')], false), formula).toBe(
          'syntax',
        );
      }
    });
  });

  describe('variable declarations, casing, bounds, and usage', () => {
    it('enforces case-sensitive declared variables and rejects undeclared or unused names', () => {
      expect(validateCalculatedFormula('X + 1', [varX()], false)).toBe('undeclaredVariable');
      expect(validateCalculatedFormula('PI * x', [varX()], false)).toBe('undeclaredVariable');
      expect(validateCalculatedFormula('foo(x)', [varX()], false)).toBe('undeclaredVariable');
      expect(validateCalculatedFormula('b * 2', [varInt('b'), varInt('h')], false)).toBe(
        'unusedVariable',
      );
      expect(validateCalculatedFormula('2 * pi', [varX()], false)).toBe('unusedVariable');
      expect(validateCalculatedFormula('b * h + pi', [varInt('b'), varInt('h')], false)).toBeNull();
      expect(validateCalculatedFormula('x(x + 1)', [varX()], false)).toBeNull();
    });

    it('validates variable name rules against reserved functions and constants', () => {
      expect(isValidCalculatedVariableName('pasos_1')).toBe(true);
      expect(isValidCalculatedVariableName('_tmp')).toBe(true);
      expect(isValidCalculatedVariableName('2x')).toBe(false);
      expect(isValidCalculatedVariableName('x-1')).toBe(false);
      expect(isValidCalculatedVariableName('sqrt')).toBe(false);
      expect(isValidCalculatedVariableName('pi')).toBe(false);
      expect(isValidCalculatedVariableName('φ')).toBe(false);
    });

    it('enforces backend limits on variable count, duplicates, and range bounds', () => {
      expect(validateCalculatedFormula('2 + 3', [], false)).toBe('invalidVariables');

      const elevenVars = Array.from({ length: 11 }, (_, i) => varInt(`v${i}`));
      expect(
        validateCalculatedFormula(elevenVars.map(v => v.name).join(' + '), elevenVars, false),
      ).toBe('invalidVariables');

      const tenVars = elevenVars.slice(0, 10);
      expect(
        validateCalculatedFormula(tenVars.map(v => v.name).join(' + '), tenVars, false),
      ).toBeNull();

      expect(validateCalculatedFormula('x + 1', [varX(1, 10), varX(2, 5)], false)).toBe(
        'invalidVariables',
      );
      expect(validateCalculatedFormula('x + 1', [varX(10, 1)], false)).toBe('invalidVariables');
      expect(validateCalculatedFormula('x + 1', [varX(5, 5)], false)).toBe('invalidVariables');
      expect(validateCalculatedFormula('x + 1', [varX(Number.NaN, 5)], false)).toBe(
        'invalidVariables',
      );
      expect(
        validateCalculatedFormula(
          'x + 1',
          [varInt('x', 1, CALCULATED_MAX_VARIABLE_BOUND + 1)],
          false,
        ),
      ).toBe('invalidVariables');
      expect(
        validateCalculatedFormula(
          'x + 1',
          [varInt('x', -CALCULATED_MAX_VARIABLE_BOUND, CALCULATED_MAX_VARIABLE_BOUND)],
          false,
        ),
      ).toBeNull();
      expect(validateCalculatedFormula('x + 1', [varInt('x', 1.5, 5)], false)).toBe(
        'invalidVariables',
      );
      expect(validateCalculatedFormula('x + 1', [varX(0.123, 5, 'DECIMAL')], false)).toBe(
        'invalidVariables',
      );
      expect(validateCalculatedFormula('x + y', [varX(), varX(1, 10, 'DECIMAL', 'y')], true)).toBe(
        'invalidVariables',
      );
    });
  });

  describe('finite-result validation over variable ranges', () => {
    it('rejects formulas that divide by zero or exit function domain in range', () => {
      expect(validateCalculatedFormula('1 / x', [varX(0, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('1 / x', [varX(-3, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('1 / (1 / x)', [varX(0, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('1 / (x - 5)', [varInt('x', 0, 10)], false)).toBe(
        'notFinite',
      );
      expect(validateCalculatedFormula('10 % x', [varInt('x', 0, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('sqrt(x)', [varX(-1, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('log(x)', [varX(0, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('log10(x)', [varX(-2, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('log2(x)', [varX(0, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('log1p(x)', [varX(-2, 5)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('asin(x)', [varX(0, 2)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('acos(x)', [varX(-2, 0)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('cot(x)', [varX(0, 1)], false)).toBe('notFinite');
      expect(validateCalculatedFormula('exp(x)', [varX(1, 1000)], false)).toBe('notFinite');
      expect(
        validateCalculatedFormula('1 / (a - b)', [varInt('a', 1, 10), varInt('b', 1, 10)], false),
      ).toBe('notFinite');
    });

    it('quantizes INTEGER samples so fractional singularities are not falsely flagged', () => {
      expect(validateCalculatedFormula('1 / (x - 1.5)', [varInt('x', 1, 4)], false)).toBeNull();
    });
  });

  describe('CALCULATED_SIMPLE 5-point linearity validation', () => {
    it('accepts linear formulas matching section 6 examples and edge cases', () => {
      const linearFormulas = [
        '2 * x + 1',
        '2x + 1',
        '3(x + 1)',
        'x / 2',
        '2*(x+1)',
        'x/4 - 3',
        '-3 * x + 10',
        '0.5 * x - 1.25',
        'x * pi + e',
        '0 * x + 5',
        'x - x + 7',
        'pow(x, 1)',
        '1e-8 * x + 2',
        'abs(x)',
      ];

      for (const formula of linearFormulas) {
        expect(validateCalculatedFormula(formula, [varX(1, 10)], true), formula).toBeNull();
      }
      // Also works when variable `type` is omitted, as `CalculatedVariable` allows for CALCULATED_SIMPLE.
      expect(
        validateCalculatedFormula('2 * x + 1', [{ name: 'x', min: 1, max: 10 }], true),
      ).toBeNull();
    });

    it('rejects non-linear formulas in CALCULATED_SIMPLE while accepting them in CALCULATED', () => {
      expect(validateCalculatedFormula('pasos * pasos', [varInt('pasos', 1, 10)], true)).toBe(
        'notLinear',
      );
      expect(
        validateCalculatedFormula('pasos * pasos', [varInt('pasos', 1, 10)], false),
      ).toBeNull();

      const nonLinearOnOneToTen = [
        'x * x',
        'x ^ 2',
        '-x ^ 2',
        '1 / x',
        'sqrt(x)',
        'sin(x)',
        'exp(x)',
        'log(x)',
        'floor(x)',
        'x % 3',
      ];
      for (const formula of nonLinearOnOneToTen) {
        expect(validateCalculatedFormula(formula, [varX(1, 10)], true), formula).toBe('notLinear');
      }

      expect(validateCalculatedFormula('abs(x)', [varX(-5, 5)], true)).toBe('notLinear');
      expect(validateCalculatedFormula('(x - 2) ^ 2', [varX(0, 4)], true)).toBe('notLinear');
      expect(validateCalculatedFormula('1e-6 * x * x', [varX(0, 4)], true)).toBe('notLinear');
      expect(validateCalculatedFormula('1 / x', [varX(-5, 5)], true)).toBe('notFinite');
    });
  });
});
