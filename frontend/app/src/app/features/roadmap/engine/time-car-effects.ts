import * as THREE from 'three';

/** Two draw calls: electric arcs and warm rail sparks, without lights or post-processing. */
export function buildTimeCarEffects(): {
  group: THREE.Group;
  update(time: number, strength: number): void;
  dispose(): void;
} {
  const group = new THREE.Group();
  group.name = 'delorean-time-travel-effects';
  group.visible = false;
  const segments = 24;
  const loops = 7; // Three body arcs and one electric halo around each wheel.
  const arcPositions = new THREE.Float32BufferAttribute(
    new Float32Array(loops * segments * 2 * 3),
    3,
  );
  const arcGeometry = new THREE.BufferGeometry();
  arcGeometry.setAttribute('position', arcPositions);
  const arcColors: number[] = [];
  for (let loop = 0; loop < loops; loop++) {
    const color = new THREE.Color(loop < 3 ? 0x72e5ff : 0xc5f8ff);
    for (let vertex = 0; vertex < segments * 2; vertex++) arcColors.push(color.r, color.g, color.b);
  }
  arcGeometry.setAttribute('color', new THREE.Float32BufferAttribute(arcColors, 3));
  const arcMaterial = new THREE.LineBasicMaterial({
    vertexColors: true,
    transparent: true,
    opacity: 0,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
  });
  const arcs = new THREE.LineSegments(arcGeometry, arcMaterial);
  arcs.raycast = (): void => undefined;
  arcs.frustumCulled = false;
  group.add(arcs);
  const wheelSparkCount = 224;
  const sparkCount = 320;
  const sparkPositions = new THREE.Float32BufferAttribute(new Float32Array(sparkCount * 3), 3);
  const sparkColors: number[] = [];
  for (let i = 0; i < sparkCount; i++) {
    const color = new THREE.Color(i % 6 === 0 ? 0x9df5ff : i % 3 ? 0xffad43 : 0xffedab);
    sparkColors.push(color.r, color.g, color.b);
  }
  const sparkGeometry = new THREE.BufferGeometry();
  sparkGeometry.setAttribute('position', sparkPositions);
  sparkGeometry.setAttribute('color', new THREE.Float32BufferAttribute(sparkColors, 3));
  const sparkMaterial = new THREE.PointsMaterial({
    size: 0.17,
    vertexColors: true,
    transparent: true,
    opacity: 0,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
  });
  const sparks = new THREE.Points(sparkGeometry, sparkMaterial);
  sparks.raycast = (): void => undefined;
  sparks.frustumCulled = false;
  group.add(sparks);
  return {
    group,
    update: (time: number, strength: number): void => {
      group.visible = strength > 0.01;
      if (!group.visible) return;
      arcMaterial.opacity = strength * 0.95;
      sparkMaterial.opacity = strength * 0.95;
      for (let loop = 0; loop < loops; loop++) {
        for (let segment = 0; segment < segments; segment++) {
          for (let end = 0; end < 2; end++) {
            const index = segment + end;
            const angle = (index / segments) * Math.PI * 2;
            const jitter = Math.sin(time * 11 + index * 2.7 + loop) * 0.07;
            let x: number;
            let y: number;
            let z: number;
            if (loop < 3) {
              x = Math.cos(angle) * (2.08 + jitter);
              y = loop < 2 ? 0.73 + Math.sin(angle) * (0.8 + jitter) : 0.75 + jitter;
              z = loop < 2 ? (loop ? 0.94 : -0.94) + jitter : Math.sin(angle) * (1 + jitter);
            } else {
              // Wheel centres match the supplied GLB after normalization to railway scale.
              const wheel = loop - 3;
              const radius = 0.38 + jitter * 0.4;
              x = (wheel < 2 ? -1.4 : 0.95) + Math.cos(angle) * radius;
              y = 0.33 + Math.sin(angle) * radius;
              z = (wheel % 2 ? 1 : -1) * (0.75 + jitter * 0.25);
            }
            arcPositions.setXYZ((loop * segments + segment) * 2 + end, x, y, z);
          }
        }
      }
      for (let i = 0; i < sparkCount; i++) {
        if (i < wheelSparkCount) {
          const wheel = Math.floor(i / 56);
          const age = (time * 1.7 + (i % 56) / 56) % 1;
          sparkPositions.setXYZ(
            i,
            (wheel < 2 ? -1.4 : 0.95) - age * (0.5 + (i % 7) * 0.15),
            0.04 + Math.sin(age * Math.PI) * (0.18 + (i % 7) * 0.035),
            (wheel % 2 ? 0.69 : -0.69) + Math.sin(i * 2.1 + age * 4) * age * 0.1,
          );
        } else {
          const trail = i - wheelSparkCount;
          const age = (time * 1.35 + (trail % 48) / 48) % 1;
          sparkPositions.setXYZ(
            i,
            -1.4 - age * 4.2,
            0.015 + Math.sin(age * Math.PI) * (0.12 + (i % 7) * 0.025),
            (trail < 48 ? -0.68 : 0.68) + Math.sin(i * 2.1 + age * 4) * 0.055,
          );
        }
      }
      arcPositions.needsUpdate = true;
      sparkPositions.needsUpdate = true;
    },
    dispose: (): void => {
      group.removeFromParent();
      arcGeometry.dispose();
      arcMaterial.dispose();
      sparkGeometry.dispose();
      sparkMaterial.dispose();
    },
  };
}
