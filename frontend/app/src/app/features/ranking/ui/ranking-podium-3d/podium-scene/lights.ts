import * as THREE from 'three';

import { SHADOW_MAP_SIZE, type QualityLevel } from './quality';

/**
 * Lights of the night stage. Since r155 the units are physical (no more factor of pi) and
 * point and spot lights fall off with the square of the distance, so the intensities of the
 * prototype, made for r149, were scaled and retuned here, by eye, on the real scene.
 */
export interface StageLights {
  group: THREE.Group;
  key: THREE.DirectionalLight;
}

export function buildLights(): StageLights {
  const group = new THREE.Group();
  group.add(new THREE.HemisphereLight(0xdff0ff, 0x6fa84a, 1.05));

  // The sun: from the front and the right, high, as the shadows of the pedestals fall toward the
  // back-left. Its shadow box is fitted to the island (the podium and the list), not to the
  // world, so the same map size gives sharper shadows.
  const key = new THREE.DirectionalLight(0xfff6e0, 1.9);
  key.position.set(13, 15, 12);
  key.target.position.set(3, 0, -0.5);
  key.castShadow = true;
  key.shadow.camera.left = -20;
  key.shadow.camera.right = 20;
  key.shadow.camera.top = 16;
  key.shadow.camera.bottom = -16;
  key.shadow.camera.near = 4;
  key.shadow.camera.far = 60;
  key.shadow.bias = -0.0003;
  key.shadow.normalBias = 0.03;
  key.shadow.radius = 2.5;
  group.add(key, key.target);

  // A cool light from the other side keeps the shadows blue and soft instead of black.
  const fill = new THREE.DirectionalLight(0xbfdcff, 0.55);
  fill.position.set(-10, 6, 8);
  group.add(fill);

  // Highlight the winner without drawing a translucent beam or another shadow map.
  const winner = new THREE.SpotLight(0xffefd0, 24, 14, Math.PI / 7, 0.85, 2);
  winner.position.set(0, 8, 2);
  winner.target.position.set(0, 2, 0);
  group.add(winner, winner.target);

  setShadowQuality(key, 'high');
  return { group, key };
}

/** Applies a quality level to the shadows: its map size, or none at all. */
export function setShadowQuality(key: THREE.DirectionalLight, level: QualityLevel): void {
  const size = SHADOW_MAP_SIZE[level];
  key.castShadow = size > 0;
  if (size > 0 && key.shadow.mapSize.x !== size) {
    key.shadow.mapSize.set(size, size);
    key.shadow.map?.dispose();
    key.shadow.map = null;
  }
}
