import type { Activity } from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { ResourceEntry } from '../../ui/section-resource-list/section-resource-list.component';

/** A run of the student's list: challenges one after the other, or readings one after the other. */
export type StudentSegment =
  | { readonly kind: 'challenges'; readonly nodes: readonly Activity[] }
  | { readonly kind: 'resources'; readonly entries: readonly ResourceEntry[] };

/**
 * The student's nodes of a unit as one list in the order of the roadmap, the same order the
 * professor sees: challenges and readings mixed, split only where the kind changes (each kind is
 * drawn by its own component). A reading is a row of `entries` keyed by its node; a file with no
 * node, or a node that is not among the activities, goes at the end.
 * @param activities nodes of the unit, in the order of the roadmap
 * @param challenges challenge nodes the student can open
 * @param entries rows of the readings, keyed by their node or, without one, by their file
 * @returns the runs to draw, from first to last
 */
export function studentSegmentsOf(
  activities: readonly Activity[],
  challenges: readonly Activity[],
  entries: readonly ResourceEntry[],
): readonly StudentSegment[] {
  const challengeIds = new Set(challenges.map(node => node.id));
  const entryByKey = new Map(entries.map(entry => [entry.key, entry] as const));
  const placed = new Set<string>();
  const runs: { kind: 'challenges' | 'resources'; items: (Activity | ResourceEntry)[] }[] = [];

  const add = (kind: 'challenges' | 'resources', item: Activity | ResourceEntry): void => {
    const last = runs.at(-1);
    if (last?.kind === kind) last.items.push(item);
    else runs.push({ kind, items: [item] });
  };

  for (const node of activities) {
    if (challengeIds.has(node.id)) {
      add('challenges', node);
      continue;
    }
    const entry = entryByKey.get(node.id);
    if (entry && !placed.has(entry.key)) {
      placed.add(entry.key);
      add('resources', entry);
    }
  }
  for (const entry of entries) {
    if (!placed.has(entry.key)) add('resources', entry);
  }

  return runs.map(run =>
    run.kind === 'challenges'
      ? { kind: 'challenges', nodes: run.items as Activity[] }
      : { kind: 'resources', entries: run.items as ResourceEntry[] },
  );
}
