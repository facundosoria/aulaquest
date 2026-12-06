import '@angular/compiler';
import { createEnvironmentInjector, runInInjectionContext, NgZone } from '@angular/core';
import * as THREE from 'three';
import { World3dService } from '../../src/app/features/roadmap/engine/world-3d.service.ts';
import { AssetCacheService } from '../../src/app/features/roadmap/engine/asset-cache.service.ts';
import { AvatarModularService } from '../../src/app/features/roadmap/engine/avatar-modular.service.ts';
import { AudioService } from '../../src/app/features/roadmap/engine/audio.service.ts';
import { LoggerService } from '../../src/app/core/logger/logger.service.ts';
import { genSectionWorld } from '../../src/app/features/roadmap/domain/world-gen/world-gen.ts';

const assets = new AssetCacheService();
const avatars = {
  read: () => null,
  resetCaches: () => undefined,
  async buildAvatar() {
    const group = await assets.load('/assets/roadmap/world/characters/Knight.glb');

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
  { provide: AudioService, useValue: {} },
  { provide: LoggerService, useValue: console },
  { provide: NgZone, useValue: { runOutsideAngular: fn => fn(), run: fn => fn() } },
]);
const world = runInInjectionContext(injector, () => new World3dService());
const layout = genSectionWorld(
  {
    id: 'cemetery-scenery-review',
    title: 'Cementerio',
    description: '',
    order: 1,
    biome: 'cemetery',
    modules: Array.from({ length: 4 }, (_, i) => ({
      id: `node-${i}`,
      title: `Nodo ${i + 1}`,
      description: '',
      order: i + 1,
      iconKey: 'generic_sword',
      attachments: [],
      challenge: 'theoretical',
    })),
  },
  'cemetery-scenery-review',
);
world.setEffectsEnabled(false);
await world.init(document.querySelector('canvas'), layout, 'Knight', {
  onProgress() {},
  onNearAttachment() {},
  onNearTower() {},
  onNearMarket() {},
  onAtCastle() {},
  isOpenNode: () => true,
});
if (world.cemeteryScenery !== null) throw new Error('FX OFF must not construct cemetery scenery');
world.setEffectsEnabled(true);
const positions = layout.tiles.map(t => world.ax(t.q, t.r));
const center = [
  positions.reduce((n, p) => n + p[0], 0) / positions.length,
  positions.reduce((n, p) => n + p[1], 0) / positions.length,
];
world.camController.dist = 36;
world.camController.height = 22;
world.camController.yaw = -1.1;
window.cemeteryPreview = { world, layout, ready: true, center };
