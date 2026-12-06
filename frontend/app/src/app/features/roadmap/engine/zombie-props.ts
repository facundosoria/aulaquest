import * as THREE from 'three';

/**
 * Procedural props of the zombie biome that no asset pack ships: wrecked cars (some burning),
 * dead trees and fallen trunks. They are built from primitives so they cost no downloads, and
 * take a `rand` so the backdrop can stay deterministic while loose decor uses `Math.random`.
 */

export type Rand = () => number;

/** Small deterministic PRNG (mulberry32): same seed, same sequence. */
export function seededRand(seed: number): Rand {
  let a = seed >>> 0;
  return (): number => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

let smokeTexture: THREE.CanvasTexture | null = null;

function softPuff(): THREE.CanvasTexture {
  if (smokeTexture) return smokeTexture;
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 64;
  const ctx = canvas.getContext('2d');
  if (ctx) {
    const g = ctx.createRadialGradient(32, 32, 2, 32, 32, 30);
    g.addColorStop(0, 'rgba(255,255,255,0.9)');
    g.addColorStop(1, 'rgba(255,255,255,0)');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, 64, 64);
  }
  smokeTexture = new THREE.CanvasTexture(canvas);
  return smokeTexture;
}

/** Releases the shared smoke puff texture; the next fire with smoke draws it again. */
export function disposeSmokeTexture(): void {
  smokeTexture?.dispose();
  smokeTexture = null;
}

/**
 * Fire made of additive cones, rising sparks and (optionally) smoke and a warm point light.
 * The meshes carry `userData` flags (`flame`, `sparks`, `smoke`) the engine animates.
 */
export function buildFire(scale: number, withLight: boolean, withSmoke: boolean): THREE.Group {
  const g = new THREE.Group();
  const defs: [number, number, number][] = [
    [0.55, 0.2, 0xff5a14],
    [0.42, 0.15, 0xff9a1f],
    [0.3, 0.1, 0xffe27a],
  ];
  for (const [h, r, color] of defs) {
    const flame = new THREE.Mesh(
      new THREE.ConeGeometry(r * scale, h * scale, 7, 1, true),
      new THREE.MeshBasicMaterial({
        color,
        transparent: true,
        opacity: 0.85,
        blending: THREE.AdditiveBlending,
        depthWrite: false,
        side: THREE.DoubleSide,
      }),
    );
    flame.position.y = (h * scale) / 2;
    flame.userData['flame'] = true;
    g.add(flame);
  }
  if (withLight) {
    const light = new THREE.PointLight(0xff8a2a, 7, 11, 1.6);
    light.position.y = 0.7 * scale;
    g.add(light);
  }
  const sparkGeo = new THREE.BufferGeometry();
  const sp = new Float32Array(14 * 3);
  for (let i = 0; i < 14; i++) {
    sp[i * 3] = (Math.random() - 0.5) * 0.3 * scale;
    sp[i * 3 + 1] = (0.45 + Math.random() * 1.7) * scale;
    sp[i * 3 + 2] = (Math.random() - 0.5) * 0.3 * scale;
  }
  sparkGeo.setAttribute('position', new THREE.BufferAttribute(sp, 3));
  const sparks = new THREE.Points(
    sparkGeo,
    new THREE.PointsMaterial({
      color: 0xffc04a,
      size: 0.07 * scale,
      transparent: true,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    }),
  );
  sparks.userData['sparks'] = true;
  sparks.userData['scale'] = scale;
  g.add(sparks);
  if (withSmoke) {
    const smokeGeo = new THREE.BufferGeometry();
    const sm = new Float32Array(9 * 3);
    for (let i = 0; i < 9; i++) {
      sm[i * 3] = (Math.random() - 0.5) * 0.4 * scale;
      sm[i * 3 + 1] = Math.random() * 3.5 * scale;
      sm[i * 3 + 2] = (Math.random() - 0.5) * 0.4 * scale;
    }
    smokeGeo.setAttribute('position', new THREE.BufferAttribute(sm, 3));
    const smoke = new THREE.Points(
      smokeGeo,
      new THREE.PointsMaterial({
        map: softPuff(),
        color: 0x3a3c3b,
        size: 1.3 * scale,
        transparent: true,
        opacity: 0.55,
        depthWrite: false,
      }),
    );
    smoke.userData['smoke'] = true;
    smoke.userData['scale'] = scale;
    g.add(smoke);
  }
  return g;
}

const CAR_COLORS = [0x6b3a2a, 0x2a2b2b, 0x3d4a5c, 0x4d5238, 0x6a6040, 0x5a2f33];

/** Wrecked car: charred shell, missing wheel, sometimes overturned. Burning ones carry a fire. */
export function buildWreckedCar(rand: Rand, burning: boolean, withLight = false): THREE.Group {
  const g = new THREE.Group();
  const paint = burning ? 0x1c1c1b : CAR_COLORS[Math.floor(rand() * CAR_COLORS.length)];
  const body = new THREE.MeshStandardMaterial({ color: paint, flatShading: true, roughness: 0.85 });
  const dark = new THREE.MeshStandardMaterial({ color: 0x0f1010, flatShading: true });
  const tire = new THREE.MeshStandardMaterial({ color: 0x151515, roughness: 1 });

  const shell = new THREE.Mesh(new THREE.BoxGeometry(1.25, 0.28, 0.58), body);
  shell.position.y = 0.27;
  const cabin = new THREE.Mesh(new THREE.BoxGeometry(0.62, 0.26, 0.5), body);
  cabin.position.set(-0.12, 0.54, 0);
  const glass = new THREE.Mesh(new THREE.BoxGeometry(0.64, 0.14, 0.52), dark);
  glass.position.set(-0.12, 0.56, 0);
  const hood = new THREE.Mesh(new THREE.BoxGeometry(0.4, 0.05, 0.54), dark); // burnt patch
  hood.position.set(0.38, 0.42, 0);
  g.add(shell, glass, cabin, hood);

  const missing = Math.floor(rand() * 8); // 4-7: every wheel stays
  const wheels: [number, number][] = [
    [0.42, 0.3],
    [0.42, -0.3],
    [-0.42, 0.3],
    [-0.42, -0.3],
  ];
  wheels.forEach(([x, z], i) => {
    if (i === missing) return;
    const w = new THREE.Mesh(new THREE.CylinderGeometry(0.14, 0.14, 0.12, 10), tire);
    w.rotation.x = Math.PI / 2;
    w.position.set(x, 0.14, z);
    g.add(w);
  });
  if (missing < 4) g.rotation.z = (wheels[missing][0] > 0 ? -1 : 1) * 0.07;

  if (burning) {
    const fire = buildFire(1.0, withLight, true);
    fire.position.set(0.3, 0.45, 0);
    g.add(fire);
  } else if (rand() < 0.25) {
    // overturned wreck
    g.rotation.z = Math.PI;
    g.position.y = 0.55;
    const wrap = new THREE.Group();
    wrap.add(g);
    wrap.rotation.y = rand() * Math.PI * 2;
    return wrap;
  }
  const wrap = new THREE.Group();
  wrap.add(g);
  wrap.rotation.y = rand() * Math.PI * 2;
  return wrap;
}

/** Leafless tree: tapered leaning trunk and a few bare branches. */
export function buildDeadTree(rand: Rand): THREE.Group {
  const g = new THREE.Group();
  const bark = new THREE.MeshStandardMaterial({ color: 0x3b312a, flatShading: true, roughness: 1 });
  const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.17, 1.9, 6), bark);
  trunk.position.y = 0.95;
  g.add(trunk);
  const nBranches = 4 + Math.floor(rand() * 3);
  for (let i = 0; i < nBranches; i++) {
    const h = 0.8 + rand() * 1.0;
    const len = 0.5 + rand() * 0.5;
    const arm = new THREE.Mesh(new THREE.CylinderGeometry(0.02, 0.05, len, 5), bark);
    arm.position.y = 0;
    arm.geometry.translate(0, len / 2, 0);
    const pivot = new THREE.Group();
    pivot.position.y = h;
    pivot.rotation.y = rand() * Math.PI * 2;
    pivot.rotation.z = 0.6 + rand() * 0.6;
    pivot.add(arm);
    g.add(pivot);
    if (rand() < 0.6) {
      const twig = new THREE.Mesh(new THREE.CylinderGeometry(0.01, 0.025, len * 0.6, 4), bark);
      twig.geometry.translate(0, (len * 0.6) / 2, 0);
      twig.position.y = len * 0.7;
      twig.rotation.z = -0.7;
      pivot.add(twig);
    }
  }
  g.rotation.z = (rand() - 0.5) * 0.18;
  g.rotation.y = rand() * Math.PI * 2;
  return g;
}

/** Broken tree lying on the ground, with a splintered stump end and a snapped branch. */
export function buildFallenTrunk(rand: Rand): THREE.Group {
  const g = new THREE.Group();
  const bark = new THREE.MeshStandardMaterial({ color: 0x40362d, flatShading: true, roughness: 1 });
  const log = new THREE.Mesh(new THREE.CylinderGeometry(0.15, 0.2, 2.2, 7), bark);
  log.rotation.z = Math.PI / 2;
  log.position.y = 0.19;
  g.add(log);
  const splinter = new THREE.Mesh(new THREE.ConeGeometry(0.16, 0.45, 5), bark);
  splinter.rotation.z = Math.PI / 2;
  splinter.position.set(1.28, 0.2, 0);
  g.add(splinter);
  const arm = new THREE.Mesh(new THREE.CylinderGeometry(0.03, 0.06, 0.8, 5), bark);
  arm.position.set(-0.4, 0.45, 0.1);
  arm.rotation.z = 0.8;
  arm.rotation.x = 0.4;
  g.add(arm);
  g.rotation.y = rand() * Math.PI * 2;
  return g;
}
