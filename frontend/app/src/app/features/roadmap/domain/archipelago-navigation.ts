export type PassageDirection = 'previous' | 'next';
interface Section {
  id: string;
  parentId?: string;
  order?: number;
}
interface Point {
  x: number;
  z: number;
}
interface Coast extends Point {
  id: string;
  radius: number;
  shoreline?: readonly (Point & { r: number })[];
}
export const PASSAGE_Z = 27;
/** Five main units; dependent zones always travel with their parent. */
export function archipelagoPages<T extends Section>(sections: readonly T[]): T[][] {
  const units = sections.filter(s => !s.parentId).sort((a, b) => (a.order ?? 0) - (b.order ?? 0));
  const pages: T[][] = [];
  for (let i = 0; i < units.length; i += 5) {
    const page = units.slice(i, i + 5);
    const ids = new Set(page.map(s => s.id));
    pages.push([...page, ...sections.filter(s => s.parentId && ids.has(s.parentId))]);
  }
  return pages;
}
/** Hysteresis measures water distance from the actual collision shoreline when available. */
export function nearbyIsland(
  point: Point,
  islands: readonly Coast[],
  current: string | null,
): string | null {
  let nearest: string | null = null;
  let best = Infinity;
  for (const island of islands) {
    let distance = Math.hypot(point.x - island.x, point.z - island.z) - island.radius;
    if (island.shoreline?.length) {
      distance = Infinity;
      for (const coast of island.shoreline) {
        distance = Math.min(distance, Math.hypot(point.x - coast.x, point.z - coast.z) - coast.r);
      }
    }
    if (distance <= (island.id === current ? 4.5 : 3) && distance < best) {
      best = distance;
      nearest = island.id;
    }
  }
  return nearest;
}
export function nearbyPassage(
  point: Point,
  previous: boolean,
  next: boolean,
): PassageDirection | null {
  if (next && Math.hypot(point.x, point.z + PASSAGE_Z) <= 5) return 'next';
  if (previous && Math.hypot(point.x, point.z - PASSAGE_Z) <= 5) return 'previous';
  return null;
}
