import type { WorldLayout } from '../domain/world-gen/world-gen';
import {
  ZOMBIE_CONTAINER_STACK,
  ZOMBIE_MODELS,
  ZOMBIE_WRECK,
  ZOMBIE_WRECK_FIRE,
} from '../domain/world-gen/zombie-assets';

/** Synthetic models the engine builds from real files: preloading them means preloading those. */
const SYNTHETIC_SOURCES: Readonly<Record<string, readonly string[]>> = {
  [ZOMBIE_CONTAINER_STACK]: [ZOMBIE_MODELS.containerGreen, ZOMBIE_MODELS.containerRed],
  [ZOMBIE_WRECK]: [ZOMBIE_MODELS.brokenCar],
  [ZOMBIE_WRECK_FIRE]: [ZOMBIE_MODELS.brokenCar],
};

/** `proc:`, `avatar:` and similar keys name things built in code, not files to download. */
const isFile = (model: string): boolean =>
  /^https?:\/\//.test(model) || !/^[a-z][a-z0-9-]*:/i.test(model);

/**
 * The model files the world build of `layout` awaits before its loading screen closes, once each,
 * in the order the build places them (`first` ahead of the rest: ground tiles and biome scenery
 * the engine picks itself). The build awaits its models one by one; asking for all of them up
 * front lets the downloads run side by side instead of one after another.
 *
 * Models drawn after the world is shown (tower state marks) are left to their own loads.
 */
export function worldModelUrls(layout: WorldLayout, first: readonly string[] = []): string[] {
  const urls = new Set<string>();
  const add = (model: string | undefined): void => {
    if (!model) return;
    const sources = SYNTHETIC_SOURCES[model];
    if (sources) sources.forEach(add);
    else if (isFile(model)) urls.add(model);
  };
  first.forEach(add);
  layout.ridge.forEach(p => add(p.model));
  // A flat city draws its own pavement; only the hex terrain lays the road pieces under a city.
  if (!layout.city || layout.terrain) layout.roads.forEach(p => add(p.model));
  (layout.streets ?? []).forEach(p => add(p.model));
  add(layout.castle.model);
  layout.hqs.forEach(p => add(p.model));
  for (const module of layout.modules) {
    // A theoretical challenge handed by its keeper has no tower: the keeper stands there instead.
    if (layout.annexesByNpc && module.challenge === 'theoretical') continue;
    add(module.model);
    (module.parts ?? []).forEach(add);
  }
  // Annexes handed by characters leave only their scenery prop on the spot.
  if (layout.annexesByNpc) layout.attachments.forEach(p => add(p.model));
  layout.decor.forEach(p => add(p.model));
  // The librarian is built from the student's avatar kit, not from its spot's model.
  layout.npcs.filter(spot => spot.role !== 'librarian').forEach(spot => add(spot.model));
  // Clouds are only drawn over the meadow.
  if (layout.biome === 'meadow') layout.clouds.forEach(cloud => add(cloud.model));
  return [...urls];
}
