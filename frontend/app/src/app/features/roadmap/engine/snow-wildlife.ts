import * as THREE from 'three';
import { SnowResources } from './snow-resources';

const RINK_RADIUS_X = 6;
const RINK_RADIUS_Z = 5;

type Motion = 'body' | 'head' | 'wing' | 'foot' | 'scarf';
interface Part {
  mesh: THREE.InstancedMesh;
  index: number;
  position: THREE.Vector3;
  scale: THREE.Vector3;
  motion: Motion;
  side: number;
}

/** Parts are described first, then instance buffers are allocated from the complete layout. */
export function buildSnowWildlife(
  owner: SnowResources,
  ponds: readonly THREE.Vector2[],
  groundAt: (x: number, z: number, radiusX: number, radiusZ: number) => number = () => -0.42,
): {
  group: THREE.Group;
  update(dt: number, reducedMotion: boolean): void;
} {
  const group = new THREE.Group();
  group.name = 'snow-wildlife';
  const sphere = owner.geometry(new THREE.SphereGeometry(1, 10, 8));
  const box = owner.geometry(new THREE.BoxGeometry(1, 1, 1));
  const beak = owner.geometry(new THREE.ConeGeometry(1, 1, 5));
  beak.rotateX(Math.PI / 2);
  const rink = owner.geometry(new THREE.CylinderGeometry(1, 1, 0.2, 40));
  const white = owner.surface(0xf5f0df);
  const black = owner.surface(0x172736);
  const batch = (
    name: string,
    shape: THREE.BufferGeometry,
    surface: THREE.Material,
  ): THREE.InstancedMesh => owner.batch(group, name, shape, surface, 0);
  const bears = batch('polar-bears', sphere, white);
  const heads = batch('polar-bear-heads', sphere, white);
  const penguins = batch('penguins', sphere, black);
  const flippers = batch('penguin-flippers', sphere, black);
  const details = batch('wildlife-eyes', sphere, black);
  const bellies = batch('penguin-bellies', sphere, white);
  const scarves = batch('wildlife-scarves', box, owner.surface(0xe67e79));
  const boots = batch('skating-boots', box, owner.surface(0xd5723e));
  const blades = batch('skate-blades', box, owner.surface(0xc2e5f2));
  const beaks = batch('penguin-beaks', beak, owner.surface(0xffb44a));
  const ice = owner.batch(
    group,
    'skating-ponds',
    rink,
    owner.material(new THREE.MeshStandardMaterial({ color: 0x79bfd6, roughness: 0.25 })),
    ponds.length,
  );
  // A tapered snow bank overlaps the ice and extends below the sloping ground around its rim.
  const banks = owner.batch(
    group,
    'skating-pond-banks',
    owner.geometry(new THREE.CylinderGeometry(1, 1.22, 1, 40)),
    owner.surface(0xc9ddec),
    ponds.length,
  );
  const staticMeshes = new Set([ice, banks]);
  const counts = new Map<THREE.InstancedMesh, number>();
  const actors: {
    parts: Part[];
    pond: THREE.Vector2;
    surface: number;
    phase: number;
    bear: boolean;
  }[] = [];
  const add = (
    parts: Part[],
    mesh: THREE.InstancedMesh,
    x: number,
    y: number,
    z: number,
    sx: number,
    sy: number,
    sz: number,
    motion: Motion = 'body',
    side = 0,
  ): void => {
    const index = counts.get(mesh) ?? 0;
    counts.set(mesh, index + 1);
    parts.push({
      mesh,
      index,
      position: new THREE.Vector3(x, y, z),
      scale: new THREE.Vector3(sx, sy, sz),
      motion,
      side,
    });
  };
  ponds.forEach((pond, pondIndex) => {
    const ground = groundAt(pond.x, pond.y, RINK_RADIUS_X, RINK_RADIUS_Z);
    const surface = ground + 0.04;
    const bottom = ground - 1;
    const bankTop = surface - 0.17;
    owner.put(ice, pondIndex, pond.x, surface - 0.1, pond.y, RINK_RADIUS_X, 1, RINK_RADIUS_Z);
    owner.put(
      banks,
      pondIndex,
      pond.x,
      (bottom + bankTop) / 2,
      pond.y,
      RINK_RADIUS_X,
      bankTop - bottom,
      RINK_RADIUS_Z,
    );
    for (let i = 0; i < 4; i++) {
      const bear = i === 0;
      const parts: Part[] = [];
      if (bear) {
        add(parts, bears, 0, 1.18, -0.08, 0.66, 0.68, 1.02);
        add(parts, heads, 0, 1.7, 0.9, 0.66, 0.58, 0.58, 'head');
        add(parts, heads, 0, 1.47, 1.35, 0.36, 0.25, 0.33, 'head');
        add(parts, details, 0, 1.53, 1.65, 0.17, 0.12, 0.095, 'head');
        for (const side of [-1, 1]) {
          add(parts, heads, side * 0.45, 2.16, 0.79, 0.2, 0.21, 0.14, 'head');
          add(parts, details, side * 0.45, 2.16, 0.9, 0.1, 0.11, 0.045, 'head');
          add(parts, details, side * 0.33, 1.84, 1.39, 0.08, 0.095, 0.05, 'head');
          add(parts, bellies, side * 0.31, 1.88, 1.435, 0.025, 0.03, 0.018, 'head');
          for (const z of [-0.65, 0.65]) {
            add(parts, bears, side * 0.43, 0.48, z, 0.25, 0.46, 0.27, 'foot', side);
            add(parts, boots, side * 0.43, 0.08, z + 0.06, 0.38, 0.14, 0.62, 'foot', side);
            add(parts, blades, side * 0.43, -0.03, z + 0.06, 0.06, 0.08, 0.75, 'foot', side);
          }
        }
        add(parts, bears, 0, 1.25, -1.05, 0.17, 0.18, 0.18);
      } else {
        add(parts, penguins, 0, 0.67, 0, 0.43, 0.57, 0.34);
        add(parts, details, 0, 1.24, 0.03, 0.39, 0.37, 0.34, 'head');
        add(parts, bellies, 0, 0.62, 0.24, 0.34, 0.43, 0.15);
        add(parts, beaks, 0, 1.15, 0.45, 0.19, 0.26, 0.11, 'head');
        for (const side of [-1, 1]) {
          add(parts, bellies, side * 0.16, 1.27, 0.3, 0.15, 0.2, 0.09, 'head');
          add(parts, details, side * 0.16, 1.3, 0.38, 0.065, 0.08, 0.035, 'head');
          add(parts, bellies, side * 0.145, 1.33, 0.41, 0.02, 0.025, 0.015, 'head');
          add(parts, flippers, side * 0.43, 0.79, 0, 0.13, 0.4, 0.1, 'wing', side);
          add(parts, boots, side * 0.21, 0.1, 0.1, 0.24, 0.13, 0.44, 'foot', side);
          add(parts, blades, side * 0.21, -0.02, 0.1, 0.045, 0.08, 0.58, 'foot', side);
        }
      }
      const neck = bear ? 1.24 : 1;
      add(parts, scarves, 0, neck, bear ? 0.73 : 0, bear ? 1 : 0.65, 0.16, bear ? 0.5 : 0.57);
      add(parts, scarves, 0.35, neck - 0.25, 0.25, 0.18, 0.45, 0.1, 'scarf', 1);
      add(parts, scarves, 0.35, neck - 0.45, 0.15, 0.18, 0.32, 0.1, 'scarf', -1);
      actors.push({ parts, pond, surface, phase: (i * Math.PI) / 2 + pondIndex, bear });
    }
  });
  for (const mesh of group.children as THREE.InstancedMesh[]) {
    if (!staticMeshes.has(mesh)) {
      mesh.count = counts.get(mesh) ?? 0;
      // No GPU allocation has occurred yet; this exact buffer replaces the empty layout placeholder.
      mesh.instanceMatrix = new THREE.InstancedBufferAttribute(
        new Float32Array(mesh.count * 16),
        16,
      );
      mesh.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
    }
    mesh.frustumCulled = false;
  }
  const root = new THREE.Object3D();
  const local = new THREE.Object3D();
  const matrix = new THREE.Matrix4();
  const pivot = new THREE.Vector3();
  const turn = new THREE.Euler();
  let elapsed = 0;
  let poseReady = false;
  const update = (dt: number, reducedMotion: boolean): void => {
    if (poseReady && (reducedMotion || dt <= 0)) return;
    // Freeze the complete pose for reduced motion; clamp tab-resume deltas to avoid a sudden jump.
    if (!reducedMotion) elapsed += Math.min(Math.max(dt, 0), 0.1);
    for (const actor of actors) {
      const t = elapsed * (actor.bear ? 0.23 : 0.48) + actor.phase;
      const beat = elapsed * 3.2 + actor.phase;
      const rx = actor.bear ? 3.8 : 2.7;
      const rz = actor.bear ? 2.9 : 1.9;
      const spin = actor.bear
        ? 0
        : THREE.MathUtils.smoothstep((elapsed + actor.phase * 2) % 14, 9, 11);
      // A complete turn ends at the same orientation, making the periodic reset continuous.
      const jump = Math.sin(spin * Math.PI) * 0.35;
      root.position.set(
        actor.pond.x + Math.cos(t) * rx,
        actor.surface + 0.11 + jump,
        actor.pond.y + Math.sin(t) * rz,
      );
      root.rotation.set(
        Math.sin(beat) * 0.04,
        Math.atan2(-rx * Math.sin(t), rz * Math.cos(t)) + spin * Math.PI * 2,
        Math.sin(beat * 0.5) * (actor.bear ? 0.06 : 0.16),
      );
      root.scale.setScalar(actor.bear ? 1 : 0.95);
      root.updateMatrix();
      pivot.set(0, actor.bear ? 1.55 : 1, actor.bear ? 0.8 : 0);
      turn.set(Math.sin(beat * 0.6) * 0.08, Math.sin(elapsed * 0.8 + actor.phase) * 0.25, 0);
      for (const p of actor.parts) {
        // Rebuild each joint from its rest pose: animation never accumulates transforms or drift.
        local.position.copy(p.position);
        local.scale.copy(p.scale);
        local.rotation.set(0, 0, 0);
        if (p.motion === 'head') {
          local.position.sub(pivot).applyEuler(turn).add(pivot);
          local.rotation.copy(turn);
        } else if (p.motion === 'wing') {
          local.rotation.z = p.side * (0.65 + Math.sin(beat) * 0.35 + jump);
          local.position.x += p.side * 0.12;
        } else if (p.motion === 'foot') {
          const lift = Math.max(0, Math.sin(beat + (p.side > 0 ? 0 : Math.PI)));
          local.position.y += lift * (actor.bear ? 0.13 : 0.17);
          local.position.x += p.side * lift * 0.13;
          local.position.z += Math.sin(beat) * p.side * 0.12;
          local.rotation.x = -lift * 0.16;
        } else if (p.motion === 'scarf') {
          local.rotation.x = -0.2 + Math.sin(beat * 0.7 + p.side) * 0.2;
          local.rotation.z = Math.sin(beat * 0.8) * 0.12;
        }
        local.updateMatrix();
        matrix.multiplyMatrices(root.matrix, local.matrix);
        p.mesh.setMatrixAt(p.index, matrix);
      }
    }
    for (const mesh of group.children as THREE.InstancedMesh[])
      if (!staticMeshes.has(mesh)) mesh.instanceMatrix.needsUpdate = true;
    poseReady = true;
  };
  update(0, true);
  return { group, update };
}
