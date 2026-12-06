import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';

import type { ItemKind } from '@2026-p4-fe/ui';

import type { IconModel } from '../../../roadmap/ui/icon-3d/icon-3d.component';
import type { ItemIconColor } from '../../data-access/item-icon';
import { SPRITE_GRID, itemSpriteMarkup, parsePixelRuns } from './item-sprite';

// The kit's pixel-art items given volume: every pixel of the sprite becomes a small cube of the
// same colour, a few pixels deep, so the icon the professor picked turns on the arcade stage of
// the roadmap and still is, from the front, the very sprite the rest of the platform draws.

/** Thickness of the voxel slab, in pixels: enough to read as a solid when seen edge on. */
const DEPTH = 3;
/**
 * A camera in front of the sprite, a little above and far enough with a narrow lens that its
 * perspective leaves the verticals of the pixels straight; the picker's close, high camera
 * leans them.
 */
const SPRITE_CAMERA = { position: new THREE.Vector3(0, 0.45, 2.6), fov: 24 } as const;
/**
 * Builds the voxel slab of a sprite, face-first along +z, one unit wide: one mesh per colour,
 * its runs merged, so an icon costs a handful of draw calls however many pixels it has.
 */
export function buildSpriteVoxels(markup: string): THREE.Group {
  const group = new THREE.Group();
  const runs = parsePixelRuns(markup);
  // Centred on the pixels themselves, not on the grid: a sprite drawn off the middle of its
  // grid (a cluster of hearts) would otherwise turn around a point beside it.
  const left = Math.min(...runs.map(run => run.x));
  const right = Math.max(...runs.map(run => run.x + run.width));
  const top = Math.min(...runs.map(run => run.y));
  const bottom = Math.max(...runs.map(run => run.y + run.height));
  const centerX = (left + right) / 2;
  const centerY = (top + bottom) / 2;
  const byColor = new Map<string, THREE.BufferGeometry[]>();
  for (const run of runs) {
    const box = new THREE.BoxGeometry(run.width, run.height, DEPTH);
    // The sprite's y grows downward; the stage's y grows upward.
    box.translate(run.x + run.width / 2 - centerX, centerY - run.y - run.height / 2, 0);
    const list = byColor.get(run.color) ?? [];
    list.push(box);
    byColor.set(run.color, list);
  }
  for (const [color, boxes] of byColor) {
    const merged = mergeGeometries(boxes);
    for (const box of boxes) box.dispose();
    if (!merged) continue;
    const material = new THREE.MeshStandardMaterial({
      color: new THREE.Color(color),
      roughness: 0.85,
      metalness: 0,
    });
    group.add(new THREE.Mesh(merged, material));
  }
  group.scale.setScalar(1 / SPRITE_GRID);
  return group;
}

/**
 * The voxel model of an item for the 3D icon, or nothing when the kit has no sprite for the kind.
 */
export function itemSpriteModel(
  kind: ItemKind,
  tier: number,
  color: ItemIconColor,
): IconModel | undefined {
  const markup = itemSpriteMarkup(kind, tier, color);
  if (!markup) return undefined;
  return {
    key: `sprite_${kind}_${tier}_${color}`,
    build: () => buildSpriteVoxels(markup),
    faceCamera: true,
    camera: SPRITE_CAMERA,
  };
}
