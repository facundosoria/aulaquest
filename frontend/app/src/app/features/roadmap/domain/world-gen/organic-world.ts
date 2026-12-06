import { genSectionWorld, type WorldLayout, type Placed } from './world-gen';
import { NB, dd, dist, faceDoor, hash, key, rng, type TileRef } from './hex-math';
import { getRoadModelAndRot, G } from './auto-tiler';
import { JAPAN_KIT } from './japan-kit';
import { CYBER } from './cyberpunk-kit';
import {
  ZOMBIE_MODELS,
  ZOMBIE_DEAD_TREE,
  ZOMBIE_CAMPFIRE,
  ZOMBIE_WRECK_FIRE,
  isZombieCharacter,
} from './zombie-assets';
import type { Section } from './world-types';
import type { HexTerrainCell, HexTerrainData, OrganicBiome } from './hex-terrain-data';
import { hexTerrainCanStep } from './hex-terrain-data';

interface ScenePattern {
  kind: string;
  lots: readonly TileRef[];
  radius: number;
}
const scene = (kind: string, radius: number, lots: readonly [number, number][]): ScenePattern => ({
  kind,
  radius,
  lots: lots.map(([q, r]) => ({ q, r })),
});
const PATTERNS: Record<OrganicBiome, readonly ScenePattern[]> = {
  meadow: [
    scene('forest-glade', 6, [
      [-3, 1],
      [2, -2],
      [1, 3],
    ]),
    scene('lakeside-orchard', 7, [
      [-4, 0],
      [2, 3],
    ]),
    scene('hill-market', 5, [
      [-2, -1],
      [3, -2],
      [0, 3],
      [-4, 3],
    ]),
    scene('harvest-clearing', 6, [
      [0, -3],
      [3, 1],
      [-3, 2],
    ]),
  ],
  desert: [
    scene('oasis', 7, [
      [-4, 2],
      [3, 0],
    ]),
    scene('bazaar', 5, [
      [-3, 0],
      [0, -2],
      [3, -1],
      [0, 3],
    ]),
    scene('dune-camp', 6, [
      [-3, 3],
      [1, 0],
      [2, -4],
    ]),
    scene('buried-ruins', 6, [
      [-4, 1],
      [2, 2],
      [1, -3],
    ]),
  ],
  space: [
    scene('lunar-crater', 7, [
      [-4, 1],
      [3, 2],
    ]),
    scene('radar-base', 5, [
      [-2, 0],
      [2, -3],
      [1, 3],
    ]),
    scene('solar-field', 6, [
      [-3, -1],
      [0, 3],
      [4, -2],
    ]),
    scene('moon-ridge', 6, [
      [-3, 2],
      [2, 1],
      [1, -4],
    ]),
  ],
  zombie: [
    scene('overgrown-square', 6, [
      [-3, 1],
      [1, -3],
      [3, 0],
    ]),
    scene('abandoned-yard', 7, [
      [-4, 0],
      [3, 2],
    ]),
    scene('survivor-camp', 5, [
      [-2, -1],
      [2, 0],
      [0, 3],
      [-4, 3],
    ]),
    scene('wreckage-alley', 6, [
      [-3, 0],
      [1, -3],
      [2, 3],
    ]),
  ],
  cemetery: [
    scene('crypt-garden', 6, [
      [-3, 2],
      [2, 0],
      [1, -4],
    ]),
    scene('willow-pond', 7, [
      [-4, 1],
      [3, -1],
    ]),
    scene('graveyard-court', 5, [
      [-2, -1],
      [2, -2],
      [0, 3],
    ]),
    scene('chapel-hill', 6, [
      [-3, 0],
      [1, 3],
      [3, -3],
    ]),
  ],
  cyberpunk: [
    scene('neon-plaza', 6, [
      [-3, 1],
      [2, -2],
      [1, 3],
    ]),
    scene('industrial-yard', 7, [
      [-4, 0],
      [3, 1],
    ]),
    scene('arcade-alley', 5, [
      [-3, 0],
      [0, -3],
      [3, -1],
      [0, 3],
    ]),
    scene('skyline-terrace', 6, [
      [-3, 2],
      [1, -3],
      [3, 0],
    ]),
  ],
  pirate: [
    scene('tidal-lagoon', 7, [
      [-4, 1],
      [3, 2],
    ]),
    scene('palm-cove', 6, [
      [-3, 0],
      [1, -3],
      [2, 3],
    ]),
    scene('smugglers-market', 5, [
      [-2, -1],
      [2, 0],
      [0, 3],
      [-4, 3],
    ]),
    scene('lookout-bluff', 6, [
      [-3, 2],
      [2, 1],
      [1, -4],
    ]),
  ],
  japan: [
    {
      kind: 'courtyard',
      radius: 5,
      lots: [
        { q: -2, r: 1 },
        { q: 2, r: 0 },
        { q: 0, r: -3 },
      ],
    },
    {
      kind: 'temple-garden',
      radius: 6,
      lots: [
        { q: 0, r: 0 },
        { q: 4, r: -3 },
      ],
    },
    {
      kind: 'village-lane',
      radius: 5,
      lots: [
        { q: -4, r: 1 },
        { q: 0, r: -1 },
        { q: 3, r: 0 },
        { q: 1, r: 4 },
      ],
    },
    {
      kind: 'orchard',
      radius: 6,
      lots: [
        { q: -3, r: 0 },
        { q: 2, r: 2 },
        { q: 2, r: -4 },
      ],
    },
  ],
  snow: [
    {
      kind: 'sheltered-camp',
      radius: 5,
      lots: [
        { q: -2, r: 0 },
        { q: 2, r: -2 },
        { q: 1, r: 3 },
      ],
    },
    {
      kind: 'frozen-lake',
      radius: 7,
      lots: [
        { q: -4, r: 0 },
        { q: 3, r: 2 },
      ],
    },
    {
      kind: 'pine-clearing',
      radius: 6,
      lots: [
        { q: -3, r: 2 },
        { q: 1, r: 0 },
        { q: 3, r: -4 },
      ],
    },
    {
      kind: 'snow-ridge',
      radius: 5,
      lots: [
        { q: -3, r: 0 },
        { q: 1, r: -2 },
        { q: 4, r: -1 },
      ],
    },
  ],
  lava: [
    {
      kind: 'basalt-shelf',
      radius: 5,
      lots: [
        { q: -3, r: 0 },
        { q: 1, r: 2 },
        { q: 3, r: -3 },
      ],
    },
    {
      kind: 'crater-approach',
      radius: 7,
      lots: [
        { q: -4, r: 1 },
        { q: 3, r: -1 },
      ],
    },
    {
      kind: 'ash-court',
      radius: 5,
      lots: [
        { q: -2, r: 1 },
        { q: 2, r: -2 },
        { q: 1, r: 4 },
      ],
    },
    {
      kind: 'volcanic-ridge',
      radius: 6,
      lots: [
        { q: -4, r: 2 },
        { q: 0, r: 0 },
        { q: 4, r: -3 },
      ],
    },
  ],
};
const rotate = (p: TileRef, n: number): TileRef => {
  let { q, r } = p;
  for (let i = 0; i < n; i++) [q, r] = [-r, q + r];
  return { q, r };
};

/** Finite, asymmetric patches grow around the content while retaining the original hex assets.
 * Content ids and prerequisite relationships come from the legacy generator; only placement changes.
 * Appending nodes consumes later lots. Pass `previous` to retain destinations across deletions/reorders.
 */
export function genOrganicSectionWorld(
  section: Section,
  subjectId: string,
  options: { seed?: string; previous?: WorldLayout } = {},
): WorldLayout {
  const source = genSectionWorld(section, subjectId);
  const biome = source.biome,
    seed = options.seed ?? `${subjectId}:${section.id}:${biome}:organic-v1`,
    random = rng(hash(seed));
  const plots: TileRef[] = [],
    all = new Map<string, TileRef>(),
    graph = new Map<string, Set<string>>();
  const scenes: HexTerrainData['scenes'] = [],
    centers: TileRef[] = [{ q: 0, r: 0 }],
    available: TileRef[] = [];
  const spawn = { q: 0, r: 0 },
    chest = { q: -4, r: -5 };
  const dryFeatures = biome === 'space' || biome === 'zombie' || biome === 'cyberpunk';
  const pond = biome === 'snow' ? { q: 7, r: -6 } : { q: -6, r: 6 };
  const pools = [{ center: pond, radius: 2 }];
  const poolAt = (p: TileRef): boolean => pools.some(pool => dd(p, pool.center) <= pool.radius);
  const add = (p: TileRef): void => {
    all.set(key(p.q, p.r), { q: p.q, r: p.r });
  };
  const blob = (p: TileRef, radius: number): void => {
    for (let q = -radius; q <= radius; q++)
      for (let r = -radius; r <= radius; r++)
        if (dist(q, r) <= radius - (hash(`${seed}:${p.q + q}:${p.r + r}`) % 5 === 0 ? 1 : 0))
          add({ q: p.q + q, r: p.r + r });
  };
  const allowed = (p: TileRef): boolean =>
    plots.every(t => dd(p, t) >= 3) && dd(p, spawn) >= 3 && dd(p, chest) >= 3 && dd(p, pond) >= 5;
  const nextPlot = (): TileRef => {
    while (!available.length) {
      const candidates: TileRef[] = [];
      for (const c of centers)
        for (let d = 0; d < 6; d++) {
          const ray = rotate(
            {
              q: 10 + (hash(`${seed}:${c.q}:${c.r}:${d}`) % 5),
              r: -2 + (hash(`${seed}:${d}:${c.r}:${c.q}`) % 5),
            },
            d,
          );
          const p = { q: c.q + ray.q, r: c.r + ray.r };
          if (centers.every(t => dd(p, t) >= 9) && dd(p, pond) >= 6) candidates.push(p);
        }
      const score = (p: TileRef): number =>
        Math.hypot(p.q + p.r * 0.43, p.r * 0.8) *
          (1 + 0.22 * Math.sin(Math.atan2(p.r, p.q) * 3 + 0.7)) +
        (hash(`${seed}:${p.q}:${p.r}`) % 100) * 0.025;
      candidates.sort((a, b) => score(a) - score(b) || a.q - b.q || a.r - b.r);
      const center = candidates[0];
      if (!center) throw new Error('No organic growth frontier');
      centers.push(center);
      const patterns = PATTERNS[biome],
        pattern =
          patterns[(hash(`${seed}:scene:${scenes.length}`) + scenes.length) % patterns.length],
        turn = Math.floor(random() * 6);
      scenes.push({
        id: `scene-${scenes.length}`,
        kind: pattern.kind,
        center,
        radius: pattern.radius,
      });
      blob(center, pattern.radius);
      for (const offset of pattern.lots) {
        const p = rotate(offset, turn),
          candidate = { q: center.q + p.q, r: center.r + p.r };
        if (allowed(candidate)) available.push(candidate);
      }
    }
    const p = available.shift()!;
    if (!allowed(p)) return nextPlot();
    return p;
  };
  const reserve = <T extends TileRef>(
    item: T,
    preferred?: TileRef,
  ): T & { ox: number; oz: number } => {
    const old =
      options.previous &&
      ('attachmentId' in item
        ? options.previous.attachments.find(p => p.attachmentId === item.attachmentId)
        : 'moduleId' in item
          ? options.previous.modules.find(p => p.moduleId === item.moduleId)
          : undefined);
    // Reconcile by educational identity, never by array index: removing one node must not
    // assign its former coordinates to an unrelated surviving node.
    const p = old
      ? { q: old.q, r: old.r }
      : preferred && allowed(preferred)
        ? preferred
        : nextPlot();
    plots.push(p);
    blob(p, 3);
    return { ...item, ...p, ox: 0, oz: 0 };
  };
  const modules: WorldLayout['modules'] = [],
    attachments: WorldLayout['attachments'] = [];
  for (const m of source.modules
    .filter(m => m.moduleId.startsWith('__') && !m.moduleId.startsWith('__flag'))
    .sort((a, b) => a.moduleId.localeCompare(b.moduleId)))
    modules.push(reserve(m, m.moduleId.includes('market') ? { q: -4, r: 0 } : { q: 4, r: -2 }));
  const castle = reserve(source.castle, { q: 1, r: 7 });
  const hqs = source.hqs.map(p => reserve(p));
  const portals = source.portals?.map(p => reserve(p));
  for (const m of source.modules.filter(m => !m.moduleId.startsWith('__'))) {
    modules.push(reserve(m));
    for (const a of source.attachments.filter(a => a.moduleId === m.moduleId))
      attachments.push(reserve(a));
  }
  for (const a of source.attachments.filter(
    a => !attachments.some(b => b.attachmentId === a.attachmentId),
  ))
    attachments.push(reserve(a));
  for (const scene of scenes) {
    if (!/garden|lake|crater|oasis|pond|lagoon|plaza|yard/.test(scene.kind)) continue;
    const candidates = [
      scene.center,
      ...NB.map(([q, r]) => ({ q: scene.center.q + q * 3, r: scene.center.r + r * 3 })),
    ];
    const center = candidates.find(
      p =>
        plots.every(t => dd(p, t) >= 4) &&
        pools.every(pool => dd(p, pool.center) >= 7) &&
        dd(p, spawn) >= 5 &&
        dd(p, chest) >= 5,
    );
    if (center) pools.push({ center, radius: 2 });
  }
  const occupied = new Set(plots.map(p => key(p.q, p.r)));
  const road = (p: TileRef): void => {
    add(p);
    if (!graph.has(key(p.q, p.r))) graph.set(key(p.q, p.r), new Set());
  };
  const connect = (from: TileRef, to: TileRef): void => {
    // A* follows the landscape and existing streets; buildings and ponds remain reserved.
    const open = [{ p: from, g: 0, f: dd(from, to) }],
      best = new Map<string, number>([[key(from.q, from.r), 0]]),
      came = new Map<string, TileRef>();
    let found = false;
    for (let iteration = 0; open.length && iteration < 15000; iteration++) {
      open.sort((a, b) => a.f - b.f);
      const current = open.shift()!,
        p = current.p,
        k = key(p.q, p.r);
      if (dd(p, to) === 0) {
        found = true;
        break;
      }
      if (current.g > (best.get(k) ?? Infinity)) continue;
      for (const [q, r] of NB) {
        const n = { q: p.q + q, r: p.r + r },
          nk = key(n.q, n.r);
        if (occupied.has(nk) || (!dryFeatures && biome !== 'snow' && poolAt(n))) continue;
        const cost =
          current.g +
          (graph.has(nk) ? 0.72 : 1.1) +
          (hash(`${seed}:${n.q >> 1}:${n.r >> 1}`) % 13) * 0.045;
        if (cost < (best.get(nk) ?? Infinity)) {
          best.set(nk, cost);
          came.set(nk, p);
          open.push({ p: n, g: cost, f: cost + dd(n, to) * 0.7 });
        }
      }
    }
    if (!found) throw new Error('Organic street cannot reach its destination');
    let p = to;
    road(p);
    while (dd(p, from)) {
      const prev = came.get(key(p.q, p.r))!;
      road(prev);
      graph.get(key(p.q, p.r))!.add(key(prev.q, prev.r));
      graph.get(key(prev.q, prev.r))!.add(key(p.q, p.r));
      p = prev;
    }
  };
  road(spawn);
  blob(spawn, 5);
  const nearestRoad = (p: TileRef): TileRef =>
    [...graph.keys()]
      .map(k => {
        const [q, r] = k.split(',').map(Number);
        return { q, r };
      })
      .sort((a, b) => dd(a, p) - dd(b, p) || a.q - b.q || a.r - b.r)[0];
  const destinations = [...modules, castle, ...hqs, ...(portals ?? []), ...attachments];
  const entrances: NonNullable<HexTerrainData['entrances']> = [];
  const doorSockets = new Map<string, Set<string>>();
  for (const item of destinations) {
    const street = nearestRoad(item);
    const door = NB.map(([q, r]) => ({ q: item.q + q, r: item.r + r }))
      .filter(p => !occupied.has(key(p.q, p.r)) && !(!dryFeatures && biome !== 'snow' && poolAt(p)))
      .sort((a, b) => dd(a, street) - dd(b, street))[0];
    if (!door) throw new Error('No clear organic doorway');
    connect(street, door);
    item.rotY = faceDoor(item.q, item.r, door.q, door.r);
    entrances.push({ from: { q: door.q, r: door.r }, to: { q: item.q, r: item.r } });
    const socketKey = key(door.q, door.r);
    const sockets = doorSockets.get(socketKey) ?? new Set<string>();
    sockets.add(key(item.q, item.r));
    doorSockets.set(socketKey, sockets);
  }
  for (const scene of scenes) {
    if (hash(`${seed}:${scene.id}:loop`) % 3 === 0) {
      const neighbors = [...graph.keys()]
        .map(k => {
          const [q, r] = k.split(',').map(Number);
          return { q, r };
        })
        .filter(p => dd(p, scene.center) < scene.radius + 1);
      if (neighbors.length > 2) connect(neighbors[0], neighbors[neighbors.length - 1]);
    }
  }
  const rewardChestArea = {
    entry: { q: -4, r: -1 },
    chest,
    tiles: [chest, ...NB.map(([q, r]) => ({ q: chest.q + q, r: chest.r + r }))],
    connection: [
      { q: -4, r: -2 },
      { q: -4, r: -3 },
      { q: -4, r: -4 },
    ],
  };
  connect(nearestRoad(rewardChestArea.entry), rewardChestArea.entry);
  connect(rewardChestArea.entry, chest);
  blob(chest, 2);
  for (const k of graph.keys()) {
    const [q, r] = k.split(',').map(Number);
    blob({ q, r }, 2 + (hash(`${seed}:${q >> 2}:${r >> 2}`) % 2));
  }
  // Broad meadows fill between neighboring compositions, keeping the settlement one continuous mass.
  for (const c of centers) blob(c, 4);
  for (const pool of pools) blob(pool.center, 4);
  // Close tiny accidental pinholes while leaving the planned ponds and coastline intact.
  for (let pass = 0; pass < 2; pass++) {
    const holes = new Map<string, TileRef>();
    for (const p of all.values())
      for (const [q, r] of NB) {
        const n = { q: p.q + q, r: p.r + r },
          k = key(n.q, n.r);
        if (!all.has(k) && NB.filter(([dq, dr]) => all.has(key(n.q + dq, n.r + dr))).length >= 4)
          holes.set(k, n);
      }
    for (const p of holes.values()) add(p);
  }
  const phase = (hash(seed) % 1000) / 159,
    amplitude = {
      meadow: 1.15,
      desert: 1.35,
      snow: 1.6,
      lava: 1.4,
      space: 0.8,
      japan: 1.1,
      zombie: 0.7,
      cemetery: 0.95,
      cyberpunk: 0.85,
      pirate: 1.25,
    }[biome];
  const field = (p: TileRef): number =>
    Math.max(
      0,
      0.65 +
        amplitude *
          (0.48 * Math.sin(p.q * 0.047 + phase) +
            0.34 * Math.sin(p.r * 0.051 - phase) +
            0.18 * Math.sin((p.q + p.r) * 0.036 + phase * 0.4)),
    );
  const baseHeight = (p: TileRef): number =>
    Math.round((field(p) + 0.72 * Math.max(0, 1 - dd(p, castle) / 9)) / 0.44) * 0.44;
  const elevation = (p: TileRef): number => {
    const pad = plots.find(t => dd(p, t) <= 1);
    return baseHeight(pad ?? p);
  };
  const cells: HexTerrainCell[] = [];
  for (const p of all.values()) {
    const pondTile = poolAt(p) && !graph.has(key(p.q, p.r)) && !plots.some(t => dd(p, t) <= 1);
    cells.push({
      ...p,
      elevation: elevation(p),
      surface: pondTile
        ? biome === 'snow'
          ? 'ice'
          : dryFeatures
            ? 'garden'
            : 'water'
        : hash(`${seed}:${p.q >> 2}:${p.r >> 2}:garden`) % 4 === 0
          ? 'garden'
          : 'land',
    });
  }
  const cellIndex = new Map(cells.map(c => [key(c.q, c.r), c]));
  // Retain gentle, discrete hex levels even where neighboring building pads meet.
  for (let pass = 0; pass < 8; pass++)
    for (const c of cells)
      for (const [q, r] of NB) {
        const n = cellIndex.get(key(c.q + q, c.r + r));
        if (
          n &&
          n.surface !== 'water' &&
          c.surface !== 'water' &&
          c.elevation > n.elevation + 0.5 &&
          !plots.some(p => dd(c, p) <= 1)
        )
          c.elevation = n.elevation + 0.44;
      }
  const walkable = new Set(cells.filter(c => c.surface !== 'water').map(c => key(c.q, c.r)));
  const reached = new Set([key(spawn.q, spawn.r)]),
    queue = [spawn];
  for (const p of queue)
    for (const [q, r] of NB) {
      const n = { q: p.q + q, r: p.r + r },
        k = key(n.q, n.r);
      if (walkable.has(k) && !reached.has(k)) {
        queue.push(n);
        reached.add(k);
      }
    }
  const terrain: HexTerrainData = {
    seed,
    style: biome,
    cells: cells.filter(c => c.surface === 'water' || reached.has(key(c.q, c.r))),
    scenes,
    stairs: [],
    entrances,
  };
  const roadInfo = (q: number, r: number): ReturnType<typeof getRoadModelAndRot> => {
    const k = key(q, r),
      edges = graph.get(k)!;
    return getRoadModelAndRot(
      NB.flatMap(([dq, dr], i) =>
        edges.has(key(q + dq, r + dr)) || doorSockets.get(k)?.has(key(q + dq, r + dr)) ? [i] : [],
      ),
    );
  };
  const roads: Placed[] = [...graph].map(([k]) => {
    const [q, r] = k.split(',').map(Number);
    return {
      q,
      r,
      ...roadInfo(q, r),
      ox: 0,
      oz: 0,
      group: '__start',
    };
  });
  for (const [k, edges] of graph)
    for (const end of edges) {
      if (k >= end) continue;
      const a = cellIndex.get(k)!,
        b = cellIndex.get(end)!;
      if (Math.abs(a.elevation - b.elevation) > 0.05)
        terrain.stairs.push({ from: { q: a.q, r: a.r }, to: { q: b.q, r: b.r } });
    }
  const accessSteps = (path: TileRef[]): void => {
    for (let i = 1; i < path.length; i++) {
      const from = path[i - 1],
        to = path[i];
      const a = cellIndex.get(key(from.q, from.r))!,
        b = cellIndex.get(key(to.q, to.r))!;
      if (
        Math.abs(a.elevation - b.elevation) > 0.05 &&
        !terrain.stairs.some(
          e =>
            (dd(e.from, from) === 0 && dd(e.to, to) === 0) ||
            (dd(e.from, to) === 0 && dd(e.to, from) === 0),
        )
      ) {
        terrain.stairs.push({ from, to });
      }
    }
  };
  for (const entrance of entrances) accessSteps([entrance.from, entrance.to]);
  const reserved = new Set(
    [...rewardChestArea.tiles, ...rewardChestArea.connection].map(p => key(p.q, p.r)),
  );
  const zombie = biome === 'zombie';
  const cyber = biome === 'cyberpunk';
  const lampModel = zombie ? ZOMBIE_MODELS.streetLight : cyber ? CYBER.streetlight : null;
  // Street lights are roadside accents, never part of the vegetation/junk scatter pool.
  const templates = [
    ...new Map(source.decor.filter(d => d.model !== lampModel).map(d => [d.model, d])).values(),
  ].sort((a, b) => a.model.localeCompare(b.model));
  if (biome === 'snow' && !templates.some(d => d.model.endsWith('/pine_snow.glb')))
    templates.push({
      q: 0,
      r: 0,
      model: `${G}/decoration/nature/pine_snow.glb`,
      ox: 0,
      oz: 0,
      rotY: 0,
    });
  const forest = templates.filter(d =>
    (biome === 'lava' || biome === 'space'
      ? /rock|crystal|solar/i
      : biome === 'desert'
        ? /cactus|palm|rock/i
        : /tree|pine|palm/i
    ).test(d.model),
  );
  const decor: Placed[] = [];
  for (const cell of terrain.cells) {
    const k = key(cell.q, cell.r);
    if (
      cell.surface === 'water' ||
      cell.surface === 'ice' ||
      graph.has(k) ||
      reserved.has(k) ||
      plots.some(p => dd(p, cell) < 2)
    )
      continue;
    const chance = (hash(`${seed}:${k}:prop`) % 1000) / 1000,
      grove =
        0.5 +
        0.28 * Math.sin(cell.q * 0.28 + phase) * Math.cos(cell.r * 0.23 - phase) +
        0.22 * Math.sin((cell.q + cell.r) * 0.19 + phase);
    if (
      chance > (zombie || cyber ? (grove > 0.5 ? 0.16 : 0.055) : grove > 0.5 ? 0.62 : 0.16) ||
      decor.some(d => dd(d, cell) < (zombie || cyber || hash(`${seed}:${k}:spacing`) % 2 ? 2 : 1))
    )
      continue;
    const pool = !zombie && !cyber && forest.length && grove > 0.35 ? forest : templates,
      template = pool[hash(`${seed}:${k}:model`) % pool.length];
    if (zombie && template) {
      const character = isZombieCharacter(template.model);
      const limit = character
        ? 3
        : template.model === ZOMBIE_DEAD_TREE
          ? Math.max(1, Math.ceil(section.modules.length / 4))
          : template.model === ZOMBIE_CAMPFIRE || template.model === ZOMBIE_WRECK_FIRE
            ? 2
            : Infinity;
      const repeats = decor.filter(d =>
        character ? isZombieCharacter(d.model) : d.model === template.model,
      ).length;
      if (repeats >= limit) continue;
    }
    if (template)
      decor.push({
        ...template,
        q: cell.q,
        r: cell.r,
        ox: ((hash(k) % 5) - 2) * 0.04,
        oz: ((hash(`${k}:z`) % 5) - 2) * 0.04,
        rotY: (hash(`${seed}:${k}:turn`) / 2 ** 32) * Math.PI * 2,
        ...(zombie && template.model === ZOMBIE_DEAD_TREE ? { s: 0.8 } : {}),
      });
  }
  if (lampModel) {
    const lamps: Placed[] = [];
    const budget = zombie
      ? Math.max(1, Math.ceil(section.modules.length / 10))
      : Math.min(48, Math.max(2, Math.ceil(roads.length / 8)));
    const adjacentRoads = (p: TileRef): TileRef[] =>
      NB.map(([q, r]) => ({ q: p.q + q, r: p.r + r })).filter(n => graph.has(key(n.q, n.r)));
    const junction = (p: TileRef): number =>
      Math.max(0, ...adjacentRoads(p).map(n => graph.get(key(n.q, n.r))!.size));
    const candidates = terrain.cells
      .filter(
        c =>
          c.surface !== 'water' &&
          !graph.has(key(c.q, c.r)) &&
          !reserved.has(key(c.q, c.r)) &&
          adjacentRoads(c).length > 0 &&
          plots.every(p => dd(p, c) >= 2) &&
          decor.every(d => dd(d, c) >= 2) &&
          dd(c, spawn) >= 3 &&
          dd(c, chest) >= 3,
      )
      .sort(
        (a, b) =>
          junction(b) - junction(a) ||
          hash(`${seed}:${a.q}:${a.r}:lamp`) - hash(`${seed}:${b.q}:${b.r}:lamp`),
      );
    for (const p of candidates) {
      if (lamps.length >= budget) break;
      if (lamps.some(lamp => dd(lamp, p) < (zombie ? 9 : 6))) continue;
      const road = adjacentRoads(p)[0];
      lamps.push({
        q: p.q,
        r: p.r,
        model: lampModel,
        ox: 0,
        oz: 0,
        s: zombie ? 0.72 : 0.78,
        rotY: faceDoor(p.q, p.r, road.q, road.r),
      });
    }
    decor.push(...lamps);
  }
  if (biome === 'japan') {
    const houseAccess = (house: TileRef, avoidProps: boolean): TileRef[] | null => {
      const start = key(house.q, house.r);
      const blockedProps = new Set(decor.map(p => key(p.q, p.r)));
      const queue = [house],
        came = new Map<string, TileRef | null>([[start, null]]);
      for (const p of queue) {
        const k = key(p.q, p.r);
        if (graph.has(k)) {
          const path = [p];
          let previous = came.get(k);
          while (previous) {
            path.push(previous);
            previous = came.get(key(previous.q, previous.r));
          }
          return path;
        }
        for (const [q, r] of NB) {
          const next = { q: p.q + q, r: p.r + r },
            nk = key(next.q, next.r);
          if (
            came.has(nk) ||
            occupied.has(nk) ||
            (avoidProps && blockedProps.has(nk)) ||
            !hexTerrainCanStep(terrain, p, next)
          )
            continue;
          came.set(nk, p);
          queue.push(next);
        }
      }
      return null;
    };
    for (const scene of scenes) {
      const p = terrain.cells.find(
        c =>
          dd(c, scene.center) <= 2 &&
          !graph.has(key(c.q, c.r)) &&
          !plots.some(t => dd(t, c) < 2) &&
          !decor.some(d => dd(d, c) < 1) &&
          c.surface !== 'water',
      );
      if (p) {
        const path = houseAccess(p, true) ?? houseAccess(p, false);
        if (!path || path.length < 2) continue;
        const from = path[0],
          doorstep = path[path.length - 2];
        const accessKeys = new Set(path.slice(1).map(t => key(t.q, t.r)));
        // If a plot was boxed in by scenery, clear only the narrow access corridor.
        for (let i = decor.length - 1; i >= 0; i--)
          if (accessKeys.has(key(decor[i].q, decor[i].r))) decor.splice(i, 1);
        decor.push({
          ...p,
          model: JAPAN_KIT.house,
          ox: 0,
          oz: 0,
          rotY: faceDoor(p.q, p.r, doorstep.q, doorstep.r),
        });
        occupied.add(key(p.q, p.r));
        entrances.push({ from, to: { q: p.q, r: p.r }, via: path.slice(1, -1) });
        const k = key(from.q, from.r),
          sockets = doorSockets.get(k) ?? new Set<string>();
        sockets.add(key(path[1].q, path[1].r));
        doorSockets.set(k, sockets);
        Object.assign(
          roads.find(r => r.q === from.q && r.r === from.r)!,
          roadInfo(from.q, from.r),
        );
        accessSteps(path);
      }
    }
    for (const m of modules.filter(m => !m.moduleId.startsWith('__'))) {
      const door = roads.filter(p => dd(p, m) === 1).sort((a, b) => a.q - b.q || a.r - b.r)[0];
      if (door && hash(m.moduleId) % 3 !== 0)
        decor.push({ ...door, model: JAPAN_KIT.torii, rotY: m.rotY });
    }
  }
  const ridge: Placed[] = [],
    volcanoes: TileRef[] = [];
  if (biome === 'lava') {
    const old =
      source.ridge.find(p => source.volcanoes.some(v => dd(p, v) === 0)) ?? source.ridge[0];
    if (old) {
      const p = { q: pond.q - 3, r: pond.r + 3 };
      blob(p, 3);
      const extra = [...all.values()].filter(p => !cellIndex.has(key(p.q, p.r)));
      for (const p of extra)
        terrain.cells.push({ ...p, elevation: baseHeight(p), surface: 'land' });
      ridge.push({ ...old, ...p, s: Math.min(old.s ?? 2, 2.4) });
      volcanoes.push(p);
    }
  }
  const land = terrain.cells.filter(c => c.surface !== 'water'),
    water = new Map<string, TileRef>(
      terrain.cells.filter(c => c.surface === 'water').map(c => [key(c.q, c.r), c]),
    );
  const landKeys = new Set(land.map(c => key(c.q, c.r)));
  for (const p of land)
    for (const [q, r] of NB) {
      const n = { q: p.q + q, r: p.r + r };
      if (!landKeys.has(key(n.q, n.r))) water.set(key(n.q, n.r), n);
    }
  const npcs = source.npcs.map(n => {
    const owner =
      modules.find(m => m.moduleId === n.moduleId) ??
      modules.find(m => m.moduleId.includes('library')) ??
      castle;
    const door = roads.find(p => dd(p, owner) === 1) ?? spawn;
    const next = roads.find(p => dd(p, door) === 1) ?? door;
    return { ...n, ...door, patrolTo: { q: next.q, r: next.r } };
  });
  modules.push(
    ...source.modules
      .filter(m => m.moduleId.startsWith('__flag'))
      .map(m => ({ ...m, ...spawn, ox: -0.4, oz: 0.3 })),
  );
  return {
    ...source,
    city: true,
    terrain,
    tiles: land.filter(p => !graph.has(key(p.q, p.r))),
    roads,
    modules,
    attachments,
    castle,
    portals,
    npcs,
    decor,
    ridge,
    volcanoes,
    waters: [...water.values()],
    islets: [],
    streets: [],
    clouds: source.clouds
      .slice(0, Math.max(3, scenes.length))
      .map((c, i) => ({ ...c, ...(scenes[i % scenes.length]?.center ?? spawn) })),
    hqs,
    spawn,
    rewardChestArea,
    boundR: Math.max(...land.map(p => dist(p.q, p.r))) + 6,
  };
}
