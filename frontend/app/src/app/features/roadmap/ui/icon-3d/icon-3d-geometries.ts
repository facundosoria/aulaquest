import * as THREE from 'three';

import type { IconKey } from '../../data-access/roadmap/roadmap.models';
import { CLASSIC_BUILDERS } from './icon-3d-geometries.classic';

/**
 * What the 3D renderer can draw: the catalog a teacher picks from, plus the icons the world
 * derives from a state (`recovery-heart`). The second ones are never stored: the backend has no
 * name for them, so they are only a way to show a policy the node already carries.
 */
export type RoadmapIconKey = IconKey | 'recovery-heart';

// Real 3D geometries for the challenge icon catalog (HU-43, P-15), built like the pieces of the
// world kit the roadmap is made of (see engine/world-3d.service.ts): chunky toys with flat
// facets, matte and saturated, a lighter plate or a gem for the highlight. `three` is already a
// project dependency; no new assets or packages.
//
// buildIconObject() returns each icon in its own "neutral" pose — built once, with no
// consumer-specific camera logic baked in — so it can be reused as-is by the 3D map (CA2,
// not yet assigned) later, not just by the picker (T-43.3) in icon-3d.component.ts. Some
// shapes are built flat or face-first (star, lightning, medal, key, skull) and look askew
// unless something turns them toward whoever is looking; orientIconForCamera() is that
// turn, applied by a consumer that wants the icon to face a fixed camera (the picker does;
// a map that keeps icons fixed in world space, or billboards them its own way, would skip it).

/** The sets the catalog can draw: the arcade toys here, or the first icons kept for the trial. */
export type IconSet = 'arcade' | 'classic';

/**
 * Which set the catalog draws. Flip to 'classic' to bring back the first icons, kept whole in
 * icon-3d-geometries.classic.ts while the arcade set is on trial.
 */
export const ICON_SET: IconSet = 'arcade';

// The palette: the gold of the UI star (assets/roadmap/ui/star.svg) and the saturated, toy-like
// colors of the world kit, each with a light and a dark tone for the plates and trims.
const GOLD = 0xf7c53a;
const GOLD_LIGHT = 0xffe27a;
const GOLD_DARK = 0xd98a12;
const STEEL = 0xd7dee8;
const STEEL_DARK = 0x8d9bb0;
const LEATHER = 0x4b2e1e;
const RUBY = 0xef4444;
const CYAN = 0x38bdf8;
const CYAN_LIGHT = 0x7dd3fc;
const CYAN_PALE = 0xbae6fd;
const CYAN_DEEP = 0x0284c7;
const AMBER = 0xfacc15;
const AMBER_LIGHT = 0xfef08a;
const PARCHMENT = 0xfaf0d7;
const COVER = 0x6b3f20;
const BONE = 0xf1ede4;
const SOCKET = 0x1c1917;
const SACK = 0xc2884f;
const NAVY = 0x1e3a8a;
const FOREST = 0x166534;
const BLUE = 0x2563eb;
const WHITE = 0xffffff;

/** Camera position the picker renders from (icon-3d.component.ts) — single source of truth. */
export const ICON_CAMERA_POSITION = new THREE.Vector3(0.85, 0.72, 1.05);

/** Icons built flat or face-first, which need {@link orientIconForCamera} to not look askew. */
export const NEEDS_CAMERA_FACING: ReadonlySet<RoadmapIconKey> = new Set([
  'generic_star',
  'generic_lightning',
  'generic_medal',
  'generic_key',
  'generic_skull',
  'recovery-heart',
]);

/**
 * Turns a flat/face-first icon toward a camera position — opt-in, not part of
 * {@link buildIconObject}, so a non-picker consumer (e.g. the 3D map) can leave the icon
 * fixed in world space instead. No-op for icons that don't need it (see {@link NEEDS_CAMERA_FACING}).
 */
export function orientIconForCamera<T extends THREE.Object3D>(
  iconKey: RoadmapIconKey,
  object: T,
  cameraPosition: THREE.Vector3,
): T {
  return NEEDS_CAMERA_FACING.has(iconKey) ? faceObjectToCamera(object, cameraPosition) : object;
}

/** Turns any face-first object (built along +z) toward a camera position. */
export function faceObjectToCamera<T extends THREE.Object3D>(
  object: T,
  cameraPosition: THREE.Vector3,
): T {
  object.lookAt(cameraPosition.clone().normalize().multiplyScalar(10));
  return object;
}

// ── Arcade set ───────────────────────────────────────────────────────────────────────────────

/** A toy-like surface: flat facets, matte, barely metallic — what the kit models of the world look like. */
export function toy(
  color: number,
  options: { metalness?: number; roughness?: number } = {},
): THREE.MeshStandardMaterial {
  return new THREE.MeshStandardMaterial({
    color,
    flatShading: true,
    metalness: options.metalness ?? 0.15,
    roughness: options.roughness ?? 0.65,
  });
}

/** Five-pointed star standing on two points with one point straight up, as a star is drawn. */
export function starShape(outerRadius = 0.5, innerRadius = 0.21): THREE.Shape {
  const shape = new THREE.Shape();
  const points = 5;
  for (let i = 0; i < points * 2; i++) {
    const radius = i % 2 === 0 ? outerRadius : innerRadius;
    // The first point is the top one: the y of a shape goes up, so the angles start a quarter turn in.
    const angle = (i / (points * 2)) * Math.PI * 2 + Math.PI / 2;
    const x = Math.cos(angle) * radius;
    const y = Math.sin(angle) * radius;
    if (i === 0) shape.moveTo(x, y);
    else shape.lineTo(x, y);
  }
  shape.closePath();
  return shape;
}

/** Fat zigzag bolt, wider at the top than the bottom. */
function lightningShape(): THREE.Shape {
  const shape = new THREE.Shape();
  shape.moveTo(0.14, 0.5);
  shape.lineTo(-0.32, 0);
  shape.lineTo(-0.08, 0);
  shape.lineTo(-0.22, -0.5);
  shape.lineTo(0.32, -0.06);
  shape.lineTo(0.08, -0.06);
  shape.closePath();
  return shape;
}

/** Heart of the recovery node: the challenge that gives a life back, never a teacher's choice. */
function heartShape(): THREE.Shape {
  const shape = new THREE.Shape();
  const top = 0.34;
  const side = 0.52;
  shape.moveTo(0, -0.5);
  shape.bezierCurveTo(-side, -0.06, -side, top, -0.26, top);
  shape.bezierCurveTo(-0.1, top, 0, 0.2, 0, 0.06);
  shape.bezierCurveTo(0, 0.2, 0.1, top, 0.26, top);
  shape.bezierCurveTo(side, top, side, -0.06, 0, -0.5);
  return shape;
}

/** Blade of a sword: straight edges and a short point, standing up from the guard. */
function bladeShape(): THREE.Shape {
  const shape = new THREE.Shape();
  shape.moveTo(-0.075, -0.08);
  shape.lineTo(0.075, -0.08);
  shape.lineTo(0.075, 0.4);
  shape.lineTo(0, 0.56);
  shape.lineTo(-0.075, 0.4);
  shape.closePath();
  return shape;
}

/**
 * A thick slab of a shape, centred, its edges cut with one chamfer so the facets catch the light.
 * `curveSegments` is how many straight pieces draw each curve of the outline (12 by default, three's
 * own); a small icon needs far fewer.
 */
export function slab(
  shape: THREE.Shape,
  depth: number,
  chamfer: number,
  material: THREE.Material,
  curveSegments = 12,
): THREE.Mesh {
  const geometry = new THREE.ExtrudeGeometry(shape, {
    depth,
    curveSegments,
    bevelEnabled: true,
    bevelThickness: chamfer,
    bevelSize: chamfer,
    bevelSegments: 1,
  });
  geometry.center();
  return new THREE.Mesh(geometry, material);
}

/** Gold star with a lighter plate on each face and two shines, as the star of the UI. */
function star(): THREE.Group {
  const group = new THREE.Group();
  group.add(slab(starShape(), 0.14, 0.05, toy(GOLD)));

  for (const side of [1, -1]) {
    const plate = slab(starShape(0.33, 0.14), 0.02, 0.01, toy(GOLD_LIGHT));
    plate.position.z = side * 0.125;
    group.add(plate);
  }

  const shine = toy(WHITE, { roughness: 0.4 });
  const bigShine = new THREE.Mesh(new THREE.SphereGeometry(0.035, 6, 4), shine);
  bigShine.position.set(-0.17, 0.2, 0.15);
  group.add(bigShine);
  const smallShine = new THREE.Mesh(new THREE.SphereGeometry(0.022, 6, 4), shine);
  smallShine.position.set(-0.26, 0.09, 0.15);
  group.add(smallShine);

  return group;
}

/** Heart of the recovery node, in the same cut as the star: a ruby slab with a shine. */
function recoveryHeart(): THREE.Group {
  const group = new THREE.Group();
  group.add(slab(heartShape(), 0.14, 0.05, toy(RUBY)));
  const shine = new THREE.Mesh(
    new THREE.SphereGeometry(0.05, 6, 4),
    toy(WHITE, { roughness: 0.4 }),
  );
  shine.position.set(-0.22, 0.16, 0.14);
  group.add(shine);
  return group;
}

/** Cut gem: pale table, light crown, deep pavilion and a dark girdle between, with a sparkle. */
function gem(): THREE.Group {
  const group = new THREE.Group();

  const crown = new THREE.Mesh(
    new THREE.CylinderGeometry(0.17, 0.4, 0.2, 6),
    toy(CYAN_LIGHT, { roughness: 0.35 }),
  );
  crown.position.y = 0.12;
  group.add(crown);

  const table = new THREE.Mesh(
    new THREE.CylinderGeometry(0.17, 0.17, 0.03, 6),
    toy(CYAN_PALE, { roughness: 0.3 }),
  );
  table.position.y = 0.235;
  group.add(table);

  const girdle = new THREE.Mesh(
    new THREE.CylinderGeometry(0.41, 0.41, 0.04, 6),
    toy(CYAN_DEEP, { roughness: 0.35 }),
  );
  girdle.position.y = 0.02;
  group.add(girdle);

  const pavilion = new THREE.Mesh(
    new THREE.ConeGeometry(0.4, 0.42, 6),
    toy(CYAN, { roughness: 0.35 }),
  );
  pavilion.rotation.x = Math.PI;
  pavilion.position.y = -0.19;
  group.add(pavilion);

  const sparkle = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.06),
    toy(WHITE, { roughness: 0.3 }),
  );
  sparkle.position.set(0.28, 0.3, 0.2);
  sparkle.scale.set(0.6, 1.4, 0.6);
  group.add(sparkle);

  // Tipped toward the viewer: from the picker's high camera an upright gem reads as a flat hexagon.
  group.rotation.x = 0.35;
  group.rotation.y = Math.PI / 6;
  return group;
}

/** Short sword held diagonally: steel blade with a fuller, gold guard, leather grip, ruby pommel. */
function sword(): THREE.Group {
  const group = new THREE.Group();
  const steel = toy(STEEL, { metalness: 0.35, roughness: 0.4 });
  const gold = toy(GOLD, { metalness: 0.3, roughness: 0.45 });

  const blade = slab(bladeShape(), 0.02, 0.02, steel);
  blade.position.y = 0.24;
  group.add(blade);

  const fuller = new THREE.Mesh(
    new THREE.BoxGeometry(0.03, 0.4, 0.075),
    toy(STEEL_DARK, { metalness: 0.35, roughness: 0.45 }),
  );
  fuller.position.y = 0.2;
  group.add(fuller);

  const guard = new THREE.Mesh(new THREE.BoxGeometry(0.4, 0.07, 0.09), gold);
  guard.position.y = -0.1;
  group.add(guard);
  for (const x of [-0.2, 0.2]) {
    const end = new THREE.Mesh(new THREE.SphereGeometry(0.055, 8, 6), gold);
    end.position.set(x, -0.1, 0);
    group.add(end);
  }

  const grip = new THREE.Mesh(
    new THREE.CylinderGeometry(0.05, 0.045, 0.24, 8),
    toy(LEATHER, { roughness: 0.8 }),
  );
  grip.position.y = -0.255;
  group.add(grip);
  for (const y of [-0.19, -0.31]) {
    const ring = new THREE.Mesh(new THREE.CylinderGeometry(0.056, 0.056, 0.03, 8), gold);
    ring.position.y = y;
    group.add(ring);
  }

  const pommel = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.075),
    toy(RUBY, { roughness: 0.35 }),
  );
  pommel.position.y = -0.42;
  group.add(pommel);

  group.rotation.z = -0.55;
  group.scale.setScalar(0.9);
  return group;
}

/**
 * Closed spellbook: leather cover with a gold band by the spine, a ruby in a gold socket and four
 * corner clasps, page edges visible on the fore-edge and top — a classic RPG tome.
 */
function book(): THREE.Group {
  const group = new THREE.Group();
  const coverMat = toy(COVER, { roughness: 0.6 });
  const pageMat = toy(PARCHMENT, { roughness: 0.9 });
  const trimMat = toy(GOLD, { metalness: 0.3, roughness: 0.45 });
  const rivetMat = toy(STEEL, { metalness: 0.4, roughness: 0.4 });

  const width = 0.46;
  const height = 0.56;
  const depth = 0.2;

  // BoxGeometry face material order: [+x, -x, +y, -y, +z, -z]; pages show on the right edge
  // (fore-edge) and the top, cover everywhere else — front (+z) carries the gem and clasps,
  // tilted enough (see rotation below) that the front cover, top page edge and right page
  // edge are all visible at once instead of just a flat front-on cover.
  const materials = [pageMat, coverMat, pageMat, coverMat, coverMat, coverMat];
  const cover = new THREE.Mesh(new THREE.BoxGeometry(width, height, depth), materials);
  group.add(cover);

  const spine = new THREE.Mesh(
    new THREE.CylinderGeometry(depth / 2, depth / 2, height, 8),
    coverMat,
  );
  spine.position.x = -width / 2;
  group.add(spine);

  const band = new THREE.Mesh(new THREE.BoxGeometry(0.05, height + 0.01, depth + 0.02), trimMat);
  band.position.x = -width / 2 + 0.1;
  group.add(band);

  const gemSocket = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.11, 0.02, 8), trimMat);
  gemSocket.rotation.x = Math.PI / 2;
  gemSocket.position.set(0.04, 0.03, depth / 2 + 0.005);
  group.add(gemSocket);

  const gem = new THREE.Mesh(new THREE.OctahedronGeometry(0.085), toy(RUBY, { roughness: 0.35 }));
  gem.scale.set(1, 1, 0.5);
  gem.position.set(0.04, 0.03, depth / 2 + 0.03);
  group.add(gem);

  const clampGeometry = new THREE.BoxGeometry(0.14, 0.1, 0.03);
  const rivetGeometry = new THREE.SphereGeometry(0.016, 6, 4);
  const corners: [number, number][] = [
    [-width / 2 + 0.2, height / 2 - 0.09],
    [width / 2 - 0.1, height / 2 - 0.09],
    [-width / 2 + 0.2, -height / 2 + 0.09],
    [width / 2 - 0.1, -height / 2 + 0.09],
  ];
  for (const [cx, cy] of corners) {
    const clamp = new THREE.Mesh(clampGeometry, trimMat);
    clamp.position.set(cx, cy, depth / 2 + 0.015);
    group.add(clamp);

    const rivet = new THREE.Mesh(rivetGeometry, rivetMat);
    rivet.position.set(cx, cy, depth / 2 + 0.034);
    group.add(rivet);
  }

  group.rotation.x = -0.15;
  group.rotation.y = 0.55;
  return group;
}

/** Yellow bolt with a lighter plate on each face, leaning as if it just struck. */
function lightning(): THREE.Group {
  const group = new THREE.Group();
  group.add(slab(lightningShape(), 0.12, 0.04, toy(AMBER)));

  for (const side of [1, -1]) {
    const plate = slab(lightningShape(), 0.02, 0.01, toy(AMBER_LIGHT));
    plate.scale.set(0.55, 0.6, 1);
    plate.position.z = side * 0.105;
    group.add(plate);
  }

  group.rotation.z = -0.15;
  return group;
}

/** Faceted gold coin with an embossed star on each face, hung from a red ribbon with a blue stripe. */
function medal(): THREE.Group {
  const group = new THREE.Group();
  const gold = toy(GOLD, { metalness: 0.3, roughness: 0.45 });

  const rim = new THREE.Mesh(new THREE.CylinderGeometry(0.3, 0.3, 0.1, 12), gold);
  rim.rotation.x = Math.PI / 2;
  rim.position.y = -0.1;
  group.add(rim);

  const face = new THREE.Mesh(
    new THREE.CylinderGeometry(0.24, 0.24, 0.12, 12),
    toy(GOLD_DARK, { metalness: 0.3, roughness: 0.5 }),
  );
  face.rotation.x = Math.PI / 2;
  face.position.y = -0.1;
  group.add(face);

  for (const side of [1, -1]) {
    const emboss = slab(starShape(0.17, 0.07), 0.02, 0.01, toy(GOLD_LIGHT));
    emboss.position.set(0, -0.1, side * 0.065);
    group.add(emboss);
  }

  for (const side of [-1, 1]) {
    const strap = new THREE.Mesh(
      new THREE.BoxGeometry(0.16, 0.3, 0.05),
      toy(RUBY, { roughness: 0.7 }),
    );
    strap.position.set(side * 0.1, 0.27, 0);
    strap.rotation.z = -side * 0.3;
    group.add(strap);

    const stripe = new THREE.Mesh(
      new THREE.BoxGeometry(0.05, 0.3, 0.052),
      toy(BLUE, { roughness: 0.7 }),
    );
    stripe.position.copy(strap.position);
    stripe.rotation.copy(strap.rotation);
    group.add(stripe);
  }

  const ring = new THREE.Mesh(new THREE.TorusGeometry(0.05, 0.02, 6, 12), gold);
  ring.position.y = 0.12;
  group.add(ring);

  return group;
}

/** Chunky old key, held diagonally: a thick round bow set with a ruby, a collar, the shaft and two teeth. */
function key(): THREE.Group {
  const group = new THREE.Group();
  const gold = toy(GOLD, { metalness: 0.3, roughness: 0.45 });

  const bow = new THREE.Mesh(new THREE.TorusGeometry(0.16, 0.08, 6, 12), gold);
  bow.scale.set(1.1, 1, 1);
  bow.position.set(-0.28, 0, 0);
  group.add(bow);

  const gem = new THREE.Mesh(new THREE.OctahedronGeometry(0.07), toy(RUBY, { roughness: 0.35 }));
  gem.scale.set(1, 1, 0.6);
  gem.position.set(-0.28, 0, 0);
  group.add(gem);

  const collar = new THREE.Mesh(new THREE.CylinderGeometry(0.075, 0.075, 0.08, 8), gold);
  collar.rotation.z = Math.PI / 2;
  collar.position.set(-0.07, 0, 0);
  group.add(collar);

  const shaft = new THREE.Mesh(new THREE.BoxGeometry(0.44, 0.1, 0.1), gold);
  shaft.position.set(0.1, 0, 0);
  group.add(shaft);

  const teeth: [number, number][] = [
    [0.15, 0.18],
    [0.27, 0.13],
  ];
  for (const [x, h] of teeth) {
    const tooth = new THREE.Mesh(new THREE.BoxGeometry(0.09, h, 0.1), gold);
    tooth.position.set(x, -h / 2 - 0.01, 0);
    group.add(tooth);
  }

  group.rotation.z = 0.35;
  return group;
}

/** Cartoon skull over crossed bones, as on a pirate flag: big faceted cranium, dark sockets, a toothed jaw. */
function skull(): THREE.Group {
  const group = new THREE.Group();
  const boneMat = toy(BONE, { roughness: 0.7 });
  const darkMat = toy(SOCKET, { roughness: 0.6 });

  for (const angle of [Math.PI / 4, -Math.PI / 4]) {
    const bone = new THREE.Mesh(new THREE.CylinderGeometry(0.04, 0.04, 0.95, 6), boneMat);
    bone.rotation.z = angle;
    bone.position.z = -0.18;
    group.add(bone);

    const along = new THREE.Vector3(-Math.sin(angle), Math.cos(angle), 0);
    const across = new THREE.Vector3(Math.cos(angle), Math.sin(angle), 0);
    for (const end of [-0.475, 0.475]) {
      for (const side of [-0.05, 0.05]) {
        const knob = new THREE.Mesh(new THREE.SphereGeometry(0.06, 6, 5), boneMat);
        knob.position.copy(along).multiplyScalar(end).addScaledVector(across, side).setZ(-0.18);
        group.add(knob);
      }
    }
  }

  const cranium = new THREE.Mesh(new THREE.SphereGeometry(0.3, 10, 8), boneMat);
  cranium.scale.set(1, 0.95, 0.9);
  cranium.position.y = 0.1;
  group.add(cranium);

  for (const x of [-0.18, 0.18]) {
    const cheek = new THREE.Mesh(new THREE.SphereGeometry(0.13, 8, 6), boneMat);
    cheek.position.set(x, -0.05, 0.12);
    group.add(cheek);
  }

  const jaw = new THREE.Mesh(new THREE.BoxGeometry(0.26, 0.12, 0.2), boneMat);
  jaw.position.y = -0.24;
  group.add(jaw);

  const mouth = new THREE.Mesh(new THREE.BoxGeometry(0.22, 0.02, 0.02), darkMat);
  mouth.position.set(0, -0.185, 0.105);
  group.add(mouth);
  for (const x of [-0.06, 0, 0.06]) {
    const gap = new THREE.Mesh(new THREE.BoxGeometry(0.015, 0.07, 0.02), darkMat);
    gap.position.set(x, -0.215, 0.105);
    group.add(gap);
  }

  for (const x of [-0.12, 0.12]) {
    const eye = new THREE.Mesh(new THREE.SphereGeometry(0.09, 8, 6), darkMat);
    eye.position.set(x, 0.1, 0.23);
    group.add(eye);
  }

  const nose = new THREE.Mesh(new THREE.ConeGeometry(0.05, 0.1, 4), darkMat);
  nose.position.set(0, -0.04, 0.27);
  nose.rotation.x = Math.PI / 2;
  group.add(nose);

  return group;
}

const ARCADE_BUILDERS: Record<RoadmapIconKey, () => THREE.Object3D> = {
  generic_star: star,
  generic_gem: gem,
  generic_sword: sword,
  generic_book: book,
  generic_lightning: lightning,
  generic_medal: medal,
  generic_key: key,
  generic_skull: skull,
  'recovery-heart': recoveryHeart,
};

const BUILDER_SETS: Record<IconSet, Record<RoadmapIconKey, () => THREE.Object3D>> = {
  arcade: ARCADE_BUILDERS,
  classic: CLASSIC_BUILDERS,
};

/** Builds the 3D object for an icon (catalog or derived state) in its neutral pose — fresh each call. */
export function buildIconObject(iconKey: RoadmapIconKey): THREE.Object3D {
  return BUILDER_SETS[ICON_SET][iconKey]();
}

// ── Place icons ──────────────────────────────────────────────────────────────────────────────
// Floating icons of the world's places (market and library), built like the challenge icons
// above the towers so the whole skyline reads as one set. They are not part of the catalog a
// teacher picks from (IconKey).

/** Places of the world that float an icon over their building. */
export type PlaceIcon = 'market' | 'library';

/** Flat gold coin, standing up, used by the market bag. */
function coin(material: THREE.Material): THREE.Mesh {
  const mesh = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.11, 0.035, 20), material);
  mesh.rotation.x = Math.PI / 2;
  return mesh;
}

/** Money bag tied with a gold cord, with two coins at its foot: the market. */
function moneyBag(): THREE.Group {
  const group = new THREE.Group();
  const sackMat = new THREE.MeshStandardMaterial({ color: SACK, roughness: 0.85 });
  const goldMat = new THREE.MeshStandardMaterial({ color: GOLD, metalness: 0.6, roughness: 0.25 });

  const body = new THREE.Mesh(new THREE.SphereGeometry(0.3, 20, 16), sackMat);
  body.scale.set(1, 0.9, 0.95);
  body.position.y = -0.08;
  group.add(body);

  const neck = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.12, 0.12, 12), sackMat);
  neck.position.y = 0.22;
  group.add(neck);

  const tuft = new THREE.Mesh(new THREE.ConeGeometry(0.13, 0.12, 12), sackMat);
  tuft.rotation.x = Math.PI;
  tuft.position.y = 0.33;
  group.add(tuft);

  const cord = new THREE.Mesh(new THREE.TorusGeometry(0.085, 0.025, 8, 20), goldMat);
  cord.rotation.x = Math.PI / 2;
  cord.position.y = 0.22;
  group.add(cord);

  const front = coin(goldMat);
  front.position.set(0.22, -0.28, 0.2);
  front.rotation.z = 0.35;
  group.add(front);

  const back = coin(goldMat);
  back.position.set(-0.24, -0.3, 0.14);
  back.rotation.z = -0.5;
  group.add(back);

  return group;
}

/** One closed book lying flat: cover on every face but the page edges (+x, -z, +z). */
function flatBook(coverColor: number, width: number): THREE.Mesh {
  const coverMat = new THREE.MeshStandardMaterial({ color: coverColor, roughness: 0.55 });
  const pageMat = new THREE.MeshStandardMaterial({ color: PARCHMENT, roughness: 0.85 });
  // BoxGeometry face material order: [+x, -x, +y, -y, +z, -z]; the spine is -x.
  const materials = [pageMat, coverMat, coverMat, coverMat, pageMat, pageMat];
  return new THREE.Mesh(new THREE.BoxGeometry(width, 0.12, 0.34), materials);
}

/** Stack of three books in different covers, slightly out of line: the library. */
function bookStack(): THREE.Group {
  const group = new THREE.Group();
  const books: [number, number, number, number][] = [
    // cover, width, x offset, turn
    [COVER, 0.58, 0, 0],
    [NAVY, 0.52, 0.03, 0.18],
    [FOREST, 0.46, -0.02, -0.12],
  ];
  books.forEach(([color, width, dx, turn], index) => {
    const book = flatBook(color, width);
    book.position.set(dx, -0.14 + index * 0.13, 0);
    book.rotation.y = turn;
    group.add(book);
  });

  const trimMat = new THREE.MeshStandardMaterial({ color: GOLD, metalness: 0.5, roughness: 0.3 });
  const bookmark = new THREE.Mesh(new THREE.BoxGeometry(0.05, 0.16, 0.012), trimMat);
  bookmark.position.set(0.12, 0.08, 0.175);
  group.add(bookmark);

  group.rotation.x = 0.12;
  return group;
}

const PLACE_BUILDERS: Record<PlaceIcon, () => THREE.Object3D> = {
  market: moneyBag,
  library: bookStack,
};

/** Builds the floating 3D icon of a world place — a fresh instance every call. */
export function buildPlaceIconObject(place: PlaceIcon): THREE.Object3D {
  return PLACE_BUILDERS[place]();
}
