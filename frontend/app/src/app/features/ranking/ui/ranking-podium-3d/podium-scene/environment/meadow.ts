import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';

const G = '/assets/roadmap/world/Hexagon/Assets/gltf';
const NATURE = `${G}/decoration/nature`;
const BLUE = `${G}/buildings/blue`;
const PROPS = `${G}/decoration/props`;
const TILE_GRASS = `${G}/tiles/base/hex_grass.gltf`;

/** Pitch of the hexagon lattice, as the roadmap worlds lay it (pointy hexagons in rows along z). */
const SX = Math.sqrt(3);
const SZ = 1.5;
/** The kit tile is 2 units wide; fit its footprint to the lattice without changing cliff height. */
const TILE_FOOTPRINT_SCALE = SX / 2;

/** Where the island of the podium is centered and how far it reaches along x and z. */
export const ISLAND = { cx: 2.5, cz: 3, rx: 20, rz: 19 };

/** Where the three pedestals stand (gold, silver, bronze), for the flags behind them. */
const FLAGS: { model: string; x: number }[] = [
  { model: `${PROPS}/flag_yellow.gltf`, x: 0 },
  { model: `${PROPS}/flag_blue.gltf`, x: -2.9 },
  { model: `${PROPS}/flag_red.gltf`, x: 2.9 },
];

const lattice = (dq: number, dr: number): [number, number] => [SX * (dq + dr / 2), SZ * dr];

/** Small deterministic generator, so the scenery is the same every time. */
function seeded(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1664525 + 1013904223) % 4294967296;
    return state / 4294967296;
  };
}

export interface Meadow {
  group: THREE.Group;
  /** Clouds that drift; moved by `update`. */
  update(seconds: number): void;
  dispose(): void;
}

/**
 * A compact village clearing using the same hexagon kit as the roadmap. The land ends just
 * behind the nearby houses; there is no distant second meadow or separate mountain island.
 * Models share instanced geometry and load only when this scene is opened.
 */
export async function buildMeadow(isStale: () => boolean): Promise<Meadow | null> {
  const loader = new GLTFLoader();
  const loaded = new Map<string, Promise<THREE.Object3D>>();
  const roots: THREE.Object3D[] = [];
  const load = (url: string): Promise<THREE.Object3D> => {
    let pending = loaded.get(url);
    if (!pending) {
      pending = loader.loadAsync(url).then(gltf => {
        gltf.scene.updateMatrixWorld(true);
        roots.push(gltf.scene);
        return gltf.scene;
      });
      loaded.set(url, pending);
    }
    return pending;
  };
  /** Materials made here (a greener grass, the clouds): their own copies, freed with the rest. */
  const own: THREE.Material[] = [];
  const dispose = (): void => {
    own.forEach(material => material.dispose());
    for (const root of roots) {
      root.traverse(object => {
        const mesh = object as THREE.Mesh;
        mesh.geometry?.dispose();
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        for (const material of materials) {
          if (!material) continue;
          for (const value of Object.values(material)) {
            if (value instanceof THREE.Texture) value.dispose();
          }
          material.dispose();
        }
      });
    }
  };

  try {
    const group = new THREE.Group();
    const rand = seeded(11);

    /** Every place a model is set, so each model is drawn with one instanced mesh per part. */
    const placements = new Map<string, THREE.Matrix4[]>();
    const put = (model: string, x: number, z: number, scale: number, rotY: number): void => {
      const matrix = new THREE.Matrix4().compose(
        new THREE.Vector3(x, 0, z),
        new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), rotY),
        new THREE.Vector3(scale, scale, scale),
      );
      const list = placements.get(model) ?? [];
      list.push(matrix);
      placements.set(model, list);
    };

    // One compact island supports the stage and the nearby village.
    /** Whether a point is on the grass, keeping `margin` away from the shore. */
    const onLand = (x: number, z: number, margin: number): boolean =>
      ((x - ISLAND.cx) / (ISLAND.rx - margin)) ** 2 +
        ((z - ISLAND.cz) / (ISLAND.rz - margin)) ** 2 <=
      1;
    const keyOf = (x: number, z: number): string => `${Math.round(x * 10)}_${Math.round(z * 10)}`;

    // Lay out the village street and its small square before placing the buildings.
    const CENTER_X = 2.6;
    const STREET_DR = -5;
    const STREET_Z = SZ * STREET_DR;
    const dqOf = (x: number, dr: number): number => Math.round(x / SX - dr / 2);
    const paved: [number, number][] = [];
    const pavedKeys = new Set<string>();
    const pave = (dq: number, dr: number): void => {
      const [x, z] = lattice(dq, dr);
      if (!onLand(x, z, 1) || pavedKeys.has(keyOf(x, z))) return;
      pavedKeys.add(keyOf(x, z));
      paved.push([x, z]);
    };
    for (let dq = dqOf(-11, STREET_DR); dq <= dqOf(14, STREET_DR); dq++) {
      pave(dq, STREET_DR);
      pave(dq - 1, STREET_DR + 1);
    }
    const squareDq = dqOf(CENTER_X, STREET_DR);
    for (let a = -1; a <= 1; a++) {
      for (let b = -1; b <= 1; b++) if (Math.abs(a + b) <= 1) pave(squareDq + a, STREET_DR + b);
    }
    // The street stays behind the stage, without an avenue extending to a distant castle.

    const main: [number, number][] = [];
    for (let dr = -12; dr <= 15; dr++) {
      for (let dq = -20; dq <= 20; dq++) {
        const [x, z] = lattice(dq, dr);
        const e = ((x - ISLAND.cx) / ISLAND.rx) ** 2 + ((z - ISLAND.cz) / ISLAND.rz) ** 2;
        if (e <= 1 && !pavedKeys.has(keyOf(x, z))) main.push([x, z]);
      }
    }
    const tiles = main;

    const grass = await load(TILE_GRASS);
    grass.traverse(object => {
      const mesh = object as THREE.Mesh;
      if (!mesh.isMesh) return;
      // A greener grass than the raw texture: the color multiplies the colors of the kit.
      const material = (mesh.material as THREE.MeshStandardMaterial).clone();
      material.color.setHex(0x9fe070);
      own.push(material);
      const grassTiles = new THREE.InstancedMesh(mesh.geometry, material, tiles.length);
      const placer = new THREE.Object3D();
      placer.scale.set(TILE_FOOTPRINT_SCALE, 1, TILE_FOOTPRINT_SCALE);
      tiles.forEach(([x, z], i) => {
        placer.position.set(x, 0, z);
        placer.updateMatrix();
        grassTiles.setMatrixAt(i, placer.matrix.clone().multiply(mesh.matrixWorld));
      });
      grassTiles.castShadow = true;
      grassTiles.receiveShadow = true;
      group.add(grassTiles);
      // The same tile in a muted cobble color for the street and the square.
      const stone = (mesh.material as THREE.MeshStandardMaterial).clone();
      stone.map = null;
      stone.color.setHex(0x8b9186);
      stone.roughness = 0.95;
      own.push(stone);
      const stoneTiles = new THREE.InstancedMesh(mesh.geometry, stone, paved.length);
      paved.forEach(([x, z], i) => {
        placer.position.set(x, 0, z);
        placer.updateMatrix();
        stoneTiles.setMatrixAt(i, placer.matrix.clone().multiply(mesh.matrixWorld));
      });
      stoneTiles.receiveShadow = true;
      group.add(stoneTiles);
    });

    // Keep planting away from the podium and both responsive board positions.
    const onPodium = (x: number, z: number): boolean => Math.abs(z) < 3 && x > -6 && x < 5.2;
    const onBoard = (x: number, z: number): boolean =>
      (x > 5 && z < 4 && z > -4) || (Math.abs(x - 3) < 4.5 && z > 12);
    /** Everything already set, with its radius, so nothing is set on top of something else. */
    const taken: { x: number; z: number; r: number }[] = [
      ...FLAGS.map(flag => ({ x: flag.x, z: -2.2, r: 1 })),
    ];
    const free = (x: number, z: number, r: number): boolean =>
      onLand(x, z, 2) &&
      !onPodium(x, z) &&
      !onBoard(x, z) &&
      taken.every(other => Math.hypot(other.x - x, other.z - z) > other.r + r);
    const setApart = (
      model: string,
      x: number,
      z: number,
      scale: number,
      rot: number,
      r: number,
    ): void => {
      put(model, x, z, scale, rot);
      taken.push({ x, z, r });
    };
    /** Keep buildings and props inside the shore by their chosen margin. */
    const build = (
      model: string,
      x: number,
      z: number,
      rot: number,
      scale = 1.8,
      r = 1.9,
      margin = 4,
    ): void => {
      if (!onLand(x, z, margin)) return;
      setApart(model, x, z, scale, rot, r);
    };
    // The grove embraces the back and sides, with an open entrance toward the viewer.
    for (const [x, z, scale] of [
      [-6.8, -3.8, 2.1],
      [-5.5, -6.3, 1.7],
      [7.2, -4.5, 2],
      [9.1, -6.5, 1.6],
    ] as const) {
      build(`${NATURE}/tree_single_A.gltf`, x, z, x * 0.3, scale, 1.2, 2);
    }
    for (const [x, z, scale] of [
      [-5.8, 2.4, 0.65],
      [-6.2, -1.6, 0.9],
      [5.8, 2.1, 0.6],
      [6.4, -2.8, 0.8],
    ] as const) {
      build(`${NATURE}/rock_single_A.gltf`, x, z, x, scale, 0.5, 1);
    }
    const home = (kind: 'A' | 'B'): string => `${BLUE}/building_home_${kind}_blue.gltf`;
    const FACE_SOUTH = 0;
    const FACE_NORTH = Math.PI;

    // A single short street forms the backdrop instead of a whole explorable map.
    const NORTH_ROW = STREET_Z - 2;
    for (const [model, x] of [
      [home('B'), -6.8],
      [home('A'), -2.3],
      [`${BLUE}/building_tavern_blue.gltf`, 2.6],
      [home('A'), 7.5],
      [home('B'), 11.6],
    ] as const) {
      build(model, x, NORTH_ROW, FACE_SOUTH, 1.5, 1.6, 2);
    }
    for (const x of [-10.5, 12.2]) {
      build(home('A'), x, STREET_Z + 2.5, FACE_NORTH, 1.5, 1.6, 2);
    }
    // Small side clusters make the village feel lived in while keeping the stage entrance clear.
    build(`${BLUE}/building_market_blue.gltf`, -10.3, -8.5, 0.15, 1.5, 1.6, 2);
    build(home('B'), -12.8, -0.4, 0.35, 1.5, 1.6, 2);
    build(home('A'), 15, 4, -0.4, 1.4, 1.5, 2);
    for (const [model, x, z, scale] of [
      [`${PROPS}/barrel.gltf`, -8.8, -7.1, 0.85],
      [`${PROPS}/crate_A_small.gltf`, -9.6, -6.9, 0.9],
      [`${PROPS}/barrel.gltf`, 4.1, -8.2, 0.8],
    ] as const) {
      build(model, x, z, 0.25, scale, 0.4, 2);
    }
    // Low trees close the shore behind the houses without a wall of distant mountains.
    for (const [x, z] of [
      [-12, -9],
      [-9, -12],
      [-5, -13],
      [0, -14],
      [5, -13.5],
      [10, -12],
      [15, -8],
      [-14.2, -2.7],
      [-13.6, 2.1],
      [-14.2, 3.9],
      [15.5, -3.5],
      [17, -1.3],
      [16.8, 6.5],
    ] as const) {
      if (free(x, z, 0.8)) {
        setApart(`${NATURE}/tree_single_A.gltf`, x, z, 1.3, rand() * 6, 0.8);
      }
    }
    // The existing near-stage flags and planting retain the ceremony's visual identity.
    for (const flag of FLAGS) put(flag.model, flag.x, -2.2, 2.3, 0);

    // One instanced mesh per part of each model.
    for (const [model, matrices] of placements) {
      const source = await load(model);
      if (isStale()) {
        dispose();
        return null;
      }
      source.traverse(object => {
        const mesh = object as THREE.Mesh;
        if (!mesh.isMesh) return;
        const instanced = new THREE.InstancedMesh(mesh.geometry, mesh.material, matrices.length);
        matrices.forEach((matrix, i) => {
          instanced.setMatrixAt(i, matrix.clone().multiply(mesh.matrixWorld));
        });
        instanced.castShadow = true;
        instanced.receiveShadow = true;
        group.add(instanced);
      });
    }

    // Clouds that drift slowly across the sky.
    const clouds: { object: THREE.Object3D; base: THREE.Vector3; speed: number }[] = [];
    const cloudModels = [`${NATURE}/cloud_big.gltf`, `${NATURE}/cloud_small.gltf`];
    for (let i = 0; i < 5; i++) {
      const source = await load(cloudModels[i % 2]);
      const object = source.clone(true);
      object.traverse(node => {
        const mesh = node as THREE.Mesh;
        if (!mesh.isMesh) return;
        const material = (mesh.material as THREE.MeshStandardMaterial).clone();
        material.color.setHex(0xffffff);
        material.emissive.setHex(0xdbeafe);
        material.emissiveIntensity = 0.35;
        material.roughness = 0.9;
        mesh.material = material;
        own.push(material);
      });
      const base = new THREE.Vector3(-24 + i * 12 + rand() * 4, 12 + rand() * 5, -24 - rand() * 12);
      object.position.copy(base);
      object.scale.setScalar(2.4 + rand() * 1.2);
      group.add(object);
      clouds.push({ object, base, speed: 0.25 + rand() * 0.3 });
    }
    if (isStale()) {
      dispose();
      return null;
    }

    return {
      group,
      update: seconds => {
        for (const cloud of clouds) {
          cloud.object.position.x = cloud.base.x + Math.sin(seconds * 0.05 * cloud.speed * 4) * 6;
        }
      },
      dispose,
    };
  } catch {
    // The kit could not be loaded (offline): the scene keeps its sky and its lake.
    dispose();
    return null;
  }
}
