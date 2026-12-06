import type * as Three from 'three';

import type { PetVariant } from './help-mascot.catalog';

/** Callback stored in `object.userData['updateAnim']` for procedural pets (`owl`). */
export type ProceduralAnimTick = (time: number, delta: number) => void;

/**
 * Builds the procedural 3D flying owl (`owl`), ported from the Harbor / mascot reference mock
 * (`createFlyingOwl`) with `flapBoost` and `lookFixed` hooks driven by `MascotPose`.
 *
 * ui-review: 3D pet mesh material colors (in-game domain data, not UI theme tokens).
 */
export function createFlyingOwl(THREE: typeof Three): Three.Group {
  const group = new THREE.Group();
  group.name = 'pet_owl';

  const std = (color: number, roughness = 0.5, metalness = 0.1): Three.MeshStandardMaterial =>
    new THREE.MeshStandardMaterial({ color, roughness, metalness });

  const bodyMat = std(0x8a5a2b, 0.85);
  const darkMat = std(0x451a03, 0.8);
  const chestMat = std(0xfef3c7, 0.9);
  const featherMat = std(0xd6a35c, 0.9);
  const eyeMat = new THREE.MeshStandardMaterial({
    color: 0xfbbf24,
    emissive: 0xd97706,
    emissiveIntensity: 0.9,
    roughness: 0.25,
  });
  const pupilMat = new THREE.MeshBasicMaterial({ color: 0x09090b });
  const beakMat = std(0xf59e0b, 0.35);
  const wingMat = std(0x5b2d0e, 0.75, 0);
  wingMat.side = THREE.DoubleSide;
  const wingTipMat = std(0x2f1503, 0.8, 0);
  wingTipMat.side = THREE.DoubleSide;

  const body = new THREE.Mesh(new THREE.SphereGeometry(0.09, 18, 14), bodyMat);
  body.scale.set(0.92, 1.05, 0.9);
  group.add(body);

  const chest = new THREE.Mesh(new THREE.SphereGeometry(0.07, 14, 12), chestMat);
  chest.position.set(0, -0.02, 0.045);
  chest.scale.set(0.85, 0.95, 0.65);
  group.add(chest);

  for (let i = 0; i < 3; i++) {
    const scallop = new THREE.Mesh(
      new THREE.SphereGeometry(0.028 - i * 0.004, 10, 8),
      i % 2 ? chestMat : featherMat,
    );
    scallop.position.set((i - 1) * 0.032, -0.045 - Math.abs(i - 1) * -0.008, 0.085);
    scallop.scale.set(1, 0.8, 0.5);
    group.add(scallop);
  }

  const tail = new THREE.Mesh(new THREE.ConeGeometry(0.045, 0.09, 8), darkMat);
  tail.position.set(0, -0.09, -0.08);
  tail.rotation.x = -Math.PI * 0.35;
  tail.scale.set(1.4, 1, 0.45);
  group.add(tail);

  for (const side of [-1, 1]) {
    const foot = new THREE.Mesh(new THREE.SphereGeometry(0.016, 8, 6), beakMat);
    foot.position.set(side * 0.035, -0.095, 0.01);
    foot.scale.set(1, 0.6, 1.3);
    group.add(foot);
  }

  const headG = new THREE.Group();
  headG.position.set(0, 0.075, 0.01);
  group.add(headG);
  headG.add(new THREE.Mesh(new THREE.SphereGeometry(0.062, 16, 12), bodyMat));

  const eyes: { eye: Three.Mesh; pupil: Three.Mesh; side: number }[] = [];
  for (const side of [-1, 1]) {
    const disc = new THREE.Mesh(new THREE.CircleGeometry(0.032, 16), chestMat);
    disc.position.set(side * 0.028, 0.008, 0.052);
    headG.add(disc);

    const eye = new THREE.Mesh(new THREE.SphereGeometry(0.022, 12, 10), eyeMat);
    eye.position.set(side * 0.028, 0.008, 0.058);
    headG.add(eye);

    const pupil = new THREE.Mesh(new THREE.SphereGeometry(0.011, 8, 8), pupilMat);
    pupil.position.set(side * 0.028, 0.008, 0.075);
    headG.add(pupil);
    eyes.push({ eye, pupil, side });

    const glint = new THREE.Mesh(
      new THREE.SphereGeometry(0.004, 6, 6),
      new THREE.MeshBasicMaterial({ color: 0xffffff }),
    );
    glint.position.set(side * 0.028 - 0.006, 0.015, 0.078);
    headG.add(glint);

    const tuft = new THREE.Mesh(new THREE.ConeGeometry(0.018, 0.055, 6), darkMat);
    tuft.position.set(side * 0.048, 0.062, -0.005);
    tuft.rotation.z = side * -0.35;
    headG.add(tuft);
  }

  const beak = new THREE.Mesh(new THREE.ConeGeometry(0.016, 0.038, 8), beakMat);
  beak.rotation.x = Math.PI / 2 + 0.15;
  beak.position.set(0, -0.012, 0.072);
  headG.add(beak);

  const makeWing = (side: number): Three.Group => {
    const pivot = new THREE.Group();
    pivot.position.set(side * 0.075, 0.03, 0);
    const shape = new THREE.Shape();
    shape.moveTo(0, 0.045);
    shape.quadraticCurveTo(side * 0.13, 0.05, side * 0.19, 0.0);
    shape.quadraticCurveTo(side * 0.2, -0.02, side * 0.175, -0.035);
    shape.quadraticCurveTo(side * 0.185, -0.05, side * 0.155, -0.055);
    shape.quadraticCurveTo(side * 0.16, -0.07, side * 0.13, -0.065);
    shape.quadraticCurveTo(side * 0.07, -0.06, 0, -0.045);
    shape.closePath();
    pivot.add(new THREE.Mesh(new THREE.ShapeGeometry(shape, 6), wingMat));

    const tipShape = new THREE.Shape();
    tipShape.moveTo(side * 0.13, 0.01);
    tipShape.lineTo(side * 0.19, 0.0);
    tipShape.lineTo(side * 0.16, -0.055);
    tipShape.lineTo(side * 0.11, -0.03);
    tipShape.closePath();
    const tip = new THREE.Mesh(new THREE.ShapeGeometry(tipShape), wingTipMat);
    tip.position.z = 0.001;
    pivot.add(tip);
    group.add(pivot);
    return pivot;
  };

  const wingL = makeWing(-1);
  const wingR = makeWing(1);

  group.userData['updateAnim'] = ((time: number, delta: number): void => {
    const ud = group.userData as Record<string, number | undefined>;
    const glide = 0.55 + 0.45 * Math.sin(time * 0.6);
    const amp = (0.18 + 0.5 * Math.max(0, glide)) * (ud['flapBoost'] ?? 1);
    const flap = Math.sin(time * 10) * amp + Math.sin(time * 23) * 0.06;
    wingL.rotation.z = 0.12 + flap;
    wingR.rotation.z = -0.12 - flap;
    wingL.rotation.y = Math.sin(time * 10) * 0.08;
    wingR.rotation.y = -Math.sin(time * 10) * 0.08;

    const breathe = 1 + Math.sin(time * 3.1) * 0.018;
    body.scale.set(0.92, 1.05 * breathe, 0.9);
    group.rotation.x = Math.sin(time * 2.1) * 0.05;
    tail.rotation.x = -Math.PI * 0.35 + Math.sin(time * 10) * 0.08;

    if (ud['nextLook'] === undefined || time > ud['nextLook']) {
      ud['lookTarget'] = (Math.random() - 0.5) * 0.9;
      ud['nextLook'] = time + 2.5 + Math.random() * 4;
    }
    if (ud['lookFixed'] !== undefined) {
      ud['lookTarget'] = ud['lookFixed'];
    }
    headG.rotation.y += ((ud['lookTarget'] ?? 0) - headG.rotation.y) * Math.min(1, delta * 4);
    headG.rotation.z = Math.sin(time * 1.7) * 0.05;

    ud['blinkUntil'] ??= time + 2 + Math.random() * 3;
    if (time > ud['blinkUntil'] - 0.12 && time < ud['blinkUntil']) {
      for (const e of eyes) {
        e.eye.scale.y = 0.12;
        e.pupil.scale.y = 0.12;
      }
    } else {
      for (const e of eyes) {
        e.eye.scale.y = 1;
        e.pupil.scale.y = 1;
      }
      if (time >= ud['blinkUntil']) ud['blinkUntil'] = time + 2.5 + Math.random() * 3.5;
    }
    for (const e of eyes) e.pupil.position.x = e.side * 0.028 - 0.008;
  }) satisfies ProceduralAnimTick;

  return group;
}

/**
 * Enhances raw GLB pet materials so models that ship with dark/metallic defaults match the
 * Harbor world palette and support `robot` color variants (`'A'` blue / `'B'` red).
 *
 * ui-review: 3D pet mesh material colors (in-game domain data, not UI theme tokens).
 */
export function enhancePetMaterial(
  id: string,
  obj: Three.Object3D,
  robotVariant: PetVariant = 'A',
): void {
  obj.traverse(node => {
    const mesh = node as Three.Mesh;
    if (!mesh.isMesh || !mesh.material) return;
    const cloned = Array.isArray(mesh.material)
      ? mesh.material.map(mat => (typeof mat?.clone === 'function' ? mat.clone() : mat))
      : typeof mesh.material.clone === 'function'
        ? mesh.material.clone()
        : mesh.material;
    mesh.material = cloned;

    const mats = (Array.isArray(cloned) ? cloned : [cloned]) as Three.MeshStandardMaterial[];
    for (const m of mats) {
      if (!m || !('emissive' in m)) continue;
      const name = (m.name || '').toLowerCase();
      const paint = (color: number, emissive: number, intensity: number): void => {
        m.color.setHex(color);
        m.emissive.setHex(emissive);
        m.emissiveIntensity = intensity;
      };
      if (id === 'ghost') {
        if (name.includes('secondary')) {
          paint(0x475569, 0x1e293b, 0.15);
          m.roughness = 0.55;
          m.metalness = 0.12;
          m.transparent = false;
          m.opacity = 1.0;
        } else {
          paint(0xe0f2fe, 0x38bdf8, 0.55);
          m.transparent = true;
          m.opacity = 0.9;
          m.roughness = 0.15;
        }
      } else if (id === 'demon') {
        if (name.includes('white')) paint(0xfef08a, 0xfbbf24, 1.0);
        else if (name.includes('black')) {
          paint(0x27272a, 0x450a0a, 0.2);
          m.roughness = 0.4;
        } else {
          paint(0xef4444, 0x991b1b, 0.4);
          m.roughness = 0.35;
        }
      } else if (id === 'robot') {
        const main = robotVariant === 'B' ? 0xef4444 : 0x3b82f6;
        const glow = robotVariant === 'B' ? 0x991b1b : 0x2563eb;
        if (name.includes('main')) {
          paint(main, glow, 0.5);
          m.metalness = 0.75;
          m.roughness = 0.25;
        } else if (name.includes('grey')) {
          m.color.setHex(0xe2e8f0);
          m.metalness = 0.85;
          m.roughness = 0.2;
        } else if (name.includes('black')) {
          m.color.setHex(0x334155);
          m.metalness = 0.6;
          m.roughness = 0.4;
        }
      } else if (id === 'fox') {
        if (name.includes('light')) m.color.setHex(0xffedd5);
        else if (name.includes('main') || name.includes('grey')) m.color.setHex(0xe05615);
        else if (name.includes('black')) m.color.setHex(0x1c1917);
        else if (name.includes('eyes')) m.color.setHex(0x0f172a);
        m.roughness = 0.65;
      } else if (id === 'yeti') {
        if (name.includes('secondary')) {
          paint(0x38bdf8, 0x0284c7, 0.2);
          m.roughness = 0.55;
        } else if (name.includes('teeth') || name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.35);
          m.roughness = 0.4;
        } else if (name.includes('tongue')) {
          paint(0xf472b6, 0x000000, 0);
          m.roughness = 0.5;
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0xf8fafc, 0xe2e8f0, 0.2);
          m.roughness = 0.6;
        }
        m.metalness = 0;
      } else if (id === 'cactoro') {
        if (name.includes('secondary')) {
          paint(0xd97706, 0x92400e, 0.15);
          m.roughness = 0.7;
        } else if (name.includes('red')) {
          paint(0xef4444, 0xdc2626, 0.35);
          m.roughness = 0.5;
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.35);
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0x22c55e, 0x16a34a, 0.2);
          m.roughness = 0.6;
        }
        m.metalness = 0;
      } else if (id === 'alpaking') {
        if (name.includes('secondary')) {
          paint(0xf472b6, 0xdb2777, 0.2);
          m.roughness = 0.6;
        } else if (name.includes('wings')) {
          paint(0xa5f3fc, 0x38bdf8, 0.4);
          m.roughness = 0.3;
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.35);
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0xfef08a, 0xfde047, 0.25);
          m.roughness = 0.55;
        }
        m.metalness = 0;
      } else if (id === 'dragon') {
        if (name.includes('secondary')) {
          paint(0xfde047, 0xeab308, 0.2);
          m.roughness = 0.6;
        } else if (name.includes('horn')) {
          paint(0xfef3c7, 0xfde047, 0.25);
          m.roughness = 0.4;
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.35);
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0xf97316, 0xea580c, 0.25);
          m.roughness = 0.5;
        }
        m.metalness = 0;
      } else if (id === 'alien') {
        if (name.includes('secondary')) {
          paint(0x4ade80, 0x22c55e, 0.25);
          m.roughness = 0.55;
        } else if (name.includes('tongue')) {
          paint(0xf472b6, 0x000000, 0);
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.35);
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0xa855f7, 0x9333ea, 0.25);
          m.roughness = 0.55;
        }
        m.metalness = 0;
      } else if (id === 'demon_walk') {
        if (name.includes('white')) {
          paint(0xfef08a, 0xfbbf24, 1.0);
        } else if (name.includes('black')) {
          paint(0x27272a, 0x450a0a, 0.2);
          m.roughness = 0.4;
        } else {
          paint(0xef4444, 0x991b1b, 0.4);
          m.roughness = 0.35;
        }
        m.metalness = 0;
      } else if (id === 'ninja') {
        if (name.includes('secondary')) {
          paint(0xd97706, 0xb45309, 0.15);
          m.roughness = 0.6;
        } else if (name.includes('gold')) {
          paint(0xfbbf24, 0xd97706, 0.4);
          m.roughness = 0.3;
          m.metalness = 0.2;
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.4);
        } else if (name.includes('black')) {
          paint(0x18181b, 0x000000, 0);
        } else {
          paint(0x27272a, 0x09090b, 0.1);
          m.roughness = 0.5;
        }
      } else if (id === 'robot_v2') {
        if (name.includes('main2') || name.includes('edge')) {
          paint(0xf1f5f9, 0x94a3b8, 0.1);
          m.metalness = 0.3;
        } else if (name.includes('dark')) {
          paint(0x334155, 0x0f172a, 0.1);
          m.metalness = 0.4;
        } else if (name.includes('eye')) {
          paint(0xef4444, 0xef4444, 1.5);
        } else {
          paint(0xf59e0b, 0xd97706, 0.35);
          m.metalness = 0.35;
          m.roughness = 0.3;
        }
      } else if (id === 'snowman') {
        if (name.includes('orange')) {
          paint(0xf97316, 0xea580c, 0.2);
        } else if (name.includes('brown')) {
          paint(0x92400e, 0x78350f, 0.1);
        } else if (name.includes('black')) {
          paint(0x1e293b, 0x000000, 0);
        } else {
          paint(0xffffff, 0xe0f2fe, 0.25);
          m.roughness = 0.6;
        }
        m.metalness = 0;
      } else if (id === 'penguin') {
        if (name.includes('blue')) {
          paint(0x0284c7, 0x0369a1, 0.2);
        } else if (name.includes('beak')) {
          paint(0xfbbf24, 0xd97706, 0.2);
        } else if (name.includes('white')) {
          paint(0xffffff, 0xffffff, 0.25);
        }
        m.metalness = 0;
      } else if (id === 'zombie') {
        m.metalness = 0;
        m.roughness = 0.75;
        m.emissive.setHex(0x14532d);
        m.emissiveIntensity = 0.12;
      } else if (id === 'ovni') {
        m.metalness = 0.25;
        m.roughness = 0.45;
      } else if (id === 'bat') {
        if (name.includes('eyes')) {
          paint(0xfef08a, 0xfacc15, 0.9);
          m.roughness = 0.2;
        } else if (name.includes('belly')) {
          paint(0xa5b4fc, 0x818cf8, 0.15);
          m.roughness = 0.6;
        } else if (name.includes('nose')) {
          paint(0xf472b6, 0xdb2777, 0.2);
          m.roughness = 0.5;
        } else if (name.includes('black')) {
          paint(0x1e1b4b, 0x000000, 0);
          m.roughness = 0.6;
        } else {
          paint(0x3730a3, 0x1e1b4b, 0.2);
          m.roughness = 0.6;
        }
        m.metalness = 0;
      } else {
        if (name.includes('white')) paint(0xffffff, 0xffffff, 0.35);
        if (m.metalness > 0.1) m.metalness = 0;
      }
      m.needsUpdate = true;
    }
  });
}
