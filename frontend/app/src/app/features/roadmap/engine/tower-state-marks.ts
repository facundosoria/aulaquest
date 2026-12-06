import * as THREE from 'three';
import { G } from '../domain/world-gen/auto-tiler';

/**
 * Marks a challenge tower with the result of the student's attempt, with the project's own models:
 * - passed: a dashed line on the ground, a planted flag and a floating 3D check, all leaf green;
 * - failed: a red dashed line, a fallen flag, some rocks and the red cross of the kit floating over the node, as wide as the check, and the
 *   tower itself darkened (see {@link tintTower});
 * - pending (the attempt waits for its correction): an amber dashed line, a planted yellow flag and a
 *   floating 3D hourglass.
 * The dashed line (called halo in the code) runs around the silhouette of the node seen from
 * above, always outside of it, so it is visible and never hides under the building.
 * Everything is drawn in "mark units" (one unit is about the half width of a tower) and the group
 * is scaled by the caller, so the layout below does not depend on the tile size.
 */
export type TowerMarkState = 'passed' | 'failed' | 'pending';

export const TOWER_MARK_COLORS: Record<TowerMarkState, number> = {
  passed: 0x4ea93b,
  failed: 0xc0392b,
  pending: 0xe3a72f,
};

/** Models of the marks, all of them already part of the Hexagon kit. */
export const TOWER_MARK_MODELS = {
  flagPassed: `${G}/decoration/props/flag_green.gltf`,
  flagFailed: `${G}/decoration/props/flag_red.gltf`,
  flagPending: `${G}/decoration/props/flag_yellow.gltf`,
  cross: `${G}/decoration/pirate/red_x.glb`,
  rockA: `${G}/decoration/nature/rock_single_A.gltf`,
  rockB: `${G}/decoration/nature/rock_single_B.gltf`,
} as const;

export type TowerMarkModelKey = keyof typeof TOWER_MARK_MODELS;
export type TowerMarkModels = Partial<Record<TowerMarkModelKey, THREE.Object3D>>;

/** Models a state needs, so the caller loads only those. */
export const TOWER_MARK_MODELS_BY_STATE: Record<TowerMarkState, TowerMarkModelKey[]> = {
  passed: ['flagPassed'],
  failed: ['flagFailed', 'cross', 'rockA', 'rockB'],
  pending: ['flagPending'],
};

/**
 * Ids whose result is new in `next`: a node that had none, or that had another. A node that
 * keeps its result is not new, however many times the map is sent again.
 */
export function changedStates(
  previous: ReadonlyMap<string, TowerMarkState>,
  next: ReadonlyMap<string, TowerMarkState>,
): string[] {
  const changed: string[] = [];
  for (const [id, state] of next) {
    if (previous.get(id) !== state) changed.push(id);
  }
  return changed;
}

/**
 * One mark unit as a share of the tile width. A tower and a chest show marks of the same size, so a
 * flag or a symbol reads the same wherever it stands; the props stand clear of the building.
 */
export const MARK_UNIT = 0.18;

/**
 * Size of the halo as a share of the tile width, so it looks the same on a tower and on a chest:
 * the distance it keeps from the silhouette, the width of the line and the length of a dash and of
 * the gap after it.
 */
export const HALO_SHARE = { margin: 0.07, width: 0.06, dash: 0.3, gap: 0.2 } as const;
/** Distance between the samples of a dash and its height over the ground (mark units). */
const DASH_STEP = 0.1;
const DASH_LIFT = 0.1;
const OUTLINE_CORNER_STEPS = 6;

/** Farthest a prop may stand from the center of a tower (mark units). */
const PROP_LIMIT = 2.2;
const FALLEN_ANGLE = 1.45;
/** How long the entrance of a mark lasts (seconds). */
const ENTRANCE_SECONDS = 2.2;
const NEUTRAL_GREY = 0x555a62;

type PropKind = 'drop' | 'topple' | 'flat';

interface PropSpec {
  readonly model: TowerMarkModelKey;
  readonly fit: { readonly h?: number; readonly w?: number };
  readonly x: number;
  readonly z: number;
  readonly rotY?: number;
  readonly kind: PropKind;
  readonly delay?: number;
}

/**
 * Where each prop goes, in the tower's own frame (+z faces the door, so nothing lies on the road).
 * The flag's cloth runs along z and the fallen flag lies along x, which keeps both close to the tower.
 */
export const TOWER_MARK_PROPS: Record<TowerMarkState, readonly PropSpec[]> = {
  passed: [{ model: 'flagPassed', fit: { h: 1.9 }, x: 1.45, z: 0, kind: 'drop' }],
  pending: [{ model: 'flagPending', fit: { h: 1.9 }, x: 1.45, z: 0, kind: 'drop' }],
  failed: [
    { model: 'flagFailed', fit: { h: 1.0 }, x: -0.5, z: -1.66, kind: 'topple' },
    { model: 'rockA', fit: { h: 0.65, w: 0.8 }, x: 1.35, z: -0.4, kind: 'drop', delay: 0.2 },
    {
      model: 'rockB',
      fit: { h: 0.4, w: 0.55 },
      x: 1.1,
      z: 0.8,
      rotY: 1,
      kind: 'drop',
      delay: 0.35,
    },
  ],
};

export interface MarkPoint {
  readonly x: number;
  readonly z: number;
}

/** Closed loop around a node's base, in mark units and in the frame of the mark. */
export interface FootprintOutline {
  readonly points: readonly MarkPoint[];
  /** Farthest point of the loop from the center. */
  readonly radius: number;
}

/** Dashed line around a node: the loop it follows and its measures, in mark units. */
export interface HaloSpec {
  readonly points: readonly MarkPoint[];
  readonly width: number;
  readonly dash: number;
  readonly gap: number;
}

export interface TowerMarkOptions {
  /** World size of one mark unit. */
  readonly unit: number;
  /** Height of the floating symbol above the ground, in mark units. */
  readonly signHeight: number;
  /** Play the entrance (the result just arrived) instead of showing the final pose. */
  readonly animate: boolean;
  /** `prefers-reduced-motion`: no entrance, spin or bobbing. */
  readonly reducedMotion: boolean;
  /** Loop the halo follows on the ground, or `null` for no halo. */
  readonly halo: HaloSpec | null;
  /** Smallest distance of a prop from the center, in mark units: keeps them clear of a wide node.
   *  0 keeps the tower layout, where props are also pulled in to {@link PROP_LIMIT}. */
  readonly clearance: number;
}

export interface TowerMark {
  readonly state: TowerMarkState;
  readonly group: THREE.Group;
  /** Advances the animation; `time` is the world clock in seconds. */
  update(time: number): void;
  /** Frees what the mark built; the cached models it was given are left to their cache. */
  dispose(): void;
}

const clamp01 = (x: number): number => Math.min(1, Math.max(0, x));
const easeOutCubic = (x: number): number => 1 - Math.pow(1 - x, 3);
const easeInOut = (x: number): number => (x < 0.5 ? 2 * x * x : 1 - Math.pow(-2 * x + 2, 2) / 2);

function easeOutBounce(input: number): number {
  const n = 7.5625;
  const d = 2.75;
  let x = input;
  if (x < 1 / d) return n * x * x;
  if (x < 2 / d) return n * (x -= 1.5 / d) * x + 0.75;
  if (x < 2.5 / d) return n * (x -= 2.25 / d) * x + 0.9375;
  return n * (x -= 2.625 / d) * x + 0.984375;
}

/** Wraps a model so it sits on y = 0, centered on x/z and fitted to a height and/or width. */
export function fitProp(model: THREE.Object3D, fit: { h?: number; w?: number }): THREE.Group {
  model.updateMatrixWorld(true);
  const box = new THREE.Box3().setFromObject(model);
  const size = box.getSize(new THREE.Vector3());
  const center = box.getCenter(new THREE.Vector3());
  const byHeight = fit.h ? fit.h / (size.y || 1) : Infinity;
  const byWidth = fit.w ? fit.w / (Math.max(size.x, size.z) || 1) : Infinity;
  const scale = Math.min(byHeight, byWidth);
  model.position.set(-center.x, -box.min.y, -center.z);
  const scaled = new THREE.Group();
  scaled.add(model);
  scaled.scale.setScalar(Number.isFinite(scale) ? scale : 1);
  const pivot = new THREE.Group();
  pivot.add(scaled);
  model.traverse(node => {
    const mesh = node as THREE.Mesh;
    if (mesh.isMesh) {
      mesh.castShadow = true;
      mesh.receiveShadow = true;
    }
  });
  return pivot;
}

/**
 * Size of the cross over a failed node (mark units): as tall as the check (1.24), so that the
 * three symbols read as the same size now that every node, tower or chest, has marks of the same
 * scale (MARK_UNIT).
 */
export const SIGN_SIZE = 1.2;

/**
 * The hourglass is drawn at this share of the size it is modelled at, so that it is as tall as the
 * check (1.24 once the common scale of the symbols is applied).
 */
const HOURGLASS_SCALE = 0.95;

/** Check mark or cross (two capsules each) or hourglass, solid and matte, no glow. */
function buildSign(state: TowerMarkState, owned: { dispose(): void }[]): THREE.Group {
  const material = new THREE.MeshStandardMaterial({
    color: TOWER_MARK_COLORS[state],
    roughness: 0.4,
    metalness: 0.15,
    side: THREE.DoubleSide,
  });
  owned.push(material);
  const sign = new THREE.Group();
  const add = (geometry: THREE.BufferGeometry): THREE.Mesh => {
    owned.push(geometry);
    const mesh = new THREE.Mesh(geometry, material);
    mesh.castShadow = true;
    sign.add(mesh);
    return mesh;
  };
  const capsule = (from: [number, number], to: [number, number], radius: number): void => {
    const dx = to[0] - from[0];
    const dy = to[1] - from[1];
    const mesh = add(new THREE.CapsuleGeometry(radius, Math.hypot(dx, dy), 8, 16));
    mesh.position.set((from[0] + to[0]) / 2, (from[1] + to[1]) / 2, 0);
    mesh.rotation.z = Math.atan2(dy, dx) - Math.PI / 2;
  };
  if (state === 'passed') {
    capsule([-0.55, -0.02], [-0.2, -0.4], 0.14);
    capsule([-0.2, -0.4], [0.62, 0.5], 0.14);
  } else if (state === 'pending') {
    // hourglass: two cones tip to tip between two plates
    const top = add(new THREE.ConeGeometry(0.4, 0.5, 20));
    top.position.y = 0.27;
    top.rotation.x = Math.PI;
    const bottom = add(new THREE.ConeGeometry(0.4, 0.5, 20));
    bottom.position.y = -0.27;
    for (const y of [0.57, -0.57]) {
      const plate = add(new THREE.CylinderGeometry(0.46, 0.46, 0.1, 20));
      plate.position.y = y;
    }
  } else {
    // a cross of two bars, as big as the one of the kit: used only if that one did not load
    capsule([-0.46, -0.46], [0.46, 0.46], 0.14);
    capsule([-0.46, 0.46], [0.46, -0.46], 0.14);
  }
  sign.scale.multiplyScalar(state === 'pending' ? HOURGLASS_SCALE * 1.05 : 1.05);
  return sign;
}

/**
 * The red cross of the kit as the symbol of a failed node: standing, as wide as the check and
 * floating over the node like it. The model lies flat on the ground and is drawn on one face only,
 * so it stands up and its materials are copied with both faces: it turns with the symbol and has to
 * be visible from behind too.
 */
function buildCrossSign(model: THREE.Object3D, owned: { dispose(): void }[]): THREE.Group {
  const cross = fitProp(model, { w: SIGN_SIZE });
  cross.rotation.x = Math.PI / 2;
  cross.traverse(node => {
    const mesh = node as THREE.Mesh;
    if (!mesh.isMesh) return;
    const copies = (Array.isArray(mesh.material) ? mesh.material : [mesh.material]).map(source => {
      const copy = source.clone();
      copy.side = THREE.DoubleSide;
      owned.push(copy);
      return copy;
    });
    mesh.material = Array.isArray(mesh.material) ? copies : copies[0];
  });
  const sign = new THREE.Group();
  sign.add(cross);
  return sign;
}

interface PropRuntime {
  readonly spec: PropSpec;
  readonly object: THREE.Group;
  landed: boolean;
}

interface Puff {
  readonly mesh: THREE.Mesh;
  readonly start: number;
}

export function createTowerMark(
  state: TowerMarkState,
  models: TowerMarkModels,
  options: TowerMarkOptions,
): TowerMark {
  const owned: { dispose(): void }[] = [];
  const group = new THREE.Group();
  group.name = `tower-mark:${state}`;
  group.scale.setScalar(options.unit);
  const animate = options.animate && !options.reducedMotion;
  const color = TOWER_MARK_COLORS[state];

  // Halo on the ground that hugs the base of the node
  let halo: THREE.Group | null = null;
  if (options.halo && options.halo.points.length >= 3) {
    halo = buildHalo(options.halo, color, owned);
    group.add(halo);
  }

  // Props from the kit
  const props: PropRuntime[] = [];
  for (const spec of TOWER_MARK_PROPS[state]) {
    const model = models[spec.model];
    if (!model) continue;
    const object = fitProp(model, spec.fit);
    object.position.set(spec.x, 0, spec.z);
    pushOut(object, options.clearance);
    object.rotation.y = spec.rotY ?? 0;
    group.add(object);
    if (spec.kind !== 'topple' && options.clearance === 0) keepInsideRing(object);
    if (spec.kind === 'topple') object.rotation.z = -FALLEN_ANGLE;
    props.push({ spec, object, landed: !animate });
  }

  const crossModel = state === 'failed' ? models.cross : undefined;
  const sign = crossModel ? buildCrossSign(crossModel, owned) : buildSign(state, owned);
  group.add(sign);
  const puffs: Puff[] = [];
  let start: number | null = null;

  const puff = (x: number, z: number, time: number): void => {
    const geometry = new THREE.RingGeometry(0.15, 0.4, 28);
    const material = new THREE.MeshBasicMaterial({
      color: 0xf5efe2,
      transparent: true,
      opacity: 0.7,
      depthWrite: false,
      side: THREE.DoubleSide,
    });
    const mesh = new THREE.Mesh(geometry, material);
    mesh.rotation.x = -Math.PI / 2;
    mesh.position.set(x, 0.08, z);
    group.add(mesh);
    puffs.push({ mesh, start: time });
  };

  const placeStatic = (): void => {
    halo?.scale.setScalar(1);
    for (const prop of props) {
      prop.object.visible = true;
      prop.object.position.y = 0;
      prop.object.scale.setScalar(1);
      if (prop.spec.kind === 'topple') prop.object.rotation.z = -FALLEN_ANGLE;
    }
    sign.visible = true;
  };
  if (animate) {
    halo?.scale.setScalar(0.2);
    for (const prop of props) {
      if (prop.spec.kind === 'topple') prop.object.rotation.z = 0;
      if (prop.spec.kind === 'flat') prop.object.scale.setScalar(0.0001);
    }
  } else {
    placeStatic();
  }
  sign.position.y = options.signHeight;

  const update = (time: number): void => {
    start ??= time;
    const t = time - start;
    const entering = animate && t < ENTRANCE_SECONDS;

    if (entering) {
      halo?.scale.setScalar(0.2 + 0.8 * easeOutCubic(clamp01(t / 0.55)));
      for (const prop of props) {
        const { spec, object } = prop;
        const local = t - (spec.delay ?? 0);
        if (spec.kind === 'drop') {
          const k = clamp01(local / 0.9);
          object.visible = local >= 0;
          object.position.y = (1 - easeOutBounce(k)) * 7;
          if (k >= 1 && !prop.landed) {
            prop.landed = true;
            puff(object.position.x, object.position.z, time);
          }
        } else if (spec.kind === 'topple') {
          const k = easeInOut(clamp01((t - 0.5) / 0.6));
          object.rotation.z = -FALLEN_ANGLE * k;
          if (t > 1.1 && !prop.landed) {
            prop.landed = true;
            puff(object.position.x + 0.4, object.position.z, time);
          }
        } else {
          const k = easeOutCubic(clamp01(local / 0.4));
          object.scale.setScalar(Math.max(k, 0.0001));
        }
      }
    } else if (animate && t >= ENTRANCE_SECONDS) {
      placeStatic();
    }

    // Symbol: drops in after the props, then floats and turns slowly
    const signDelay = 0.2;
    const k = animate ? clamp01((t - signDelay) / 0.7) : 1;
    sign.visible = !animate || t >= signDelay;
    const bob = options.reducedMotion ? 0 : Math.sin(time * 2) * 0.12;
    sign.position.y = options.signHeight + (1 - easeOutBounce(k)) * 4 + bob;
    if (!options.reducedMotion) sign.rotation.y = time * 1.1;

    for (let i = puffs.length - 1; i >= 0; i--) {
      const p = puffs[i];
      const e = (time - p.start) / 0.7;
      const material = p.mesh.material as THREE.MeshBasicMaterial;
      if (e >= 1) {
        group.remove(p.mesh);
        p.mesh.geometry.dispose();
        material.dispose();
        puffs.splice(i, 1);
      } else {
        p.mesh.scale.setScalar(1 + e * 3.2);
        material.opacity = 0.7 * (1 - e);
      }
    }
  };

  const dispose = (): void => {
    group.removeFromParent();
    for (const p of puffs) {
      p.mesh.geometry.dispose();
      (p.mesh.material as THREE.Material).dispose();
    }
    puffs.length = 0;
    for (const item of owned) item.dispose();
    owned.length = 0;
  };

  return { state, group, update, dispose };
}

/** Smallest convex polygon around the points (counter-clockwise in x/z). */
function convexHull(points: MarkPoint[]): MarkPoint[] {
  const sorted = [...points].sort((a, b) => a.x - b.x || a.z - b.z);
  if (sorted.length < 3) return sorted;
  const cross = (o: MarkPoint, a: MarkPoint, b: MarkPoint): number =>
    (a.x - o.x) * (b.z - o.z) - (a.z - o.z) * (b.x - o.x);
  const chain = (list: MarkPoint[]): MarkPoint[] => {
    const out: MarkPoint[] = [];
    for (const p of list) {
      while (out.length >= 2 && cross(out[out.length - 2], out[out.length - 1], p) <= 0) out.pop();
      out.push(p);
    }
    out.pop();
    return out;
  };
  return [...chain(sorted), ...chain([...sorted].reverse())];
}

/** The polygon pushed outward by `margin`, with round corners. */
function roundedOffset(hull: MarkPoint[], margin: number): MarkPoint[] {
  const count = hull.length;
  const normals = hull.map((p, i) => {
    const next = hull[(i + 1) % count];
    return Math.atan2(-(next.x - p.x), next.z - p.z); // right-hand normal of the edge
  });
  const loop: MarkPoint[] = [];
  for (let i = 0; i < count; i++) {
    const from = normals[(i + count - 1) % count];
    const turn = (((normals[i] - from) % (Math.PI * 2)) + Math.PI * 2) % (Math.PI * 2);
    for (let s = 0; s <= OUTLINE_CORNER_STEPS; s++) {
      const angle = from + (turn * s) / OUTLINE_CORNER_STEPS;
      loop.push({
        x: hull[i].x + Math.cos(angle) * margin,
        z: hull[i].z + Math.sin(angle) * margin,
      });
    }
  }
  return loop.filter((p, i) => {
    const prev = loop[(i + loop.length - 1) % loop.length];
    return Math.hypot(p.x - prev.x, p.z - prev.z) > 1e-4;
  });
}

/**
 * Loop that follows the silhouette of a node seen from above, so the halo of a round tower is round
 * and the one of a wide chest is wide: the convex hull of the lower part of the model, pushed
 * outward by `margin`. It is never shrunk: it always stays outside of the base.
 * @param model placed model of the node (its world matrix must be up to date)
 * @param origin world x/z of the mark, and `rotY` its rotation, so the loop is in the mark's frame
 * @param unit world size of one mark unit
 * @param margin distance kept from the silhouette, in mark units
 * @param heightShare share of the model's height whose vertices count: 1 follows the roof
 *   overhangs too, a lower value only the base
 * @returns the loop, or `null` when the model has no geometry to measure
 */
export function footprintOutline(
  model: THREE.Object3D,
  origin: MarkPoint,
  rotY: number,
  unit: number,
  margin: number,
  heightShare = 0.35,
): FootprintOutline | null {
  model.updateMatrixWorld(true);
  const box = new THREE.Box3().setFromObject(model);
  if (box.isEmpty()) return null;
  const ceiling = box.min.y + (box.max.y - box.min.y) * heightShare;
  const cos = Math.cos(rotY);
  const sin = Math.sin(rotY);
  const seen = new Set<string>();
  const points: MarkPoint[] = [];
  const vertex = new THREE.Vector3();
  model.traverse(node => {
    const mesh = node as THREE.Mesh;
    const position = mesh.isMesh ? mesh.geometry.getAttribute('position') : undefined;
    if (!position) return;
    const step = Math.max(1, Math.floor(position.count / 3000));
    for (let i = 0; i < position.count; i += step) {
      vertex.fromBufferAttribute(position, i).applyMatrix4(mesh.matrixWorld);
      if (vertex.y > ceiling) continue;
      const wx = vertex.x - origin.x;
      const wz = vertex.z - origin.z;
      const x = (wx * cos - wz * sin) / unit;
      const z = (wx * sin + wz * cos) / unit;
      const key = `${Math.round(x * 20)}:${Math.round(z * 20)}`;
      if (seen.has(key)) continue;
      seen.add(key);
      points.push({ x, z });
    }
  });
  const hull = convexHull(points);
  if (hull.length < 3) return null;
  const loop = roundedOffset(hull, margin);
  return { points: loop, radius: Math.max(...loop.map(p => Math.hypot(p.x, p.z))) };
}

interface LoopPath {
  readonly cumulative: number[];
  readonly total: number;
}

function pathOf(loop: readonly MarkPoint[]): LoopPath {
  const cumulative = [0];
  for (let i = 0; i < loop.length; i++) {
    const from = loop[i];
    const to = loop[(i + 1) % loop.length];
    cumulative.push(cumulative[i] + Math.hypot(to.x - from.x, to.z - from.z));
  }
  return { cumulative, total: cumulative[loop.length] };
}

/** Point at `distance` along the loop, with the outward normal (the loop is counter-clockwise). */
function pointOn(
  loop: readonly MarkPoint[],
  path: LoopPath,
  distance: number,
): { x: number; z: number; nx: number; nz: number } {
  const d = ((distance % path.total) + path.total) % path.total;
  let i = 1;
  while (i < path.cumulative.length - 1 && path.cumulative[i] < d) i++;
  const from = loop[i - 1];
  const to = loop[i % loop.length];
  const length = path.cumulative[i] - path.cumulative[i - 1] || 1;
  const t = (d - path.cumulative[i - 1]) / length;
  return {
    x: from.x + (to.x - from.x) * t,
    z: from.z + (to.z - from.z) * t,
    nx: (to.z - from.z) / length,
    nz: -(to.x - from.x) / length,
  };
}

/**
 * Dashed line along the loop, flat on the ground. The gaps tell it apart from the continuous
 * sky-blue ring that marks the selected node.
 */
function buildHalo(spec: HaloSpec, color: number, owned: { dispose(): void }[]): THREE.Group {
  const loop = spec.points;
  const path = pathOf(loop);
  const count = Math.max(4, Math.round(path.total / (spec.dash + spec.gap)));
  const pitch = path.total / count;
  const length = (pitch * spec.dash) / (spec.dash + spec.gap);
  const steps = Math.max(2, Math.ceil(length / DASH_STEP));
  const half = spec.width / 2;
  const positions: number[] = [];
  const indices: number[] = [];
  for (let dash = 0; dash < count; dash++) {
    const first = positions.length / 3;
    for (let s = 0; s <= steps; s++) {
      const p = pointOn(loop, path, dash * pitch + (length * s) / steps);
      positions.push(p.x + p.nx * half, DASH_LIFT, p.z + p.nz * half);
      positions.push(p.x - p.nx * half, DASH_LIFT, p.z - p.nz * half);
      if (s < steps) {
        const a = first + s * 2;
        indices.push(a, a + 1, a + 2, a + 1, a + 3, a + 2);
      }
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  const material = new THREE.MeshStandardMaterial({
    color,
    roughness: 0.7,
    side: THREE.DoubleSide,
    // drawn over the ground and its small bumps, never swallowed by them
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2,
  });
  const mesh = new THREE.Mesh(geometry, material);
  mesh.receiveShadow = true;
  const halo = new THREE.Group();
  halo.add(mesh);
  owned.push(geometry, material);
  return halo;
}

/** Moves a prop away from the center until it is at least `clearance` from it. */
function pushOut(object: THREE.Object3D, clearance: number): void {
  const length = Math.hypot(object.position.x, object.position.z);
  if (clearance <= 0 || length >= clearance) return;
  const scale = length === 0 ? 0 : clearance / length;
  if (scale === 0) object.position.x = clearance;
  else {
    object.position.x *= scale;
    object.position.z *= scale;
  }
}

/** Pulls a prop toward the center until its box is within {@link PROP_LIMIT}. */
function keepInsideRing(object: THREE.Object3D): void {
  object.updateMatrixWorld(true);
  const box = new THREE.Box3().setFromObject(object);
  // Local frame of the mark: the group above has not been placed yet, so the box is already local
  let farthest = 0;
  for (const x of [box.min.x, box.max.x]) {
    for (const z of [box.min.z, box.max.z]) farthest = Math.max(farthest, Math.hypot(x, z));
  }
  if (farthest <= PROP_LIMIT) return;
  const length = Math.hypot(object.position.x, object.position.z) || 1;
  const next = Math.max(0, length - (farthest - PROP_LIMIT));
  object.position.x *= next / length;
  object.position.z *= next / length;
}

/**
 * Darkens (or restores) a tower model for a failed attempt. Cached models share their materials
 * between every tower of the same kind, so the tower gets its own copies the first time.
 */
export function tintTower(root: THREE.Object3D, failed: boolean): void {
  const grey = new THREE.Color(NEUTRAL_GREY);
  root.traverse(node => {
    const mesh = node as THREE.Mesh;
    if (!mesh.isMesh) return;
    const list = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    const next = list.map(original => {
      const base = original.userData['towerTintBase'] as THREE.Color | undefined;
      const material = base ? original : original.clone();
      if (!base) {
        const standard = material as THREE.MeshStandardMaterial;
        if (!standard.color) return original;
        material.userData['ownedByWorld'] = true;
        material.userData['towerTintBase'] = standard.color.clone();
      }
      const standard = material as THREE.MeshStandardMaterial;
      const source = material.userData['towerTintBase'] as THREE.Color;
      standard.color.copy(source);
      if (failed) standard.color.lerp(grey, 0.5).multiply(new THREE.Color(0.8, 0.7, 0.7));
      return material;
    });
    mesh.material = Array.isArray(mesh.material) ? next : next[0];
  });
}
