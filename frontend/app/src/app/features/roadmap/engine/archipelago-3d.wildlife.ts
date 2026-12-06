import * as THREE from 'three';

import type { Dolphin, Seagull, SplashRing, Whale } from './archipelago-3d.models';

const DOLPHIN_CURVE_1 = new THREE.CatmullRomCurve3(
  [
    new THREE.Vector3(0, 0, -28), // North pass
    new THREE.Vector3(26, 0, -28), // Toward the northeast
    new THREE.Vector3(42, 0, -25), // Corner 1: Northeast (top right)
    new THREE.Vector3(44, 0, 0), // East coast
    new THREE.Vector3(42, 0, 25), // Corner 2: Southeast (bottom right)
    new THREE.Vector3(24, 0, 28), // Southeast bay
    new THREE.Vector3(0, 0, 28), // South pass
    new THREE.Vector3(0, 0, 6), // Entrance to the central south trench
    new THREE.Vector3(-3, 0, -8), // Central north trench
  ],
  true,
  'centripetal',
);

const DOLPHIN_CURVE_2 = new THREE.CatmullRomCurve3(
  [
    new THREE.Vector3(0, 0, 28), // South pass
    new THREE.Vector3(-26, 0, 28), // Toward the southwest
    new THREE.Vector3(-42, 0, 25), // Corner 3: Southwest (bottom left)
    new THREE.Vector3(-44, 0, 0), // West coast
    new THREE.Vector3(-42, 0, -25), // Corner 4: Northwest (top left)
    new THREE.Vector3(-24, 0, -28), // Northwest bay
    new THREE.Vector3(0, 0, -28), // North pass
    new THREE.Vector3(3, 0, -8), // Central north trench
    new THREE.Vector3(0, 0, 6), // Central south trench
  ],
  true,
  'centripetal',
);

type WaveHeight = (x: number, z: number, t: number) => number;

/**
 * Seagulls, dolphins and the whale of the archipelago: meshes, animation state and per-frame
 * update. It owns the wildlife group, so the engine only has to call `setup`, `update` and
 * `dispose` while it builds the rest of the scene.
 */
export class ArchipelagoWildlife {
  private group!: THREE.Group;
  private seagulls: Seagull[] = [];
  dolphins: Dolphin[] = [];
  private splashRings: SplashRing[] = [];
  whale: Whale | null = null;
  private mixers: THREE.AnimationMixer[] = [];

  constructor(
    private readonly scene: THREE.Scene,
    private readonly waveHeight: WaveHeight,
  ) {}

  private createSeagullMesh(): { group: THREE.Group; wingL: THREE.Group; wingR: THREE.Group } {
    const group = new THREE.Group();

    const bodyMat = new THREE.MeshStandardMaterial({
      color: 0xf8fafc,
      roughness: 0.7,
      flatShading: true,
    });
    const beakMat = new THREE.MeshStandardMaterial({
      color: 0xf59e0b,
      roughness: 0.6,
      flatShading: true,
    });
    const wingTipMat = new THREE.MeshStandardMaterial({
      color: 0x1e293b,
      roughness: 0.8,
      flatShading: true,
    });

    // Fuselage
    const bodyGeom = new THREE.ConeGeometry(0.18, 0.95, 4);
    bodyGeom.rotateX(-Math.PI / 2);
    const body = new THREE.Mesh(bodyGeom, bodyMat);
    body.castShadow = true;
    group.add(body);

    // Yellow beak
    const beakGeom = new THREE.ConeGeometry(0.07, 0.32, 4);
    beakGeom.rotateX(-Math.PI / 2);
    const beak = new THREE.Mesh(beakGeom, beakMat);
    beak.position.set(0, 0.02, 0.58);
    group.add(beak);

    // Tail
    const tailGeom = new THREE.BoxGeometry(0.25, 0.02, 0.35);
    const tail = new THREE.Mesh(tailGeom, wingTipMat);
    tail.position.set(0, 0.03, -0.48);
    group.add(tail);

    // Left wing with pivot at the root
    const wingL = new THREE.Group();
    wingL.position.set(-0.12, 0.06, 0.05);

    const wingBladeGeomL = new THREE.BoxGeometry(0.85, 0.025, 0.3);
    const wingBladeL = new THREE.Mesh(wingBladeGeomL, bodyMat);
    wingBladeL.position.set(-0.42, 0, 0);
    wingBladeL.castShadow = true;
    wingL.add(wingBladeL);

    const tipGeomL = new THREE.BoxGeometry(0.24, 0.026, 0.22);
    const tipL = new THREE.Mesh(tipGeomL, wingTipMat);
    tipL.position.set(-0.84, 0, -0.04);
    wingL.add(tipL);

    group.add(wingL);

    // Right wing with pivot at the root
    const wingR = new THREE.Group();
    wingR.position.set(0.12, 0.06, 0.05);

    const wingBladeGeomR = new THREE.BoxGeometry(0.85, 0.025, 0.3);
    const wingBladeR = new THREE.Mesh(wingBladeGeomR, bodyMat);
    wingBladeR.position.set(0.42, 0, 0);
    wingBladeR.castShadow = true;
    wingR.add(wingBladeR);

    const tipGeomR = new THREE.BoxGeometry(0.24, 0.026, 0.22);
    const tipR = new THREE.Mesh(tipGeomR, wingTipMat);
    tipR.position.set(0.84, 0, -0.04);
    wingR.add(tipR);

    group.add(wingR);

    return { group, wingL, wingR };
  }

  private createProceduralFin(width: number, height: number, material: THREE.Material): THREE.Mesh {
    const shape = new THREE.Shape();
    shape.moveTo(-width * 0.5, 0);
    shape.quadraticCurveTo(-width * 0.32, height * 0.62, 0, height);
    shape.quadraticCurveTo(width * 0.1, height * 0.48, width * 0.5, 0);
    shape.quadraticCurveTo(width * 0.05, -height * 0.12, -width * 0.5, 0);
    const mesh = new THREE.Mesh(new THREE.ShapeGeometry(shape), material);
    mesh.castShadow = true;
    return mesh;
  }

  private createProceduralDolphin(size: number): THREE.Group {
    const dolphin = new THREE.Group();
    dolphin.name = 'procedural-dolphin';
    const skin = new THREE.MeshStandardMaterial({ color: 0x4d8290, roughness: 0.38 });
    const belly = new THREE.MeshStandardMaterial({ color: 0xc6d7d4, roughness: 0.48 });
    const fin = new THREE.MeshStandardMaterial({ color: 0x376574, roughness: 0.42 });
    const addEllipsoid = (
      material: THREE.Material,
      dimensions: THREE.Vector3,
      position: THREE.Vector3,
    ): THREE.Mesh => {
      const mesh = new THREE.Mesh(new THREE.SphereGeometry(1, 16, 12), material);
      mesh.scale.copy(dimensions);
      mesh.position.copy(position);
      mesh.castShadow = true;
      mesh.receiveShadow = true;
      dolphin.add(mesh);
      return mesh;
    };

    addEllipsoid(skin, new THREE.Vector3(0.43, 0.38, 1.15), new THREE.Vector3(0, 0, 0));
    addEllipsoid(belly, new THREE.Vector3(0.34, 0.2, 0.83), new THREE.Vector3(0, -0.15, 0.08));
    addEllipsoid(skin, new THREE.Vector3(0.2, 0.16, 0.48), new THREE.Vector3(0, 0.04, 1.0));

    const dorsalFin = this.createProceduralFin(0.48, 0.62, fin);
    dorsalFin.position.set(0, 0.28, -0.12);
    dolphin.add(dorsalFin);

    for (const side of [-1, 1]) {
      const pectoralFin = this.createProceduralFin(0.48, 0.74, fin);
      pectoralFin.position.set(side * 0.28, -0.08, 0.28);
      pectoralFin.rotation.set(-Math.PI / 2, 0, side * 0.38);
      dolphin.add(pectoralFin);

      const tailFluke = this.createProceduralFin(0.58, 0.46, fin);
      tailFluke.position.set(side * 0.12, 0.02, -1.02);
      tailFluke.rotation.z = side * 0.68;
      dolphin.add(tailFluke);
    }

    dolphin.scale.setScalar(size);
    return dolphin;
  }

  private createProceduralWhale(): {
    group: THREE.Group;
    spoutGroup: THREE.Group;
    spoutParticles: THREE.Mesh[];
  } {
    const whale = new THREE.Group();
    whale.name = 'procedural-whale';
    const skin = new THREE.MeshStandardMaterial({ color: 0x344f68, roughness: 0.46 });
    const belly = new THREE.MeshStandardMaterial({ color: 0x9baeb7, roughness: 0.55 });
    const fin = new THREE.MeshStandardMaterial({ color: 0x263d53, roughness: 0.48 });
    const body = new THREE.Mesh(new THREE.SphereGeometry(1, 24, 16), skin);
    body.scale.set(1.48, 0.86, 2.55);
    body.castShadow = true;
    body.receiveShadow = true;
    whale.add(body);

    const underside = new THREE.Mesh(new THREE.SphereGeometry(1, 20, 12), belly);
    underside.scale.set(1.2, 0.42, 1.9);
    underside.position.set(0, -0.46, 0.08);
    whale.add(underside);

    const dorsalFin = this.createProceduralFin(0.82, 0.9, fin);
    dorsalFin.position.set(0, 0.66, -0.15);
    whale.add(dorsalFin);

    for (const side of [-1, 1]) {
      const flipper = new THREE.Mesh(new THREE.SphereGeometry(1, 12, 8), fin);
      flipper.scale.set(0.34, 0.16, 0.95);
      flipper.position.set(side * 1.16, -0.24, 0.55);
      flipper.rotation.y = side * -0.18;
      whale.add(flipper);
    }

    const tailStem = new THREE.Mesh(new THREE.SphereGeometry(1, 12, 8), skin);
    tailStem.scale.set(0.32, 0.3, 0.72);
    tailStem.position.z = -2.32;
    whale.add(tailStem);

    const tailFluke = new THREE.Shape();
    tailFluke.moveTo(0, 0);
    tailFluke.quadraticCurveTo(-0.75, 0.12, -1.3, 0.88);
    tailFluke.quadraticCurveTo(-0.68, 0.78, 0, 0.34);
    tailFluke.quadraticCurveTo(0.68, 0.78, 1.3, 0.88);
    tailFluke.quadraticCurveTo(0.75, 0.12, 0, 0);
    const tailMesh = new THREE.Mesh(new THREE.ShapeGeometry(tailFluke), fin);
    tailMesh.position.set(0, 0.05, -2.78);
    whale.add(tailMesh);

    const spoutGroup = new THREE.Group();
    spoutGroup.name = 'whale-spout';
    spoutGroup.position.set(0, 0.76, 1.2);
    spoutGroup.visible = false;
    const spoutParticles: THREE.Mesh[] = [];
    const particleGeometry = new THREE.TetrahedronGeometry(0.18);
    const particleMaterial = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.88,
    });
    for (let i = 0; i < 20; i++) {
      const particle = new THREE.Mesh(particleGeometry, particleMaterial.clone());
      spoutGroup.add(particle);
      spoutParticles.push(particle);
    }
    whale.add(spoutGroup);

    return { group: whale, spoutGroup, spoutParticles };
  }

  private spawnSplashRing(x: number, z: number, maxScale = 2.0): void {
    const ringGeom = new THREE.RingGeometry(0.25, 0.45, 16);
    ringGeom.rotateX(-Math.PI / 2);
    const ringMat = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.82,
      side: THREE.DoubleSide,
      depthWrite: false,
    });
    const mesh = new THREE.Mesh(ringGeom, ringMat);
    mesh.position.set(x, 0.28, z);
    this.group.add(mesh);
    this.splashRings.push({ mesh, life: 0, maxLife: 0.95, maxScale });
  }

  setup(): void {
    this.group = new THREE.Group();
    this.group.name = 'wildlife';
    this.scene.add(this.group);

    // 1. Seagulls (4 birds in slow, serene and majestic orbital flight)
    const seagullConfigs = [
      { cx: -10, cz: -8, r: 14, alt: 11.2, speed: 0.18, angle: 0.0, phase: 0.0 },
      { cx: -6, cz: -14, r: 17, alt: 12.5, speed: 0.16, angle: 2.2, phase: 1.3 },
      { cx: 8, cz: 10, r: 15, alt: 11.8, speed: 0.19, angle: 1.1, phase: 2.5 },
      { cx: 12, cz: 6, r: 18, alt: 13.2, speed: 0.15, angle: 4.0, phase: 3.8 },
    ];

    this.seagulls = seagullConfigs.map(cfg => {
      const g = this.createSeagullMesh();
      this.group.add(g.group);
      return {
        group: g.group,
        wingL: g.wingL,
        wingR: g.wingR,
        orbitCenter: new THREE.Vector2(cfg.cx, cfg.cz),
        orbitRadius: cfg.r,
        speed: cfg.speed,
        altitude: cfg.alt,
        angle: cfg.angle,
        phase: cfg.phase,
      };
    });

    const leadDolphin = this.createProceduralDolphin(1);
    const companionDolphin = this.createProceduralDolphin(0.92);
    this.group.add(leadDolphin, companionDolphin);
    this.dolphins = [
      {
        group: leadDolphin,
        curve: DOLPHIN_CURVE_1,
        progress: 0.05,
        speed: 6.8 / 197.0,
        timer: 2.0,
        cycleDuration: 11.5,
        jumpDuration: 2.2,
        submergedDuration: 9.3,
        isLead: true,
      },
      {
        group: companionDolphin,
        curve: DOLPHIN_CURVE_2,
        progress: 0.55,
        speed: 6.4 / 197.0,
        timer: 8.5,
        cycleDuration: 13.8,
        jumpDuration: 2.2,
        submergedDuration: 11.6,
        isLead: false,
      },
    ];

    const whale = this.createProceduralWhale();
    this.group.add(whale.group);
    this.whale = {
      ...whale,
      baseX: 0,
      baseZ: -2,
      heading: 0,
      cycleTimer: 0,
    };
  }

  update(t: number, dt: number): void {
    // 0. Update skeletal animation mixers (Dolphin and whale Swim)
    for (const mixer of this.mixers) {
      mixer.update(dt);
    }

    // A. Seagulls: Slow and serene flight with 75% smooth gliding
    for (const g of this.seagulls) {
      g.angle += g.speed * dt;
      const x = g.orbitCenter.x + Math.cos(g.angle) * g.orbitRadius;
      const z = g.orbitCenter.y + Math.sin(g.angle) * g.orbitRadius;
      const y = g.altitude + Math.sin(t * 0.6 + g.phase) * 0.35;

      g.group.position.set(x, y, z);
      const tangentX = -Math.sin(g.angle);
      const tangentZ = Math.cos(g.angle);
      g.group.rotation.y = Math.atan2(tangentX, tangentZ);
      g.group.rotation.z = -0.12;

      // Glide most of the time, soft and slow flapping
      const glideSignal = Math.sin(t * 0.6 + g.phase);
      if (glideSignal > 0.05) {
        g.wingL.rotation.z = 0.08;
        g.wingR.rotation.z = -0.08;
      } else {
        const flap = Math.sin(t * 2.8 + g.phase) * 0.32;
        g.wingL.rotation.z = flap;
        g.wingR.rotation.z = -flap;
      }
    }

    // B. Dolphins: Wide navigation across the 4 corners and desynchronized fluid arc jumps
    for (const d of this.dolphins) {
      d.progress = (d.progress + d.speed * dt) % 1.0;
      const pt = d.curve.getPointAt(d.progress);
      const tangent = d.curve.getTangentAt(d.progress);
      const heading = Math.atan2(tangent.x, tangent.z);

      const waveH = this.waveHeight(pt.x, pt.z, t);

      d.timer = (d.timer + dt) % d.cycleDuration;

      if (d.timer >= d.submergedDuration) {
        // In the air: majestic arched parabolic jump with a long range
        const p = (d.timer - d.submergedDuration) / d.jumpDuration;
        const jumpH = Math.sin(p * Math.PI) * 2.85;
        const y = 0.2 + waveH + jumpH;

        d.group.position.set(pt.x, y, pt.z);
        d.group.rotation.y = heading;

        // Arched pitch that faithfully follows the parabolic trajectory:
        // - Takeoff: rises with the head tilted toward the sky (~ -41°)
        // - Zenith (p = 0.5): body perfectly horizontal
        // - Re-entry (p = 1.0): enters cleanly head-first in a dive (~ +41°)
        const pitch = -Math.cos(p * Math.PI) * 0.72;
        d.group.rotation.x = pitch;

        if (p > 0.03 && p < 0.07) {
          this.spawnSplashRing(pt.x, pt.z, 2.2);
        } else if (p > 0.93 && p < 0.97) {
          this.spawnSplashRing(pt.x, pt.z, 2.2);
        }
      } else {
        // Fluid submerged navigation under the water
        d.group.position.set(pt.x, -0.65 + waveH * 0.4, pt.z);
        d.group.rotation.y = heading;
        d.group.rotation.x = 0;
      }
    }

    // C. Whale: Majestic dive, double spout and giant tail fin toward the sky
    if (this.whale) {
      this.whale.cycleTimer = (this.whale.cycleTimer + dt) % 24;
      const c = this.whale.cycleTimer;

      const wx = this.whale.baseX + Math.sin(t * 0.12) * 3.5;
      const wz = this.whale.baseZ + Math.cos(t * 0.12) * 6.5;
      this.whale.group.position.x = wx;
      this.whale.group.position.z = wz;

      const velX = Math.cos(t * 0.12) * 3.5;
      const velZ = -Math.sin(t * 0.12) * 6.5;
      this.whale.group.rotation.y = Math.atan2(velX, velZ);

      const waveH = this.waveHeight(wx, wz, t);

      if (c < 9.0) {
        // Submerged in the abyss
        this.whale.group.position.y = -2.8;
        this.whale.group.rotation.x = 0;
        this.whale.spoutGroup.visible = false;
      } else if (c < 12.0) {
        // Gentle emergence cutting through the waves
        const progress = (c - 9.0) / 3.0;
        this.whale.group.position.y = -2.8 + progress * (0.36 + waveH - -2.8);
        this.whale.group.rotation.x = -(1 - progress) * 0.16;
        this.whale.spoutGroup.visible = false;
      } else if (c < 15.5) {
        // Blowhole steam jet
        const spoutProg = (c - 12.0) / 3.5;
        this.whale.group.position.y = 0.36 + waveH;
        this.whale.group.rotation.x = 0.0;

        this.whale.spoutGroup.visible = true;
        for (let i = 0; i < this.whale.spoutParticles.length; i++) {
          const p = this.whale.spoutParticles[i];
          const partOffset = i / this.whale.spoutParticles.length;
          const pLife = (spoutProg * 4.0 + partOffset) % 1.0;
          const py = pLife * 4.6;
          // Double V-shaped spout
          const side = i % 2 === 0 ? -1 : 1;
          const spreadX = side * (0.12 + pLife * 0.6) + Math.sin(i * 1.4) * 0.12;
          const spreadZ = pLife * 0.3 * Math.cos(i);
          p.position.set(spreadX, py, spreadZ);
          const s = (1.0 - pLife * 0.35) * (0.9 + 0.4 * Math.sin(i));
          p.scale.set(s, s * 1.4, s);
          (p.material as THREE.MeshBasicMaterial).opacity = Math.max(
            0,
            0.88 * (1.0 - pLife * pLife),
          );
        }

        if (spoutProg < 0.05) {
          this.spawnSplashRing(wx, wz, 3.8);
        }
      } else if (c < 19.5) {
        // Dive: head down and tail rises when submerging
        this.whale.spoutGroup.visible = false;
        const diveProg = (c - 15.5) / 4.0;
        this.whale.group.position.y = 0.36 + waveH - diveProg * 3.2;
        // Head points downward
        this.whale.group.rotation.x = 0.32 * Math.sin(diveProg * Math.PI);

        if (diveProg > 0.48 && diveProg < 0.54) {
          this.spawnSplashRing(wx, wz - 1.8, 3.2);
        }
      } else {
        this.whale.group.position.y = -2.8;
        this.whale.group.rotation.x = 0;
        this.whale.spoutGroup.visible = false;
      }
    }

    // D. Foam rings
    for (let i = this.splashRings.length - 1; i >= 0; i--) {
      const ring = this.splashRings[i];
      ring.life += dt;
      const prog = ring.life / ring.maxLife;

      if (prog >= 1.0) {
        this.group.remove(ring.mesh);
        ring.mesh.geometry.dispose();
        (ring.mesh.material as THREE.Material).dispose();
        this.splashRings.splice(i, 1);
      } else {
        const scale = 1.0 + prog * ring.maxScale;
        ring.mesh.scale.set(scale, scale, scale);
        (ring.mesh.material as THREE.MeshBasicMaterial).opacity = (1.0 - prog) * 0.82;
      }
    }
  }

  /** Removes the wildlife group and frees every geometry, material and mixer it created. */
  dispose(): void {
    if (this.group) {
      disposeTree(this.group);
      this.group.clear();
      this.scene?.remove(this.group);
    }
    for (const mixer of this.mixers) {
      mixer.stopAllAction();
      mixer.uncacheRoot(mixer.getRoot());
    }
    this.mixers = [];
    this.seagulls = [];
    this.dolphins.length = 0;
    this.whale = null;
    this.splashRings = [];
  }
}

/** Frees the geometries and materials of every mesh under `root`. */
function disposeTree(root: THREE.Object3D): void {
  root.traverse(obj => {
    if (!(obj instanceof THREE.Mesh)) return;
    const mesh = obj as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
    mesh.geometry?.dispose();
    if (Array.isArray(mesh.material)) {
      mesh.material.forEach(m => m.dispose());
    } else {
      mesh.material?.dispose();
    }
  });
}
