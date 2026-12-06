import * as THREE from 'three';

/** Small, unlit readiness marker: no lights, textures or shadow-map work. */
export class RewardChestAura {
  readonly root = new THREE.Group();
  readonly ring = new THREE.Mesh(
    new THREE.RingGeometry(0.92, 1.02, 48),
    new THREE.MeshBasicMaterial({
      color: 0xffd740,
      side: THREE.DoubleSide,
      transparent: true,
      opacity: 0.95,
      depthWrite: false,
    }),
  );
  readonly glow = new THREE.Mesh(
    new THREE.CylinderGeometry(0.8, 1.06, 1.6, 24, 1, true),
    new THREE.ShaderMaterial({
      uniforms: { color: { value: new THREE.Color(0xffd740) } },
      vertexShader: `varying float height;
        void main() {
          height = (position.y + 0.8) / 1.6;
          gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
        }`,
      fragmentShader: `uniform vec3 color; varying float height;
        void main() {
          gl_FragColor = vec4(color, 0.14 * pow(1.0 - height, 2.0));
          #include <tonemapping_fragment>
          #include <colorspace_fragment>
        }`,
      side: THREE.DoubleSide,
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
    }),
  );
  readonly particles: THREE.Points<THREE.BufferGeometry, THREE.PointsMaterial>;
  private animated = false;
  private time = 0;

  constructor() {
    this.ring.rotation.x = -Math.PI / 2;
    this.ring.position.y = 0.025;
    this.glow.position.y = 0.8;
    const positions = new Float32Array(12 * 3);
    for (let i = 0; i < 12; i++) {
      const angle = i * 2.39996;
      positions[i * 3] = Math.cos(angle) * 0.8;
      positions[i * 3 + 1] = (i / 12) * 1.8;
      positions[i * 3 + 2] = Math.sin(angle) * 0.8;
    }
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
    this.particles = new THREE.Points(
      geometry,
      new THREE.PointsMaterial({
        color: 0xffe889,
        size: 0.055,
        transparent: true,
        opacity: 0.85,
        depthWrite: false,
        blending: THREE.AdditiveBlending,
      }),
    );
    this.root.add(this.ring, this.glow, this.particles);
    this.setState(false, true, false);
  }

  setState(available: boolean, effects: boolean, reducedMotion: boolean): void {
    this.root.visible = available;
    this.animated = available && effects && !reducedMotion;
    this.glow.visible = this.animated;
    this.particles.visible = this.animated;
    this.ring.scale.setScalar(1);
  }

  update(dt: number): void {
    if (!this.animated) return;
    this.time += dt;
    this.ring.scale.setScalar(1 + Math.sin(this.time * 2) * 0.025);
    const position = this.particles.geometry.getAttribute('position');
    for (let i = 0; i < position.count; i++) {
      position.setY(i, ((i / position.count) * 1.8 + this.time * 0.28) % 1.8);
    }
    position.needsUpdate = true;
  }

  dispose(): void {
    this.root.removeFromParent();
    for (const object of [this.ring, this.glow, this.particles]) {
      object.geometry.dispose();
      object.material.dispose();
    }
  }
}
