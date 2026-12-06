import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { ConvexGeometry } from 'three/examples/jsm/geometries/ConvexGeometry.js';
import type { Biome } from '../domain/world-gen/world-types';

/** Only node architecture and its indicators; roads, scenery and shared GLB resources stay intact. */
export interface BarrierTarget {
  readonly id: string;
  readonly nodeId: string;
  readonly model: THREE.Object3D;
  readonly adornments?: readonly THREE.Object3D[];
}

interface Cover {
  readonly root: THREE.Group;
  readonly badge: THREE.Group;
  readonly target: BarrierTarget;
  readonly hidden: Map<THREE.Object3D, boolean>;
  readonly size: THREE.Vector3;
  readonly materials: Set<THREE.Material>;
  release: number | null;
}

/** Builds in normalized local units, merging decorative pieces by material to bound draw calls. */
class BarrierArt {
  private readonly parts = new Map<THREE.Material, THREE.BufferGeometry[]>();

  surface(color: number, glow = false): THREE.MeshStandardMaterial {
    return new THREE.MeshStandardMaterial({
      color,
      roughness: 0.86,
      metalness: 0.05,
      flatShading: true,
      ...(glow ? { emissive: color, emissiveIntensity: 0.45 } : {}),
    });
  }

  part(
    geometry: THREE.BufferGeometry,
    material: THREE.Material,
    position: readonly number[] = [0, 0, 0],
    scale: readonly number[] = [1, 1, 1],
    rotation: readonly number[] = [0, 0, 0],
  ): void {
    const matrix = new THREE.Matrix4().compose(
      new THREE.Vector3(...position),
      new THREE.Quaternion().setFromEuler(new THREE.Euler(...rotation)),
      new THREE.Vector3(...scale),
    );
    const flat = geometry.index ? geometry.toNonIndexed() : geometry;
    if (flat !== geometry) geometry.dispose();
    flat.applyMatrix4(matrix);
    const parts = this.parts.get(material) ?? [];
    parts.push(flat);
    this.parts.set(material, parts);
  }

  box(
    material: THREE.Material,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d: number,
    roll = 0,
  ): void {
    this.part(new THREE.BoxGeometry(w, h, d), material, [x, y, z], [1, 1, 1], [0, 0, roll]);
  }

  rope(points: THREE.Vector3[], material: THREE.Material, radius = 0.025): void {
    this.part(
      new THREE.TubeGeometry(new THREE.CatmullRomCurve3(points), 24, radius, 5, false),
      material,
    );
  }

  ring(material: THREE.Material, y: number, radius: number, tube: number): void {
    this.part(
      new THREE.TorusGeometry(radius, tube, 5, 24),
      material,
      [0, y, 0],
      [1, 1, 1],
      [Math.PI / 2, 0, 0],
    );
  }

  crystal(material: THREE.Material): void {
    const points = [
      new THREE.Vector2(0, -0.025),
      new THREE.Vector2(0.44, -0.025),
      new THREE.Vector2(0.57, 0.18),
      new THREE.Vector2(0.48, 0.7),
      new THREE.Vector2(0.24, 0.94),
      new THREE.Vector2(0, 1.1),
    ];
    this.part(new THREE.LatheGeometry(points, 7), material);
  }

  finish(root: THREE.Group): void {
    for (const [material, parts] of this.parts) {
      const merged = mergeGeometries(parts);
      parts.forEach(part => part.dispose());
      if (!merged) {
        material.dispose();
        continue;
      }
      const mesh = new THREE.Mesh(merged, material);
      mesh.name = material.name;
      mesh.castShadow = false;
      mesh.receiveShadow = true;
      // Decorative covers never intercept map picking or add navigation obstacles.
      mesh.raycast = (): void => undefined;
      root.add(mesh);
    }
    this.parts.clear();
  }
}

function iceCrystalGeometry(): THREE.BufferGeometry {
  const points: THREE.Vector3[] = [];
  for (let ring = 0; ring < 3; ring++) {
    for (let i = 0; i < 9; i++) {
      const angle = (i * Math.PI * 2) / 9 + ring * 0.075;
      const radius =
        (ring === 0 ? 0.53 : ring === 1 ? 0.6 : 0.44) * (1 + Math.sin(i * 7.31 + ring * 3) * 0.11);
      const y =
        ring === 0
          ? -0.025
          : ring === 1
            ? 0.23 + Math.sin(i * 4.1) * 0.08
            : 0.72 + Math.sin(i * 2.3) * 0.1;
      points.push(new THREE.Vector3(Math.cos(angle) * radius, y, Math.sin(angle) * radius));
    }
  }
  points.push(new THREE.Vector3(-0.11, 1.13, 0.02), new THREE.Vector3(0.25, 0.97, -0.16));
  return new ConvexGeometry(points);
}

/** A lit, frosted crystal surface, with clear centres and bright edges even in the night biome. */
function iceSurface(): THREE.ShaderMaterial {
  const material = new THREE.ShaderMaterial({
    uniforms: { uTime: { value: 0 } },
    transparent: true,
    opacity: 0.32,
    depthWrite: false,
    vertexShader: `
      varying vec3 vNormal;
      varying vec3 vView;
      varying vec3 vPoint;
      void main() {
        vec4 view = modelViewMatrix * vec4(position, 1.0);
        vNormal = normalize(normalMatrix * normal);
        vView = -view.xyz;
        vPoint = position;
        gl_Position = projectionMatrix * view;
      }
    `,
    fragmentShader: `
      varying vec3 vNormal;
      varying vec3 vView;
      varying vec3 vPoint;
      void main() {
        vec3 normal = normalize(vNormal);
        float rim = pow(1.0 - abs(dot(normal, normalize(vView))), 2.5);
        float face = max(0.0, dot(normal, normalize(vec3(-0.5, 0.8, 0.6))));
        float frost = (1.0 - smoothstep(-0.03, 0.24, vPoint.y)) * 0.12;
        vec3 color = mix(vec3(0.32, 0.64, 0.85), vec3(0.83, 0.95, 1.0), face * 0.5 + rim * 0.5);
        gl_FragColor = vec4(color, 0.18 + face * 0.1 + rim * 0.36 + frost);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });
  material.name = 'barrier-ice';
  return material;
}

/** One batched, muted silhouette: no textures, vertex colours, windows or emissive glow. */
function buildingSilhouette(
  model: THREE.Object3D,
  origin: THREE.Vector3,
  biome: Biome,
): THREE.Mesh | null {
  const pieces: THREE.BufferGeometry[] = [];
  const inverseOrigin = new THREE.Matrix4().makeTranslation(-origin.x, -origin.y, -origin.z);
  model.updateWorldMatrix(true, true);
  model.traverse(object => {
    const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
    // Animated keepers keep their own skeleton lifecycle. Do not freeze their bind pose into stone.
    if (!mesh.isMesh || (mesh as THREE.SkinnedMesh).isSkinnedMesh) return;
    // The source asset remains shared and immutable. Only the lightweight position snapshot is owned here.
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', mesh.geometry.getAttribute('position').clone());
    if (mesh.geometry.index) geometry.setIndex(mesh.geometry.index.clone());
    const flat = geometry.index ? geometry.toNonIndexed() : geometry;
    if (flat !== geometry) geometry.dispose();
    flat.applyMatrix4(new THREE.Matrix4().multiplyMatrices(inverseOrigin, mesh.matrixWorld));
    pieces.push(flat);
  });
  if (!pieces.length) return null;
  const geometry = mergeGeometries(pieces);
  pieces.forEach(piece => piece.dispose());
  if (!geometry) return null;
  const solid = ['desert', 'meadow', 'zombie'].includes(biome);
  const color =
    biome === 'desert'
      ? 0x73553d
      : biome === 'meadow'
        ? 0x56614b
        : biome === 'zombie'
          ? 0x555b48
          : biome === 'japan'
            ? 0x747467
            : biome === 'cemetery'
              ? 0x555069
              : 0x48728b;
  if (solid) geometry.computeVertexNormals();
  const material = solid
    ? new THREE.MeshLambertMaterial({ color, flatShading: true })
    : new THREE.MeshBasicMaterial({
        color,
        transparent: true,
        opacity: biome === 'snow' ? 0.32 : 0.45,
        depthWrite: false,
      });
  const silhouette = new THREE.Mesh(geometry, material);
  silhouette.name = 'barrier-silhouette';
  silhouette.renderOrder = 1;
  silhouette.raycast = (): void => undefined;
  return silhouette;
}

function loopPoints(y: number, radius: number, phase = 0): THREE.Vector3[] {
  return Array.from({ length: 33 }, (_, i) => {
    const angle = (i / 32) * Math.PI * 2 + phase;
    return new THREE.Vector3(
      Math.cos(angle) * radius,
      y + Math.sin(angle * 2) * 0.035,
      Math.sin(angle) * radius,
    );
  });
}

function chain(art: BarrierArt, material: THREE.Material, y: number): void {
  for (let i = 0; i < 44; i++) {
    const angle = (i / 44) * Math.PI * 2;
    art.part(
      new THREE.TorusGeometry(0.044, 0.012, 4, 8),
      material,
      [Math.cos(angle) * 0.58, y + Math.sin(angle * 2) * 0.07, Math.sin(angle) * 0.58],
      [1, 0.65, 1],
      [i % 2 ? Math.PI / 2 : 0, i % 2 ? 0 : Math.PI / 2 - angle, 0],
    );
  }
}

/** Soft edges and slowly varying density, without textures, particles or a second render pass. */
function spectralMist(color: number): THREE.ShaderMaterial {
  return new THREE.ShaderMaterial({
    uniforms: { uColor: { value: new THREE.Color(color) }, uTime: { value: 0 } },
    transparent: true,
    depthWrite: false,
    vertexShader: `
      varying vec3 vNormal;
      varying vec3 vView;
      varying vec3 vPoint;
      void main() {
        vec4 view = modelViewMatrix * vec4(position, 1.0);
        vNormal = normalize(normalMatrix * normal);
        vView = -view.xyz;
        vPoint = position;
        gl_Position = projectionMatrix * view;
      }
    `,
    fragmentShader: `
      uniform vec3 uColor;
      uniform float uTime;
      varying vec3 vNormal;
      varying vec3 vView;
      varying vec3 vPoint;
      void main() {
        float facing = max(0.0, dot(normalize(vNormal), normalize(vView)));
        float drift = sin(vPoint.y * 15.0 + vPoint.x * 9.0 + uTime * 0.35)
          * sin(vPoint.z * 13.0 - vPoint.y * 8.0 - uTime * 0.23);
        float density = smoothstep(0.0, 0.72, facing) * (0.62 + drift * 0.16);
        gl_FragColor = vec4(uColor + drift * 0.045, density);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }
    `,
  });
}

function buildArt(biome: Biome): THREE.Group {
  const root = new THREE.Group();
  const art = new BarrierArt();
  const metal = art.surface(0x52606b);
  if (biome === 'desert' || biome === 'zombie') {
    const wood = art.surface(biome === 'desert' ? 0x93613b : 0x62654c);
    const alternate = art.surface(biome === 'desert' ? 0xb98450 : 0x7b8062);
    const backing = art.surface(biome === 'desert' ? 0x503b2c : 0x464b3b);
    if (biome === 'zombie') art.box(backing, 0, 0.47, 0, 1, 0.95, 1);
    else backing.dispose();
    for (let side = 0; side < 4; side++) {
      for (let row = 0; row < (biome === 'desert' ? 3 : 6); row++) {
        const yaw = (side * Math.PI) / 2;
        art.part(
          new THREE.BoxGeometry(1.08, 0.13, 0.065),
          row % 2 ? wood : alternate,
          [
            Math.sin(yaw) * 0.525,
            0.12 + row * (biome === 'desert' ? 0.3 : 0.15),
            Math.cos(yaw) * 0.525,
          ],
          [1, 1, 1],
          [0, yaw, (row % 2 ? 1 : -1) * 0.035],
        );
      }
      const yaw = (side * Math.PI) / 2;
      for (const roll of [-0.65, 0.65]) {
        art.part(
          new THREE.BoxGeometry(1.25, 0.11, 0.08),
          alternate,
          [Math.sin(yaw) * 0.58, 0.48, Math.cos(yaw) * 0.58],
          [1, 1, 1],
          [0, yaw, roll],
        );
      }
    }
    if (biome === 'zombie')
      art.part(
        new THREE.ConeGeometry(0.75, 0.3, 4),
        wood,
        [0, 1.05, 0],
        [1, 1, 1],
        [0, Math.PI / 4, 0],
      );
    chain(art, metal, 0.44);
    if (biome === 'zombie') {
      const yellow = art.surface(0xb9a449);
      const dark = art.surface(0x303737);
      for (let i = 0; i < 10; i++) {
        art.box(i % 2 ? yellow : dark, -0.49 + i * 0.11, 0.68, 0.59, 0.12, 0.105, 0.025, -0.2);
      }
      art.part(new THREE.IcosahedronGeometry(0.64, 0), backing, [0, 0.72, 0], [0.95, 0.6, 0.95]);
    }
  } else if (biome === 'meadow') {
    const foliage = art.surface(0x436943);
    const leaves = art.surface(0x7c9b4e);
    const bark = art.surface(0x70543c);
    art.part(new THREE.IcosahedronGeometry(0.4, 1), foliage, [0, 0.24, 0], [1.3, 0.62, 1.3]);
    for (let vine = 0; vine < 8; vine++) {
      const phase = (vine * Math.PI) / 4;
      const points = Array.from({ length: 10 }, (_, i) => {
        const t = i / 9;
        const a = phase + t * 2.3;
        const r = 0.57 * (1 - 0.65 * Math.pow(t, 4));
        return new THREE.Vector3(Math.cos(a) * r, t * 1.08, Math.sin(a) * r);
      });
      art.rope(points, bark, 0.043);
      for (let leaf = 1; leaf < 5; leaf++) {
        const p = points[leaf * 2];
        art.part(
          new THREE.IcosahedronGeometry(0.17, 0),
          leaves,
          p.toArray(),
          [1, 0.38, 0.7],
          [0.4, phase, 0.5],
        );
      }
    }
  } else if (biome === 'pirate') {
    const canvas = art.surface(0xbca37a);
    const rope = art.surface(0x776044);
    const wood = art.surface(0x6c4a33);
    art.part(new THREE.CylinderGeometry(0.1, 0.69, 1.1, 5), canvas, [0, 0.53, 0]);
    for (let net = 0; net < 12; net++) {
      const a = (net * Math.PI) / 6;
      art.rope(
        Array.from({ length: 6 }, (_, i) => {
          const t = i / 5;
          const r = 0.66 - t * 0.54;
          return new THREE.Vector3(Math.cos(a) * r, t * 1.08, Math.sin(a) * r);
        }),
        rope,
        0.017,
      );
    }
    for (let row = 0; row < 5; row++)
      art.rope(loopPoints(0.1 + row * 0.19, 0.65 - row * 0.095), rope, 0.018);
    for (const roll of [-0.58, 0.58]) art.box(wood, 0, 0.35, 0.55, 1.2, 0.11, 0.07, roll);
  } else if (biome === 'snow') {
    const ice = iceSurface();
    const crystal = iceCrystalGeometry();
    const ridges = new THREE.EdgesGeometry(crystal, 22);
    art.part(crystal, ice);
    art.part(iceCrystalGeometry(), ice, [-0.4, 0, 0.22], [0.28, 0.4, 0.3], [0, 0.5, -0.15]);
    art.part(iceCrystalGeometry(), ice, [0.38, 0, -0.15], [0.24, 0.32, 0.27], [0, -0.4, 0.2]);
    const frost = art.surface(0xd8edf2, true);
    frost.transparent = true;
    frost.opacity = 0.55;
    frost.depthWrite = false;
    const ridgePositions = ridges.getAttribute('position');
    for (let i = 0; i < ridgePositions.count; i += 2) {
      const from = new THREE.Vector3().fromBufferAttribute(ridgePositions, i);
      const to = new THREE.Vector3().fromBufferAttribute(ridgePositions, i + 1);
      art.part(new THREE.TubeGeometry(new THREE.LineCurve3(from, to), 1, 0.0025, 3, false), frost);
    }
    ridges.dispose();
    for (let i = 0; i < 7; i++) {
      const a = (i * Math.PI * 2) / 7;
      art.part(new THREE.ConeGeometry(0.13, 0.33, 4), frost, [
        Math.cos(a) * 0.49,
        0.1,
        Math.sin(a) * 0.49,
      ]);
    }
  } else if (biome === 'lava') {
    const basalt = art.surface(0x37353b);
    const ash = art.surface(0x4b4546);
    const ember = art.surface(0xb85b2d, true);
    art.crystal(basalt);
    for (let i = 0; i < 9; i++) {
      const a = (i * Math.PI * 2) / 9;
      art.part(
        new THREE.IcosahedronGeometry(0.27, 0),
        i % 2 ? ash : basalt,
        [Math.cos(a) * 0.39, 0.2 + (i % 3) * 0.18, Math.sin(a) * 0.39],
        [1, 1.45, 1],
      );
      art.rope(
        [
          new THREE.Vector3(Math.cos(a) * 0.52, 0.05, Math.sin(a) * 0.52),
          new THREE.Vector3(Math.cos(a + 0.1) * 0.53, 0.34, Math.sin(a + 0.1) * 0.53),
        ],
        ember,
        0.009,
      );
    }
    art.ring(metal, 0.38, 0.58, 0.035);
    chain(art, metal, 0.66);
  } else if (biome === 'space') {
    const shield = art.surface(0x537f9b);
    shield.transparent = true;
    shield.opacity = 0.2;
    shield.depthWrite = false;
    const light = art.surface(0x9cdae6, true);
    art.part(
      new THREE.SphereGeometry(0.68, 12, 8, 0, Math.PI * 2, 0, Math.PI / 2),
      shield,
      [0, 0, 0],
      [1, 1.65, 1],
    );
    for (let i = 0; i < 5; i++)
      art.ring(light, i * 0.2 + 0.04, 0.68 * Math.sqrt(1 - Math.pow(i * 0.18, 2)), 0.008);
    for (let i = 0; i < 8; i++) {
      const a = (i * Math.PI) / 4;
      art.rope(
        Array.from({ length: 9 }, (_, j) => {
          const t = ((j / 8) * Math.PI) / 2;
          return new THREE.Vector3(
            Math.cos(a) * Math.cos(t) * 0.685,
            Math.sin(t) * 1.13,
            Math.sin(a) * Math.cos(t) * 0.685,
          );
        }),
        light,
        0.007,
      );
    }
    art.ring(metal, 0.025, 0.69, 0.035);
  } else if (biome === 'japan') {
    const veil = art.surface(0xd7d0b5);
    veil.transparent = true;
    veil.opacity = 0.24;
    veil.depthWrite = false;
    const rope = art.surface(0xa18a59);
    const paper = art.surface(0xf4eddb);
    art.part(new THREE.SphereGeometry(0.64, 10, 6), veil, [0, 0.51, 0], [1, 0.9, 1]);
    for (const y of [0.3, 0.7]) {
      art.rope(loopPoints(y, 0.62), rope, 0.04);
      for (let i = 0; i < 8; i++) {
        const a = (i * Math.PI) / 4;
        art.part(
          new THREE.BoxGeometry(0.085, 0.19, 0.012),
          paper,
          [Math.cos(a) * 0.65, y - 0.1, Math.sin(a) * 0.65],
          [1, 1, 1],
          [0, -a + Math.PI / 2, 0.2],
        );
      }
    }
  } else if (biome === 'cyberpunk') {
    const field = art.surface(0x293749);
    field.transparent = true;
    field.opacity = 0.28;
    field.depthWrite = false;
    const neon = art.surface(0xb35fbb, true);
    const scan = art.surface(0x488c9b, true);
    art.box(field, 0, 0.53, 0, 1.02, 1.09, 1.02);
    for (const x of [-0.53, 0.53])
      for (const z of [-0.53, 0.53]) art.box(neon, x, 0.54, z, 0.018, 1.12, 0.018);
    for (let row = 0; row < 16; row++) {
      const y = row * 0.065 + 0.03;
      for (const z of [-0.523, 0.523]) art.box(scan, 0, y, z, 1.04, 0.006, 0.008);
      for (const x of [-0.523, 0.523]) art.box(scan, x, y, 0, 0.008, 0.006, 1.04);
    }
    for (const y of [0.015, 1.08]) {
      for (const z of [-0.53, 0.53]) art.box(neon, 0, y, z, 1.08, 0.02, 0.02);
      for (const x of [-0.53, 0.53]) art.box(neon, x, y, 0, 0.02, 0.02, 1.08);
    }
  } else {
    const mist = spectralMist(0x807596);
    art.part(new THREE.SphereGeometry(0.71, 16, 12), mist, [0, 0.51, 0], [0.85, 0.82, 0.85]);
    for (let i = 0; i < 9; i++) {
      const a = (i * Math.PI * 2) / 9;
      art.part(
        new THREE.SphereGeometry(0.23, 12, 8),
        mist,
        [Math.cos(a) * 0.46, 0.18 + (i % 3) * 0.22, Math.sin(a) * 0.46],
        [1, 1.6, 1],
      );
    }
    chain(art, metal, 0.4);
    chain(art, metal, 0.69);
  }
  // Some themes have no metal pieces. Dispose the unused material, never a shared source material.
  if (!['desert', 'zombie', 'lava', 'space', 'cemetery'].includes(biome)) metal.dispose();
  art.finish(root);
  return root;
}

function buildLock(): THREE.Group {
  const root = new THREE.Group();
  root.name = 'barrier-lock';
  const art = new BarrierArt();
  const plaque = art.surface(0x34434d);
  const rim = art.surface(0xc4d2d3);
  const key = art.surface(0x26313b);
  art.part(
    new THREE.CylinderGeometry(0.54, 0.54, 0.09, 6),
    rim,
    [0, 0, 0],
    [1, 1, 1],
    [Math.PI / 2, 0, 0],
  );
  art.part(
    new THREE.CylinderGeometry(0.47, 0.47, 0.1, 6),
    plaque,
    [0, 0, 0.03],
    [1, 1, 1],
    [Math.PI / 2, 0, 0],
  );
  art.part(new THREE.TorusGeometry(0.15, 0.043, 5, 12, Math.PI), rim, [0, 0.13, 0.13]);
  art.box(rim, 0, -0.06, 0.13, 0.38, 0.31, 0.1);
  art.part(new THREE.CircleGeometry(0.045, 8), key, [0, -0.01, 0.19]);
  art.box(key, 0, -0.065, 0.19, 0.037, 0.1, 0.008);
  art.finish(root);
  return root;
}

/** Owns only cosmetic covers. It never changes progress, access, collision or the asset cache. */
export class NodeBarriers {
  private readonly covers = new Map<string, Cover>();
  private biome: Biome | null = null;
  private readonly direction = new THREE.Vector3();

  constructor(private readonly scene: THREE.Scene) {}

  /** Lets a world refresh skip sources we hid, rather than start a second grow animation for them. */
  isConcealed(object: THREE.Object3D): boolean {
    for (const cover of this.covers.values())
      if (cover.release === null && cover.hidden.has(object)) return true;
    return false;
  }

  /**
   * Reconciles a complete snapshot after architecture has been fitted in world space.
   * Placement ids distinguish a tower from an annex; node ids belong to the existing access graph.
   * Reusing a placement id with a new model releases the old cover before measuring its replacement.
   */
  sync(
    biome: Biome,
    targets: readonly BarrierTarget[],
    isOpen: (id: string) => boolean,
    animate: boolean,
  ): void {
    if (this.biome !== biome) this.dispose();
    this.biome = biome;
    const present = new Set(targets.map(target => target.id));
    for (const [id, cover] of this.covers) if (!present.has(id)) this.remove(id, cover);
    for (const target of targets) {
      let cover = this.covers.get(target.id);
      if (cover && cover.target.model !== target.model) {
        this.remove(target.id, cover);
        cover = undefined;
      }
      if (isOpen(target.nodeId)) {
        if (!cover) continue;
        this.restore(cover);
        // Progress can refresh every frame: preserve the first release time instead of restarting it.
        if (animate) cover.release ??= 0;
        else this.remove(target.id, cover);
        continue;
      }
      if (!cover) {
        cover = this.create(biome, target);
        this.covers.set(target.id, cover);
      }
      cover.release = null;
      cover.root.scale.setScalar(1);
      for (const object of [target.model, ...(target.adornments ?? [])]) {
        // Remember the original value once. Hidden indicators must remain hidden after unlocking.
        if (!cover.hidden.has(object)) cover.hidden.set(object, object.visible);
        object.visible = false;
      }
    }
  }

  /** Billboarding remains readable with FX off; only decorative drift and release motion stop. */
  update(dt: number, camera: THREE.Camera, animate: boolean): void {
    for (const [id, cover] of this.covers) {
      camera.getWorldPosition(this.direction).sub(cover.root.position);
      this.direction.y = 0;
      if (this.direction.lengthSq() < 0.001) this.direction.set(0, 0, 1);
      this.direction.normalize();
      const radius = Math.max(cover.size.x, cover.size.z) * 0.77;
      cover.badge.position.set(
        this.direction.x * radius,
        cover.size.y * 0.49,
        this.direction.z * radius,
      );
      camera.getWorldQuaternion(cover.badge.quaternion);
      if (animate) {
        for (const material of cover.materials) {
          if (material instanceof THREE.ShaderMaterial)
            material.uniforms['uTime'].value += Math.max(0, dt);
        }
      }
      if (cover.release !== null) {
        cover.release += Math.max(0, dt);
        const progress = animate ? Math.min(1, cover.release / 0.65) : 1;
        // Sink the seal into the ground, exposing the restored node without floating debris.
        cover.root.scale.y = Math.max(0.001, Math.pow(1 - progress, 2));
        if (progress >= 1) this.remove(id, cover);
      }
    }
  }

  /** Idempotent scene teardown, also used before replacing the active biome. */
  dispose(): void {
    for (const [id, cover] of this.covers) this.remove(id, cover);
    this.biome = null;
  }

  private create(biome: Biome, target: BarrierTarget): Cover {
    target.model.updateWorldMatrix(true, true);
    const bounds = new THREE.Box3().setFromObject(target.model);
    const size = bounds.isEmpty()
      ? new THREE.Vector3(1, 1.5, 1)
      : bounds.getSize(new THREE.Vector3());
    size.set(
      Math.max(0.55, size.x) * 1.1,
      Math.max(0.7, size.y) * 1.06,
      Math.max(0.55, size.z) * 1.1,
    );
    if (['snow', 'space', 'japan', 'meadow', 'cemetery'].includes(biome)) {
      const footprint = Math.max(size.x, size.z, biome === 'snow' ? size.y * 0.55 : 0);
      size.x = footprint;
      size.z = footprint;
    }
    const center = bounds.isEmpty()
      ? target.model.getWorldPosition(new THREE.Vector3())
      : bounds.getCenter(new THREE.Vector3());
    const root = new THREE.Group();
    root.name = `node-barrier:${target.id}`;
    root.userData['theme'] = biome;
    root.position.set(center.x, bounds.isEmpty() ? center.y : bounds.min.y, center.z);
    const art = buildArt(biome);
    art.scale.copy(size);
    art.traverse(object => {
      if ((object as THREE.Mesh).isMesh) object.renderOrder = 2;
    });
    root.add(art);
    if (biome !== 'lava' && biome !== 'pirate') {
      const silhouette = buildingSilhouette(target.model, root.position, biome);
      if (silhouette) root.add(silhouette);
    }
    const badge = buildLock();
    badge.scale.setScalar(Math.max(0.24, Math.min(0.65, Math.max(size.x, size.z) * 0.3)));
    badge.position.set(0, size.y * 0.49, Math.max(size.x, size.z) * 0.77);
    root.add(badge);
    const materials = new Set<THREE.Material>();
    root.traverse(object => {
      const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
      if (!mesh.isMesh) return;
      const meshMaterials: THREE.Material[] = Array.isArray(mesh.material)
        ? (mesh.material as THREE.Material[])
        : [mesh.material];
      meshMaterials.forEach(material => materials.add(material));
    });
    this.scene.add(root);
    return { root, badge, target, size, materials, hidden: new Map(), release: null };
  }

  private restore(cover: Cover): void {
    for (const [object, visible] of cover.hidden) object.visible = visible;
    cover.hidden.clear();
  }

  private remove(id: string, cover: Cover): void {
    // Detach before the world's generic traversal, which would otherwise dispose these resources twice.
    this.restore(cover);
    cover.root.removeFromParent();
    const geometries = new Set<THREE.BufferGeometry>();
    cover.root.traverse(object => {
      const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
      if (mesh.isMesh) geometries.add(mesh.geometry);
    });
    geometries.forEach(geometry => geometry.dispose());
    cover.materials.forEach(material => material.dispose());
    this.covers.delete(id);
  }
}
