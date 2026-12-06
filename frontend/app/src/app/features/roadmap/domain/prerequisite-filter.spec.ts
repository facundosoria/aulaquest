import { describe, expect, it } from 'vitest';

import { countPrerequisiteElements, filterPrerequisiteSections } from './prerequisite-filter';
import type { PrerequisiteOption, PrerequisiteSection } from './prerequisite-options';

const option = (id: string, name: string, path = ''): PrerequisiteOption => ({
  id,
  kind: 'section',
  name,
  path,
  blocked: false,
});
const node = (id: string, name: string): PrerequisiteOption => ({
  id,
  kind: 'node',
  name,
  path: '',
  blocked: false,
});

const TREE: readonly PrerequisiteSection[] = [
  {
    element: option('u1', 'Angular'),
    nodes: [node('n1', 'Introducción'), node('n2', 'Componentes')],
    sections: [
      {
        element: option('z1', 'Angular 2', 'Angular'),
        nodes: [node('n3', 'Servicios')],
        sections: [],
      },
    ],
  },
  { element: option('u2', 'Docker'), nodes: [node('n4', 'Contenedores')], sections: [] },
];

describe('filterPrerequisiteSections', () => {
  it('returns the very same tree when there is nothing to narrow by', () => {
    expect(filterPrerequisiteSections(TREE, '  ', 'all', 'all')).toBe(TREE);
  });

  it('keeps the unit that holds what was searched, with the path to it', () => {
    const found = filterPrerequisiteSections(TREE, 'servicios', 'all', 'all');

    expect(found.map(section => section.element.id)).toEqual(['u1']);
    expect(found[0]?.sections.map(section => section.element.id)).toEqual(['z1']);
  });

  it('shows only the nodes that match inside a unit that does not match by itself', () => {
    const found = filterPrerequisiteSections(TREE, 'compon', 'all', 'all');

    expect(found[0]?.nodes.map(item => item.id)).toEqual(['n2']);
  });

  it('narrows to one unit', () => {
    expect(
      filterPrerequisiteSections(TREE, '', 'u2', 'all').map(section => section.element.id),
    ).toEqual(['u2']);
  });

  it('tells units from subsections by their path', () => {
    const units = filterPrerequisiteSections(TREE, '', 'all', 'unit');
    const subsections = filterPrerequisiteSections(TREE, 'angular 2', 'all', 'subsection');

    expect(units.map(section => section.element.id)).toEqual(['u1', 'u2']);
    expect(subsections[0]?.sections.map(section => section.element.id)).toEqual(['z1']);
  });
});

describe('countPrerequisiteElements', () => {
  it('counts every section and node, nested ones included', () => {
    expect(countPrerequisiteElements(TREE)).toBe(7);
    expect(countPrerequisiteElements([])).toBe(0);
  });
});
