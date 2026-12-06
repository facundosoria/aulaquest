import '@angular/compiler';
import { createEnvironmentInjector, runInInjectionContext, NgZone } from '@angular/core';
import * as THREE from 'three';
import { World3dService } from '../../src/app/features/roadmap/engine/world-3d.service.ts';
import { AssetCacheService } from '../../src/app/features/roadmap/engine/asset-cache.service.ts';
import { AvatarModularService } from '../../src/app/features/roadmap/engine/avatar-modular.service.ts';
import { AudioService } from '../../src/app/features/roadmap/engine/audio.service.ts';
import { LoggerService } from '../../src/app/core/logger/logger.service.ts';
import { genCitySectionWorld as genSectionWorld } from '../../src/app/features/roadmap/domain/world-gen/city-world.ts';
import { genOrganicSectionWorld } from '../../src/app/features/roadmap/domain/world-gen/organic-world.ts';

// The isolated viewer can serve its own assets behind the local edge's preview prefix.
const assetBase = import.meta.env.BASE_URL;
if (assetBase !== '/')
  THREE.DefaultLoadingManager.setURLModifier(url =>
    url.startsWith('/assets/') ? `${assetBase}${url.slice(1)}` : url,
  );
const assets = new AssetCacheService();
const avatars = {
  read: () => null,
  resetCaches: () => undefined,
  async buildAvatar() {
    const group = await assets.load('/assets/roadmap/world/characters/Knight.glb');
    group.scale.setScalar(0.32);
    return {
      group,
      body: group,
      baseHeight: new THREE.Box3().setFromObject(group).getSize(new THREE.Vector3()).y,
      groundPet: null,
      tick() {},
      detach() {},
    };
  },
};
const injector = createEnvironmentInjector([
  { provide: AssetCacheService, useValue: assets },
  { provide: AvatarModularService, useValue: avatars },
  { provide: AudioService, useValue: { playFootstep() {} } },
  { provide: LoggerService, useValue: console },
  { provide: NgZone, useValue: { runOutsideAngular: fn => fn(), run: fn => fn() } },
]);
const world = runInInjectionContext(injector, () => new World3dService());
// Optional parameters exercise the same engine and real assets on growing worlds in every biome.
const parameters = new URLSearchParams(location.search);
const biome = parameters.get('biome') ?? 'japan';
const organicMode = parameters.get('layout') !== 'city';
const requestedNodes = Number(parameters.get('nodes'));
const nodes =
  Number.isFinite(requestedNodes) && requestedNodes > 0
    ? Math.min(200, Math.floor(requestedNodes))
    : organicMode
      ? 10
      : 1;
const generator = organicMode ? genOrganicSectionWorld : genSectionWorld;
const layout = generator(
  {
    id: 'japan-scenery-review',
    title: 'Japón',
    description: '',
    order: 1,
    biome,
    modules: Array.from({ length: nodes }, (_, i) => ({
      id: i === 0 ? 'node' : `node-${i}`,
      title: 'Nodo',
      description: '',
      order: i + 1,
      iconKey: 'generic_sword',
      attachments: [],
      challenge: 'theoretical',
    })),
  },
  'japan-scenery-review',
);
await world.init(document.querySelector('canvas'), layout, 'Knight', {
  onProgress() {},
  onNearAttachment() {},
  onNearTower() {},
  onNearMarket() {},
  onAtCastle() {},
  isOpenNode: () => true,
});
world.setEffectsEnabled(true);
const center = [world.islandCenterX, world.islandCenterZ];
world.charController.char.position.set(center[0] - 3, 0, center[1]);
world.camController.dist = 24;
world.camController.height = 8;
world.camController.yaw = -1.3;
window.japanPreview = { world, layout, ready: true };
