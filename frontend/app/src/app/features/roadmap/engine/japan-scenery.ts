import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { oceanWaveHeight, OCEAN_Y } from './ocean-3d';
import { worldFootprint } from './world-footprint';
import {
  buildJapanWaterRoute,
  japanSailingCircuit,
  type JapanLandObstacle,
} from './japan-water-route';

/** Environment art only: never contributes colliders or changes walkable hexes. */
export interface JapanScenery {
  group: THREE.Group;
  /** Advances local animation time in seconds; hidden scenes and reduced motion stay still. */
  update(dt: number, reducedMotion?: boolean): void;
  /** Idempotent release of scene-owned geometry, materials and instance buffers. */
  dispose(): void;
}

export const JAPAN_ATMOSPHERE = {
  sky: 0xb9dce6,
  ground: 0x82977c,
  fogNear: 90,
  fogFar: 200,
  sea: { shore: 0x57b9bb, mid: 0x328d9f, deep: 0x286a86 },
} as const;

const PALETTE = {
  rock: 0x667b85,
  grass: 0x78936b,
  pine: 0x456f65,
  sand: 0xd7c9a3,
  plaster: 0xe0cbb0,
  roof: 0x425c69,
  wood: 0x785b4a,
  red: 0xb84837,
  blossom: 0xf0b1bc,
  foam: 0xc4e4dc,
  light: 0xffd69a,
};

/** Vertex-colored merged batches keep hundreds of scenery pieces to a handful of draw calls. */
class SceneryBatch {
  private readonly parts: THREE.BufferGeometry[] = [];

  add(
    geometry: THREE.BufferGeometry,
    color: number,
    position: [number, number, number],
    scale: [number, number, number] = [1, 1, 1],
    rotation = 0,
  ): void {
    const g = geometry.index ? geometry.toNonIndexed() : geometry.clone();
    geometry.dispose();
    g.deleteAttribute('uv');
    g.applyMatrix4(
      new THREE.Matrix4().compose(
        new THREE.Vector3(...position),
        new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), rotation),
        new THREE.Vector3(...scale),
      ),
    );
    if (!g.hasAttribute('color')) {
      const tint = new THREE.Color(color);
      const colors = new Float32Array(g.getAttribute('position').count * 3);
      for (let i = 0; i < colors.length; i += 3) tint.toArray(colors, i);
      g.setAttribute('color', new THREE.BufferAttribute(colors, 3));
    }
    this.parts.push(g);
  }

  dispose(): void {
    this.parts.splice(0).forEach(part => part.dispose());
  }

  finish(name: string, glow = false): THREE.Mesh {
    let geometry: THREE.BufferGeometry | null;
    try {
      geometry = mergeGeometries(this.parts);
    } finally {
      this.dispose();
    }
    if (!geometry) throw new Error('Could not merge Japan scenery geometry');
    const material = new THREE.MeshStandardMaterial({
      vertexColors: true,
      roughness: 0.88,
      flatShading: true,
      ...(glow ? { emissive: 0xffb86b, emissiveIntensity: 0.45 } : {}),
    });
    const mesh = new THREE.Mesh(geometry, material);
    mesh.name = name;
    mesh.receiveShadow = true;
    return mesh;
  }
}

/** Instanced translucent bands: several breaking waves per rock, with no opaque torus. */
function buildWaterBands(
  anchors: readonly { x: number; z: number }[],
  shore: boolean,
): { mesh: THREE.InstancedMesh; update(time: number, cx: number, cz: number): void } {
  const width = shore ? 0.14 : 0.025;
  const geometry = new THREE.RingGeometry(
    1,
    1 + width,
    shore ? 64 : 24,
    1,
    0,
    shore ? Math.PI * 2 : 0.65,
  );
  geometry.rotateX(-Math.PI / 2);
  const count = anchors.length * (shore ? 3 : 1);
  const opacity = new THREE.InstancedBufferAttribute(new Float32Array(count), 1);
  opacity.setUsage(THREE.DynamicDrawUsage);
  geometry.setAttribute('rippleOpacity', opacity);
  const material = new THREE.ShaderMaterial({
    uniforms: { color: { value: new THREE.Color(PALETTE.foam) }, width: { value: width } },
    transparent: true,
    depthWrite: false,
    side: THREE.DoubleSide,
    vertexShader: `
      attribute float rippleOpacity;
      varying float vOpacity;
      varying vec2 vBand;
      void main() {
        vOpacity = rippleOpacity;
        vBand = position.xz;
        gl_Position = projectionMatrix * modelViewMatrix * instanceMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: `
      uniform vec3 color;
      uniform float width;
      varying float vOpacity;
      varying vec2 vBand;
      void main() {
        float across = clamp((length(vBand) - 1.0) / width, 0.0, 1.0);
        float angle = atan(vBand.y, vBand.x);
        float breaks = smoothstep(-0.4, 0.65, sin(angle * 7.0) + 0.5 * sin(angle * 13.0));
        float alpha = sin(across * 3.14159265) * breaks * vOpacity;
        gl_FragColor = vec4(color, alpha);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }`,
  });
  const mesh = new THREE.InstancedMesh(geometry, material, count);
  mesh.name = shore ? 'shoreline-foam' : 'water-streaks';
  mesh.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  // The expanded bounds change with every wave; these two small batches are always submitted.
  mesh.frustumCulled = false;
  const transform = new THREE.Object3D();
  return {
    mesh,
    update(time: number, cx: number, cz: number): void {
      for (let i = 0; i < count; i++) {
        const anchor = anchors[Math.floor(i / (shore ? 3 : 1))];
        const phase = (time * (shore ? 0.3 : 0.12) + i * 0.337) % 1;
        const radius = shore ? 1.95 + phase * 1.7 : 2 + (i % 4);
        const x = anchor.x + (shore ? 0 : phase * 2);
        transform.position.set(
          x,
          OCEAN_Y + oceanWaveHeight(cx + x, cz + anchor.z, time) + 0.05,
          anchor.z,
        );
        transform.scale.set(radius, 1, radius * (shore ? 0.75 : 0.3));
        transform.rotation.y = shore ? i * 1.4 : 0.2;
        transform.updateMatrix();
        mesh.setMatrixAt(i, transform.matrix);
        opacity.setX(i, Math.sin(phase * Math.PI) * (shore ? 0.65 : 0.28));
      }
      mesh.instanceMatrix.needsUpdate = true;
      opacity.needsUpdate = true;
    },
  };
}

/** A sculpted radial profile, with angular variation shared across rings (no cracks). */
function mountainGeometry(
  radii: readonly number[],
  heights: readonly number[],
  colors: readonly number[],
  segments = 64,
): THREE.BufferGeometry {
  const vertices: number[] = [];
  const tints: number[] = [];
  const point = (ring: number, segment: number): THREE.Vector3 => {
    const a = (segment / segments) * Math.PI * 2;
    const ridge = 1 + 0.055 * Math.sin(a * 7) + 0.035 * Math.cos(a * 11);
    const y = heights[ring] + (ring === 0 ? 0 : Math.sin(a * 5) * heights[ring] * 0.025);
    return new THREE.Vector3(
      Math.cos(a) * radii[ring] * ridge,
      y,
      Math.sin(a) * radii[ring] * ridge,
    );
  };
  for (let ring = 0; ring < radii.length - 1; ring++) {
    for (let i = 0; i < segments; i++) {
      const a = point(ring, i);
      const b = point(ring + 1, i);
      const c = point(ring + 1, i + 1);
      const d = point(ring, i + 1);
      for (const [p, r] of [
        [a, ring],
        [c, ring + 1],
        [b, ring + 1],
        [a, ring],
        [d, ring],
        [c, ring + 1],
      ] as const) {
        vertices.push(p.x, p.y, p.z);
        const tint = new THREE.Color(colors[r]);
        tint.multiplyScalar(0.96 + 0.04 * Math.sin(i * 1.7));
        tints.push(tint.r, tint.g, tint.b);
      }
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  geometry.setAttribute('color', new THREE.Float32BufferAttribute(tints, 3));
  geometry.computeVertexNormals();
  return geometry;
}

/**
 * Deterministic, asset-independent scenery. Fuji faces the initial camera; bays wrap behind it.
 * Tile centers and land footprints arrive in world coordinates. Geometry, routes and animation
 * stay local to `group`, so moving the board away from the origin does not shift ship clearance.
 */
export function buildJapanScenery(
  cx: number,
  cz: number,
  islandRadius: number,
  tiles: readonly { x: number; z: number; q?: number; r?: number }[] = [],
  tileWidth = 2,
  land: readonly JapanLandObstacle[] = [],
  playableSettlement = false,
): JapanScenery {
  const group = new THREE.Group();
  group.name = 'japan-landscape';
  group.position.set(cx, 0, cz);
  const batches: SceneryBatch[] = [];
  const batch = (): SceneryBatch => {
    const result = new SceneryBatch();
    batches.push(result);
    return result;
  };
  try {
    return buildScenery(
      group,
      batch,
      cx,
      cz,
      islandRadius,
      tiles,
      tileWidth,
      land,
      playableSettlement,
    );
  } catch (error) {
    // Construction is transactional: a failed batch must not retain earlier GPU resources.
    group.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      if (object instanceof THREE.InstancedMesh) object.dispose();
      const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
      mesh.geometry.dispose();
      const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
      materials.forEach(material => material.dispose());
    });
    group.clear();
    throw error;
  } finally {
    batches.forEach(part => part.dispose());
  }
}

/** Builds into resources owned by the public transactional boundary. */
function buildScenery(
  group: THREE.Group,
  batch: () => SceneryBatch,
  cx: number,
  cz: number,
  islandRadius: number,
  tiles: readonly { x: number; z: number; q?: number; r?: number }[],
  tileWidth: number,
  land: readonly JapanLandObstacle[],
  playableSettlement: boolean,
): JapanScenery {
  const coast = batch();
  const villages = batch();
  const trees = batch();
  const details = batch();
  const lamps = batch();
  const fuji = batch();
  const shoreAnchors: { x: number; z: number }[] = [];
  const waterAnchors: { x: number; z: number }[] = [];
  const boats: { mesh: THREE.Mesh; offset: number }[] = [];
  const distance = Math.max(58, islandRadius + 42);
  const footprint = worldFootprint(land.map(p => ({ ...p, x: p.x - cx, z: p.z - cz })));
  const reserved: JapanLandObstacle[] = [{ x: distance + 26, z: -12, radius: 38 }];
  const available = (x: number, z: number, radius: number): boolean =>
    reserved.every(p => Math.hypot(x - p.x, z - p.z) > radius + p.radius + 2);
  const obstacles: JapanLandObstacle[] = [
    // Keep the board's entire playable envelope clear, including its decorative edge skirts.
    { x: 0, z: 0, radius: islandRadius + 4 },
    ...land.map(p => ({ x: p.x - cx, z: p.z - cz, radius: p.radius })),
    ...tiles.map(p => ({ x: p.x - cx, z: p.z - cz, radius: tileWidth * 0.8 })),
    { x: distance + 26, z: -12, radius: 38 },
  ];
  const box = (
    batch: SceneryBatch,
    color: number,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d: number,
  ): void => {
    batch.add(new THREE.BoxGeometry(w, h, d), color, [x, y, z]);
  };
  const rock = (
    batch: SceneryBatch,
    color: number,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d = w,
  ): void => {
    batch.add(new THREE.IcosahedronGeometry(1, 1), color, [x, y, z], [w, h, d]);
  };
  const pine = (x: number, y: number, z: number, s: number): void => {
    trees.add(new THREE.CylinderGeometry(0.08 * s, 0.13 * s, s, 5), PALETTE.wood, [
      x,
      y + s / 2,
      z,
    ]);
    trees.add(new THREE.ConeGeometry(0.7 * s, 1.9 * s, 7), PALETTE.pine, [x, y + 1.5 * s, z]);
    trees.add(new THREE.ConeGeometry(0.5 * s, 1.4 * s, 7), 0x5c8271, [x, y + 2.2 * s, z]);
  };
  const cherry = (x: number, y: number, z: number, s: number): void => {
    trees.add(new THREE.CylinderGeometry(0.1 * s, 0.19 * s, 1.6 * s, 6), PALETTE.wood, [
      x,
      y + 0.8 * s,
      z,
    ]);
    for (let i = 0; i < 5; i++) {
      const a = i * 2.4;
      rock(
        trees,
        i % 2 ? 0xe99dad : PALETTE.blossom,
        x + Math.cos(a) * 0.65 * s,
        y + (1.8 + (i % 2) * 0.35) * s,
        z + Math.sin(a) * 0.65 * s,
        s,
        0.65 * s,
      );
    }
  };
  const house = (x: number, z: number, s: number, stories = 1, ground = 0.7): void => {
    box(
      villages,
      PALETTE.plaster,
      x,
      ground + stories * s * 0.5,
      z,
      1.7 * s,
      stories * s,
      1.25 * s,
    );
    box(villages, PALETTE.wood, x, ground + 0.08, z, 1.9 * s, 0.16, 1.5 * s);
    for (let floor = 0; floor < stories; floor++) {
      const y = ground + (floor + 1) * s;
      // Four-sided pitched eaves, rotated to align with the plaster walls.
      villages.add(
        new THREE.ConeGeometry(1.52 * s, 0.65 * s, 4),
        PALETTE.roof,
        [x, y + 0.28 * s, z],
        [1, 1, 0.82],
        Math.PI / 4,
      );
      box(lamps, PALETTE.light, x - 0.4 * s, y - 0.45 * s, z - 0.63 * s, 0.28 * s, 0.35 * s, 0.02);
      box(lamps, PALETTE.light, x + 0.4 * s, y - 0.45 * s, z - 0.63 * s, 0.28 * s, 0.35 * s, 0.02);
    }
  };

  // Fuji rises out of a broad mainland, rather than floating behind a skyline.
  fuji.add(
    mountainGeometry(
      [0, 2.1, 4.2, 6.8, 11, 17, 24],
      [29, 28.6, 24.8, 20.6, 13.2, 5.2, 0.25],
      [0xf7e9db, 0xf6f1e8, 0xe0e9ec, 0x8dabbc, 0x708c9f, 0x657f88, 0x6f8b7b],
    ),
    0xffffff,
    [distance + 34, 0, -14],
    [1, 0.72, 1.12],
  );
  rock(coast, PALETTE.grass, distance + 26, -2.2, -12, 35, 3.1, 38);

  // A loose broken arc of bays gives every orbital view a believable coastline.
  const bays = land.length
    ? footprint.anchors(18, 48, 20)
    : Array.from({ length: 9 }, (_, bay) => {
        const angle = (bay / 9) * Math.PI * 2;
        return {
          angle,
          x: Math.cos(angle) * (distance + 10),
          z: Math.sin(angle) * (distance + 10),
        };
      });
  for (const [bay, { x, z, angle }] of bays.entries()) {
    if (land.length && !available(x, z, 20)) continue;
    reserved.push({ x, z, radius: 20 });
    obstacles.push({ x, z, radius: 19 });
    rock(coast, PALETTE.rock, x, -1.5, z, 18, 2.5, 13);
    coast.add(
      mountainGeometry(
        [0, 1, 1.03],
        [0.68, 0.68, -0.8],
        [PALETTE.sand, PALETTE.sand, PALETTE.rock],
        48,
      ),
      PALETTE.sand,
      [x, 0, z],
      [17.7, 1, 12.8],
    );
    rock(coast, PALETTE.grass, x + Math.cos(angle) * 5, 0.15, z + Math.sin(angle) * 5, 14, 2, 10);
    // Low ridges behind the waterfront; no arbitrary skyscraper clumps.
    for (let ridge = 0; ridge < 3; ridge++) {
      const offset = (ridge - 1) * 8;
      rock(
        coast,
        ridge % 2 ? 0x739386 : 0x64867f,
        x + Math.cos(angle) * 12 - Math.sin(angle) * offset,
        1.4,
        z + Math.sin(angle) * 12 + Math.cos(angle) * offset,
        8,
        4 + ridge * 1.8,
        7,
      );
    }
    for (let i = 0; i < 8; i++) {
      const offset = (i - 3.5) * 3.2;
      const hx = x - Math.sin(angle) * offset - Math.cos(angle) * 6;
      const hz = z + Math.cos(angle) * offset - Math.sin(angle) * 6;
      if (!playableSettlement)
        house(hx, hz, 0.8 + (i % 3) * 0.12, i === 4 && bay % 3 === 0 ? 3 : 1);
      if (i % 3 === 0) cherry(hx + 1.3, 0.7, hz + 1.7, 1);
      pine(
        x - Math.sin(angle) * offset + Math.cos(angle) * 4,
        1.5,
        z + Math.cos(angle) * offset + Math.sin(angle) * 4,
        1.2 + (i % 3) * 0.3,
      );
    }
  }

  // Small rocky islets leave a navigable visual gap around the playable board.
  const islets = playableSettlement
    ? []
    : land.length
      ? footprint.anchors(10, 24, 2.5)
      : Array.from({ length: 7 }, (_, i) => {
          const a = i * 2.399 + 0.4;
          const r = islandRadius + 12 + (i % 3) * 4;
          return { x: Math.cos(a) * r, z: Math.sin(a) * r };
        });
  for (const { x, z } of islets) {
    if (land.length && !available(x, z, 2.5)) continue;
    reserved.push({ x, z, radius: 2.5 });
    obstacles.push({ x, z, radius: 2.5 });
    rock(details, PALETTE.rock, x, -0.2, z, 2.4, 1.7, 1.8);
    rock(details, PALETTE.grass, x, 0.9, z, 1.8, 0.45, 1.4);
    pine(x, 1.1, z, 0.65);
    shoreAnchors.push({ x, z });
  }

  if (!playableSettlement) {
    // A shrine garden and arched footbridge on an independent scenery island.
    const shrine = land.length
      ? footprint.anchors(10, 28, 13).find(p => available(p.x, p.z, 13))
      : undefined;
    const sx = shrine?.x ?? islandRadius + 15;
    const sz = shrine?.z ?? -islandRadius * 0.6 - 8;
    obstacles.push({ x: sx, z: sz, radius: 5.3 });
    rock(details, PALETTE.rock, sx, -0.7, sz, 5, 2.5, 3.6);
    rock(details, PALETTE.grass, sx, 0.9, sz, 4.7, 0.8, 3.3);
    house(sx, sz, 1.25, 2, 1.7);
    cherry(sx + 2.3, 1.2, sz, 1.2);
    // Torii in front of the shrine.
    for (const dx of [-1, 1]) box(details, PALETTE.red, sx + dx, 1.8, sz - 2.3, 0.2, 2.8, 0.2);
    box(details, PALETTE.red, sx, 3, sz - 2.3, 2.7, 0.24, 0.3);
    box(details, PALETTE.roof, sx, 3.35, sz - 2.3, 3.1, 0.18, 0.42);
    for (let step = 0; step < 18; step++) {
      const t = step / 17;
      const x = sx - 4 - t * 7;
      obstacles.push({ x, z: sz, radius: 1.1 });
      const y = 0.7 + Math.sin(t * Math.PI) * 1.1;
      box(details, PALETTE.wood, x, y, sz, 0.43, 0.14, 1.45);
      for (const side of [-1, 1]) {
        box(details, PALETTE.red, x, y + 0.65, sz + side * 0.76, 0.46, 0.12, 0.1);
        if (step % 3 === 0) box(details, PALETTE.red, x, y + 0.35, sz + side * 0.76, 0.1, 0.9, 0.1);
      }
    }
    rock(details, PALETTE.rock, sx - 11, -0.5, sz, 1.8, 1.3, 2);
    obstacles.push({ x: sx - 11, z: sz, radius: 2.1 });

    // Bamboo by the shrine, with visible segmented stems and a compact leaf canopy.
    for (let i = 0; i < 9; i++) {
      const x = sx + 2 + Math.sin(i * 2.4) * 0.8;
      const z = sz + 1.2 + Math.cos(i * 2.4) * 0.65;
      const height = 2.2 + (i % 4) * 0.35;
      trees.add(new THREE.CylinderGeometry(0.055, 0.075, height, 6), 0x8ca66b, [
        x,
        1.3 + height / 2,
        z,
      ]);
      for (let joint = 0; joint < 4; joint++) {
        trees.add(new THREE.CylinderGeometry(0.085, 0.085, 0.05, 6), PALETTE.pine, [
          x,
          1.6 + (joint * height) / 4,
          z,
        ]);
      }
      rock(trees, 0x87a86b, x + 0.2, 1.3 + height, z, 0.55, 0.12, 0.25);
    }
  }
  // Wind streaks travel and fade using one instanced batch.
  const streakAnchors = land.length ? footprint.anchors(5, 12) : null;
  for (let i = 0; i < (streakAnchors?.length ?? 55); i++) {
    const angle = i * 2.399;
    const radius = islandRadius + 5 + (i % 11) * 3;
    waterAnchors.push(
      streakAnchors?.[i] ?? { x: Math.cos(angle) * radius, z: Math.sin(angle) * radius },
    );
  }
  // Small sailing boats establish scale between the board and the far coast.
  // Arc lengths keep speed independent of waypoint spacing; stationary segments are discarded.
  const {
    route,
    lengths,
    length: routeLength,
  } = japanSailingCircuit(buildJapanWaterRoute(islandRadius + 7, distance - 12, obstacles));
  const navigable = Number.isFinite(routeLength) && routeLength > 0;
  for (let i = 0; i < (navigable ? 2 : 0); i++) {
    const boat = batch();
    rock(boat, PALETTE.wood, 0, 0.08, 0, 1.4, 0.28, 0.48);
    boat.add(new THREE.CylinderGeometry(0.035, 0.05, 2.6, 6), PALETTE.wood, [0, 1.4, 0]);
    const sail = new THREE.Shape();
    sail.moveTo(0, 0);
    sail.lineTo(0, 1.9);
    sail.lineTo(1.1, 0.2);
    sail.closePath();
    const sailGeometry = new THREE.ExtrudeGeometry(sail, { depth: 0.025, bevelEnabled: false });
    boat.add(sailGeometry, PALETTE.plaster, [0, 0.55, 0], [1, 1, 1], -0.8);
    const mesh = boat.finish(`sailing-boat-${i}`);
    group.add(mesh);
    boats.push({ mesh, offset: (i * routeLength) / 2 });
  }

  // Exact hex-edge skirts: decorate only exposed edges, below the gameplay surface.
  const edgeBatch = batch();
  const tileSet = new Set(tiles.map(t => `${Math.round(t.x * 100)},${Math.round(t.z * 100)}`));
  const axialSet = new Set(tiles.map(t => `${t.q},${t.r}`));
  const neighbors = [
    [1, 0],
    [0, 1],
    [-1, 1],
    [-1, 0],
    [0, -1],
    [1, -1],
  ];
  for (const tile of tiles) {
    for (let side = 0; side < 6; side++) {
      const a = (side * Math.PI) / 3;
      const nx = tile.x + Math.cos(a) * tileWidth;
      const nz = tile.z + Math.sin(a) * tileWidth;
      const [dq, dr] = neighbors[side];
      const occupied =
        tile.q !== undefined && tile.r !== undefined
          ? axialSet.has(`${tile.q + dq},${tile.r + dr}`)
          : tileSet.has(`${Math.round(nx * 100)},${Math.round(nz * 100)}`);
      if (occupied) continue;
      const x = tile.x - cx + Math.cos(a) * tileWidth * 0.47;
      const z = tile.z - cz + Math.sin(a) * tileWidth * 0.47;
      rock(edgeBatch, PALETTE.rock, x, -0.48, z, tileWidth * 0.29, 0.4, tileWidth * 0.29);
      rock(edgeBatch, PALETTE.grass, x, -0.18, z, tileWidth * 0.27, 0.07, tileWidth * 0.27);
    }
  }
  group.add(fuji.finish('mount-fuji'));
  group.add(coast.finish('coastal-terrain'));
  if (!playableSettlement) group.add(villages.finish('coastal-villages'));
  group.add(trees.finish('coastal-gardens'));
  if (!playableSettlement) {
    group.add(details.finish('shrine-islets'));
    group.add(lamps.finish('village-lanterns', true));
  }
  if (tiles.length && !playableSettlement) group.add(edgeBatch.finish('island-rock-skirt'));
  const foam = buildWaterBands(shoreAnchors, true);
  group.add(foam.mesh);
  const streaks = buildWaterBands(waterAnchors, false);
  group.add(streaks.mesh);
  let disposed = false;
  let time = 0;
  const scenery: JapanScenery = {
    group,
    update(dt: number, reducedMotion = false): void {
      if (disposed || reducedMotion || !group.visible) return;
      time += Math.max(0, dt);
      for (const boat of navigable ? boats : []) {
        const progress = (time * 0.75 + boat.offset) % routeLength;
        let segment = 0;
        while (segment < route.length - 1 && lengths[segment + 1] < progress) segment++;
        const from = route[segment];
        const to = route[(segment + 1) % route.length];
        const fraction = (progress - lengths[segment]) / (lengths[segment + 1] - lengths[segment]);
        const x = THREE.MathUtils.lerp(from.x, to.x, fraction);
        const z = THREE.MathUtils.lerp(from.z, to.z, fraction);
        const heading = Math.atan2(-(to.z - from.z), to.x - from.x);
        const turn = Math.atan2(
          Math.sin(heading - boat.mesh.rotation.y),
          Math.cos(heading - boat.mesh.rotation.y),
        );
        // Only heading is eased: rounding the position would cut across protected shore corners.
        const yaw = time === 0 ? heading : boat.mesh.rotation.y + turn * Math.min(1, dt * 2.5);
        boat.mesh.position.set(x, OCEAN_Y + oceanWaveHeight(cx + x, cz + z, time), z);
        boat.mesh.rotation.set(
          Math.sin(time * 1.2 + boat.offset) * 0.035,
          yaw,
          Math.cos(time * 0.9 + boat.offset) * 0.025,
        );
      }
      foam.update(time, cx, cz);
      streaks.update(time, cx, cz);
    },
    dispose: (): void => {
      if (disposed) return;
      disposed = true;
      group.removeFromParent();
      group.traverse(object => {
        if (!(object instanceof THREE.Mesh)) return;
        // InstancedMesh owns GPU instance buffers in addition to its geometry and material.
        if (object instanceof THREE.InstancedMesh) object.dispose();
        const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
        mesh.geometry.dispose();
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        materials.forEach(material => material.dispose());
      });
    },
  };
  scenery.update(0);
  return scenery;
}
