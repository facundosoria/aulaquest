import { describe, expect, it } from 'vitest';

import {
  DEFAULT_ROSCO_LETTERS,
  calculateRoscoNodePosition,
  isRoscoAnswerValid,
  maxAllowedDistance,
  normalizeRoscoAnswer,
  roscoLevenshteinDistance,
} from './rosco.models';

describe('rosco models and utilities (HU75)', () => {
  describe('DEFAULT_ROSCO_LETTERS', () => {
    it('PR475: contains 27 blank Spanish letters including Ñ', () => {
      expect(DEFAULT_ROSCO_LETTERS.length).toBe(27);
      expect(DEFAULT_ROSCO_LETTERS[0].letter).toBe('A');
      expect(DEFAULT_ROSCO_LETTERS[26].letter).toBe('Z');
      expect(DEFAULT_ROSCO_LETTERS.every(l => l.enabled)).toBe(true);
      expect(DEFAULT_ROSCO_LETTERS[14].letter).toBe('Ñ');
      expect(DEFAULT_ROSCO_LETTERS.every(l => l.clue === '' && l.word === '')).toBe(true);
    });
  });

  describe('calculateRoscoNodePosition', () => {
    it('places first element at top (12 o clock)', () => {
      const pos = calculateRoscoNodePosition(0, 4, 100, 200, 200);
      expect(pos.x).toBe(200);
      expect(pos.y).toBe(100);
    });

    it('places second element at right (3 o clock)', () => {
      const pos = calculateRoscoNodePosition(1, 4, 100, 200, 200);
      expect(pos.x).toBe(300);
      expect(pos.y).toBe(200);
    });

    it('places third element at bottom (6 o clock)', () => {
      const pos = calculateRoscoNodePosition(2, 4, 100, 200, 200);
      expect(pos.x).toBe(200);
      expect(pos.y).toBe(300);
    });

    it('returns center when total is zero or negative', () => {
      const pos = calculateRoscoNodePosition(0, 0, 100, 200, 200);
      expect(pos.x).toBe(200);
      expect(pos.y).toBe(200);
    });
  });

  describe('normalizeRoscoAnswer', () => {
    it('normalizes diacritics, lowercase and spaces', () => {
      expect(normalizeRoscoAnswer('  algorítmo  ')).toBe('ALGORITMO');
      expect(normalizeRoscoAnswer('ÁéÍóÚ')).toBe('AEIOU');
      expect(normalizeRoscoAnswer('')).toBe('');
      expect(normalizeRoscoAnswer(null)).toBe('');
      expect(normalizeRoscoAnswer(undefined)).toBe('');
    });
  });

  describe('roscoLevenshteinDistance', () => {
    it('calculates 0 for identical strings', () => {
      expect(roscoLevenshteinDistance('ALGORITMO', 'ALGORITMO')).toBe(0);
    });

    it('calculates 1 for single insertion, deletion or substitution', () => {
      expect(roscoLevenshteinDistance('ALGORITMO', 'ALGORITNO')).toBe(1);
      expect(roscoLevenshteinDistance('ALGORITMO', 'ALGORITM')).toBe(1);
      expect(roscoLevenshteinDistance('ALGORITMO', 'ALGORITMOS')).toBe(1);
    });

    it('calculates 2 for two edits', () => {
      expect(roscoLevenshteinDistance('MICROSERVICIOS', 'MICROSERVCIOS')).toBe(1);
      expect(roscoLevenshteinDistance('MICROSERVICIOS', 'MAKROSERVICIOS')).toBe(2);
    });
  });

  describe('maxAllowedDistance', () => {
    it('returns 0 for short terms <= 4 chars', () => {
      expect(maxAllowedDistance(1)).toBe(0);
      expect(maxAllowedDistance(4)).toBe(0);
    });

    it('returns 1 for medium terms 5 to 8 chars', () => {
      expect(maxAllowedDistance(5)).toBe(1);
      expect(maxAllowedDistance(8)).toBe(1);
    });

    it('returns 2 for long terms > 8 chars', () => {
      expect(maxAllowedDistance(9)).toBe(2);
      expect(maxAllowedDistance(15)).toBe(2);
    });
  });

  describe('isRoscoAnswerValid', () => {
    it('accepts exact match after normalization', () => {
      expect(isRoscoAnswerValid('algoritmo', 'ALGORITMO')).toBe(true);
      expect(isRoscoAnswerValid('ALGORÍTMO', 'ALGORITMO')).toBe(true);
    });

    it('tolerates 1 typo for 5-8 char words', () => {
      expect(isRoscoAnswerValid('eureka', 'EUREKA')).toBe(true);
      expect(isRoscoAnswerValid('eureca', 'EUREKA')).toBe(true);
      expect(isRoscoAnswerValid('eurcca', 'EUREKA')).toBe(false);
    });

    it('tolerates 2 typos for >8 char words', () => {
      expect(isRoscoAnswerValid('microservicios', 'MICROSERVICIOS')).toBe(true);
      expect(isRoscoAnswerValid('microserbicios', 'MICROSERVICIOS')).toBe(true);
      expect(isRoscoAnswerValid('macroserbicios', 'MICROSERVICIOS')).toBe(true);
      expect(isRoscoAnswerValid('makroserbicios', 'MICROSERVICIOS')).toBe(false);
    });

    it('requires exact match for short acronyms <= 4 chars', () => {
      expect(isRoscoAnswerValid('http', 'HTTP')).toBe(true);
      expect(isRoscoAnswerValid('htp', 'HTTP')).toBe(false);
      expect(isRoscoAnswerValid('bff', 'BFF')).toBe(true);
      expect(isRoscoAnswerValid('bf', 'BFF')).toBe(false);
    });

    it('supports comma-separated variants', () => {
      expect(isRoscoAnswerValid('postgres', 'POSTGRESQL, POSTGRES')).toBe(true);
      expect(isRoscoAnswerValid('postgresql', 'POSTGRESQL, POSTGRES')).toBe(true);
      expect(isRoscoAnswerValid('postgrez', 'POSTGRESQL, POSTGRES')).toBe(true);
      expect(isRoscoAnswerValid('mysql', 'POSTGRESQL, POSTGRES')).toBe(false);
    });

    it('rejects empty, null or undefined given answers', () => {
      expect(isRoscoAnswerValid('', 'ALGORITMO')).toBe(false);
      expect(isRoscoAnswerValid('   ', 'ALGORITMO')).toBe(false);
      expect(isRoscoAnswerValid(null, 'ALGORITMO')).toBe(false);
      expect(isRoscoAnswerValid(undefined, 'ALGORITMO')).toBe(false);
    });
  });
});
