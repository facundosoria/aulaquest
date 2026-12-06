import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';

/**
 * Building blocks of a zone's portal (HU-58): its measures, the shape of its opening and the kit
 * that merges its many small pieces into a few meshes, so a portal stays a handful of draw calls.
 */

/** Half the width of the arch's opening. */
export const OPENING_HALF_WIDTH = 0.55;
/** Height of the slab the portal stands on. */
export const BASE_TOP = 0.12;
/** Height where the arch starts to curve. */
export const SPRING = 1.02;
/** How far the portal's surface reaches into the structure, past the opening, so no gap shows. */
export const OVERLAP = 0.09;

/** Measures of an arch: thickness and depth of its blocks, and how many blocks make the curve. */
export interface ArchMeasures {
  readonly thick: number;
  readonly depth: number;
  readonly count: number;
  /** How much the corners of a block are moved, for the carved look. */
  readonly jit: number;
}

/** The default arch. */
export const DEFAULT_ARCH: ArchMeasures = { thick: 0.3, depth: 0.42, count: 7, jit: 0.045 };

/** Measures of an arch ready to place pieces on it: `radius` is the middle of its blocks. */
export interface ArchDims {
  readonly thick: number;
  readonly depth: number;
  readonly count: number;
  readonly jit: number;
  readonly radius: number;
}

/** Full measures of an arch from the parts a style overrides. */
export function archDims(arch: Partial<ArchMeasures> = {}): ArchDims {
  const measures = { ...DEFAULT_ARCH, ...arch };
  return { ...measures, radius: OPENING_HALF_WIDTH + measures.thick / 2 };
}

/** Angle of the middle of the `i`-th block of an arch of `count` blocks. */
export function blockAngle(i: number, count: number): number {
  return ((i + 0.5) * Math.PI) / count;
}

/** The portal's opening: an arch (a rectangle under a half circle) or a rectangle (a torii). */
export interface PortalOpening {
  readonly halfWidth: number;
  readonly top: number;
  readonly arched: boolean;
}

/** The opening of the default arch. */
export const ARCH_OPENING: PortalOpening = {
  halfWidth: OPENING_HALF_WIDTH,
  top: SPRING + OPENING_HALF_WIDTH,
  arched: true,
};

/**
 * Outline of an opening.
 * @param opening the opening
 * @param inset how far inside the outline is drawn (negative: outside)
 * @param bottomInset how far above the slab its bottom edge is
 */
export function openingShape(opening: PortalOpening, inset = 0, bottomInset = 0): THREE.Shape {
  const w = opening.halfWidth - inset;
  const bottom = BASE_TOP + bottomInset;
  const shape = new THREE.Shape();
  shape.moveTo(-w, bottom);
  shape.lineTo(w, bottom);
  if (opening.arched) {
    shape.lineTo(w, SPRING);
    shape.absarc(0, SPRING, w, 0, Math.PI, false);
  } else {
    shape.lineTo(w, opening.top - inset);
    shape.lineTo(-w, opening.top - inset);
  }
  shape.lineTo(-w, bottom);
  return shape;
}

type Vec3 = readonly [number, number, number];

/** Where and how a piece goes. */
export interface PieceOptions {
  readonly p?: Vec3;
  readonly r?: Vec3;
  readonly s?: number | Vec3;
  readonly order?: THREE.EulerOrder;
  /** Moves the piece again after its own placement: a shared transform for grouped pieces. */
  readonly m?: THREE.Matrix4;
  /** Corner jitter for the carved look. */
  readonly jit?: number;
  /** Random lightness change of the piece's color. */
  readonly vary?: number;
}

/** A position, rotation and scale as one matrix. */
export function placement(
  p: Vec3 = [0, 0, 0],
  r: Vec3 = [0, 0, 0],
  s: number | Vec3 = 1,
  order: THREE.EulerOrder = 'XYZ',
): THREE.Matrix4 {
  const scale = typeof s === 'number' ? new THREE.Vector3(s, s, s) : new THREE.Vector3(...s);
  const rotation = new THREE.Quaternion().setFromEuler(new THREE.Euler(r[0], r[1], r[2], order));
  return new THREE.Matrix4().compose(new THREE.Vector3(...p), rotation, scale);
}

/** A color a bit lighter (positive) or darker (negative). */
export function shade(color: THREE.ColorRepresentation, lightness: number): number {
  return new THREE.Color(color).offsetHSL(0, 0, lightness).getHex();
}

/** Kind of material a piece is merged into. */
export type PieceBucket = 'lit' | 'glow' | 'ice';

const BUCKET_MATERIALS: Record<PieceBucket, () => THREE.Material> = {
  lit: () =>
    new THREE.MeshStandardMaterial({ vertexColors: true, flatShading: true, roughness: 0.85 }),
  // Glows on its own: lights, magma, neon
  glow: () => new THREE.MeshBasicMaterial({ vertexColors: true }),
  ice: () =>
    new THREE.MeshStandardMaterial({
      vertexColors: true,
      flatShading: true,
      roughness: 0.12,
      metalness: 0.05,
      transparent: true,
      opacity: 0.8,
      emissive: 0x5fc4ff,
      emissiveIntensity: 0.18,
    }),
};

/** A seeded random generator, so the same biome always builds the same portal. */
export function seededRandom(text: string): () => number {
  let seed = 2166136261;
  for (const char of text) seed = Math.imul(seed ^ char.charCodeAt(0), 16777619);
  return () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Collects a portal's pieces and merges them into one mesh per kind of material. */
export class PortalKit {
  private readonly parts: Record<PieceBucket, THREE.BufferGeometry[]> = {
    lit: [],
    glow: [],
    ice: [],
  };

  constructor(readonly rand: () => number) {}

  /** Adds a piece of one color. */
  add(
    bucket: PieceBucket,
    geometry: THREE.BufferGeometry,
    color: THREE.ColorRepresentation,
    o: PieceOptions = {},
  ): void {
    const g = geometry.index ? geometry.toNonIndexed() : geometry;
    if (g !== geometry) geometry.dispose();
    for (const name of Object.keys(g.attributes)) if (name !== 'position') g.deleteAttribute(name);
    if (o.jit) this.jitter(g, o.jit);
    g.applyMatrix4(placement(o.p, o.r, o.s, o.order));
    if (o.m) g.applyMatrix4(o.m);
    g.computeVertexNormals();
    const c = new THREE.Color(color).offsetHSL(0, 0, (this.rand() - 0.5) * (o.vary ?? 0.05));
    const colors = new Float32Array(g.attributes['position'].count * 3);
    for (let i = 0; i < colors.length; i += 3) colors.set([c.r, c.g, c.b], i);
    g.setAttribute('color', new THREE.BufferAttribute(colors, 3));
    this.parts[bucket].push(g);
  }

  /** Moves each corner a little, the same in every face that shares it, for the carved look. */
  private jitter(g: THREE.BufferGeometry, amount: number): void {
    const pos = g.attributes['position'];
    const moved = new Map<string, number[]>();
    for (let i = 0; i < pos.count; i++) {
      const key = `${pos.getX(i).toFixed(3)},${pos.getY(i).toFixed(3)},${pos.getZ(i).toFixed(3)}`;
      let offset = moved.get(key);
      if (!offset) {
        offset = [0, 0, 0].map(() => (this.rand() - 0.5) * amount);
        moved.set(key, offset);
      }
      pos.setXYZ(i, pos.getX(i) + offset[0], pos.getY(i) + offset[1], pos.getZ(i) + offset[2]);
    }
  }

  /** Merges the pieces into the group: one mesh per kind of material that has any. */
  build(group: THREE.Group): Partial<Record<PieceBucket, THREE.Mesh>> {
    const built: Partial<Record<PieceBucket, THREE.Mesh>> = {};
    for (const bucket of Object.keys(this.parts) as PieceBucket[]) {
      const parts = this.parts[bucket];
      if (!parts.length) continue;
      const mesh = new THREE.Mesh(mergeGeometries(parts), BUCKET_MATERIALS[bucket]());
      mesh.name = `zone-portal-${bucket}`;
      group.add(mesh);
      built[bucket] = mesh;
      for (const g of parts) g.dispose();
    }
    return built;
  }
}
