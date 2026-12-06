import { describe, expect, it } from 'vitest';

import {
  CourseBaseResponse,
  filterCourseBases,
  isCourseBaseActive,
  sortCourseBases,
} from './course-base.models';

function subject(overrides: Partial<CourseBaseResponse>): CourseBaseResponse {
  return {
    id: overrides.name ?? 'subject',
    institutionId: 'institution-1',
    name: 'Materia',
    createdAt: '2026-03-01T00:00:00Z',
    ...overrides,
  };
}

const programming = subject({
  id: 'piv',
  name: 'Programación IV',
  shortName: 'PIV',
  shortDescription: 'Desarrollo web con Angular',
});
const databases = subject({ id: 'bd', name: 'Bases de Datos', shortName: 'BD', active: true });
const statistics = subject({
  id: 'est',
  name: 'Estadística',
  shortDescription: 'Probabilidad y muestreo',
  active: false,
});
const all = [programming, databases, statistics];

describe('isCourseBaseActive', () => {
  it('treats a subject without the flag as active, as the old active-only listing sends it', () => {
    expect(isCourseBaseActive(programming)).toBe(true);
  });

  it('follows the flag when the listing sends it', () => {
    expect(isCourseBaseActive(databases)).toBe(true);
    expect(isCourseBaseActive(statistics)).toBe(false);
  });
});

describe('filterCourseBases', () => {
  it('keeps only the active subjects by default filter', () => {
    expect(filterCourseBases(all, 'ACTIVE', '').map(s => s.id)).toEqual(['piv', 'bd']);
  });

  it('keeps only the deactivated subjects', () => {
    expect(filterCourseBases(all, 'INACTIVE', '').map(s => s.id)).toEqual(['est']);
  });

  it('keeps every subject with ALL', () => {
    expect(filterCourseBases(all, 'ALL', '')).toHaveLength(3);
  });

  it('searches the name ignoring accents and case', () => {
    expect(filterCourseBases(all, 'ALL', 'PROGRAMACION').map(s => s.id)).toEqual(['piv']);
    expect(filterCourseBases(all, 'ALL', 'estadistica').map(s => s.id)).toEqual(['est']);
  });

  it('searches the short name and the short description too', () => {
    expect(filterCourseBases(all, 'ALL', 'bd').map(s => s.id)).toEqual(['bd']);
    expect(filterCourseBases(all, 'ALL', 'angular').map(s => s.id)).toEqual(['piv']);
  });

  it('applies the status filter and the search together', () => {
    expect(filterCourseBases(all, 'ACTIVE', 'muestreo')).toEqual([]);
    expect(filterCourseBases(all, 'INACTIVE', 'muestreo').map(s => s.id)).toEqual(['est']);
  });

  it('ignores the spaces around the search', () => {
    expect(filterCourseBases(all, 'ACTIVE', '   ').map(s => s.id)).toEqual(['piv', 'bd']);
    expect(filterCourseBases(all, 'ACTIVE', '  piv ').map(s => s.id)).toEqual(['piv']);
  });
});

describe('sortCourseBases', () => {
  it('lists the active subjects first, each group by name', () => {
    const zoology = subject({ id: 'zoo', name: 'Zoología', active: false });
    const algebra = subject({ id: 'alg', name: 'álgebra' });

    expect(
      sortCourseBases([zoology, programming, statistics, algebra, databases]).map(s => s.id),
    ).toEqual(['alg', 'bd', 'piv', 'est', 'zoo']);
  });

  it('sorts by newest or oldest when requested, keeping active first', () => {
    const older = subject({ id: 'old', name: 'A', createdAt: '2026-01-01T00:00:00Z' });
    const newer = subject({ id: 'new', name: 'Z', createdAt: '2026-06-01T00:00:00Z' });
    const inactiveNew = subject({
      id: 'inact',
      name: 'M',
      createdAt: '2026-07-01T00:00:00Z',
      active: false,
    });

    expect(sortCourseBases([older, newer, inactiveNew], 'NEWEST').map(s => s.id)).toEqual([
      'new',
      'old',
      'inact',
    ]);
    expect(sortCourseBases([older, newer, inactiveNew], 'OLDEST').map(s => s.id)).toEqual([
      'old',
      'new',
      'inact',
    ]);
  });

  it('does not change the list it receives', () => {
    const input = [statistics, programming];

    sortCourseBases(input);

    expect(input.map(s => s.id)).toEqual(['est', 'piv']);
  });
});
