import * as THREE from 'three';

import type { PodiumPresentationFrame } from './presentation';

/** Two small confetti fountains, instanced in one draw call. Only visible for the winner. */
export class CeremonyEffects {
  readonly group = new THREE.Group();
  private readonly count = 160;
  private readonly dummy = new THREE.Object3D();
  private readonly ribbons = new THREE.InstancedMesh(
    new THREE.PlaneGeometry(0.06, 0.16),
    new THREE.MeshBasicMaterial({ color: 0xffffff, side: THREE.DoubleSide, toneMapped: false }),
    this.count,
  );

  constructor() {
    const colors = [0xf3cd57, 0xffecb3, 0xc9a24a, 0x3f7fb5];
    for (let i = 0; i < this.count; i++) {
      this.ribbons.setColorAt(i, new THREE.Color(colors[i % colors.length]));
    }
    this.ribbons.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
    this.ribbons.frustumCulled = false;
    this.group.add(this.ribbons);
    this.group.visible = false;
  }

  update(frame: PodiumPresentationFrame | null): void {
    this.group.visible = !!frame && (frame.tier === 'gold' || frame.tier === null);
    if (!this.group.visible || !frame) return;
    const clock = frame.tier === 'gold' ? frame.progress * 3.2 : 3.2 + frame.progress * 1.4;
    for (let i = 0; i < this.count; i++) {
      const seed = (i * 0.61803398875) % 1;
      const t = Math.max(0, clock - seed * 0.65);
      const side = i % 2 ? 1 : -1;
      const speed = 3.7 + seed * 2.1;
      this.dummy.position.set(
        side * (2.1 + t * (0.25 + seed * 0.7)) + Math.sin(t * 3 + i) * t * 0.12,
        1.6 + speed * t - 1.35 * t * t,
        -0.8 + ((i % 11) / 11 - 0.5) * t * 2,
      );
      this.dummy.rotation.set(t * 4 + i, t * 3 + seed, t * 2);
      this.dummy.scale.setScalar(t > 0 && this.dummy.position.y > 0.5 ? 1 : 0);
      this.dummy.updateMatrix();
      this.ribbons.setMatrixAt(i, this.dummy.matrix);
    }
    this.ribbons.instanceMatrix.needsUpdate = true;
  }
}
