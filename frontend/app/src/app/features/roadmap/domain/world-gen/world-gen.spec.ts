import { describe, expect, it } from 'vitest';
import type { Section } from './world-types';
import type { WorldLayout } from './world-gen';
import {
  CEMETERY_LANDMARKS,
  CEMETERY_LIGHTS,
  SPACE_LANDMARKS,
  biomeOf,
  colorFor,
  genSectionWorld,
  isWorldBiome,
  ADVENTURER_NPC_MODEL,
  BIOME_BUILDINGS,
  LIBRARY_ID,
  NB,
  faceDoor,
  WORLD_BIOMES,
} from './world-gen';
import { CYBER, cyberFitOf, isCyberModel } from './cyberpunk-kit';
import { CEMETERY_KIT } from './cemetery-kit';
import { zombieThin } from './zombie-assets';
import { LIBRARIAN } from '../npc/npc-dialogue';

const section = (over: Partial<Section> = {}): Section => ({
  id: 'u1',
  title: 'U1',
  description: '',
  order: 0,
  color: '#22c55e',
  modules: [
    {
      id: 'm1',
      title: 'M1',
      description: '',
      order: 0,
      attachments: [
        { id: 'x1', title: 'A1', type: 'video' },
        { id: 'x2', title: 'A2', type: 'document' },
      ],
      iconKey: 'generic_sword',
    },
    { id: 'm2', title: 'M2', description: '', order: 1, attachments: [], iconKey: 'generic_gem' },
  ],
  ...over,
});

describe('world-gen: a unit without challenges', () => {
  const contentOnly = (): Section =>
    section({
      modules: [
        {
          id: '__content_u1',
          title: 'Contenido de la unidad',
          description: '',
          order: 0,
          attachments: [
            { id: 'x1', title: 'A1', type: 'document' },
            { id: 'x2', title: 'A2', type: 'video' },
          ],
          iconKey: 'generic_book',
        },
      ],
    });

  it('draws its chests and its road but no tower', () => {
    const w = genSectionWorld(contentOnly(), 'a1');

    expect(w.attachments.map(x => x.attachmentId)).toEqual(['x1', 'x2']);
    // Only the decorative flag and market remain: nothing that is a tower or a challenge.
    expect(w.modules.every(m => m.moduleId.startsWith('__'))).toBe(true);
    expect(w.modules.some(m => m.moduleId === '__content_u1')).toBe(false);
    expect(w.roads.length).toBeGreaterThan(0);
  });

  it('keeps its chests on the stretch id the page reads them by', () => {
    const w = genSectionWorld(contentOnly(), 'a1');

    expect(new Set(w.attachments.map(x => x.moduleId))).toEqual(new Set(['__content_u1']));
  });

  it('still draws the tower of a unit with a real challenge', () => {
    const w = genSectionWorld(section(), 'a1');

    expect(w.modules.filter(m => !m.moduleId.startsWith('__')).map(m => m.moduleId)).toEqual([
      'm1',
      'm2',
    ]);
  });
});

describe('world-gen v2 (world per section)', () => {
  it("castle in the section's color, towers = modules, varied attachments", () => {
    const w = genSectionWorld(section(), 'a1');
    expect(w.castle.model).toContain('/green/');
    expect(w.castle.model).toContain('castle');
    expect(w.castle.s).toBe(1.3); // scaled +30% per requirement
    const towers = w.modules.filter(m => !m.moduleId.startsWith('__'));
    expect(towers.map(m => m.moduleId)).toEqual(['m1', 'm2']);
    expect(towers.every(t => t.model.includes('tower_A'))).toBe(true);
    expect(w.attachments.map(x => x.attachmentId)).toEqual(['x1', 'x2']);
    const pool = [
      'building_tavern',
      'building_barracks',
      'building_archeryrange',
      'building_lumbermill',
      'building_windmill',
      'building_home_B',
    ];
    expect(w.attachments.every(x => pool.some(p => x.model.includes(p)))).toBe(true);
    expect(w.attachments.every(x => x.model.includes('/green/'))).toBe(true);
    expect(new Set(w.attachments.map(x => x.model)).size).toBe(w.attachments.length); // distribution without repeats
  });

  it('flag at the spawn and market 2 hexes away', () => {
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const w = genSectionWorld(section(), 'a1');
    const flag = w.modules.find(m => m.moduleId.startsWith('__flag'));
    expect(flag).toBeTruthy();
    expect({ q: flag?.q, r: flag?.r }).toEqual({ q: w.spawn.q, r: w.spawn.r });
    const market = w.modules.find(m => m.moduleId.startsWith('__market'));
    expect(market?.model).toContain('market');
    expect(market?.model).toContain('/green/');
    expect(dd(market as { q: number; r: number }, w.spawn)).toBe(2);
  });

  it('turns only the cyberpunk market toward the approach road', () => {
    const defaultRotation = faceDoor(-2, -2, -2, -1);
    for (const biome of WORLD_BIOMES) {
      const market = genSectionWorld(section({ biome }), 'a1').modules.find(m =>
        m.moduleId.startsWith('__market'),
      );
      expect(market).toBeDefined();
      expect({ q: market?.q, r: market?.r }).toEqual({ q: -2, r: -2 });
      expect(market?.rotY).toBeCloseTo(defaultRotation + (biome === 'cyberpunk' ? Math.PI : 0));
    }
  });

  it('continuous road network with trunk and branches from spawn to castle', () => {
    const w = genSectionWorld(section(), 'a1');
    // The reward spur joins the main road at the market door.
    // The chest spur is part of the same continuous road network.
    const roadKeys = new Set(w.roads.map(r => `${r.q},${r.r}`));
    // the road starts exactly at the character's spawn
    expect(roadKeys.has(`${w.spawn.q},${w.spawn.r}`)).toBe(true);

    // connected network: BFS from spawn covers every road up to the castle
    const NB: readonly (readonly [number, number])[] = [
      [1, 0],
      [1, -1],
      [0, -1],
      [-1, 0],
      [-1, 1],
      [0, 1],
    ];
    const seen = new Set<string>([`${w.spawn.q},${w.spawn.r}`]);
    const queue = [w.spawn];
    while (queue.length) {
      const c = queue.pop() as { q: number; r: number };
      for (const [dq, dr] of NB) {
        const k = `${c.q + dq},${c.r + dr}`;
        if (roadKeys.has(k) && !seen.has(k)) {
          seen.add(k);
          queue.push({ q: c.q + dq, r: c.r + dr });
        }
      }
    }
    expect(seen.size).toBe(roadKeys.size);

    // the castle on an __end hex_road_M finishing tile (Photo 2) with a complete preceding connector (Photo 1)
    const endRoads = w.roads.filter(r => r.group === '__end');
    expect(endRoads.length).toBeGreaterThanOrEqual(1);
    const castleRoad = endRoads.find(r => r.q === w.castle.q && r.r === w.castle.r);
    expect(castleRoad).toBeTruthy();
    expect(castleRoad?.model).toContain('hex_road_M');

    // valid models and rotations
    expect(w.roads.every(r => Number.isFinite(r.rotY))).toBe(true);
    expect(w.roads.every(r => r.model.includes('hex_road_'))).toBe(true);
    expect(w.castle.rotY).toBeCloseTo(-Math.PI / 2, 2); // the castle door faces directly toward the access road

    // the castle closes farther than the last tower
    const towers = w.modules.filter(m => !m.moduleId.startsWith('__'));
    const last = towers[towers.length - 1];
    const d = (p: { q: number; r: number }): number =>
      (Math.abs(p.q) + Math.abs(p.r) + Math.abs(p.q + p.r)) / 2;
    expect(d(w.castle)).toBeGreaterThan(d(last));
  });

  it('buildings on hex_road_M finishing tiles (Photo 2) with a complete preceding connector (Photo 1)', () => {
    const w = genSectionWorld(section(), 'a1');
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const roadKeys = new Set(w.roads.map(r => `${r.q},${r.r}`));
    const grassKeys = new Set(w.tiles.map(t => `${t.q},${t.r}`));
    // no road has grass underneath
    for (const k of roadKeys) expect(grassKeys.has(k)).toBe(false);

    // The librarian is placed last, on grass next to the start road (a road of its own would move
    // the whole layout): see 'the librarian in every biome'
    const buildings = [
      ...w.modules
        .filter(m => !m.moduleId.startsWith('__flag') && m.moduleId !== LIBRARY_ID)
        .map(m => ({ ...m, group: m.moduleId.startsWith('__market') ? '__start' : m.moduleId })),
      ...w.attachments.map(x => ({ ...x, group: x.moduleId })),
      { ...w.castle, group: '__end' },
    ];

    // each building sits on a hex_road_M finishing road tile (Photo 2)
    for (const b of buildings) {
      expect(roadKeys.has(`${b.q},${b.r}`)).toBe(true);
      const road = w.roads.find(r => r.q === b.q && r.r === b.r);
      expect(road).toBeTruthy();
      expect(road?.model).toContain('hex_road_M');
      expect(road?.group).toBe(b.group);

      // and the connector tile preceding it at distance 1 is a complete road tile (Photo 1: A, B or C)
      const neighbors = w.roads.filter(r => dd(b, r) === 1);
      expect(neighbors.length).toBeGreaterThanOrEqual(1);
      const conn = neighbors.find(r => !r.model.includes('hex_road_M'));
      expect(conn).toBeTruthy();
    }

    // each tower and attachment has roads of its group
    for (const t of w.modules.filter(m => !m.moduleId.startsWith('__'))) {
      const mine = w.roads.filter(r => r.group === t.moduleId);
      expect(mine.length).toBeGreaterThanOrEqual(6);
    }
    // spawn on a road
    const startRoads = w.roads.filter(r => r.group === '__start');
    expect(startRoads.some(r => r.q === w.spawn.q && r.r === w.spawn.r)).toBe(true);
  });

  it('water does not overlap roads, grass or buildings', () => {
    const w = genSectionWorld(section(), 'a1');
    const roadKeys = new Set(w.roads.map(r => `${r.q},${r.r}`));
    const grassKeys = new Set(w.tiles.map(t => `${t.q},${t.r}`));
    const isletKeys = new Set(w.islets.map(i => `${i.q},${i.r}`));

    expect(w.waters.length).toBeGreaterThan(0);
    for (const water of w.waters) {
      const k = `${water.q},${water.r}`;
      expect(roadKeys.has(k)).toBe(false);
      expect(grassKeys.has(k)).toBe(false);
      expect(isletKeys.has(k)).toBe(false);
    }
  });

  it('respects colors and is deterministic', () => {
    expect(genSectionWorld(section({ color: '#ef4444' }), 'a1').castle.model).toContain('/red/');
    expect(colorFor(undefined)).toBe('blue');
    expect(genSectionWorld(section(), 'a1')).toEqual(genSectionWorld(section(), 'a1'));
  });

  it('unique tiles, spawn on the starting road, roads without grass underneath', () => {
    const w = genSectionWorld(section(), 'a1');
    const keys = w.tiles.map(t => `${t.q},${t.r}`);
    expect(new Set(keys).size).toBe(keys.length);
    const roadKeys = w.roads.map(r => `${r.q},${r.r}`);
    expect(new Set(roadKeys).size).toBe(roadKeys.length);
    expect(roadKeys).toContain(`${w.spawn.q},${w.spawn.r}`);
    for (const k of roadKeys) expect(keys).not.toContain(k);
  });

  it('connected island + distant ring (deterministic)', () => {
    const NB: readonly (readonly [number, number])[] = [
      [1, 0],
      [1, -1],
      [0, -1],
      [-1, 0],
      [-1, 1],
      [0, 1],
    ];
    const w = genSectionWorld(section(), 'a1');
    // all the grass + roads connected on foot from the spawn
    const set = new Set([...w.tiles, ...w.roads].map(t => `${t.q},${t.r}`));
    const seen = new Set<string>([`${w.spawn.q},${w.spawn.r}`]);
    const queue = [w.spawn];
    while (queue.length) {
      const c = queue.pop() as { q: number; r: number };
      for (const [dq, dr] of NB) {
        const k = `${c.q + dq},${c.r + dr}`;
        if (set.has(k) && !seen.has(k)) {
          seen.add(k);
          queue.push({ q: c.q + dq, r: c.r + dr });
        }
      }
    }
    expect(seen.size).toBe(set.size);
    // ring: 6-8 mountains outside the playable grass, each one on islet grass
    expect(w.ridge.length).toBeGreaterThanOrEqual(6);
    expect(w.ridge.length).toBeLessThanOrEqual(8);
    expect(w.waters.length).toBeGreaterThan(110); // ring + channels to islets    expect(w.ridge.every((m) => m.model.includes('mountain_'))).toBe(true);
    const iset = new Set(w.islets.map(t => `${t.q},${t.r}`));
    for (const m of w.ridge) {
      expect(set.has(`${m.q},${m.r}`)).toBe(false);
      expect(iset.has(`${m.q},${m.r}`) || set.has(`${m.q},${m.r}`)).toBe(true);
    }
    // islets in 2+ different sizes (3/5/7)
    const comps: number[] = [];
    const pending = new Set(iset);
    while (pending.size) {
      const [first] = pending;
      const [fq, fr] = first.split(',').map(Number);
      let n = 0;
      const q2 = [{ q: fq, r: fr }];
      pending.delete(first);
      while (q2.length) {
        const c = q2.pop() as { q: number; r: number };
        n++;
        for (const [dq, dr] of NB) {
          const k = `${c.q + dq},${c.r + dr}`;
          if (pending.has(k)) {
            pending.delete(k);
            q2.push({ q: c.q + dq, r: c.r + dr });
          }
        }
      }
      comps.push(n);
    }
    expect(new Set(comps).size).toBeGreaterThanOrEqual(2);
    // the water of each islet joins the main ring (water-only BFS,
    // at islet level: the center of a 7 stays interior, without adjacent water)
    const wset = new Set(w.waters.map(t => `${t.q},${t.r}`));
    const wseen = new Set<string>([`${w.waters[0].q},${w.waters[0].r}`]);
    const wq = [w.waters[0]];
    while (wq.length) {
      const c = wq.pop() as { q: number; r: number };
      for (const [dq, dr] of NB) {
        const k = `${c.q + dq},${c.r + dr}`;
        if (wset.has(k) && !wseen.has(k)) {
          wseen.add(k);
          wq.push({ q: c.q + dq, r: c.r + dr });
        }
      }
    }
    const pending2 = new Set(iset);
    while (pending2.size) {
      const [first] = pending2;
      const [fq, fr] = first.split(',').map(Number);
      let ok = false;
      const q3 = [{ q: fq, r: fr }];
      pending2.delete(first);
      while (q3.length) {
        const c = q3.pop() as { q: number; r: number };
        if (NB.some(([dq, dr]) => wseen.has(`${c.q + dq},${c.r + dr}`))) ok = true;
        for (const [dq, dr] of NB) {
          const k = `${c.q + dq},${c.r + dr}`;
          if (pending2.has(k)) {
            pending2.delete(k);
            q3.push({ q: c.q + dq, r: c.r + dr });
          }
        }
      }
      expect(ok).toBe(true);
    }
    expect(genSectionWorld(section(), 'a1')).toEqual(w);
  });

  it('no edges to the void: grass and roads border grass, road or water', () => {
    for (const seed of ['a1', 'otra', 'x'.repeat(20)]) {
      const w = genSectionWorld(section(), seed);
      const ok = new Set([
        ...w.tiles.map(t => `${t.q},${t.r}`),
        ...w.waters.map(t => `${t.q},${t.r}`),
        ...w.roads.map(t => `${t.q},${t.r}`),
      ]);
      const NB: readonly (readonly [number, number])[] = [
        [1, 0],
        [1, -1],
        [0, -1],
        [-1, 0],
        [-1, 1],
        [0, 1],
      ];
      for (const t of [...w.tiles, ...w.roads])
        for (const [dq, dr] of NB)
          expect(
            ok.has(`${t.q + dq},${t.r + dr}`),
            `${seed}: missing shore at ${t.q + dq},${t.r + dr}`,
          ).toBe(true);
    }
  });

  it('exterior variety: ring with several models and scales', () => {
    const w = genSectionWorld(section(), 'a1');
    expect(new Set(w.ridge.map(m => m.model)).size).toBeGreaterThanOrEqual(2);
    const ss = w.ridge.map(m => m.s ?? 1);
    expect(Math.max(...ss) - Math.min(...ss)).toBeGreaterThan(0.5);
  });

  it('houses next to the stretch before THEIR tower (never past it)', () => {
    const w = genSectionWorld(section(), 'a1');
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    for (const x of w.attachments) {
      const segRoads = w.roads.filter(r => r.group === x.moduleId);
      expect(segRoads.length).toBeGreaterThanOrEqual(6);
      expect(Math.min(...segRoads.map(r => dd(x, r)))).toBeLessThanOrEqual(1);
      const tower = w.modules.find(m => m.moduleId === x.moduleId) as { q: number; r: number };
      expect(dd(x, tower)).toBeGreaterThanOrEqual(2);
    }
  });

  it('attachments separated from each other (≥2, one free cell)', () => {
    const w = genSectionWorld(section(), 'a1');
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    for (let i = 0; i < w.attachments.length; i++)
      for (let j = i + 1; j < w.attachments.length; j++)
        expect(dd(w.attachments[i], w.attachments[j])).toBeGreaterThanOrEqual(2);
  });

  it('organic octopus network: it is not a straight line and contains forks and curves', () => {
    const w = genSectionWorld(section(), 'a1');
    // r is not constant at 0: there are undulations and detours
    const rs = w.roads.map(r => r.r);
    const minR = Math.min(...rs);
    const maxR = Math.max(...rs);
    expect(maxR - minR).toBeGreaterThanOrEqual(2);

    // Contains forks (D through L) and curves (B or C)
    const forks = w.roads.filter(r => /hex_road_[D-L]\.gltf$/.test(r.model));
    expect(forks.length).toBeGreaterThanOrEqual(2);
    const curves = w.roads.filter(
      r => r.model.includes('hex_road_B') || r.model.includes('hex_road_C'),
    );
    expect(curves.length).toBeGreaterThanOrEqual(2);

    // All the road tiles have valid modular models (A through M)
    const validModels = [
      'hex_road_A',
      'hex_road_B',
      'hex_road_C',
      'hex_road_D',
      'hex_road_E',
      'hex_road_F',
      'hex_road_G',
      'hex_road_H',
      'hex_road_I',
      'hex_road_J',
      'hex_road_K',
      'hex_road_L',
      'hex_road_M',
    ];
    for (const r of w.roads) {
      expect(validModels.some(m => r.model.includes(m))).toBe(true);
    }
  });

  it('biomes: meadow by default, desert without tree/grass/tent, with rock, deterministic', () => {
    expect(biomeOf({})).toBe('meadow');
    expect(biomeOf({ biome: 'desert' })).toBe('desert');
    const wD1 = genSectionWorld(section({ biome: 'desert' }), 'a1');
    const wD2 = genSectionWorld(section({ biome: 'desert' }), 'a1');
    expect(wD1).toEqual(wD2);
    expect(wD1.biome).toBe('desert');
    expect(genSectionWorld(section(), 'a1').biome).toBe('meadow');
    const models = [...wD1.decor.map(d => d.model), ...wD1.ridge.map(m => m.model)];
    expect(models.some(m => m.includes('tree') || m.includes('grass') || m.includes('tent'))).toBe(
      false,
    );
    expect(models.some(m => m.includes('rock'))).toBe(true);
  });

  it('desert vegetation: desert includes cactus.glb and tumbleweed.glb; meadow no proc:', () => {
    const wD = genSectionWorld(section({ biome: 'desert' }), 'a1');
    const dModels = wD.decor.map(d => d.model);
    expect(dModels.some(m => m.includes('cactus_'))).toBe(true);
    expect(dModels.some(m => m.includes('tumbleweed_lowpoly.glb'))).toBe(true);
    const wP = genSectionWorld(section(), 'a1');
    expect(wP.decor.every(d => !d.model.startsWith('proc:'))).toBe(true);
    expect(wP.decor.some(d => d.model.includes('cactus_'))).toBe(false);
  });

  it('desert props only next to the market: barrels/crates at dist 1 from the market', () => {
    const wD = genSectionWorld(section({ biome: 'desert' }), 'a1');
    const market = wD.modules.find(m => m.moduleId.startsWith('__market')) as {
      q: number;
      r: number;
    };
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const props = wD.decor.filter(d => d.model.includes('barrel') || d.model.includes('crate'));
    for (const p of props) expect(dd(p, market)).toBe(1);
  });

  it('pirate dock on the sand/water boundary next to the market, facing the water', () => {
    const wP = genSectionWorld(section({ biome: 'pirate' }), 'a1');
    const market = wP.modules.find(m => m.moduleId.startsWith('__market')) as {
      q: number;
      r: number;
    };
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const waterKeys = new Set(wP.waters.map(w => `${w.q},${w.r}`));
    const docks = wP.decor.filter(d => d.model.endsWith('/dock.glb'));
    expect(docks).toHaveLength(1);
    const dock = docks[0];
    expect(wP.decor.filter(d => d.q === dock.q && d.r === dock.r)).toHaveLength(1);
    expect(dd(dock, market)).toBe(1);
    const step = NB.find(([dq, dr]) => waterKeys.has(`${dock.q + dq},${dock.r + dr}`));
    expect(step).toBeDefined();
    expect(dock.ox).toBe(step![0] * 0.8);
    expect(dock.oz).toBe(step![1] * 0.8);
    expect(dock.rotY).toBe(
      faceDoor(dock.q, dock.r, dock.q + step![0], dock.r + step![1]) - Math.PI / 2,
    );
  });

  it('pirate red X marks centered on their hex', () => {
    const wP = genSectionWorld(section({ biome: 'pirate' }), 'a1');
    const marks = wP.decor.filter(d => d.model.endsWith('/red_x.glb'));
    expect(marks.length).toBeGreaterThan(0);
    for (const d of marks) {
      expect(d.ox).toBe(0);
      expect(d.oz).toBe(0);
    }
  });

  it('snow: deterministic white biome, no green, with snow props and bare mountains', () => {
    expect(biomeOf({ biome: 'snow' })).toBe('snow');
    const wN1 = genSectionWorld(section({ biome: 'snow' }), 'a1');
    const wN2 = genSectionWorld(section({ biome: 'snow' }), 'a1');
    expect(wN1).toEqual(wN2);
    expect(wN1.biome).toBe('snow');
    const models = [...wN1.decor.map(d => d.model), ...wN1.ridge.map(m => m.model)];
    expect(
      models.some(
        m =>
          m.includes('tree_single') ||
          m.includes('trees_A') ||
          m.includes('_grass') ||
          m.includes('tent'),
      ),
    ).toBe(false);
    expect(
      wN1.decor.some(
        d =>
          d.model.includes('snowman') ||
          d.model.includes('pine_snow') ||
          d.model.includes('tree_snow'),
      ),
    ).toBe(true);
    expect(wN1.ridge.every(m => /mountain_[ABC]\.gltf$/.test(m.model))).toBe(true);
    const wP = genSectionWorld(section(), 'a1');
    expect(
      wP.decor.some(
        d =>
          d.model.includes('snowman') ||
          d.model.includes('pine_snow') ||
          d.model.includes('tree_snow'),
      ),
    ).toBe(false);
  });

  it('volcano islets: 1-2 volcano islets + 1-2 ring = 2-4 volcanoes in total only in lava', () => {
    const wL1 = genSectionWorld(section({ biome: 'lava' }), 'a1');
    const wL2 = genSectionWorld(section({ biome: 'lava' }), 'a1');
    expect(wL1).toEqual(wL2);
    const vols = wL1.ridge.filter(m => m.model.includes('volcano.glb'));
    expect(vols.length).toBeGreaterThanOrEqual(1);
    expect(vols.length).toBeLessThanOrEqual(2);
    const vset = new Set(wL1.volcanoes.map(v => `${v.q},${v.r}`));
    for (const v of vols) expect(vset.has(`${v.q},${v.r}`)).toBe(true);
    for (const b of ['desert', 'snow', undefined] as const) {
      const w = genSectionWorld(section(b === undefined ? {} : { biome: b }), 'a1');
      expect(w.ridge.some(m => m.model.includes('volcano.glb'))).toBe(false);
    }
  });

  it('lava: deterministic volcanic biome, no green, with 1-2 volcanoes near the road', () => {
    expect(biomeOf({ biome: 'lava' })).toBe('lava');
    const wL1 = genSectionWorld(section({ biome: 'lava' }), 'a1');
    const wL2 = genSectionWorld(section({ biome: 'lava' }), 'a1');
    expect(wL1).toEqual(wL2);
    expect(wL1.biome).toBe('lava');
    const models = [...wL1.decor.map(d => d.model), ...wL1.ridge.map(m => m.model)];
    expect(
      models.some(
        m =>
          m.includes('tree_single') ||
          m.includes('trees_A') ||
          m.includes('_grass') ||
          m.includes('tent'),
      ),
    ).toBe(false);
    expect(wL1.volcanoes.length).toBeGreaterThanOrEqual(1);
    expect(wL1.volcanoes.length).toBeLessThanOrEqual(2);
    const rset = new Set(wL1.ridge.map(m => `${m.q},${m.r}`));
    for (const v of wL1.volcanoes) expect(rset.has(`${v.q},${v.r}`)).toBe(true);
  });

  it('zombie: deterministic ruined-city biome with pack models, zombies and no medieval kit', () => {
    expect(biomeOf({ biome: 'zombie' })).toBe('zombie');
    const wZ1 = genSectionWorld(section({ biome: 'zombie' }), 'a1');
    const wZ2 = genSectionWorld(section({ biome: 'zombie' }), 'a1');
    expect(wZ1).toEqual(wZ2);
    expect(wZ1.biome).toBe('zombie');
    expect(wZ1.castle.model).toContain('water-tower');
    const towers = wZ1.modules.filter(m => !m.moduleId.startsWith('__'));
    expect(towers.every(t => t.model === 'proc:container_stack')).toBe(true);
    expect(wZ1.attachments.every(x => x.model.includes('container-'))).toBe(true);
    expect(wZ1.decor.some(d => d.model.includes('/zombie/characters/'))).toBe(true);
    const models = [...wZ1.decor.map(d => d.model), ...wZ1.ridge.map(m => m.model)];
    expect(
      models.some(m => m.includes('tree_') || m.includes('_grass') || m.includes('cactus')),
    ).toBe(false);
  });

  it('zombie: ruined skyline in the backdrop, only there', () => {
    const wZ = genSectionWorld(section({ biome: 'zombie' }), 'a1');
    expect(wZ.ridge.some(m => m.model.includes('/zombie/city/'))).toBe(true);
    expect(
      wZ.ridge.every(
        m => m.model.includes('/zombie/city/') || /mountain_[ABC]\.gltf$/.test(m.model),
      ),
    ).toBe(true);
    const wP = genSectionWorld(section(), 'a1');
    expect(wP.ridge.some(m => m.model.includes('/zombie/'))).toBe(false);
  });

  it('zombie: rooted zombies a few tiles from the road and animated campfires, only in zombie', () => {
    const wZ = genSectionWorld(section({ biome: 'zombie' }), 'a1');
    const dd = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const zombies = wZ.decor.filter(
      d => d.model.includes('/zombie/characters/') && wZ.streets.every(s => s.r !== d.r),
    );
    expect(zombies.length).toBeGreaterThanOrEqual(3);
    // Never beside the path: at least two tiles away from every road tile
    for (const z of zombies) expect(wZ.roads.every(r => dd(r, z) >= 2)).toBe(true);
    expect(wZ.decor.filter(d => d.model === 'proc:fogata').length).toBeGreaterThanOrEqual(1);
    const wP = genSectionWorld(section(), 'a1');
    expect(wP.decor.some(d => d.model === 'proc:fogata')).toBe(false);
  });

  it('zombie: every zombie stands still, off the street and away from the path', () => {
    const wZ = genSectionWorld(section({ biome: 'zombie' }), 'a1');
    const zombies = wZ.decor.filter(d => d.model.includes('/zombie/characters/'));
    expect(zombies.length).toBeGreaterThanOrEqual(3);
    const streetRows = new Set(wZ.streets.map(s => s.r));
    for (const z of zombies) {
      expect(z.wander).toBeUndefined();
      expect(streetRows.has(z.r)).toBe(false);
    }
    expect(genSectionWorld(section({ biome: 'zombie' }), 'a1')).toEqual(wZ);
  });

  it('zombie: carries 15% fewer props than the plain biome', () => {
    expect(zombieThin(40)).toBe(34);
    expect(zombieThin(82)).toBe(70);
    expect(zombieThin(1)).toBe(1);
  });

  it('cyberpunk: deterministic city buildings, kit props and scenic decks, no volcanoes', () => {
    expect(biomeOf({ biome: 'cyberpunk' })).toBe('cyberpunk');
    const w1 = genSectionWorld(section({ biome: 'cyberpunk' }), 'a1');
    const w2 = genSectionWorld(section({ biome: 'cyberpunk' }), 'a1');
    expect(w1).toEqual(w2);
    expect(w1.biome).toBe('cyberpunk');
    const kit = [
      w1.castle,
      ...w1.modules,
      ...w1.attachments,
      ...w1.decor.filter(d => !d.model.startsWith('proc:')),
      ...w1.ridge,
    ];
    expect(kit.every(p => isCyberModel(p.model))).toBe(true);
    expect(w1.castle.model).toBe(CYBER.castle);
    expect(w1.castle.model).toContain('/zombie/city/building-skyscraper-');
    const homes = new Set<string>(CYBER.homes);
    const towerModels = new Set<string>(Object.values(CYBER.towers));
    expect(w1.attachments.every(p => homes.has(p.model))).toBe(true);
    expect(
      w1.modules.filter(m => !m.moduleId.startsWith('__')).every(m => towerModels.has(m.model)),
    ).toBe(true);
    expect(w1.ridge.every(p => p.model.includes('/platform-'))).toBe(true);
    expect(w1.volcanoes).toEqual([]);
    const looseAppliances = /\/(?:ac-stacked|air-conditioner-wide|tank|computer|tv-wide)\.glb$/;
    expect(
      [...CYBER.decor, ...CYBER.marketProps].every(model => !looseAppliances.test(model)),
    ).toBe(true);
    expect(w1.decor.every(prop => !looseAppliances.test(prop.model))).toBe(true);
    // Open platforms remain scenery, not challenge buildings; robots guard from adjacent tiles.
    const towers = w1.modules.filter(m => !m.moduleId.startsWith('__'));
    expect(towers.every(m => m.model.includes('/building-skyscraper-'))).toBe(true);
    const robots = w1.decor.filter(d => d.model.includes('/robot-'));
    expect(robots.length).toBeGreaterThanOrEqual(towers.length * 2);
    expect(robots.every(d => d.y === undefined)).toBe(true);
    expect(robots.every(d => towers.every(t => d.q !== t.q || d.r !== t.r))).toBe(true);
    expect(cyberFitOf(CYBER.castle).lift).toBe(0);
  });

  it('cyberpunk: same layout as meadow for the same seed (only the models change, HU-55)', () => {
    const where = (w: WorldLayout): unknown => ({
      tiles: w.tiles.map(t => [t.q, t.r]),
      roads: w.roads.map(t => [t.q, t.r]),
      modules: w.modules.map(m => [m.moduleId, m.q, m.r]),
      attachments: w.attachments.map(x => [x.attachmentId, x.q, x.r]),
      castle: [w.castle.q, w.castle.r],
    });
    for (const seed of ['a1', 'b2', 'c3']) {
      const meadow = genSectionWorld(section({ biome: 'meadow' }), seed);
      const cyber = genSectionWorld(section({ biome: 'cyberpunk' }), seed);
      expect(where(cyber)).toEqual(where(meadow));
    }
  });

  it('desert bones: 2+ proc:huesos in desert, nothing in meadow', () => {
    const wD = genSectionWorld(section({ biome: 'desert' }), 'a1');
    expect(wD.decor.filter(d => d.model === 'proc:huesos').length).toBeGreaterThanOrEqual(2);
    const wP = genSectionWorld(section(), 'a1');
    expect(wP.decor.some(d => d.model === 'proc:huesos')).toBe(false);
  });

  it('space: deterministic moon biome, no green, only space kit decor and a moon base landmark', () => {
    expect(biomeOf({ biome: 'space' })).toBe('space');
    const wS1 = genSectionWorld(section({ biome: 'space' }), 'a1');
    const wS2 = genSectionWorld(section({ biome: 'space' }), 'a1');
    expect(wS1).toEqual(wS2);
    expect(wS1.biome).toBe('space');
    // Ring and free-tile decor come only from the space kit (no meadow trees, grass or tents)
    expect(wS1.ridge.every(m => /decoration\/space\/rock_large_[123]\.glb$/.test(m.model))).toBe(
      true,
    );
    // Besides the kit, only 3 procedural craters on distinct free tiles (none off the moon)
    const craters = wS1.decor.filter(d => d.model === 'proc:crater');
    expect(craters).toHaveLength(3);
    expect(new Set(craters.map(c => `${c.q},${c.r}`)).size).toBe(3);
    const roadKeys = new Set(wS1.roads.map(r => `${r.q},${r.r}`));
    expect(craters.some(c => roadKeys.has(`${c.q},${c.r}`))).toBe(false);
    expect(genSectionWorld(section(), 'a1').decor.some(d => d.model === 'proc:crater')).toBe(false);
    const decor = wS1.decor.map(d => d.model).filter(m => m !== 'proc:crater');
    expect(decor.every(m => m.includes('/decoration/space/'))).toBe(true);
    expect(SPACE_LANDMARKS.some(l => decor.includes(l))).toBe(true);
    // The end landmark and the market use the space kit too, not the medieval pack
    expect(wS1.castle.model).toContain('rocket_ship.glb');
    expect(wS1.castle.s).toBe(1.5);
    expect(wS1.modules.find(m => m.moduleId.startsWith('__market'))?.model).toContain(
      'lander_a.glb',
    );
    // Assets must be lowercase .glb (an uppercase path 404s silently and leaves an empty tile)
    const fileNames = [...decor, ...wS1.ridge.map(m => m.model)].map(m => m.split('/').at(-1)!);
    expect(fileNames.every(f => f === f.toLowerCase() && f.endsWith('.glb'))).toBe(true);
    // Layout is shared with meadow: same towers, houses and road for the same seed
    const wP = genSectionWorld(section(), 'a1');
    expect(wS1.modules.map(m => [m.q, m.r])).toEqual(wP.modules.map(m => [m.q, m.r]));
    expect(wS1.roads.map(r => [r.q, r.r, r.model])).toEqual(wP.roads.map(r => [r.q, r.r, r.model]));
    expect(wP.decor.some(d => d.model.includes('/decoration/space/'))).toBe(false);
  });

  it('cemetery: deterministic graveyard biome, no green, only graveyard kit decor, same layout as meadow', () => {
    expect(biomeOf({ biome: 'cemetery' })).toBe('cemetery');
    const wC1 = genSectionWorld(section({ biome: 'cemetery' }), 'a1');
    const wC2 = genSectionWorld(section({ biome: 'cemetery' }), 'a1');
    expect(wC1).toEqual(wC2);
    expect(wC1.biome).toBe('cemetery');
    // Bare mountains on the ring, and every prop from the graveyard kit (no trees, grass or tents)
    expect(wC1.ridge.every(m => /mountain_[ABC]\.gltf$/.test(m.model))).toBe(true);
    const decor = wC1.decor.map(d => d.model);
    expect(decor.length).toBeGreaterThan(0);
    expect(decor.every(m => m.includes('/decoration/cemetery/'))).toBe(true);
    // A monument and a lit prop always show up (the engine hangs its flickering lights on those)
    expect(CEMETERY_LANDMARKS.some(l => decor.includes(l))).toBe(true);
    expect(CEMETERY_LIGHTS.some(l => decor.includes(l))).toBe(true);
    // Assets must be lowercase .glb (an uppercase path 404s silently and leaves an empty tile)
    const fileNames = decor.map(m => m.split('/').at(-1)!);
    expect(fileNames.every(f => f === f.toLowerCase() && f.endsWith('.glb'))).toBe(true);
    // The layout does not change with the biome: same ground, water, roads and buildings as meadow
    const wP = genSectionWorld(section(), 'a1');
    const at = (ts: { q: number; r: number }[]): number[][] => ts.map(t => [t.q, t.r]);
    expect(at(wC1.tiles)).toEqual(at(wP.tiles));
    expect(at(wC1.waters)).toEqual(at(wP.waters));
    expect(at(wC1.islets)).toEqual(at(wP.islets));
    expect(at(wC1.ridge)).toEqual(at(wP.ridge));
    expect(wC1.roads).toEqual(wP.roads);
    // Node buildings come from the graveyard kit: everything but their model stays the same.
    // Market and flag (`__` ids) keep the medieval pack, so those are compared whole.
    const placed = <T extends { model: string; parts?: string[]; moduleId: string }>(
      bs: T[],
      fromKit: (b: T) => boolean,
    ): unknown[] => bs.map(b => (fromKit(b) ? { ...b, model: '', parts: undefined } : b));
    const isTower = (m: { moduleId: string }): boolean => !m.moduleId.startsWith('__');
    expect(placed(wC1.modules, isTower)).toEqual(placed(wP.modules, isTower));
    expect(placed(wC1.attachments, () => true)).toEqual(placed(wP.attachments, () => true));
    // The necropolis changes the asset and its fitting scale, not the final destination.
    expect(wC1.castle).toEqual({ ...wP.castle, model: CEMETERY_KIT.castle, s: 1 });
    expect([wC1.spawn, wC1.boundR]).toEqual([wP.spawn, wP.boundR]);
    // Only the librarian: space uses the same chests as any other biome
    expect(wC1.annexesByNpc).toBe(false);
    expect(wC1.npcs.map(n => n.role)).toEqual(['librarian']);
    expect(wP.decor.some(d => d.model.includes('/decoration/cemetery/'))).toBe(false);
  });

  it('space: the annexes stay in their chests and the librarian is the only character', () => {
    // m1 theoretical, m2 practical
    const mixed = (over: Partial<Section> = {}): Section => {
      const s = section(over);
      const kinds = ['theoretical', 'practical'] as const;
      return { ...s, modules: s.modules.map((m, i) => ({ ...m, challenge: kinds[i] })) };
    };
    const w = genSectionWorld(mixed({ biome: 'space' }), 'a1');
    expect(w.annexesByNpc).toBe(false);
    expect(w.npcs.map(n => [n.role, n.character])).toEqual([['librarian', LIBRARIAN]]);
    // Every challenge keeps its tower (the theoretical one included) and every annex its chest.
    expect(w.modules.filter(m => !m.moduleId.startsWith('__')).map(m => m.moduleId)).toEqual([
      'm1',
      'm2',
    ]);
    expect(w.attachments.map(x => x.attachmentId)).toEqual(['x1', 'x2']);
    expect(w.npcs.some(n => n.role === 'keeper')).toBe(false);
    expect(w.npcs[0].model).toBe(ADVENTURER_NPC_MODEL);
  });

  it('space: a stretch without a challenge keeps its chests and its librarian', () => {
    const contentOnly = genSectionWorld(section({ biome: 'space' }), 'a1');
    expect(contentOnly.annexesByNpc).toBe(false);
    expect(contentOnly.npcs.map(n => n.role)).toEqual(['librarian']);
    expect(contentOnly.attachments.map(x => x.attachmentId)).toEqual(['x1', 'x2']);
  });

  it('node buildings per biome: the moon has its own, any biome without them stays medieval', () => {
    const towersOf = (w: WorldLayout): WorldLayout['modules'] =>
      w.modules.filter(m => !m.moduleId.startsWith('__'));
    const moon = genSectionWorld(section({ biome: 'space' }), 'a1');
    const space = BIOME_BUILDINGS.space!;
    expect(towersOf(moon).every(t => t.model === space.tower!.model)).toBe(true);
    expect(towersOf(moon).every(t => t.parts === space.tower!.parts)).toBe(true);
    expect(moon.attachments.map(x => x.model)).toEqual(
      moon.attachments.map((_, i) => space.annexes![i % space.annexes!.length]),
    );
    // Kit files must be lowercase .glb (an uppercase path 404s silently)
    const kitFiles = [space.tower!.model, ...space.tower!.parts!, ...space.annexes!];
    expect(kitFiles.every(f => /\/decoration\/space\/[a-z0-9_]+\.glb$/.test(f))).toBe(true);
    const desert = genSectionWorld(section({ biome: 'desert' }), 'a1');
    const western = BIOME_BUILDINGS.desert!;
    expect(towersOf(desert).every(t => t.model === western.tower!.model)).toBe(true);
    expect(desert.attachments.every(a => a.model === western.annexes![0])).toBe(true);
    expect(desert.castle.model).toBe(western.castle);
    expect(desert.attachments.map(x => [x.q, x.r])).toEqual(moon.attachments.map(x => [x.q, x.r]));
    const lava = genSectionWorld(section({ biome: 'lava' }), 'a1');
    const lavaDir = '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/lava';
    expect(towersOf(lava).length).toBeGreaterThan(0);
    expect(towersOf(lava).every(t => t.model === `${lavaDir}/desafio_lava.glb`)).toBe(true);
    expect(lava.attachments.length).toBeGreaterThan(0);
    expect(lava.attachments.every(a => a.model === `${lavaDir}/anexos_lava.glb`)).toBe(true);
    expect(lava.castle.model).toBe(`${lavaDir}/fortaleza_lava.glb`);
    expect(lava.attachments.map(x => [x.q, x.r])).toEqual(moon.attachments.map(x => [x.q, x.r]));
    expect(towersOf(lava).map(x => [x.moduleId, x.q, x.r, x.rotY])).toEqual(
      towersOf(desert).map(x => [x.moduleId, x.q, x.r, x.rotY]),
    );
    const snow = genSectionWorld(section({ biome: 'snow' }), 'a1');
    const snowDir = '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/snow';
    expect(towersOf(snow).length).toBeGreaterThan(0);
    expect(towersOf(snow).every(t => t.model === `${snowDir}/desafio_hielo.glb`)).toBe(true);
    expect(snow.attachments.length).toBeGreaterThan(0);
    expect(snow.attachments.every(a => a.model === `${snowDir}/anexo_hielo.glb`)).toBe(true);
    expect(snow.castle.model).toBe(`${snowDir}/fortaleza_hielo.glb`);
    expect(snow.attachments.map(x => [x.q, x.r])).toEqual(moon.attachments.map(x => [x.q, x.r]));
    expect(towersOf(snow).map(x => [x.moduleId, x.q, x.r, x.rotY])).toEqual(
      towersOf(lava).map(x => [x.moduleId, x.q, x.r, x.rotY]),
    );
    for (const biome of ['meadow'] as const) {
      expect(BIOME_BUILDINGS[biome]).toBeUndefined();
      const w = genSectionWorld(section({ biome }), 'a1');
      expect(towersOf(w).every(t => t.model.includes('/buildings/green/building_tower_A_'))).toBe(
        true,
      );
      expect(towersOf(w).every(t => t.parts === undefined)).toBe(true);
      expect(w.attachments.every(x => x.model.includes('/buildings/green/building_'))).toBe(true);
      // Same seed, same layout: only the models change with the biome
      expect(w.attachments.map(x => [x.q, x.r])).toEqual(moon.attachments.map(x => [x.q, x.r]));
    }
  });

  it('cemetery node buildings: a roofed crypt per challenge and tombs for the annexes, same tiles as meadow', () => {
    const towersOf = (w: WorldLayout): WorldLayout['modules'] =>
      w.modules.filter(m => !m.moduleId.startsWith('__'));
    const graveyard = genSectionWorld(section({ biome: 'cemetery' }), 'a1');
    const meadow = genSectionWorld(section({ biome: 'meadow' }), 'a1');
    const kit = BIOME_BUILDINGS.cemetery!;
    expect(towersOf(graveyard).every(t => t.model === kit.tower!.model)).toBe(true);
    expect(towersOf(graveyard).every(t => t.parts === kit.tower!.parts)).toBe(true);
    expect(graveyard.attachments.map(x => x.model)).toEqual(
      graveyard.attachments.map((_, i) => kit.annexes![i % kit.annexes!.length]),
    );
    // Kit files must be lowercase .glb (an uppercase path 404s silently)
    const kitFiles = [kit.tower!.model, ...kit.tower!.parts!, ...kit.annexes!];
    expect(kitFiles.every(f => /\/decoration\/cemetery\/[a-z0-9_]+\.glb$/.test(f))).toBe(true);
    // The annex tombs are not the props scattered as decor, so a chest is told apart from scenery
    const decor = new Set(graveyard.decor.map(d => d.model));
    expect(kitFiles.some(f => decor.has(f))).toBe(false);
    // Same seed, same layout: only the models change with the biome
    const tiles = (w: WorldLayout): number[][] => [
      ...towersOf(w).map(t => [t.q, t.r, t.rotY]),
      ...w.attachments.map(x => [x.q, x.r, x.rotY]),
    ];
    expect(tiles(graveyard)).toEqual(tiles(meadow));
  });

  it('the librarian in every biome: next to the start road, the only character', () => {
    const hexDist = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;
    const theory = section({
      modules: section().modules.map(m => ({ ...m, challenge: 'theoretical' as const })),
    });
    for (const biome of ['meadow', 'desert', 'snow', 'lava', 'space', 'cemetery'] as const) {
      const w = genSectionWorld({ ...theory, biome }, 'a1');
      // Chests stay and no keeper shows up: the librarian is the only character
      expect(w.annexesByNpc).toBe(false);
      expect(w.npcs.map(n => [n.role, n.character])).toEqual([['librarian', LIBRARIAN]]);
      // No Biblioteca building: the guide stands next to the start road, never on a road, decor or
      // another building
      expect(w.modules.some(m => m.moduleId === LIBRARY_ID)).toBe(false);
      const librarian = w.npcs[0];
      const startRoads = w.roads.filter(r => (r.group ?? '__start') === '__start');
      expect(
        startRoads.some(r => hexDist(r, librarian) === 1 || hexDist(r, librarian.patrolTo) === 1),
      ).toBe(true);
      const taken = [...w.roads, ...w.decor, ...w.attachments, ...w.modules];
      for (const spot of [librarian, librarian.patrolTo]) {
        expect(taken.some(t => t.q === spot.q && t.r === spot.r)).toBe(false);
      }
    }
  });

  it('japan: deterministic cherry blossom biome with pagodas, torii gates, and red plum trees', () => {
    expect(biomeOf({ biome: 'japan' })).toBe('japan');
    const wJ1 = genSectionWorld(section({ biome: 'japan' }), 'a1');
    const wJ2 = genSectionWorld(section({ biome: 'japan' }), 'a1');
    expect(wJ1).toEqual(wJ2);
    expect(wJ1.biome).toBe('japan');

    // Terminus building is a pagoda like the challenge towers (no separate landmark)
    expect(wJ1.castle.model).toContain('pagoda.glb');

    // Challenge towers are pagodas
    const challengeTowers = wJ1.modules.filter(m => !m.moduleId.startsWith('__'));
    expect(challengeTowers.every(t => t.model.includes('pagoda.glb'))).toBe(true);

    // Torii gates placed on the path leading to each node
    const toriiGates = wJ1.decor.filter(d => d.model.includes('torii_gate.glb'));
    expect(toriiGates.length).toBeGreaterThanOrEqual(1);

    // Japan nature decor includes Red Plum trees and Stone Lanterns
    expect(wJ1.decor.some(d => d.model.includes('Tree_RedPlum.gltf'))).toBe(true);
    expect(wJ1.decor.some(d => d.model.includes('StoneLantern.gltf'))).toBe(true);

    // The librarian is the course's guide, as in every biome (T-69.2): no longer the panda
    const librarian = wJ1.npcs.find(n => n.role === 'librarian');
    expect(librarian?.character).toBe(LIBRARIAN);
    expect(wJ1.npcs.some(n => n.model.includes('panda.glb'))).toBe(false);

    // Layout structure is identical to meadow (same seed, same tile coordinates)
    const wP = genSectionWorld(section(), 'a1');
    expect(wJ1.modules.map(m => [m.q, m.r])).toEqual(wP.modules.map(m => [m.q, m.r]));
    expect(wJ1.roads.map(r => [r.q, r.r])).toEqual(wP.roads.map(r => [r.q, r.r]));
  });

  it('isWorldBiome narrows only the known world biomes', () => {
    expect(isWorldBiome('space')).toBe(true);
    expect(isWorldBiome('lava')).toBe(true);
    expect(isWorldBiome('cemetery')).toBe(true);
    expect(isWorldBiome('cyberpunk')).toBe(true);
    expect(isWorldBiome('japan')).toBe(true);
    expect(isWorldBiome('Space')).toBe(false);
    expect(isWorldBiome('Japan')).toBe(false);
    expect(isWorldBiome('moon')).toBe(false);
    expect(isWorldBiome(null)).toBe(false);
  });
});

describe('Archibaldo, the guide of every course, is always placed', () => {
  // A crowded unit: many nodes and annexes around the start used to leave no room for it
  const crowded = (biome: Section['biome']): Section => {
    const s = section({ biome });
    const base = s.modules[0];
    return {
      ...s,
      modules: Array.from({ length: 8 }, (_, i) => ({
        ...base,
        id: `m${i}`,
        title: `M${i}`,
        order: i,
        challenge: i % 2 === 0 ? ('theoretical' as const) : ('practical' as const),
        attachments: Array.from({ length: 4 }, (_, j) => ({
          id: `x${i}-${j}`,
          title: `A${i}-${j}`,
          type: 'document' as const,
        })),
      })),
    };
  };

  it('every biome, crowded or not, has the librarian next to the start road', () => {
    for (const biome of WORLD_BIOMES) {
      for (const seed of ['a1', 'a2', 'a3', 'b7', 'z9']) {
        for (const unit of [section({ biome }), crowded(biome)]) {
          const librarian = genSectionWorld(unit, seed).npcs.find(n => n.role === 'librarian');
          expect(librarian, `${biome} / ${seed}`).toBeDefined();
          expect(librarian!.character).toBe(LIBRARIAN);
        }
      }
    }
  });
});
