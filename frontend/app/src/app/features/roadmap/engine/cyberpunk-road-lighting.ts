import * as THREE from 'three';
import { CYBER } from '../domain/world-gen/cyberpunk-kit';
import { NB, key } from '../domain/world-gen/hex-math';
import type { NeonContext } from './cyberpunk-neon';

export interface CyberpunkRoadLighting {
  group: THREE.Group;
  update(x: number, z: number): void;
  setEnabled(enabled: boolean): void;
  dispose(): void;
}

/** Static wayfinding strips and six reusable, shadow-free lights near the player. */
export function buildCyberpunkRoadLighting(c: NeonContext): CyberpunkRoadLighting {
  const group = new THREE.Group();
  group.name = 'cyberpunk-road-guides';
  const roads = new Map(c.layout.roads.map(p => [key(p.q, p.r), p]));
  const segments: [number, number, number, number][] = [];
  for (const [k, p] of roads)
    for (const [dq, dr] of NB) {
      const nk = key(p.q + dq, p.r + dr);
      if (k >= nk || !roads.has(nk)) continue;
      segments.push([...c.ax(p.q, p.r), ...c.ax(p.q + dq, p.r + dr)]);
    }
  const geometries: THREE.BufferGeometry[] = [];
  const stripGeometry = (width: number): THREE.BufferGeometry => {
    const points: number[] = [];
    const vertex = (x: number, z: number): number[] => [
      x,
      c.tileTop + (c.groundHeight?.(x, z) ?? 0) + 0.065,
      z,
    ];
    for (const [ax, az, bx, bz] of segments) {
      const length = Math.hypot(bx - ax, bz - az),
        nx = -(bz - az) / length,
        nz = (bx - ax) / length;
      for (const side of [-1, 1])
        for (let step = 0; step < 5; step++) {
          const a = step / 5,
            b = (step + 1) / 5;
          const at = (t: number, offset: number): number[] =>
            vertex(ax + (bx - ax) * t + nx * offset, az + (bz - az) * t + nz * offset);
          const inner = side * 0.24 - width / 2,
            outer = side * 0.24 + width / 2;
          const p0 = at(a, inner),
            p1 = at(b, inner),
            p2 = at(b, outer),
            p3 = at(a, outer);
          points.push(...p0, ...p1, ...p2, ...p0, ...p2, ...p3);
        }
    }
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(points, 3));
    geometries.push(geometry);
    return geometry;
  };
  const coreMaterial = new THREE.MeshBasicMaterial({
    color: 0xa5f1ff,
    side: THREE.DoubleSide,
    toneMapped: false,
  });
  const glowMaterial = new THREE.MeshBasicMaterial({
    color: 0x36cceb,
    transparent: true,
    opacity: 0.15,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
    side: THREE.DoubleSide,
    toneMapped: false,
  });
  const core = new THREE.Mesh(stripGeometry(0.045), coreMaterial);
  const glow = new THREE.Mesh(stripGeometry(0.18), glowMaterial);
  core.name = 'cyberpunk-path-strips';
  group.add(core, glow);
  const anchors = (c.layout.decor ?? [])
    .filter(d => d.model === CYBER.streetlight)
    .map(d => {
      const [x, z] = c.ax(d.q, d.r);
      return new THREE.Vector3(x, (c.groundHeight?.(x, z) ?? 0) + 1.9, z);
    });
  const lights = Array.from({ length: Math.min(6, anchors.length) }, () => {
    const light = new THREE.PointLight(0x88dfff, 4.5, 9, 1.6);
    light.castShadow = false;
    group.add(light);
    return light;
  });
  let enabled = true,
    disposed = false,
    lastX = 0,
    lastZ = 0;
  const update = (x: number, z: number): void => {
    lastX = x;
    lastZ = z;
    if (!enabled || disposed) return;
    const nearest = [...anchors].sort(
      (a, b) => (a.x - x) ** 2 + (a.z - z) ** 2 - (b.x - x) ** 2 - (b.z - z) ** 2,
    );
    lights.forEach((light, i) => light.position.copy(nearest[i]));
  };
  update(0, 0);
  return {
    group,
    update,
    setEnabled(on): void {
      enabled = on;
      lights.forEach(light => {
        light.visible = on;
      });
      glow.visible = on;
      coreMaterial.color.setHex(on ? 0xa5f1ff : 0x8198ac);
      if (on) update(lastX, lastZ);
    },
    dispose(): void {
      if (disposed) return;
      disposed = true;
      group.removeFromParent();
      geometries.forEach(g => g.dispose());
      coreMaterial.dispose();
      glowMaterial.dispose();
      group.clear();
      lights.length = 0;
      anchors.length = 0;
    },
  };
}
