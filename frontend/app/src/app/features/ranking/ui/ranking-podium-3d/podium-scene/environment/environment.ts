import * as THREE from 'three';
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js';

import { buildOcean, MEADOW_LAKE_PALETTE, OCEAN_Y } from '../../../../../roadmap/engine/ocean-3d';
import { disposeObject } from '../dispose';
import { buildClearing, updateClearing } from './clearing';
import { buildMeadow, ISLAND, type Meadow } from './meadow';

export interface Environment {
  /** Moves what moves: the swell of the lake and the clouds. Not calling it leaves them still. */
  update(seconds: number): void;
  /** Settles once the meadow (houses, trees, models) is in the scene, or failed to load. */
  readonly ready: Promise<void>;
  dispose(): void;
}

/** Sky of the meadow, from the zenith to the horizon, as a small gradient the scene shows. */
function skyTexture(): THREE.CanvasTexture | null {
  const canvas = document.createElement('canvas');
  canvas.width = 2;
  canvas.height = 256;
  const context = canvas.getContext('2d');
  if (!context) return null;
  const gradient = context.createLinearGradient(0, 0, 0, 256);
  gradient.addColorStop(0, '#3f8fd8');
  gradient.addColorStop(0.55, '#87ceeb');
  gradient.addColorStop(1, '#e4f4fb');
  context.fillStyle = gradient;
  context.fillRect(0, 0, 2, 256);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  return texture;
}

/**
 * Daylight landscape of the stage: the meadow, the default biome of the roadmap maps, made of the
 * same hexagon kit. A sky, a lake with a gentle swell (the roadmap's own), fog toward the
 * horizon and a compact island of grass hexagons with nearby houses, trees, rocks and
 * drifting clouds. The sky and the lake are there at once; the kit loads on demand
 * and joins when it arrives, or never when it cannot be loaded.
 */
export function buildEnvironment(renderer: THREE.WebGLRenderer, scene: THREE.Scene): Environment {
  const sky = skyTexture();
  scene.background = sky ?? new THREE.Color(0x87ceeb);
  scene.fog = new THREE.Fog(0xcfeaf7, 140, 380);

  // Soft reflections for the glass and the metals, from a neutral studio, not from the sky.
  const generator = new THREE.PMREMGenerator(renderer);
  const room = new RoomEnvironment();
  const filtered = generator.fromScene(room, 0.04);
  generator.dispose();
  room.dispose();
  scene.environment = filtered.texture;
  scene.environmentIntensity = 0.3;

  const group = new THREE.Group();
  const clearing = buildClearing();
  group.add(clearing);
  // Two quiet seating areas frame the square; shared materials, no extra lights or animation.
  const wood = new THREE.MeshStandardMaterial({ color: 0x705038, roughness: 0.9 });
  const iron = new THREE.MeshStandardMaterial({ color: 0x3e484d, roughness: 0.8 });
  for (const x of [-6.5, 5.5]) {
    const bench = new THREE.Group();
    bench.position.set(x, 0, -4.5);
    for (const [w, h, d, px, py, pz, material] of [
      [1.8, 0.12, 0.55, 0, 0.5, 0, wood],
      [1.8, 0.4, 0.1, 0, 0.85, -0.23, wood],
      [0.12, 0.5, 0.5, -0.65, 0.25, 0, iron],
      [0.12, 0.5, 0.5, 0.65, 0.25, 0, iron],
    ] as [number, number, number, number, number, number, THREE.Material][]) {
      const part = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), material);
      part.position.set(px, py, pz);
      part.castShadow = true;
      bench.add(part);
    }
    group.add(bench);
  }
  const lake = buildOcean(520, MEADOW_LAKE_PALETTE);
  lake.mesh.position.set(ISLAND.cx, OCEAN_Y, 0);
  lake.update(0);
  group.add(lake.mesh);
  scene.add(group);

  let meadow: Meadow | null = null;
  let disposed = false;
  const ready = buildMeadow(() => disposed)
    .then(built => {
      if (!built) return;
      if (disposed) {
        built.dispose();
        return;
      }
      meadow = built;
      group.add(built.group);
    })
    .catch(() => undefined);

  return {
    ready,
    update: seconds => {
      // The swell and the clouds only move when there is motion to show.
      if (seconds > 0) lake.update(seconds);
      meadow?.update(seconds);
      updateClearing(clearing, seconds);
    },
    dispose: () => {
      disposed = true;
      meadow?.dispose();
      disposeObject(group);
      scene.remove(group);
      scene.background = null;
      scene.environment = null;
      scene.fog = null;
      sky?.dispose();
      filtered.dispose();
    },
  };
}
