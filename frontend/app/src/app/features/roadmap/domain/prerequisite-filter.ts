import type { PrerequisiteSection } from './prerequisite-options';

/** One group of the prerequisites tree the picker can be filtered to. */
export type PrerequisiteKindFilter = 'all' | 'unit' | 'subsection' | 'node';

/** Whether a section of the tree survives the search and the kind filter, ignoring its children. */
function matchesSection(
  section: PrerequisiteSection,
  query: string,
  kind: PrerequisiteKindFilter,
): boolean {
  const byKind =
    kind === 'all' ||
    (kind === 'unit' && section.element.path === '') ||
    (kind === 'subsection' && section.element.path !== '') ||
    kind === 'node';
  if (!byKind) return false;
  return !query || section.element.name.toLowerCase().includes(query);
}

/**
 * The tree of prerequisites narrowed by a search (by name) and two filters: the unit it lives in
 * and the kind of element. With nothing to narrow by, the very same tree comes back.
 * @param sections the whole tree
 * @param search what to look for, in any case
 * @param unitId the unit to keep, or `all`
 * @param kind the kind of element to keep, or `all`
 * @returns the groups that still hold something to pick
 */
export function filterPrerequisiteSections(
  sections: readonly PrerequisiteSection[],
  search: string,
  unitId: string,
  kind: PrerequisiteKindFilter,
): readonly PrerequisiteSection[] {
  const query = search.trim().toLowerCase();
  if (!query && unitId === 'all' && kind === 'all') return sections;
  const keep = (section: PrerequisiteSection): PrerequisiteSection | null => {
    const children = section.sections
      .map(keep)
      .filter((child): child is PrerequisiteSection => child !== null);
    const nodes = section.nodes.filter(node => !query || node.name.toLowerCase().includes(query));
    const matchesSelf = matchesSection(section, query, kind);
    if (!matchesSelf && children.length === 0 && nodes.length === 0) return null;
    return {
      element: section.element,
      nodes: matchesSelf || children.length > 0 ? section.nodes : nodes,
      sections: children,
    };
  };
  const units =
    unitId === 'all' ? sections : sections.filter(section => section.element.id === unitId);
  return units.map(keep).filter((section): section is PrerequisiteSection => section !== null);
}

/**
 * Elements a filtered tree offers: its sections plus every node they list, nested ones included.
 * @param sections the tree, filtered or not
 * @returns how many things there are to pick
 */
export function countPrerequisiteElements(sections: readonly PrerequisiteSection[]): number {
  return sections.reduce(
    (total, section) =>
      total + 1 + section.nodes.length + countPrerequisiteElements(section.sections),
    0,
  );
}
