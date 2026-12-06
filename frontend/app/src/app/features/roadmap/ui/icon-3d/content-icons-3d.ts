import * as THREE from 'three';

import { CONTENT_KINDS, type ContentKind } from '../../domain/world-gen/content-kind';
import type { IconModel } from './icon-3d.component';
import { ICON_CAMERA_POSITION, slab, toy } from './icon-3d-geometries';

// Floating icons of the content nodes of the world, one per kind (video, file, link, HTML), built
// with the same rules as the challenge icons in `icon-3d-geometries.ts`: chunky toys with flat
// facets, matte and saturated, a lighter plate for the highlight and a white shine. They face +Z
// like the rest of the set; the world turns them as it does the towers' icons.
//
// None of them repeats a figure of the challenge catalog (star, gem, sword, book, lightning,
// medal, key, skull), so a content node is never mistaken for a challenge.

const RUBY = 0xef4444;
const WHITE = 0xffffff;
const SLATE = 0x1f2937;
const PAPER = 0xf8fafc;
const PAPER_FOLD = 0xcbd5e1;
const BLUE = 0x2563eb;
const BLUE_LIGHT = 0x93c5fd;
const LINK_BLUE = 0x2563eb;
const LINK_BLUE_LIGHT = 0x60a5fa;
const ORANGE = 0xf97316;
const BAR_GREY = 0xe5e7eb;
const DOT_RED = 0xef4444;
const DOT_YELLOW = 0xfacc15;
const DOT_GREEN = 0x22c55e;

/**
 * Straight pieces per curve of an outline. A rounded corner at the size these icons are seen needs
 * three, and the default twelve made an icon cost around three thousand triangles, three times a
 * whole house of the world.
 */
const CURVE_SEGMENTS = 3;

/** The set's slab, with the corners cut in few pieces. */
function iconSlab(
  shape: THREE.Shape,
  depth: number,
  chamfer: number,
  material: THREE.Material,
): THREE.Mesh {
  return slab(shape, depth, chamfer, material, CURVE_SEGMENTS);
}

/** A rounded rectangle centred on the origin. */
function roundedRect(width: number, height: number, radius: number): THREE.Shape {
  const shape = new THREE.Shape();
  const x = -width / 2;
  const y = -height / 2;
  shape.moveTo(x + radius, y);
  shape.lineTo(x + width - radius, y);
  shape.quadraticCurveTo(x + width, y, x + width, y + radius);
  shape.lineTo(x + width, y + height - radius);
  shape.quadraticCurveTo(x + width, y + height, x + width - radius, y + height);
  shape.lineTo(x + radius, y + height);
  shape.quadraticCurveTo(x, y + height, x, y + height - radius);
  shape.lineTo(x, y + radius);
  shape.quadraticCurveTo(x, y, x + radius, y);
  return shape;
}

/** A small white sphere that reads as the shine of a toy. */
function shine(radius: number, x: number, y: number, z: number): THREE.Mesh {
  const ball = new THREE.Mesh(
    new THREE.SphereGeometry(radius, 6, 4),
    toy(WHITE, { roughness: 0.4 }),
  );
  ball.position.set(x, y, z);
  return ball;
}

/** A chamfered bar between two points, used to draw the strokes of the code symbol. */
function bar(
  from: readonly [number, number],
  to: readonly [number, number],
  thickness: number,
  depth: number,
  material: THREE.Material,
): THREE.Mesh {
  const length = Math.hypot(to[0] - from[0], to[1] - from[1]);
  const mesh = iconSlab(roundedRect(length, thickness, thickness / 2), depth, 0.02, material);
  mesh.position.set((from[0] + to[0]) / 2, (from[1] + to[1]) / 2, 0);
  mesh.rotation.z = Math.atan2(to[1] - from[1], to[0] - from[0]);
  return mesh;
}

/** Video: a clapperboard with a white play button. */
function video(): THREE.Group {
  const group = new THREE.Group();

  const body = iconSlab(roundedRect(0.98, 0.62, 0.08), 0.2, 0.04, toy(RUBY));
  body.position.y = -0.12;
  group.add(body);

  const triangle = new THREE.Shape();
  triangle.moveTo(-0.13, -0.2);
  triangle.lineTo(0.23, 0);
  triangle.lineTo(-0.13, 0.2);
  triangle.closePath();
  const play = iconSlab(triangle, 0.05, 0.02, toy(WHITE, { roughness: 0.4 }));
  play.position.set(0.02, -0.12, 0.14);
  group.add(play);

  // The clapper, hinged on its left end and a little open.
  const clapper = new THREE.Group();
  clapper.position.set(-0.49, 0.2, 0);
  clapper.rotation.z = 0.2;
  const stick = iconSlab(roundedRect(0.98, 0.2, 0.04), 0.2, 0.04, toy(SLATE));
  stick.position.set(0.49, 0.1, 0);
  clapper.add(stick);
  for (let index = 0; index < 4; index++) {
    const stripe = iconSlab(
      roundedRect(0.13, 0.15, 0.02),
      0.04,
      0.015,
      toy(WHITE, { roughness: 0.5 }),
    );
    stripe.position.set(0.16 + index * 0.22, 0.1, 0.13);
    stripe.rotation.z = -0.35;
    clapper.add(stripe);
  }
  group.add(clapper);

  group.add(shine(0.04, -0.38, -0.02, 0.15), shine(0.025, -0.3, -0.1, 0.15));
  return group;
}

/** File: a document with a folded corner, a title and lines of text. */
function file(): THREE.Group {
  const group = new THREE.Group();

  const outline = new THREE.Shape();
  outline.moveTo(-0.34, -0.46);
  outline.lineTo(0.34, -0.46);
  outline.lineTo(0.34, 0.2);
  outline.lineTo(0.08, 0.46);
  outline.lineTo(-0.34, 0.46);
  outline.closePath();
  group.add(iconSlab(outline, 0.12, 0.04, toy(PAPER, { roughness: 0.55 })));

  const corner = new THREE.Shape();
  corner.moveTo(0.08, 0.46);
  corner.lineTo(0.34, 0.2);
  corner.lineTo(0.08, 0.2);
  corner.closePath();
  const fold = iconSlab(corner, 0.04, 0.015, toy(PAPER_FOLD));
  fold.position.set(0.21, 0.33, 0.09);
  group.add(fold);

  const title = iconSlab(roundedRect(0.34, 0.1, 0.04), 0.03, 0.015, toy(BLUE));
  title.position.set(-0.08, 0.28, 0.095);
  group.add(title);

  const lines: readonly (readonly [number, number])[] = [
    [0.0, 0.46],
    [-0.16, 0.46],
    [-0.32, 0.3],
  ];
  for (const [y, width] of lines) {
    const line = iconSlab(roundedRect(width, 0.065, 0.03), 0.03, 0.012, toy(BLUE_LIGHT));
    line.position.set(-0.34 + 0.06 + width / 2 - 0.02, y - 0.02, 0.095);
    group.add(line);
  }

  group.add(shine(0.035, -0.22, 0.38, 0.12));
  group.rotation.z = -0.06;
  return group;
}

/** Link: two chunky chain links, one turned a quarter so they hold each other. */
function link(): THREE.Group {
  const group = new THREE.Group();
  const eyelet = (color: number): THREE.Mesh => {
    const mesh = new THREE.Mesh(
      new THREE.TorusGeometry(0.2, 0.125, 5, 8),
      toy(color, { metalness: 0.3, roughness: 0.5 }),
    );
    mesh.scale.set(1.35, 1, 1);
    return mesh;
  };

  const first = eyelet(LINK_BLUE);
  first.position.set(-0.2, -0.17, 0);
  first.rotation.z = Math.PI / 4;

  const second = eyelet(LINK_BLUE_LIGHT);
  second.position.set(0.2, 0.17, 0);
  // Twist about its own long axis first, then lay it diagonally.
  second.rotation.order = 'ZXY';
  second.rotation.x = Math.PI / 2;
  second.rotation.z = Math.PI / 4;

  group.add(first, second, shine(0.045, -0.42, -0.02, 0.14), shine(0.028, 0.3, 0.4, 0.14));
  group.scale.setScalar(1.25);
  return group;
}

/** One ring of the flat link: a stadium-shaped slab with a hole, laid on the diagonal. */
function chainRing(color: number, x: number, y: number, z: number): THREE.Mesh {
  const outline = roundedRect(0.66, 0.36, 0.18);
  outline.holes.push(roundedRect(0.4, 0.14, 0.07));
  const ring = iconSlab(outline, 0.09, 0.03, toy(color, { metalness: 0.3, roughness: 0.5 }));
  ring.position.set(x, y, z);
  ring.rotation.z = Math.PI / 4;
  return ring;
}

/**
 * The link for a still image: two rings on the diagonal that overlap at their ends, the darker in
 * front, as the hyperlink symbol is drawn. The world's link turns, and its twisted eyelet reads as a
 * chain from every side; held still, that eyelet shows edge-on and looks like a bar, so a panel
 * draws this one, whose two rings face the viewer.
 */
function linkFlat(): THREE.Group {
  const group = new THREE.Group();
  group.add(
    chainRing(LINK_BLUE_LIGHT, 0.15, 0.15, -0.08),
    chainRing(LINK_BLUE, -0.15, -0.15, 0.08),
    shine(0.045, -0.4, -0.05, 0.16),
    shine(0.028, 0.32, 0.34, 0.1),
  );
  group.scale.setScalar(1.2);
  return group;
}

/** HTML: a browser window with the code symbol in it. */
function html(): THREE.Group {
  const group = new THREE.Group();
  group.add(iconSlab(roundedRect(1.0, 0.8, 0.08), 0.18, 0.04, toy(SLATE)));

  const titleBar = iconSlab(roundedRect(1.0, 0.18, 0.06), 0.04, 0.02, toy(BAR_GREY));
  titleBar.position.set(0, 0.31, 0.1);
  group.add(titleBar);

  [DOT_RED, DOT_YELLOW, DOT_GREEN].forEach((color, index) => {
    const dot = new THREE.Mesh(
      new THREE.SphereGeometry(0.04, 6, 4),
      toy(color, { roughness: 0.4 }),
    );
    dot.position.set(-0.4 + index * 0.1, 0.31, 0.15);
    group.add(dot);
  });

  // </>: two chevrons and a slash.
  const code = toy(ORANGE, { roughness: 0.45 });
  const strokes: readonly (readonly [[number, number], [number, number]])[] = [
    [
      [-0.1, 0.1],
      [-0.3, -0.08],
    ],
    [
      [-0.3, -0.08],
      [-0.1, -0.26],
    ],
    [
      [0.1, 0.1],
      [0.3, -0.08],
    ],
    [
      [0.3, -0.08],
      [0.1, -0.26],
    ],
    [
      [0.07, 0.14],
      [-0.07, -0.3],
    ],
  ];
  for (const [from, to] of strokes) {
    const stroke = bar(from, to, 0.1, 0.06, code);
    stroke.position.z = 0.12;
    group.add(stroke);
  }

  group.add(shine(0.03, -0.4, 0.12, 0.13));
  return group;
}

const BUILDERS: Record<ContentKind, () => THREE.Group> = { video, file, link, html };

/** The icon of each kind, built the first time it is asked for and then copied for every node. */
const TEMPLATES = new Map<ContentKind, THREE.Object3D>();

/**
 * The floating 3D icon of a content node, in its neutral pose (facing +Z, about one unit tall).
 *
 * Each kind is built once and every call returns a copy that **shares** its geometries and
 * materials with the others, so entering a unit costs no geometry. Because they are shared, the
 * caller must not dispose them or change their materials: the world keeps them for the session
 * (three uploads them again on its own if a scene teardown frees them).
 * @param kind what the node's content is
 * @returns the icon, a copy the caller may move, turn and scale
 */
export function buildContentIconObject(kind: ContentKind): THREE.Object3D {
  let template = TEMPLATES.get(kind);
  if (!template) {
    template = BUILDERS[kind]();
    TEMPLATES.set(kind, template);
  }
  return template.clone(true);
}

/**
 * How many times farther than the picker's close camera a panel looks at these icons. They are
 * wider than the catalog's, and from the picker's camera they overflow the square and are cut.
 */
const PANEL_CAMERA_DISTANCE = 1.7;

/**
 * The icon as a panel shows it: the world's icon, except the link, which has a still version. Built
 * on its own, not copied from the world's: the panel's renderer frees what it draws.
 */
function buildPanelIcon(kind: ContentKind): THREE.Object3D {
  return kind === 'link' ? linkFlat() : BUILDERS[kind]();
}

/**
 * The icon of each kind as a model the `app-icon-3d` component can draw, for the panels that show
 * a content next to the world (the reading panel). One stable object per kind, so the component
 * does not redraw an icon that did not change.
 */
const ICON_MODELS: Record<ContentKind, IconModel> = Object.fromEntries(
  CONTENT_KINDS.map(kind => [
    kind,
    {
      key: `content-${kind}`,
      build: () => buildPanelIcon(kind),
      faceCamera: true,
      camera: {
        position: ICON_CAMERA_POSITION.clone().multiplyScalar(PANEL_CAMERA_DISTANCE),
        fov: 40,
      },
    },
  ]),
) as Record<ContentKind, IconModel>;

/**
 * The `app-icon-3d` model of a kind of content.
 * @param kind what the node's content is
 * @returns the model, the same object every time for the same kind
 */
export function contentIconModelOf(kind: ContentKind): IconModel {
  return ICON_MODELS[kind];
}
