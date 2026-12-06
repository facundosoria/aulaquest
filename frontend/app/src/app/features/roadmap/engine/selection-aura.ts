import * as THREE from 'three';

export const SELECTION_GOLD = 0xf6ce65;

/** A low golden energy envelope follows the coast, leaving the centre and buildings clear. */
export function addSelectionAura(
  group: THREE.Group,
  radius: number,
  radiusAt: (angle: number) => number = () => radius,
): void {
  for (const outer of [false, true]) {
    const segments = 96;
    const levels = 8;
    const positions: number[] = [];
    const uvs: number[] = [];
    const indices: number[] = [];
    for (let row = 0; row <= levels; row++) {
      const height = row / levels;
      for (let column = 0; column <= segments; column++) {
        const angle = (column / segments) * Math.PI * 2;
        const crown = 3.4 + 0.12 * Math.sin(angle * 3) + 0.08 * Math.sin(angle * 5);
        const distance = radiusAt(angle) + (outer ? 1.45 : 0.5) + height * height * 0.9;
        positions.push(
          Math.cos(angle) * distance,
          0.32 + height * crown * (outer ? 0.8 : 1),
          Math.sin(angle) * distance,
        );
        uvs.push(column / segments, height);
        if (row < levels && column < segments) {
          const current = row * (segments + 1) + column;
          indices.push(
            current,
            current + 1,
            current + segments + 1,
            current + 1,
            current + segments + 2,
            current + segments + 1,
          );
        }
      }
    }
    const shellGeometry = new THREE.BufferGeometry();
    shellGeometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
    shellGeometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
    shellGeometry.setIndex(indices);
    const shellMaterial = new THREE.ShaderMaterial({
      uniforms: {
        uTime: { value: 0 },
        uMotion: { value: 1 },
        uOpacity: { value: outer ? 0.45 : 0.88 },
        uGold: { value: new THREE.Color(0xffc43d) },
        uAmber: { value: new THREE.Color(0xff790f) },
      },
      vertexShader: `
        varying vec2 vUv;
        uniform float uTime;
        uniform float uMotion;
        void main() {
          vUv = uv;
          vec3 transformed = position;
          float ripple = sin(uv.x * 75.398 - uTime * 3.0) * 0.09 * uv.y * uMotion;
          transformed.xz *= 1.0 + ripple * 0.12;
          transformed.y += ripple;
          gl_Position = projectionMatrix * modelViewMatrix * vec4(transformed, 1.0);
        }
      `,
      fragmentShader: `
        varying vec2 vUv;
        uniform float uTime;
        uniform float uMotion;
        uniform float uOpacity;
        uniform vec3 uGold;
        uniform vec3 uAmber;
        void main() {
          float streak = pow(0.5 + 0.5 * sin(vUv.x * 150.796 + sin(vUv.y * 8.0 - uTime * 3.0 * uMotion)), 4.0);
          float rise = 0.8 + 0.2 * sin(vUv.y * 18.0 - uTime * 4.0 * uMotion);
          float fade = pow(1.0 - vUv.y, 0.85);
          float alpha = fade * (0.55 + streak * 0.45) * rise * uOpacity;
          vec3 color = mix(uAmber, uGold, 0.35 + streak * 0.65);
          gl_FragColor = vec4(color, alpha);
          #include <colorspace_fragment>
        }
      `,
      transparent: true,
      side: THREE.DoubleSide,
      depthWrite: false,
      blending: THREE.NormalBlending,
    });
    const shell = new THREE.Mesh(shellGeometry, shellMaterial);
    shell.name = 'selection-aura-shell';
    group.add(shell);
  }
}

export function animateSelectionAura(
  group: THREE.Group,
  time: number,
  reducedMotion: boolean,
): void {
  for (const shell of group.children) {
    if (shell.name !== 'selection-aura-shell') continue;
    const material = (shell as THREE.Mesh<THREE.BufferGeometry, THREE.ShaderMaterial>).material;
    material.uniforms['uTime'].value = reducedMotion ? 0 : time;
    material.uniforms['uMotion'].value = reducedMotion ? 0 : 1;
  }
}
