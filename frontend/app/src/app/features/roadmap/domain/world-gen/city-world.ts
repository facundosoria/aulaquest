import { genSectionWorld, type WorldLayout, type Placed } from './world-gen';
import type { Section } from './world-types';
import { NB, dist, faceDoor, hash, key, rng, type TileRef } from './hex-math';
import { getRoadModelAndRot } from './auto-tiler';
import { JAPAN_KIT } from './japan-kit';

const BLOCK = 5;
const LOT_CENTER = 2;

/** Check the whole crossing: equal-height centers can still straddle a terrace edge. */
export function cityCanStep(a: TileRef, b: TileRef): boolean {
  let previous = cityHeight(a.q, a.r);
  for (let i = 1; i <= 16; i++) {
    const height = cityHeight(a.q + ((b.q - a.q) * i) / 16, a.r + ((b.r - a.r) * i) / 16);
    // Leave clearance for the controller's arrival tolerance at a street corner.
    if (Math.abs(height - previous) > 0.3 + 1e-6) return false;
    previous = height;
  }
  return true;
}

/** Elevation in nominal world units (two units per hex). Street corridors join the terraces. */
export function cityHeight(q: number, r: number): number {
  const tier = Math.max(0, Math.floor((r + 8.5) / 14));
  const street = Math.min(((q % BLOCK) + BLOCK) % BLOCK, BLOCK - (((q % BLOCK) + BLOCK) % BLOCK));
  if (street <= 1.25) {
    const next = Math.max(0, Math.round((r - 5.5) / 14));
    const boundary = 5.5 + next * 14;
    if (r >= boundary - 2 && r <= boundary + 2) return next * 1.6 + ((r - boundary + 2) / 4) * 1.6;
  }
  return tier * 1.6;
}

/** Stable frontier growth: asymmetric lobes follow the terrain instead of a circle or long strip. */
function* blocks(): Generator<TileRef, undefined, void> {
  const frontier = new Map<string, TileRef>([['0,0', { q: 0, r: 0 }]]),
    used = new Set<string>();
  const score = (p: TileRef): number => {
    const a = Math.atan2(p.r, p.q);
    return (
      Math.hypot(p.q + p.r * 0.3, p.r * 0.9) *
        (1 + 0.28 * Math.sin(a * 3 + 0.7) + 0.18 * Math.cos(a * 2)) +
      (hash(key(p.q, p.r)) % 100) * 0.004
    );
  };
  while (frontier.size) {
    const p = [...frontier.values()].sort(
      (a, b) => score(a) - score(b) || a.q - b.q || a.r - b.r,
    )[0];
    frontier.delete(key(p.q, p.r));
    used.add(key(p.q, p.r));
    yield p;
    for (const [q, r] of [
      [1, 0],
      [-1, 0],
      [0, 1],
      [0, -1],
    ]) {
      const next = { q: p.q + q, r: p.r + r },
        k = key(next.q, next.r);
      if (!used.has(k)) frontier.set(k, next);
    }
  }
}

/** Reuses the established content catalogue, then constructs a compact, continuous city around it. */
export function genCitySectionWorld(section: Section, subjectId: string): WorldLayout {
  const source = genSectionWorld(section, subjectId);
  const random = rng(hash(`${subjectId}:${section.id}:city`));
  const all = new Map<string, TileRef>(),
    graph = new Map<string, Set<string>>();
  const iterator = blocks();
  const add = (p: TileRef): void => {
    all.set(key(p.q, p.r), p);
  };
  const link = (a: TileRef, b: TileRef): void => {
    let p = { ...a };
    add(p);
    while (p.q !== b.q || p.r !== b.r) {
      const next = NB.map(([q, r]) => ({ q: p.q + q, r: p.r + r })).sort(
        (x, y) => dist(x.q - b.q, x.r - b.r) - dist(y.q - b.q, y.r - b.r),
      )[0];
      const ak = key(p.q, p.r),
        bk = key(next.q, next.r);
      if (!graph.has(ak)) graph.set(ak, new Set());
      if (!graph.has(bk)) graph.set(bk, new Set());
      graph.get(ak)!.add(bk);
      graph.get(bk)!.add(ak);
      add(next);
      p = next;
    }
  };
  const lot = (): TileRef => {
    let cell = iterator.next().value!;
    // Keep a permanent garden and reward plaza beside the entrance.
    if (cell.q === -1 && cell.r === -1) cell = iterator.next().value!;
    const q = cell.q * BLOCK,
      r = cell.r * BLOCK;
    for (let x = -1; x <= BLOCK + 1; x++)
      for (let z = -1; z <= BLOCK + 1; z++) {
        if ((x === -1 && z === -1) || (x === BLOCK + 1 && z === BLOCK + 1)) continue;
        add({ q: q + x, r: r + z });
      }
    // A shared network around each lot, with small bends and short building approaches.
    for (const edge of [0, BLOCK]) {
      const horizontal = (hash(`${q}:${r + edge}`) % 2) * 2 - 1;
      const vertical = (hash(`${q + edge}:${r}`) % 2) * 2 - 1;
      let previous = { q, r: r + edge };
      for (let i = 1; i <= BLOCK; i++) {
        const p = { q: q + i, r: r + edge + (i >= 2 && i <= 4 ? horizontal : 0) };
        link(previous, p);
        previous = p;
      }
      previous = { q: q + edge, r };
      for (let i = 1; i <= BLOCK; i++) {
        const p = { q: q + edge + (i >= 2 && i <= 4 ? vertical : 0), r: r + i };
        link(previous, p);
        previous = p;
      }
    }
    const p = { q: q + LOT_CENTER, r: r + LOT_CENTER };
    link({ q: p.q, r: r + horizontalApproach(q, r) }, { q: p.q, r: p.r - 1 });
    return p;
  };
  const relocate = <T extends Placed>(item: T): T => {
    const p = lot();
    return { ...item, ...p, ox: 0, oz: 0, rotY: faceDoor(p.q, p.r, p.q, p.r - 1) };
  };
  const modules: WorldLayout['modules'] = [],
    attachments: WorldLayout['attachments'] = [];
  for (const item of source.modules
    .filter(m => m.moduleId.startsWith('__') && !m.moduleId.startsWith('__flag'))
    .sort((a, b) => a.moduleId.localeCompare(b.moduleId)))
    modules.push(relocate(item));
  for (const [index, item] of source.modules.filter(m => !m.moduleId.startsWith('__')).entries()) {
    // Landmarks punctuate a residential skyline instead of repeating one tall tower at every stop.
    modules.push(
      relocate(
        source.biome === 'japan' && index % 4 !== 3 ? { ...item, model: JAPAN_KIT.house } : item,
      ),
    );
    for (const annex of source.attachments.filter(a => a.moduleId === item.moduleId))
      attachments.push(relocate(annex));
  }
  for (const annex of source.attachments.filter(
    a => !attachments.some(b => b.attachmentId === a.attachmentId),
  ))
    attachments.push(relocate(annex));
  const castle = relocate(source.castle);
  const portals = source.portals?.map(p => ({ ...p, ...lot(), rotY: 0 }));
  const spawn = { q: 0, r: 0 };
  modules.push(
    ...source.modules
      .filter(m => m.moduleId.startsWith('__flag'))
      .map(m => ({ ...m, q: 0, r: 0, ox: -0.4, oz: 0.3 })),
  );
  const chest = { q: -4, r: -4 };
  const rewardChestArea = {
    entry: { q: -4, r: 0 },
    chest,
    tiles: [chest, ...NB.map(([q, r]) => ({ q: chest.q + q, r: chest.r + r }))],
    connection: [
      { q: -4, r: -1 },
      { q: -4, r: -2 },
      { q: -4, r: -3 },
    ],
  };
  link(spawn, { q: -7, r: 0 });
  for (const p of [...rewardChestArea.tiles, ...rewardChestArea.connection]) add(p);
  const first = rewardChestArea.connection[0],
    dq = first.q - rewardChestArea.entry.q,
    dr = first.r - rewardChestArea.entry.r;
  link(rewardChestArea.entry, rewardChestArea.chest);
  const rewardReserved = new Set(
    [...rewardChestArea.tiles, ...rewardChestArea.connection].map(p => key(p.q, p.r)),
  );
  // The approach stays part of the open city, never a disconnected island.
  add({ q: rewardChestArea.chest.q - dq, r: rewardChestArea.chest.r - dr });
  // Rounded, uneven garden edges share land with the street network; no satellite islands.
  const coast = [...all.values()];
  for (const p of coast) {
    const radius = 1 + (hash(`${subjectId}:${p.q >> 2}:${p.r >> 2}`) % 3);
    for (let q = -radius; q <= radius; q++)
      for (let r = -radius; r <= radius; r++) {
        if (dist(q, r) <= radius) add({ q: p.q + q, r: p.r + r });
      }
  }
  const reached = new Set([key(spawn.q, spawn.r)]),
    queue = [spawn];
  for (const p of queue)
    for (const [q, r] of NB) {
      const next = { q: p.q + q, r: p.r + r },
        k = key(next.q, next.r);
      if (all.has(k) && !reached.has(k) && cityCanStep(p, next)) {
        reached.add(k);
        queue.push(next);
      }
    }
  for (const k of all.keys()) if (!reached.has(k)) all.delete(k);
  for (const k of graph.keys()) if (!all.has(k)) graph.delete(k);
  const roads: Placed[] = [...graph].map(([k, connections]) => {
    const p = all.get(k)!;
    const directions = NB.flatMap(([q, r], i) =>
      connections.has(key(p.q + q, p.r + r)) ? [i] : [],
    );
    return { ...p, ...getRoadModelAndRot(directions), ox: 0, oz: 0, group: '__start' };
  });
  const free = [...all.values()].filter(
    p =>
      !graph.has(key(p.q, p.r)) &&
      !rewardReserved.has(key(p.q, p.r)) &&
      [...modules, ...attachments, castle, ...(portals ?? [])].every(
        m => dist(p.q - m.q, p.r - m.r) >= 2,
      ),
  );
  const decor: Placed[] = [];
  const greenery = source.decor.filter(d => /tree|cactus|pine|palm|crystal/i.test(d.model));
  for (const p of free) {
    if (random() > 0.42 || decor.some(d => dist(d.q - p.q, d.r - p.r) < 2)) continue;
    const pool = greenery.length && random() < 0.78 ? greenery : source.decor;
    const model = pool[Math.floor(random() * pool.length)];
    if (model) decor.push({ ...model, ...p, ox: 0, oz: 0, rotY: random() * Math.PI * 2 });
  }
  const npcs = source.npcs.map(n => {
    const owner =
      modules.find(m => m.moduleId === n.moduleId) ??
      modules.find(m => m.moduleId.startsWith('__library')) ??
      castle;
    return { ...n, q: owner.q - 1, r: owner.r - 1, patrolTo: { q: owner.q - 1, r: owner.r - 2 } };
  });
  const waters = new Map<string, TileRef>();
  for (const p of all.values())
    for (const [q, r] of NB) {
      const t = { q: p.q + q, r: p.r + r };
      if (!all.has(key(t.q, t.r))) waters.set(key(t.q, t.r), t);
    }
  return {
    ...source,
    city: true,
    tiles: [...all.values()].filter(p => !graph.has(key(p.q, p.r))),
    roads,
    modules,
    attachments,
    castle,
    hqs: [],
    portals,
    npcs,
    decor,
    waters: [...waters.values()],
    islets: [],
    ridge: [],
    streets: [],
    volcanoes: [],
    clouds: [],
    spawn,
    rewardChestArea,
    boundR: Math.max(...[...all.values()].map(p => dist(p.q, p.r))) + 4,
  };
}

function horizontalApproach(q: number, r: number): number {
  return (hash(`${q}:${r}`) % 2) * 2 - 1;
}
