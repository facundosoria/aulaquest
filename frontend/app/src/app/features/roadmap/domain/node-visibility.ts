import type { Section } from '../data-access/roadmap/roadmap.models';

/**
 * What the student does not see of a unit (T-01.4): a node the teacher switched off with the
 * «Disponible» checkbox, and a node whose challenge the Motor archived. The editor promises it in
 * its own copy («para que deje de verse»). The teacher keeps seeing both, to switch them back on.
 */
export function isHiddenFromStudent(node: {
  readonly available?: boolean;
  readonly challengeUnavailable?: boolean;
}): boolean {
  return node.available === false || node.challengeUnavailable === true;
}

/** The section without the nodes the student does not see. */
export function withoutHiddenFromStudent(section: Section): Section {
  return { ...section, activities: section.activities.filter(node => !isHiddenFromStudent(node)) };
}
