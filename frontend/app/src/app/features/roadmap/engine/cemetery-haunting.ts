import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';

export interface HauntingAnchor {
  /** Coordinates in the scenery's tile-normalized space, before the parent world scale. */
  x: number;
  z: number;
  yaw: number;
}

/** Reserve the whole motion envelope once: initial-pose bounds clip moving instances at the viewport edge. */
function motionBounds(
  anchors: readonly HauntingAnchor[],
  height: number,
  padding: number,
): THREE.Sphere {
  if (!anchors.length) return new THREE.Sphere(new THREE.Vector3(0, height, 0), 0);
  const bounds = new THREE.Box3();
  for (const anchor of anchors) bounds.expandByPoint(new THREE.Vector3(anchor.x, height, anchor.z));
  return bounds.expandByScalar(padding).getBoundingSphere(new THREE.Sphere());
}
export interface CemeteryHaunting {
  group: THREE.Group;
  update(dt: number, reducedMotion?: boolean): void;
  dispose(): void;
}

/** Small low-poly apparitions, localized ground fog and distant silhouettes; no DOM textures. */
export function buildCemeteryHaunting(
  anchors: readonly HauntingAnchor[],
  cx: number,
  cz: number,
  reach: number,
): CemeteryHaunting {
  const group = new THREE.Group();
  group.name = 'cemetery-haunting';
  const body = new THREE.LatheGeometry(
    [
      new THREE.Vector2(0, -0.45),
      new THREE.Vector2(0.44, -0.45),
      new THREE.Vector2(0.32, -0.1),
      new THREE.Vector2(0.35, 0.22),
      new THREE.Vector2(0.27, 0.48),
      new THREE.Vector2(0, 0.58),
    ],
    10,
  ).toNonIndexed();
  const bodyPosition = body.getAttribute('position');
  for (let i = 0; i < bodyPosition.count; i++) {
    if (bodyPosition.getY(i) < -0.4)
      bodyPosition.setY(
        i,
        bodyPosition.getY(i) +
          Math.sin(Math.atan2(bodyPosition.getZ(i), bodyPosition.getX(i)) * 5) * 0.13,
      );
  }
  const pieces: THREE.BufferGeometry[] = [body];
  for (const x of [-0.12, 0.12]) {
    const eye = new THREE.SphereGeometry(0.06, 5, 4)
      .scale(0.8, 1.25, 0.5)
      .translate(x, 0.25, 0.3)
      .toNonIndexed();
    pieces.push(eye);
  }
  const mouth = new THREE.SphereGeometry(0.055, 5, 4)
    .scale(0.7, 1.25, 0.5)
    .translate(0, 0.05, 0.34)
    .toNonIndexed();
  pieces.push(mouth);
  pieces.forEach((geometry, index) => {
    geometry.deleteAttribute('uv');
    const tint = new THREE.Color(index === 0 ? 0x8af3d6 : 0x142d36);
    const colors = new Float32Array(geometry.getAttribute('position').count * 3);
    for (let i = 0; i < colors.length; i += 3) tint.toArray(colors, i);
    geometry.setAttribute('color', new THREE.BufferAttribute(colors, 3));
  });
  const spiritGeometry = mergeGeometries(pieces);
  pieces.forEach(geometry => geometry.dispose());
  const spirits = new THREE.InstancedMesh(
    spiritGeometry,
    new THREE.MeshBasicMaterial({
      vertexColors: true,
      transparent: true,
      opacity: 0.8,
      depthWrite: false,
    }),
    anchors.length,
  );
  spirits.name = 'cemetery-spirits';
  spirits.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  const pose = new THREE.Object3D();
  // Every pose is derived from local time, so pausing does not accumulate movement to replay later.
  const placeSpirits = (time: number): void => {
    anchors.forEach((anchor, index) => {
      pose.position.set(
        anchor.x + Math.sin(time * 0.4 + index) * 0.1,
        1.2 + Math.sin(time * 0.7 + index * 2) * 0.19,
        anchor.z,
      );
      pose.rotation.set(0, anchor.yaw + Math.sin(time * 0.2 + index) * 0.15, 0);
      pose.scale.setScalar(0.75 + (index % 3) * 0.1);
      pose.updateMatrix();
      spirits.setMatrixAt(index, pose.matrix);
    });
    spirits.instanceMatrix.needsUpdate = true;
  };
  placeSpirits(0);
  spirits.boundingSphere = motionBounds(anchors, 1.2, 1.1);
  group.add(spirits);

  // Soft noise stays local to reserved burial plots; no full-screen overlay obscures encounter markers.
  const fogMaterial = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    side: THREE.DoubleSide,
    uniforms: { uTime: { value: 0 } },
    vertexShader: `
      varying vec2 vUv;
      void main() {
        vUv = uv;
        gl_Position = projectionMatrix * modelViewMatrix * instanceMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: `
      varying vec2 vUv;
      uniform float uTime;
      float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
      float noise(vec2 p) {
        vec2 i = floor(p), f = fract(p); f = f*f*(3.0-2.0*f);
        return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);
      }
      void main() {
        vec2 p = vUv * 2.0 - 1.0;
        float edge = 1.0 - smoothstep(0.3, 1.0, length(p));
        vec2 drift = vec2(uTime * 0.025, -uTime * 0.012);
        float n = noise(vUv * 5.0 + drift) * 0.65 + noise(vUv * 12.0 - drift) * 0.35;
        gl_FragColor = vec4(0.42, 0.68, 0.67, edge * n * 0.36);
      }`,
  });
  const fog = new THREE.InstancedMesh(
    new THREE.PlaneGeometry(1, 1),
    fogMaterial,
    anchors.length * 2,
  );
  fog.name = 'cemetery-ground-fog';
  anchors.forEach((anchor, index) => {
    for (let layer = 0; layer < 2; layer++) {
      pose.position.set(anchor.x, 0.12 + layer * 0.22, anchor.z);
      pose.rotation.set(-Math.PI / 2, 0, index * 1.7 + layer);
      pose.scale.set(4.6, 3.5, 1);
      pose.updateMatrix();
      fog.setMatrixAt(index * 2 + layer, pose.matrix);
    }
  });
  fog.computeBoundingSphere();
  group.add(fog);

  const batGeometry = new THREE.BufferGeometry();
  batGeometry.setAttribute(
    'position',
    new THREE.Float32BufferAttribute(
      [
        0, 0, 0, -0.65, 0.25, 0, -0.42, -0.16, 0, 0, 0, 0, -0.42, -0.16, 0, -0.18, -0.08, 0, 0, 0,
        0, 0.42, -0.16, 0, 0.65, 0.25, 0, 0, 0, 0, 0.18, -0.08, 0, 0.42, -0.16, 0,
      ],
      3,
    ),
  );
  const bats = new THREE.InstancedMesh(
    batGeometry,
    new THREE.MeshBasicMaterial({ color: 0x111d29, side: THREE.DoubleSide }),
    Math.min(anchors.length * 2, 16),
  );
  bats.name = 'cemetery-bats';
  bats.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  const placeBats = (time: number): void => {
    for (let i = 0; i < bats.count; i++) {
      const anchor = anchors[i % anchors.length];
      const phase = time * 0.25 + i * 2.4;
      pose.position.set(
        anchor.x + Math.cos(phase) * 1.3,
        4.2 + (i % 3) * 0.5 + Math.sin(phase) * 0.15,
        anchor.z + Math.sin(phase) * 1.3,
      );
      pose.rotation.set(0.3, -phase, Math.sin(time * 4 + i) * 0.2);
      pose.scale.set(0.45, 0.35 + Math.abs(Math.sin(time * 4 + i)) * 0.6, 0.45);
      pose.updateMatrix();
      bats.setMatrixAt(i, pose.matrix);
    }
    bats.instanceMatrix.needsUpdate = true;
  };
  placeBats(0);
  // Padding includes the orbit, wing span and vertical bob, rather than only the starting formation.
  bats.boundingSphere = motionBounds(anchors, 4.7, 2);
  group.add(bats);

  const moon = new THREE.Mesh(
    new THREE.IcosahedronGeometry(3, 2),
    // The moon is a sky landmark, not a surface inside the cemetery's ground haze.
    new THREE.MeshBasicMaterial({ color: 0xc1d5d2, fog: false }),
  );
  moon.name = 'cemetery-moon';
  moon.position.set(cx + reach * 0.85, reach * 0.5, cz - reach * 0.3);
  group.add(moon);
  let time = 0,
    disposed = false;
  return {
    group,
    update(dt, reducedMotion = false): void {
      if (disposed || !group.visible || reducedMotion) return;
      // Clamp a stalled browser frame to keep the atmosphere from jumping after tab suspension.
      time += Math.min(dt, 0.1);
      placeSpirits(time);
      placeBats(time);
      fogMaterial.uniforms['uTime'].value = time;
    },
    dispose(): void {
      if (disposed) return;
      disposed = true;
      group.removeFromParent();
      // InstancedMesh.dispose releases instance buffers in addition to the geometry/material resources.
      for (const mesh of [spirits, fog, bats, moon]) {
        mesh.geometry.dispose();
        mesh.material.dispose();
        if (mesh instanceof THREE.InstancedMesh) mesh.dispose();
      }
      group.clear();
    },
  };
}
