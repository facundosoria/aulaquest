import { describe, expect, it } from 'vitest';
import { genSectionWorld, WORLD_BIOMES } from '../domain/world-gen/world-gen';
import type { Section } from '../domain/world-gen/world-types';
import { ZOMBIE_MODELS } from '../domain/world-gen/zombie-assets';
import { worldModelUrls } from './world-asset-preload';

const section = (biome: Section['biome']): Section => ({
  id: 'unit',
  title: 'Unit',
  description: '',
  order: 0,
  biome,
  modules: Array.from({ length: 6 }, (_, i) => ({
    id: `m${i}`,
    title: `Module ${i}`,
    description: '',
    order: i,
    iconKey: 'generic_sword',
    attachments: [{ id: `a${i}`, title: 'Annex', type: 'document' }],
  })),
  portals: [],
});

describe('worldModelUrls', () => {
  for (const biome of WORLD_BIOMES) {
    it(`lists every placed model of ${biome} once, files only`, () => {
      const layout = genSectionWorld(section(biome), 'course');
      const urls = worldModelUrls(layout, ['/tile.gltf']);

      expect(urls[0]).toBe('/tile.gltf');
      expect(new Set(urls).size).toBe(urls.length);
      expect(urls.every(url => !/^[a-z]+:/i.test(url) || /^https?:/.test(url))).toBe(true);
      expect(urls).toContain(layout.castle.model);
      for (const module of layout.modules) {
        if (!module.model.includes(':')) expect(urls).toContain(module.model);
      }
    });
  }

  it('swaps the procedural zombie pieces for the files they are built from', () => {
    const layout = genSectionWorld(section('zombie'), 'course');
    const urls = worldModelUrls({
      ...layout,
      decor: [{ q: 0, r: 0, ox: 0, oz: 0, rotY: 0, model: 'proc:coche' }],
      modules: [{ ...layout.modules[0], model: 'proc:container_stack', parts: [] }],
    });

    expect(urls).toContain(ZOMBIE_MODELS.brokenCar);
    expect(urls).toContain(ZOMBIE_MODELS.containerGreen);
    expect(urls).toContain(ZOMBIE_MODELS.containerRed);
    expect(urls.some(url => url.startsWith('proc:'))).toBe(false);
  });

  it('leaves out the road pieces of a flat city, which draws its own pavement', () => {
    const layout = genSectionWorld(section('meadow'), 'course');
    const roads = [{ q: 0, r: 0, ox: 0, oz: 0, rotY: 0, model: '/road-only.gltf' }];

    expect(worldModelUrls({ ...layout, roads, city: true, terrain: undefined })).not.toContain(
      '/road-only.gltf',
    );
    expect(worldModelUrls({ ...layout, roads, city: false })).toContain('/road-only.gltf');
  });

  it('keeps the road pieces of a city on hex terrain, which lays them itself', () => {
    const layout = genSectionWorld(section('meadow'), 'course');
    const roads = [{ q: 0, r: 0, ox: 0, oz: 0, rotY: 0, model: '/road-only.gltf' }];
    const terrain = { cells: [] } as unknown as NonNullable<typeof layout.terrain>;

    expect(worldModelUrls({ ...layout, roads, city: true, terrain })).toContain('/road-only.gltf');
  });

  it('swaps the towers of keeper-handed challenges for the scenery of their annexes', () => {
    const layout = genSectionWorld(section('meadow'), 'course');
    const module = { ...layout.modules[0], challenge: 'theoretical' as const, model: '/tower.glb' };
    const attachment = { ...layout.attachments[0], model: '/annex-prop.glb' };
    const base = { ...layout, modules: [module], attachments: [attachment] };

    const byNpc = worldModelUrls({ ...base, annexesByNpc: true });
    expect(byNpc).not.toContain('/tower.glb');
    expect(byNpc).toContain('/annex-prop.glb');

    const byChest = worldModelUrls({ ...base, annexesByNpc: false });
    expect(byChest).toContain('/tower.glb');
    expect(byChest).not.toContain('/annex-prop.glb');
  });

  it('skips the librarian, whose look comes from the avatar kit', () => {
    const layout = genSectionWorld(section('meadow'), 'course');
    const librarian = layout.npcs.find(spot => spot.role === 'librarian');
    expect(librarian).toBeDefined();
    const urls = worldModelUrls({ ...layout, npcs: [librarian!] });
    expect(urls).not.toContain(librarian!.model);
  });
});
