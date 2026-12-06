import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  validateDynamicParameterValue,
  validateParameterValue as validateWith,
} from './parameter-value.validator';

/** The message in Spanish, which is what most of these cases assert. */
function validateParameterValue(key: string, value: unknown): string {
  return validateWith(key, value, spanishI18n());
}

describe('validateDynamicParameterValue', () => {
  it('rejects a string that only partially matches a declared pattern', () => {
    expect(validateDynamicParameterValue('STRING', 'xxABxx', { pattern: '[A-Z]{2}' })).toBe(
      'courses.parameters.dynamicValue.errors.stringPattern',
    );
  });

  it('matches the whole text even when the pattern contains alternatives', () => {
    const rules = { pattern: 'a|bc' };

    expect(validateDynamicParameterValue('STRING', 'a', rules)).toBe('');
    expect(validateDynamicParameterValue('STRING', 'bc', rules)).toBe('');
    expect(validateDynamicParameterValue('STRING', 'abc', rules)).toBe(
      'courses.parameters.dynamicValue.errors.stringPattern',
    );
  });

  it('rejects an invalid declared pattern rather than silently accepting a value', () => {
    expect(validateDynamicParameterValue('STRING', 'AB', { pattern: '[' })).toBe(
      'courses.parameters.dynamicValue.errors.stringPattern',
    );
  });
});

describe('validateParameterValue', () => {
  it('rejects a null value for any key', () => {
    expect(validateParameterValue('PAR-13', null)).toContain('no puede ser nulo');
  });

  it('accepts a percentage within range (PAR-04/05/10/11)', () => {
    expect(validateParameterValue('PAR-05', 20)).toBe('');
  });

  it('accepts the percentage boundaries 0 and 100', () => {
    expect(validateParameterValue('PAR-04', 0)).toBe('');
    expect(validateParameterValue('PAR-04', 100)).toBe('');
  });

  it('rejects a percentage out of range', () => {
    expect(validateParameterValue('PAR-04', -1)).toContain('porcentaje entero entre 0 y 100');
    expect(validateParameterValue('PAR-04', 101)).toContain('porcentaje entero entre 0 y 100');
  });

  it('rejects a non-whole percentage, as the backend does', () => {
    expect(validateParameterValue('PAR-04', 50.5)).toContain('porcentaje entero entre 0 y 100');
  });

  it('validates PAR-19 (late delivery penalty) as a percentage', () => {
    expect(validateParameterValue('PAR-19', 30)).toBe('');
    expect(validateParameterValue('PAR-19', 101)).toContain('porcentaje entero entre 0 y 100');
  });

  const candidateRanges: readonly { key: string; min: number; max: number }[] = [
    { key: 'PAR-20', min: 1, max: 168 },
    { key: 'PAR-22', min: 1, max: 20 },
    { key: 'PAR-23', min: 1, max: 120 },
  ];

  for (const { key, min, max } of candidateRanges) {
    it(`accepts the boundaries of ${key} (${min}..${max})`, () => {
      expect(validateParameterValue(key, min)).toBe('');
      expect(validateParameterValue(key, max)).toBe('');
    });

    it(`rejects ${key} just outside its range (${min - 1} and ${max + 1})`, () => {
      expect(validateParameterValue(key, min - 1)).toContain(`entero entre ${min} y ${max}`);
      expect(validateParameterValue(key, max + 1)).toContain(`entero entre ${min} y ${max}`);
    });
  }

  it('rejects a candidate range value that is not whole or not numeric', () => {
    expect(validateParameterValue('PAR-23', 15.5)).toContain('entero entre 1 y 120');
    expect(validateParameterValue('PAR-23', '15')).toContain('debe ser numérico');
  });

  it('accepts a non-blank string for PAR-15 (periodic recalibration)', () => {
    expect(validateParameterValue('PAR-15', 'mensual')).toBe('');
  });

  it('rejects a blank or non-string value for PAR-15', () => {
    expect(validateParameterValue('PAR-15', '   ')).toContain('texto no vacío');
    expect(validateParameterValue('PAR-15', 30)).toContain('texto no vacío');
  });

  it('rejects a positive integer above the Java int range', () => {
    expect(validateParameterValue('PAR-18', 2_147_483_648)).toContain('entero mayor a 0');
  });

  it('rejects a non-numeric percentage, including a numeric string', () => {
    expect(validateParameterValue('PAR-04', '25')).toContain('debe ser numérico');
  });

  it('accepts a positive integer (PAR-08/13/16/17/18)', () => {
    expect(validateParameterValue('PAR-18', 5)).toBe('');
  });

  it('rejects a positive-integer key when the value is zero, negative or not whole', () => {
    expect(validateParameterValue('PAR-18', 0)).toContain('entero mayor a 0');
    expect(validateParameterValue('PAR-18', -5)).toContain('entero mayor a 0');
    expect(validateParameterValue('PAR-18', 2.5)).toContain('entero mayor a 0');
  });

  function validLevelMap(count: number): Record<string, number> {
    const map: Record<string, number> = {};
    for (let i = 1; i <= count; i++) {
      map[`level_${i}`] = (i - 1) * 1000;
    }
    return map;
  }

  it('accepts a valid level curve with 10 levels and strictly increasing XP (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', validLevelMap(10))).toBe('');
  });

  it('accepts a valid level curve as an array with 10 levels (PAR-09)', () => {
    const arr = Array.from({ length: 10 }, (_, i) => ({ level: i + 1, xp: i * 500 }));
    expect(validateParameterValue('PAR-09', arr)).toBe('');
  });

  it('accepts a level curve of any size from 1 to 10 levels (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', validLevelMap(1))).toBe('');
    expect(validateParameterValue('PAR-09', validLevelMap(2))).toBe('');
    expect(validateParameterValue('PAR-09', validLevelMap(5))).toBe('');
    expect(validateParameterValue('PAR-09', validLevelMap(9))).toBe('');
  });

  it('rejects an empty level curve (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', [])).toContain('no puede estar vacía');
    expect(validateParameterValue('PAR-09', {})).toContain('no puede estar vacía');
  });

  it('rejects a level curve whose first level does not start at 0 XP (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', { level_1: 100, level_2: 200 })).toContain(
      'debe empezar en 0 XP',
    );
  });

  it('rejects a level curve with a gap in the level numbers, as Roadmap does (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', { level_1: 0, level_2: 100, level_4: 400 })).toContain(
      'sin saltos',
    );
  });

  it('rejects a level curve with more than 10 levels (PAR-09)', () => {
    expect(validateParameterValue('PAR-09', validLevelMap(11))).toContain('como máximo 10 niveles');
  });

  it('rejects a level curve when XP is not strictly increasing (PAR-09)', () => {
    const map = validLevelMap(10);
    map['level_5'] = map['level_4']; // Equal XP
    expect(validateParameterValue('PAR-09', map)).toContain('estrictamente creciente');

    const mapDecreasing = validLevelMap(10);
    mapDecreasing['level_6'] = 10; // Drops from 5000 to 10
    expect(validateParameterValue('PAR-09', mapDecreasing)).toContain('estrictamente creciente');
  });

  it('rejects a level curve with XP exceeding 1,000,000 or not integer (PAR-09)', () => {
    const map = validLevelMap(10);
    map['level_10'] = 1_000_001;
    expect(validateParameterValue('PAR-09', map)).toContain('entre 0 y 1.000.000');
  });

  it('rejects a level curve with the wrong shape', () => {
    expect(validateParameterValue('PAR-09', 'not-a-curve')).toContain('array o mapa de niveles');
  });

  it('accepts valid PAR-01 difficulties with base and growing XP', () => {
    expect(
      validateParameterValue('PAR-01', {
        easy: 100,
        medium: 250,
        hard: 500,
        legendary: 1000,
      }),
    ).toBe('');
  });

  it('accepts valid PAR-02 difficulties with low, medium, high', () => {
    expect(
      validateParameterValue('PAR-02', {
        low: 10,
        medium: 25,
        high: 50,
      }),
    ).toBe('');
  });

  it('rejects PAR-01 if any base difficulty is missing', () => {
    expect(validateParameterValue('PAR-01', { easy: 100, hard: 500 })).toContain(
      'debe incluir las dificultades base: easy, medium, hard',
    );
  });

  it('rejects PAR-02 if any base difficulty is missing', () => {
    expect(validateParameterValue('PAR-02', { low: 10, high: 50 })).toContain(
      'debe incluir las dificultades base: low, medium, high',
    );
  });

  it('rejects PAR-01 if it has more than 10 difficulties', () => {
    const map: Record<string, number> = { easy: 10, medium: 20, hard: 30 };
    for (let i = 4; i <= 11; i++) {
      map[`tier_${i}`] = i * 100;
    }
    expect(validateParameterValue('PAR-01', map)).toContain('como máximo 10 dificultades');
  });

  it('rejects PAR-01 with duplicate XP across difficulties', () => {
    expect(
      validateParameterValue('PAR-01', {
        easy: 100,
        medium: 250,
        hard: 500,
        custom: 250,
      }),
    ).toContain('deben ser distintos para cada dificultad');
  });

  it('rejects PAR-01 when base XP is not strictly increasing', () => {
    expect(
      validateParameterValue('PAR-01', {
        easy: 500,
        medium: 250,
        hard: 100,
      }),
    ).toContain('debe ser estrictamente creciente');
  });

  it('rejects PAR-01 with XP above 10,000 or negative', () => {
    expect(
      validateParameterValue('PAR-01', {
        easy: 100,
        medium: 250,
        hard: 10_001,
      }),
    ).toContain('entre 0 y 10.000');
  });

  it('rejects PAR-01 with invalid difficulty key name', () => {
    expect(
      validateParameterValue('PAR-01', {
        easy: 100,
        medium: 250,
        hard: 500,
        '1invalid': 600,
      }),
    ).toContain('debe comenzar con una letra');
  });

  it('accepts a non-empty composite object for PAR-14', () => {
    expect(validateParameterValue('PAR-14', { tolerance: 5 })).toBe('');
  });

  it('rejects an empty composite object for PAR-14', () => {
    expect(validateParameterValue('PAR-14', {})).toContain('no puede estar vacía');
  });

  it('rejects a composite value that is not an object', () => {
    expect(validateParameterValue('PAR-01', 'not-an-object')).toContain('objeto JSON');
    expect(validateParameterValue('PAR-01', [1, 2])).toContain('objeto JSON');
  });

  it('accepts any well-formed value for a key with no specific rule', () => {
    expect(validateParameterValue('PAR-99', 'anything')).toBe('');
  });
});

describe('validateParameterValue in English', () => {
  const english = (key: string, value: unknown): string => validateWith(key, value, englishI18n());

  it('writes the messages in the language of the app', () => {
    expect(english('PAR-04', 150)).toBe(
      'The value for PAR-04 must be a whole percentage between 0 and 100.',
    );
    expect(english('PAR-13', 0)).toBe(
      'The value for PAR-13 must be a whole number greater than 0.',
    );
    expect(english('PAR-20', 500)).toBe(
      'The value for PAR-20 must be a whole number between 1 and 168.',
    );
    expect(english('PAR-08', 'x')).toBe('The data type for PAR-08 must be numeric.');
    expect(english('PAR-04', null)).toBe('The parameter value cannot be null.');
  });

  it('writes the numbers of the limits like the language does', () => {
    expect(english('PAR-01', { easy: 1, medium: 2, hard: 20000 })).toBe(
      'The XP of each difficulty for PAR-01 must be a whole number between 0 and 10,000.',
    );
    expect(english('PAR-09', [0, 2_000_000])).toBe(
      'The XP of each level in PAR-09 must be a whole number between 0 and 1,000,000.',
    );
  });

  it('keeps the name a user typed inside the message', () => {
    expect(english('PAR-01', { easy: 1, medium: 2, hard: 3, '1x': 4 })).toContain('"1x"');
  });
});
