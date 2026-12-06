import * as THREE from 'three';

import { CYBER, CYBER_NEON } from '../domain/world-gen/cyberpunk-kit';

/** Already-fitted foreground buildings; the caller retains ownership of each GLB. */
export interface CyberpunkArchitecturePlacement {
  model: string;
  object: THREE.Object3D;
}

export interface CyberpunkArchitectureFx {
  /** Independent from the GLBs so the whole effect can be hidden or removed at once. */
  group: THREE.Group;
  accentCount: number;
  drawCalls: number;
  setEnabled(enabled: boolean): void;
  dispose(): void;
}

interface Bar {
  x: number;
  y: number;
  z: number;
  width: number;
  height: number;
  depth: number;
  color?: number;
  rotation?: THREE.Quaternion;
}

const SKYSCRAPERS = new Set<string>([...Object.values(CYBER.towers), CYBER.castle]);
const ACCENT_WIDTH = 0.22;
const ACCENT_HEIGHT = 0.045;
const ACCENT_DEPTH = 0.018;
const SURFACE_GAP = 0.003;

/**
 * Builds short facade highlights and a roof beacon on the actual tower meshes.
 * Ray hits avoid the detached box-envelope frames produced by stepped GLBs.
 * Bright details and dark antenna bodies are instanced, so tower count never adds draws.
 */
export function buildCyberpunkArchitectureFx(
  scene: THREE.Scene,
  placements: readonly CyberpunkArchitecturePlacement[],
  enabled = true,
): CyberpunkArchitectureFx {
  const neon: Bar[] = [];
  const antennae: Bar[] = [];
  const box = new THREE.Box3();
  const size = new THREE.Vector3();
  const raycaster = new THREE.Raycaster();
  const outward = new THREE.Vector3();
  const normalMatrix = new THREE.Matrix3();
  const panelForward = new THREE.Vector3(0, 0, 1);

  for (const { model, object } of placements) {
    if (!SKYSCRAPERS.has(model)) continue;
    box.setFromObject(object);
    if (box.isEmpty()) continue;
    box.getSize(size);
    if (size.x < 0.2 || size.y < 1 || size.z < 0.2) continue;

    const cx = (box.min.x + box.max.x) / 2;
    const cz = (box.min.z + box.max.z) / 2;
    const tint =
      model === CYBER.castle
        ? CYBER_NEON.tubes[2]
        : model === CYBER.towers.green
          ? CYBER_NEON.tubes[1]
          : CYBER_NEON.tubes[0];

    // Short face-mounted marks cannot bridge a setback, a gap, or an irregular roofline.
    for (const fraction of [0.68, 0.86]) {
      const y = box.min.y + size.y * fraction;
      for (const [origin, direction] of [
        [new THREE.Vector3(cx, y, box.max.z + 1), new THREE.Vector3(0, 0, -1)],
        [new THREE.Vector3(cx, y, box.min.z - 1), new THREE.Vector3(0, 0, 1)],
        [new THREE.Vector3(box.max.x + 1, y, cz), new THREE.Vector3(-1, 0, 0)],
        [new THREE.Vector3(box.min.x - 1, y, cz), new THREE.Vector3(1, 0, 0)],
      ] as const) {
        raycaster.set(origin, direction);
        const hit = raycaster.intersectObject(object, true)[0];
        if (!hit?.face) continue;
        normalMatrix.getNormalMatrix(hit.object.matrixWorld);
        outward.copy(hit.face.normal).applyMatrix3(normalMatrix).normalize();
        if (outward.dot(direction) > -0.5) continue;
        const offset = outward.clone().multiplyScalar(ACCENT_DEPTH / 2 + SURFACE_GAP);
        const position = hit.point.clone().add(offset);
        neon.push({
          x: position.x,
          y: position.y,
          z: position.z,
          width: Math.min(ACCENT_WIDTH, size.x * 0.1, size.z * 0.1),
          height: ACCENT_HEIGHT,
          depth: ACCENT_DEPTH,
          color: tint,
          rotation: new THREE.Quaternion().setFromUnitVectors(panelForward, outward),
        });
      }
    }

    // Probe the roof before mounting a mast: an offset bbox corner may be empty sky.
    const mastX = cx + size.x * 0.23;
    const mastZ = cz + size.z * 0.23;
    raycaster.set(new THREE.Vector3(mastX, box.max.y + 1, mastZ), new THREE.Vector3(0, -1, 0));
    const roofHit = raycaster.intersectObject(object, true)[0];
    if (!roofHit?.face) continue;
    normalMatrix.getNormalMatrix(roofHit.object.matrixWorld);
    outward.copy(roofHit.face.normal).applyMatrix3(normalMatrix).normalize();
    if (outward.y < 0.7 || roofHit.point.y < box.min.y + size.y * 0.7) continue;
    const mastHeight = Math.min(1.2, size.y * 0.11);
    antennae.push({
      x: mastX,
      y: roofHit.point.y + mastHeight / 2,
      z: mastZ,
      width: 0.045,
      height: mastHeight,
      depth: 0.045,
    });
    neon.push({
      x: mastX,
      y: roofHit.point.y + mastHeight + 0.055,
      z: mastZ,
      width: 0.09,
      height: 0.11,
      depth: 0.09,
      color: tint,
    });
  }

  const group = new THREE.Group();
  group.name = 'CyberpunkArchitectureFx';
  group.visible = enabled;
  let geometry: THREE.BoxGeometry | null = null;
  let neonMaterial: THREE.MeshBasicMaterial | null = null;
  let mastMaterial: THREE.MeshBasicMaterial | null = null;

  if (neon.length) {
    geometry = new THREE.BoxGeometry(1, 1, 1);
    neonMaterial = new THREE.MeshBasicMaterial({ color: 0xffffff, toneMapped: false });
    mastMaterial = new THREE.MeshBasicMaterial({ color: CYBER_NEON.roadBase });
    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    const scale = new THREE.Vector3();
    const rotation = new THREE.Quaternion();
    const color = new THREE.Color();
    const make = (bars: Bar[], material: THREE.MeshBasicMaterial): THREE.InstancedMesh => {
      const mesh = new THREE.InstancedMesh(geometry!, material, bars.length);
      bars.forEach((bar, index) => {
        position.set(bar.x, bar.y, bar.z);
        scale.set(bar.width, bar.height, bar.depth);
        matrix.compose(position, bar.rotation ?? rotation, scale);
        mesh.setMatrixAt(index, matrix);
        if (bar.color !== undefined) mesh.setColorAt(index, color.setHex(bar.color));
      });
      mesh.instanceMatrix.needsUpdate = true;
      if (mesh.instanceColor) mesh.instanceColor.needsUpdate = true;
      mesh.frustumCulled = false;
      mesh.castShadow = false;
      mesh.receiveShadow = false;
      group.add(mesh);
      return mesh;
    };
    make(neon, neonMaterial);
    if (antennae.length) make(antennae, mastMaterial);
    if (enabled) scene.add(group);
  }

  let disposed = false;
  return {
    group,
    accentCount: neon.length + antennae.length,
    drawCalls: group.children.length,
    setEnabled(on: boolean): void {
      if (disposed) return;
      group.visible = on;
      if (on && group.children.length && group.parent !== scene) scene.add(group);
      else if (!on) group.removeFromParent();
    },
    dispose(): void {
      if (disposed) return;
      disposed = true;
      group.removeFromParent();
      group.clear();
      geometry?.dispose();
      neonMaterial?.dispose();
      mastMaterial?.dispose();
    },
  };
}
