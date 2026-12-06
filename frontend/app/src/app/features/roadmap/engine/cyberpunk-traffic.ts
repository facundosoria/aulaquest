import * as THREE from 'three';

const CAR_COUNT = 4;
const TWO_PI = Math.PI * 2;
const MAX_FRAME_SECONDS = 0.05;

export interface CyberpunkTrafficBounds {
  centerX: number;
  centerZ: number;
  /** Radius containing every playable tile, in world units. */
  playableRadius: number;
  /** First skyline-building radius; traffic stays inside this boundary. */
  skylineInnerRadius: number;
  /** Fixed flight level above the playable surface. */
  altitude: number;
  seed?: number;
}

export interface CyberpunkTraffic {
  group: THREE.Group;
  /** Advance only when effects are enabled; no wall-clock time is consulted. */
  advance(dt: number): void;
  dispose(): void;
}

interface LaneCar {
  angle: number;
  radius: number;
  angularSpeed: number;
  altitude: number;
}

/** A flat, tapered shell: the low front and raised rear form an original hover wedge. */
function wedge(
  width: number,
  length: number,
  frontHeight: number,
  rearHeight: number,
): THREE.BufferGeometry {
  const frontZ = -length / 2;
  const rearZ = length / 2;
  const frontWidth = width * 0.62;
  const vertices = new Float32Array([
    -frontWidth / 2,
    -0.12,
    frontZ,
    frontWidth / 2,
    -0.12,
    frontZ,
    -width / 2,
    -0.12,
    rearZ,
    width / 2,
    -0.12,
    rearZ,
    -frontWidth / 2,
    frontHeight,
    frontZ,
    frontWidth / 2,
    frontHeight,
    frontZ,
    -width / 2,
    rearHeight,
    rearZ,
    width / 2,
    rearHeight,
    rearZ,
  ]);
  const indices = [
    0, 2, 1, 1, 2, 3, 4, 5, 6, 5, 7, 6, 0, 1, 4, 1, 5, 4, 2, 6, 3, 3, 6, 7, 0, 4, 2, 2, 4, 6, 1, 3,
    5, 3, 7, 5,
  ];
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(vertices, 3));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

/** Four cars, four instanced draw calls, no lights or renderer-owned animation loop. */
export function buildCyberpunkTraffic(bounds: CyberpunkTrafficBounds): CyberpunkTraffic {
  const { centerX, centerZ, playableRadius, skylineInnerRadius, altitude } = bounds;
  if (![centerX, centerZ, playableRadius, skylineInnerRadius, altitude].every(Number.isFinite)) {
    throw new RangeError('Traffic bounds must be finite');
  }
  // The whole car, including its rear fins, must clear both the island and skyline.
  if (playableRadius < 0 || skylineInnerRadius - playableRadius < 6) {
    throw new RangeError('Traffic needs at least six world units between island and skyline');
  }

  const group = new THREE.Group();
  group.name = 'cyberpunk-hover-traffic';
  const corridor = skylineInnerRadius - playableRadius;
  const innerRadius = playableRadius + Math.max(2, corridor * 0.3);
  const outerRadius = skylineInnerRadius - Math.max(2, corridor * 0.3);
  let randomState = (bounds.seed ?? 0x51a7c0de) >>> 0;
  const random = (): number => {
    randomState = (Math.imul(randomState, 1664525) + 1013904223) >>> 0;
    return randomState / 4294967296;
  };

  const cars: LaneCar[] = [];
  for (let index = 0; index < CAR_COUNT; index++) {
    const radius = index % 2 === 0 ? innerRadius : outerRadius;
    cars.push({
      angle: (index / CAR_COUNT) * TWO_PI + (random() - 0.5) * 0.2,
      radius,
      angularSpeed: ((index % 2 === 0 ? 1 : -1) * (3.5 + random())) / radius,
      altitude: altitude + (index % 2) * 1.4,
    });
  }

  const bodyGeometry = wedge(1.15, 2.3, 0.08, 0.25);
  const cabinGeometry = wedge(0.68, 0.95, 0.09, 0.33);
  const lampGeometry = new THREE.BoxGeometry(0.2, 0.11, 0.08);
  const glowGeometry = new THREE.PlaneGeometry(0.95, 1.65);
  const bodyMaterial = new THREE.MeshBasicMaterial({ color: 0x20243c, side: THREE.DoubleSide });
  const cabinMaterial = new THREE.MeshBasicMaterial({ color: 0x5ad9ea, side: THREE.DoubleSide });
  const lampMaterial = new THREE.MeshBasicMaterial({ color: 0xff42c8 });
  const glowMaterial = new THREE.MeshBasicMaterial({
    color: 0x00d9ef,
    transparent: true,
    opacity: 0.46,
    depthWrite: false,
    side: THREE.DoubleSide,
  });

  const body = new THREE.InstancedMesh(bodyGeometry, bodyMaterial, CAR_COUNT);
  const cabin = new THREE.InstancedMesh(cabinGeometry, cabinMaterial, CAR_COUNT);
  const lamps = new THREE.InstancedMesh(lampGeometry, lampMaterial, CAR_COUNT * 2);
  const glow = new THREE.InstancedMesh(glowGeometry, glowMaterial, CAR_COUNT);
  const meshes = [body, cabin, lamps, glow];
  for (const mesh of meshes) {
    mesh.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
    mesh.frustumCulled = false; // Instances orbit outside their initial aggregate bounds.
    mesh.castShadow = false;
    mesh.receiveShadow = false;
    group.add(mesh);
  }

  // Reused matrices and vectors: advance() creates no objects, arrays, or temporary geometry.
  const position = new THREE.Vector3();
  const orientation = new THREE.Quaternion();
  const scale = new THREE.Vector3(1, 1, 1);
  const rootMatrix = new THREE.Matrix4();
  const partMatrix = new THREE.Matrix4();
  const cabinOffset = new THREE.Matrix4().makeTranslation(0, 0.21, -0.12);
  const leftLampOffset = new THREE.Matrix4().makeTranslation(-0.4, 0.06, 1.12);
  const rightLampOffset = new THREE.Matrix4().makeTranslation(0.4, 0.06, 1.12);
  const glowOffset = new THREE.Matrix4().makeRotationX(-Math.PI / 2);
  glowOffset.setPosition(0, -0.2, 0);
  const up = new THREE.Vector3(0, 1, 0);

  const writeMatrices = (): void => {
    for (let index = 0; index < CAR_COUNT; index++) {
      const car = cars[index];
      const cosine = Math.cos(car.angle);
      const sine = Math.sin(car.angle);
      position.set(centerX + cosine * car.radius, car.altitude, centerZ + sine * car.radius);
      // The tapered nose points along the tangent of the current lane direction.
      const tangentX = -sine * Math.sign(car.angularSpeed);
      const tangentZ = cosine * Math.sign(car.angularSpeed);
      orientation.setFromAxisAngle(up, Math.atan2(-tangentX, -tangentZ));
      rootMatrix.compose(position, orientation, scale);
      body.setMatrixAt(index, rootMatrix);
      cabin.setMatrixAt(index, partMatrix.multiplyMatrices(rootMatrix, cabinOffset));
      lamps.setMatrixAt(index * 2, partMatrix.multiplyMatrices(rootMatrix, leftLampOffset));
      lamps.setMatrixAt(index * 2 + 1, partMatrix.multiplyMatrices(rootMatrix, rightLampOffset));
      glow.setMatrixAt(index, partMatrix.multiplyMatrices(rootMatrix, glowOffset));
    }
    for (const mesh of meshes) mesh.instanceMatrix.needsUpdate = true;
  };
  writeMatrices();

  let disposed = false;
  return {
    group,
    advance(dt: number): void {
      if (disposed || !Number.isFinite(dt) || dt <= 0) return;
      const step = Math.min(dt, MAX_FRAME_SECONDS);
      for (const car of cars) {
        car.angle = (car.angle + car.angularSpeed * step + TWO_PI) % TWO_PI;
      }
      writeMatrices();
    },
    dispose(): void {
      if (disposed) return;
      disposed = true;
      group.removeFromParent();
      for (const mesh of meshes) mesh.dispose();
      bodyGeometry.dispose();
      cabinGeometry.dispose();
      lampGeometry.dispose();
      glowGeometry.dispose();
      bodyMaterial.dispose();
      cabinMaterial.dispose();
      lampMaterial.dispose();
      glowMaterial.dispose();
      group.clear();
    },
  };
}
