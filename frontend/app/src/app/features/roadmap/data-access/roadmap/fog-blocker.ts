/**
 * The node to name when another one is locked behind a chain of requirements.
 *
 * The student cannot see the title of a locked node (HU-05 CA2), so when the requirement that
 * is missing is itself locked there is nothing to name. Walking back along the chain, the first
 * node the student can see is the one to do now, and the one worth pointing at.
 *
 * @param start the requirement that is missing right behind the locked node
 * @param isVisible whether the student can see (and so name) a node
 * @param previousOf the requirement that is missing behind a node, if any
 * @returns the first visible node of the chain, or undefined when the chain ends on hidden nodes
 */
export function nearestVisibleBlocker(
  start: string | undefined,
  isVisible: (nodeId: string) => boolean,
  previousOf: (nodeId: string) => string | undefined,
): string | undefined {
  const seen = new Set<string>();
  let nodeId = start;
  while (nodeId && !seen.has(nodeId)) {
    if (isVisible(nodeId)) return nodeId;
    seen.add(nodeId);
    nodeId = previousOf(nodeId);
  }
  return undefined;
}
