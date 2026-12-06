/**
 * Node the learning map opens on. A node asked for by an entry point (the `node` query param) wins
 * when it belongs to the roadmap; an unknown or missing one falls back to the screen's own choice,
 * so a stale link never leaves the editor without an active node.
 */
export function initialGraphOwner(
  nodes: readonly { id: string }[],
  requested: string | null,
  fallback: () => string | null,
): string | null {
  if (requested && nodes.some(node => node.id === requested)) return requested;
  return fallback();
}
