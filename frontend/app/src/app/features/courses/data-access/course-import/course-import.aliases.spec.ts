import { describe, expect, it } from 'vitest';

import { courseImportKeyOf, courseImportServerPath } from './course-import.aliases';

describe('courseImportServerPath', () => {
  const es = { '': 'es', cohort: 'es' } as const;

  it('names a server path in the teacher keys of a Spanish document', () => {
    expect(courseImportServerPath('payload.cohort.start_date', es)).toBe('cursada.fechaInicio');
  });

  it('keeps the array indices and names the keys of nested objects', () => {
    expect(
      courseImportServerPath('payload.units[0].sections[1].ref', {
        '': 'es',
        'units[0]': 'es',
        'units[0].sections[1]': 'es',
      }),
    ).toBe('unidades[0].secciones[1].ref');
  });

  it('names the keys in Portuguese when the document is written in Portuguese', () => {
    expect(courseImportServerPath('cohort.start_date', { '': 'pt', cohort: 'pt' })).toBe(
      'turma.dataInicio',
    );
  });

  it('keeps the canonical name of a key the document wrote in English', () => {
    expect(courseImportServerPath('cohort.start_date', {})).toBe('cohort.startDate');
  });

  it('keeps a segment that is not a known key as the server wrote it', () => {
    expect(courseImportServerPath('payload.cohort.unknown_field', es)).toBe(
      'cursada.unknown_field',
    );
  });

  it('falls back to the raw path when it has nothing to name', () => {
    expect(courseImportServerPath('', es)).toBe('');
  });
});

describe('template key aliases', () => {
  it.each([
    ['template', 'template'],
    ['plantilla', 'template'],
    ['modelo', 'template'],
    ['starterFiles', 'starterFiles'],
    ['codigoBase', 'starterFiles'],
    ['visibleTests', 'visibleTests'],
    ['testsVisibles', 'visibleTests'],
    ['testesVisiveis', 'visibleTests'],
    ['hiddenTests', 'hiddenTests'],
    ['testsOcultos', 'hiddenTests'],
    ['testesOcultos', 'hiddenTests'],
    ['path', 'path'],
    ['ruta', 'path'],
    ['caminho', 'path'],
    ['content', 'content'],
    ['contenido', 'content'],
    ['conteudo', 'content'],
  ])('reads the key %s as %s', (raw, canonical) => {
    expect(courseImportKeyOf(raw)).toBe(canonical);
  });

  it('compares the template keys without accents and case', () => {
    expect(courseImportKeyOf('TESTS_OCULTOS')).toBeUndefined();
    expect(courseImportKeyOf('TestesOcultos')).toBe('hiddenTests');
  });
});
