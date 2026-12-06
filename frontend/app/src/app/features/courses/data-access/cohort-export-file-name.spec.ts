import { describe, expect, it } from 'vitest';

import { cohortExportFileName, fileSlug } from './cohort-export-file-name';

describe('fileSlug', () => {
  it('lowercases, drops accents and separates words with single dashes', () => {
    expect(fileSlug('Programación IV')).toBe('programacion-iv');
    expect(fileSlug('  Álgebra / Análisis (2026)  ')).toBe('algebra-analisis-2026');
  });

  it('is empty when nothing usable is left', () => {
    expect(fileSlug('')).toBe('');
    expect(fileSlug(' -- / -- ')).toBe('');
  });
});

describe('cohortExportFileName', () => {
  const day = new Date(2026, 9, 3);

  it('names the file by report, course and day, never by an id', () => {
    expect(cohortExportFileName('calificaciones', 'Programación IV', day)).toBe(
      'calificaciones-programacion-iv-2026-10-03.csv',
    );
  });

  it('pads the month and the day', () => {
    expect(cohortExportFileName('grades', 'Math', new Date(2026, 0, 5))).toBe(
      'grades-math-2026-01-05.csv',
    );
  });

  it.each([undefined, null, '', '   ', '///'])(
    'carries only the report and the day when the course name is %j',
    courseName => {
      expect(cohortExportFileName('calificaciones', courseName, day)).toBe(
        'calificaciones-2026-10-03.csv',
      );
    },
  );

  it('defaults to today', () => {
    expect(cohortExportFileName('grades', 'Math')).toMatch(/^grades-math-\d{4}-\d{2}-\d{2}\.csv$/);
  });
});
