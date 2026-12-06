import * as THREE from 'three';

import {
  ZOMBIE_CAMPFIRE,
  ZOMBIE_DEAD_TREE,
  ZOMBIE_TRUNK,
  ZOMBIE_WRECK,
  ZOMBIE_WRECK_FIRE,
} from '../domain/world-gen/zombie-assets';
import {
  buildDeadTree,
  buildFallenTrunk,
  buildFire,
  buildWreckedCar,
  type Rand,
} from './zombie-props';

export function buildProcedural(model: string, rand: Rand = Math.random): THREE.Group {
  const g = new THREE.Group();
  if (model === 'proc:palmera') {
    // palm: segmented trunk with a curve + crown of flat leaves
    const trunkMat = new THREE.MeshStandardMaterial({
      color: 0x7a5a34,
      flatShading: true,
      roughness: 1,
    });
    const leafMat = new THREE.MeshStandardMaterial({
      color: 0x3e7d3a,
      roughness: 0.9,
      side: THREE.DoubleSide,
    });
    let px = 0;
    let py = 0;
    for (let i = 0; i < 3; i++) {
      const seg = new THREE.Mesh(
        new THREE.CylinderGeometry(0.07 - i * 0.012, 0.09 - i * 0.012, 0.4, 6),
        trunkMat,
      );
      px += 0.05;
      py += 0.36;
      seg.position.set(px, py, 0);
      seg.rotation.z = -0.14;
      g.add(seg);
    }
    const topY = py + 0.2;
    for (let i = 0; i < 7; i++) {
      const leaf = new THREE.Mesh(new THREE.PlaneGeometry(0.75, 0.24), leafMat);
      const a = (i / 7) * Math.PI * 2;
      leaf.position.set(px + Math.cos(a) * 0.36, topY - 0.08, Math.sin(a) * 0.36);
      leaf.rotation.order = 'YXZ';
      leaf.rotation.y = -a + Math.PI / 2;
      leaf.rotation.x = -0.45;
      g.add(leaf);
    }
  } else if (model === ZOMBIE_WRECK || model === ZOMBIE_WRECK_FIRE) {
    const car = buildWreckedCar(rand, model === ZOMBIE_WRECK_FIRE);
    car.scale.setScalar(1.5);
    g.add(car);
  } else if (model === ZOMBIE_DEAD_TREE) {
    const tree = buildDeadTree(rand);
    tree.scale.setScalar(1.3 + rand() * 0.6);
    g.add(tree);
  } else if (model === ZOMBIE_TRUNK) {
    g.add(buildFallenTrunk(rand));
  } else if (model === ZOMBIE_CAMPFIRE) {
    const stoneMat = new THREE.MeshStandardMaterial({
      color: 0x55595a,
      flatShading: true,
      roughness: 1,
    });
    for (let i = 0; i < 8; i++) {
      const a = (i / 8) * Math.PI * 2;
      const stone = new THREE.Mesh(new THREE.DodecahedronGeometry(0.13, 0), stoneMat);
      stone.position.set(Math.cos(a) * 0.42, 0.07, Math.sin(a) * 0.42);
      stone.scale.set(1, 0.7, 1);
      g.add(stone);
    }
    const logMat = new THREE.MeshStandardMaterial({ color: 0x4a3322, roughness: 1 });
    for (let i = 0; i < 3; i++) {
      const log = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.07, 0.7, 6), logMat);
      log.rotation.z = Math.PI / 2;
      log.rotation.y = (i / 3) * Math.PI;
      log.position.y = 0.1;
      g.add(log);
    }
    // The fire itself is the shared one (flames, warm light and sparks) set on the logs
    const fire = buildFire(1, true, false);
    fire.position.y = 0.12;
    g.add(fire);
  } else if (model === 'proc:huesos') {
    // skeleton: ivory skull + ribs, low profile over the sand
    const boneMat = new THREE.MeshStandardMaterial({
      color: 0xe8e0cc,
      flatShading: true,
      roughness: 0.95,
    });
    const skull = new THREE.Mesh(new THREE.SphereGeometry(0.16, 8, 7), boneMat);
    skull.scale.set(1, 0.85, 1.15);
    skull.position.y = 0.14;
    g.add(skull);
    const jaw = new THREE.Mesh(new THREE.BoxGeometry(0.16, 0.07, 0.14), boneMat);
    jaw.position.set(0, 0.045, 0.14);
    g.add(jaw);
    for (let i = 0; i < 3; i++) {
      const rib = new THREE.Mesh(
        new THREE.TorusGeometry(0.16 + i * 0.05, 0.028, 6, 12, Math.PI),
        boneMat,
      );
      rib.position.set(-0.3 - i * 0.14, 0.03, 0);
      rib.rotation.y = Math.PI / 2;
      g.add(rib);
    }
  } else if (model === 'proc:crater') {
    // moon crater: darker sunken floor, lighter raised rim; flat enough to walk over
    const flat = (r: number, color: number, y: number): THREE.Mesh => {
      const disc = new THREE.Mesh(
        new THREE.CircleGeometry(r, 20),
        new THREE.MeshStandardMaterial({ color, roughness: 1, flatShading: true }),
      );
      disc.rotation.x = -Math.PI / 2;
      disc.position.y = y;
      disc.receiveShadow = true;
      return disc;
    };
    g.add(flat(0.5, 0x8d8f99, 0.012), flat(0.34, 0x6c6e79, 0.016));
    const rim = new THREE.Mesh(
      new THREE.TorusGeometry(0.5, 0.07, 6, 24),
      new THREE.MeshStandardMaterial({ color: 0xc4c5cd, roughness: 1, flatShading: true }),
    );
    rim.rotation.x = -Math.PI / 2;
    rim.scale.z = 0.55; // low, wide lip
    rim.position.y = 0.02;
    g.add(rim);
  } else if (model === 'proc:ranch_fence') {
    // Wild West rustic wooden split-rail ranch fence
    const woodMat = new THREE.MeshStandardMaterial({
      color: 0x734b30,
      flatShading: true,
      roughness: 0.95,
    });
    const postGeo = new THREE.CylinderGeometry(0.045, 0.05, 0.65, 5);
    const post1 = new THREE.Mesh(postGeo, woodMat);
    post1.position.set(-0.35, 0.32, 0);
    g.add(post1);
    const post2 = new THREE.Mesh(postGeo, woodMat);
    post2.position.set(0.35, 0.32, 0);
    g.add(post2);
    const railGeo = new THREE.CylinderGeometry(0.03, 0.035, 0.85, 5);
    const rail1 = new THREE.Mesh(railGeo, woodMat);
    rail1.rotation.z = Math.PI / 2;
    rail1.position.set(0, 0.42, 0.02);
    g.add(rail1);
    const rail2 = new THREE.Mesh(railGeo, woodMat);
    rail2.rotation.z = Math.PI / 2;
    rail2.position.set(0, 0.22, -0.02);
    g.add(rail2);
  } else if (model === 'proc:desert_windmill') {
    // Wild West water-pump windmill tower
    const woodMat = new THREE.MeshStandardMaterial({
      color: 0x6e492e,
      flatShading: true,
      roughness: 0.95,
    });
    const metalMat = new THREE.MeshStandardMaterial({
      color: 0x8c8f94,
      flatShading: true,
      metalness: 0.6,
      roughness: 0.5,
    });
    const legGeo = new THREE.CylinderGeometry(0.035, 0.045, 1.8, 5);
    const legPositions = [
      [-0.25, -0.25],
      [0.25, -0.25],
      [0.25, 0.25],
      [-0.25, 0.25],
    ];
    for (const [lx, lz] of legPositions) {
      const leg = new THREE.Mesh(legGeo, woodMat);
      leg.position.set(lx * 0.7, 0.9, lz * 0.7);
      leg.rotation.z = lx * 0.15;
      leg.rotation.x = -lz * 0.15;
      g.add(leg);
    }
    const head = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.18, 0.28), metalMat);
    head.position.set(0, 1.82, 0);
    g.add(head);
    const vane = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.22, 0.45), metalMat);
    vane.position.set(0, 1.85, -0.32);
    g.add(vane);
    const fanCenter = new THREE.Vector3(0, 1.82, 0.18);
    for (let i = 0; i < 8; i++) {
      const blade = new THREE.Mesh(new THREE.BoxGeometry(0.08, 0.45, 0.02), metalMat);
      blade.position.copy(fanCenter);
      blade.rotation.z = (i / 8) * Math.PI * 2;
      g.add(blade);
    }
  }
  return g;
}

export function buildProceduralFish(bodyHex: number, accentHex: number): THREE.Group {
  const g = new THREE.Group();
  const bodyMat = new THREE.MeshStandardMaterial({
    color: bodyHex,
    roughness: 0.2,
    metalness: 0.22,
    flatShading: true,
  });
  const bellyMat = new THREE.MeshStandardMaterial({
    color: 0xfffbeb,
    roughness: 0.35,
    metalness: 0.05,
    flatShading: true,
  });
  const endMat = new THREE.MeshStandardMaterial({
    color: accentHex,
    roughness: 0.35,
    transparent: true,
    opacity: 0.9,
    side: THREE.DoubleSide,
    flatShading: true,
  });
  const eyeMat = new THREE.MeshBasicMaterial({ color: 0xffffff });
  const pupilMat = new THREE.MeshBasicMaterial({ color: 0x111827 });

  // 1. Elongated and aerodynamic main body
  const bodyGeo = new THREE.SphereGeometry(0.12, 10, 8);
  const body = new THREE.Mesh(bodyGeo, bodyMat);
  body.scale.set(0.42, 0.72, 1.45);
  g.add(body);

  // 2. Light lower belly (two classic fish color tones)
  const bellyGeo = new THREE.SphereGeometry(0.1, 8, 6);
  const belly = new THREE.Mesh(bellyGeo, bellyMat);
  belly.position.set(0, -0.025, 0.02);
  belly.scale.set(0.38, 0.45, 1.25);
  g.add(belly);

  // 3. Expressive side eyes (white sclera + black pupil)
  const eyeGeo = new THREE.SphereGeometry(0.022, 6, 5);
  const pupilGeo = new THREE.SphereGeometry(0.012, 5, 4);

  const eyeL = new THREE.Mesh(eyeGeo, eyeMat);
  eyeL.position.set(-0.046, 0.025, 0.1);
  g.add(eyeL);
  const pupilL = new THREE.Mesh(pupilGeo, pupilMat);
  pupilL.position.set(-0.052, 0.025, 0.108);
  g.add(pupilL);

  const eyeR = new THREE.Mesh(eyeGeo, eyeMat);
  eyeR.position.set(0.046, 0.025, 0.1);
  g.add(eyeR);
  const pupilR = new THREE.Mesh(pupilGeo, pupilMat);
  pupilR.position.set(0.052, 0.025, 0.108);
  g.add(pupilR);

  // 4. V-forked tail (classic bipartite caudal fin)
  const tailUpper = new THREE.Mesh(new THREE.ConeGeometry(0.032, 0.14, 4), endMat);
  tailUpper.position.set(0, 0.045, -0.22);
  tailUpper.rotation.x = -Math.PI / 4;
  tailUpper.scale.set(0.25, 1.0, 1.0);
  g.add(tailUpper);

  const tailLower = new THREE.Mesh(new THREE.ConeGeometry(0.032, 0.14, 4), endMat);
  tailLower.position.set(0, -0.045, -0.22);
  tailLower.rotation.x = Math.PI / 4 + Math.PI;
  tailLower.scale.set(0.25, 1.0, 1.0);
  g.add(tailLower);

  // 5. Arched dorsal fin
  const dorsal = new THREE.Mesh(new THREE.ConeGeometry(0.025, 0.11, 4), endMat);
  dorsal.position.set(0, 0.085, -0.02);
  dorsal.rotation.x = -0.4;
  dorsal.scale.set(0.2, 1.0, 1.0);
  g.add(dorsal);

  // 6. Lateral pectoral fins
  const pecGeo = new THREE.PlaneGeometry(0.05, 0.08);
  const pecL = new THREE.Mesh(pecGeo, endMat);
  pecL.position.set(-0.055, -0.02, 0.03);
  pecL.rotation.y = -0.5;
  pecL.rotation.z = 0.4;
  g.add(pecL);

  const pecR = new THREE.Mesh(pecGeo, endMat);
  pecR.position.set(0.055, -0.02, 0.03);
  pecR.rotation.y = 0.5;
  pecR.rotation.z = -0.4;
  g.add(pecR);

  // Balanced and stylized scale: visible and proportioned
  g.scale.setScalar(0.72);
  return g;
}

export function buildProceduralBird(
  bodyHex: number,
  wingHex: number,
): {
  group: THREE.Group;
  wingL: THREE.Object3D;
  wingR: THREE.Object3D;
} {
  const g = new THREE.Group();
  const bodyMat = new THREE.MeshStandardMaterial({
    color: bodyHex,
    roughness: 0.5,
    flatShading: true,
  });
  const wingMat = new THREE.MeshStandardMaterial({
    color: wingHex,
    roughness: 0.5,
    side: THREE.DoubleSide,
    flatShading: true,
  });
  const beakMat = new THREE.MeshStandardMaterial({
    color: 0xf59e0b,
    roughness: 0.4,
    flatShading: true,
  });

  // Body
  const body = new THREE.Mesh(new THREE.ConeGeometry(0.07, 0.28, 5), bodyMat);
  body.rotation.x = Math.PI / 2;
  body.scale.set(0.8, 1.0, 0.75);
  g.add(body);

  // Head
  const head = new THREE.Mesh(new THREE.SphereGeometry(0.055, 6, 5), bodyMat);
  head.position.set(0, 0.035, 0.16);
  g.add(head);

  // Beak
  const beak = new THREE.Mesh(new THREE.ConeGeometry(0.02, 0.065, 4), beakMat);
  beak.rotation.x = Math.PI / 2;
  beak.position.set(0, 0.025, 0.235);
  g.add(beak);

  // Articulated left wing
  const wingL = new THREE.Group();
  wingL.position.set(-0.05, 0.02, 0.03);
  const wingLMesh = new THREE.Mesh(new THREE.PlaneGeometry(0.32, 0.13), wingMat);
  wingLMesh.position.set(-0.16, 0, 0);
  wingLMesh.rotation.x = Math.PI / 2;
  wingL.add(wingLMesh);
  g.add(wingL);

  // Articulated right wing
  const wingR = new THREE.Group();
  wingR.position.set(0.05, 0.02, 0.03);
  const wingRMesh = new THREE.Mesh(new THREE.PlaneGeometry(0.32, 0.13), wingMat);
  wingRMesh.position.set(0.16, 0, 0);
  wingRMesh.rotation.x = Math.PI / 2;
  wingR.add(wingRMesh);
  g.add(wingR);

  // Stylized tail
  const tail = new THREE.Mesh(new THREE.PlaneGeometry(0.11, 0.15), wingMat);
  tail.position.set(0, 0.02, -0.2);
  tail.rotation.x = Math.PI / 2;
  g.add(tail);

  // Small scale (~33% of the previous size)
  g.scale.setScalar(0.45);
  return { group: g, wingL, wingR };
}

/** Dynamic material for volcanoes: animated lava flow in the cracks + ash on rock. */
export function applyVolcanoMaterial(
  g: THREE.Group,
  uniforms: { uTime: { value: number }; uEruptionIntensity: { value: number } },
): void {
  g.traverse(o => {
    const mesh = o as THREE.Mesh;
    if (!mesh.isMesh) return;
    const mat = (
      mesh.material as THREE.MeshStandardMaterial
    ).clone() as THREE.MeshStandardMaterial & {
      onBeforeCompile: (s: {
        fragmentShader: string;
        vertexShader: string;
        uniforms: Record<string, { value: unknown }>;
      }) => void;
    };
    mat.onBeforeCompile = (s): void => {
      s.uniforms['uTime'] = uniforms.uTime;
      s.uniforms['uEruptionIntensity'] = uniforms.uEruptionIntensity;

      s.vertexShader = s.vertexShader.replace(
        '#include <common>',
        `#include <common>
          varying vec3 vVolcanoNormal;
          varying vec3 vVolcanoLocalPos;`,
      );
      s.vertexShader = s.vertexShader.replace(
        '#include <defaultnormal_vertex>',
        `#include <defaultnormal_vertex>
          vVolcanoNormal = normalize(transformedNormal);
          vVolcanoLocalPos = position;`,
      );
      s.fragmentShader = s.fragmentShader.replace(
        '#include <common>',
        `#include <common>
          uniform float uTime;
          uniform float uEruptionIntensity;
          varying vec3 vVolcanoNormal;
          varying vec3 vVolcanoLocalPos;`,
      );
      s.fragmentShader = s.fragmentShader.replace(
        '#include <color_fragment>',
        `#include <color_fragment>
          {
            // Detection of the lava stream by warm saturation against the rock's gray
            bool isLava = (diffuseColor.r - diffuseColor.b > 0.28) && (diffuseColor.r > 0.42);
            if (isLava) {
              // Continuous downward stream toward the base
              float flowPhase = vVolcanoLocalPos.y * 6.2 + uTime * 3.4 + sin(vVolcanoLocalPos.x * 8.0) * 1.2;
              float wave = sin(flowPhase) * 0.5 + 0.5;
              float waveSharp = pow(wave, 2.5);

              vec3 deepMagma = vec3(0.75, 0.10, 0.02);
              vec3 brightOrange = vec3(1.0, 0.42, 0.04);
              vec3 hotYellow = vec3(1.0, 0.92, 0.35);

              vec3 lavaC = mix(deepMagma, brightOrange, wave);
              lavaC = mix(lavaC, hotYellow, waveSharp * 0.9);

              float intensity = uEruptionIntensity;
              diffuseColor.rgb = lavaC * (1.1 + wave * 0.5) * intensity;
            } else {
              // Dark ash on the upper rock faces
              float ash = smoothstep(0.45, 0.70, normalize(vVolcanoNormal).y);
              diffuseColor.rgb = mix(diffuseColor.rgb, vec3(0.26, 0.24, 0.23), ash * 0.75);
            }
          }`,
      );
      s.fragmentShader = s.fragmentShader.replace(
        '#include <emissivemap_fragment>',
        `#include <emissivemap_fragment>
          {
            bool isLava = (diffuseColor.r - diffuseColor.b > 0.28) && (diffuseColor.r > 0.42);
            if (isLava) {
              totalEmissiveRadiance += diffuseColor.rgb * (0.8 + 0.5 * uEruptionIntensity);
            }
          }`,
      );
    };
    mat.needsUpdate = true;
    mesh.material = mat;
  });
}

/** Narrow path over a flat base: remaps by luminance (dark→path, light→base). */
export function trailRoad(
  g: THREE.Group,
  baseHex: number,
  darkHex: number,
  linear = false,
  byHue = false,
  emissiveIntensity = 0,
): void {
  // The shader writes linear values: `linear` converts the sRGB hexes so a dark biome stays dark.
  // `byHue` tells the trail (tan: red above green) from the hex body (green) instead of by
  // luminance, which does not separate them once the colors are remapped to a dark palette.
  const kExpr = byHue
    ? 'float k = 1.0 - smoothstep(0.0, 0.08, diffuseColor.r - diffuseColor.g);'
    : 'float k = smoothstep(0.32, 0.42, lum);';
  const toVec = (h: number): string => {
    if (linear) {
      const c = new THREE.Color(h);
      return `vec3(${c.r}, ${c.g}, ${c.b})`;
    }
    return `vec3(${((h >> 16) & 255) / 255}, ${((h >> 8) & 255) / 255}, ${(h & 255) / 255})`;
  };
  g.traverse(o => {
    const mesh = o as THREE.Mesh;
    if (!mesh.isMesh) return;
    const mat = (
      mesh.material as THREE.MeshStandardMaterial
    ).clone() as THREE.MeshStandardMaterial & {
      onBeforeCompile: (s: { fragmentShader: string }) => void;
    };
    mat.onBeforeCompile = (s): void => {
      s.fragmentShader = s.fragmentShader.replace(
        '#include <map_fragment>',
        `#include <map_fragment>
          {
            vec3 baseC = ${toVec(baseHex)};
            vec3 darkC = ${toVec(darkHex)};
            float lum = dot(diffuseColor.rgb, vec3(0.299, 0.587, 0.114));
            ${kExpr}
            diffuseColor.rgb = mix(darkC, baseC, k);
            ${emissiveIntensity > 0 ? `totalEmissiveRadiance += darkC * (1.0 - k) * ${emissiveIntensity.toFixed(2)};` : ''}
          }`,
      );
    };
    mat.needsUpdate = true;
    mesh.material = mat;
  });
}
