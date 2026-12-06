import * as THREE from 'three';
import { seededRand } from './zombie-props';
import { SnowResources } from './snow-resources';
import { findSnowPonds, SNOW_POND_CLEARANCE } from './snow-wildlife-placement';
import { buildSnowWildlife } from './snow-wildlife';
import { maximumSnowTerrainHeight } from './snow-terrain-height';
import type { WorldFootprint } from './world-footprint';

/** Scene art palette, independent of the application's UI tokens. */
export const SNOW_NIGHT = { sky: 0x172c51, haze: 0x566d91 };
export interface SnowScenery {
  group: THREE.Group;
  cameraFar: number;
  update(dt: number, reducedMotion: boolean): void;
  dispose(): void;
}

/** The valley owns its resources and never mutates the playable map or shared models. */
export function buildSnowScenery(
  cx: number,
  cz: number,
  islandRadius: number,
  obstacles: readonly THREE.Box3[] = [],
  footprint?: WorldFootprint,
): SnowScenery {
  const owner = new SnowResources();
  const group = new THREE.Group();
  group.name = 'snow-valley';
  let disposed = false;
  const dispose = (): void => {
    if (disposed) return;
    disposed = true;
    group.removeFromParent();
    owner.dispose();
    group.clear();
  };
  try {
    const radius = Math.max(14, islandRadius);
    const groundHeight = (x: number, z: number): number =>
      -0.8 -
      Math.min(2, Math.max(0, Math.hypot(x, z) - radius - 5) * 0.025) +
      Math.sin(x * 0.06) * 0.12;
    const random = seededRand(61403);
    const ponds = findSnowPonds(cx, cz, radius, obstacles);
    const nearPond = (x: number, z: number, margin: number): boolean =>
      ponds.some(p => Math.hypot(p.x - x, p.y - z) < SNOW_POND_CLEARANCE + margin);
    const footprints = obstacles
      .filter(box => !box.isEmpty())
      .map(
        box =>
          new THREE.Box2(
            new THREE.Vector2(box.min.x, box.min.z),
            new THREE.Vector2(box.max.x, box.max.z),
          ),
      );
    const reserved = (x: number, z: number, margin: number): boolean =>
      nearPond(x, z, margin) ||
      footprints.some(box => box.distanceToPoint(new THREE.Vector2(x, z)) <= margin);
    const snow = owner.surface(0xc9ddec);
    const rock = owner.surface(0x63758d);
    const pine = owner.surface(0x244e59);
    const cone = owner.geometry(new THREE.ConeGeometry(1, 1, 7));
    const box = owner.geometry(new THREE.BoxGeometry(1, 1, 1));
    const span = Math.max(540, radius * 8);
    const floor = owner.geometry(new THREE.PlaneGeometry(span, span, 64, 64));
    floor.rotateX(-Math.PI / 2);
    const points = floor.getAttribute('position');
    for (let i = 0; i < points.count; i++) {
      const x = points.getX(i),
        z = points.getZ(i);
      points.setY(i, groundHeight(x, z));
    }
    floor.computeVertexNormals();
    const ground = new THREE.Mesh(floor, snow);
    ground.name = 'snow-valley-ground';
    ground.position.set(cx, 0, cz);
    ground.receiveShadow = true;
    ground.raycast = (): void => undefined;
    group.add(ground);
    const mountainAnchors = footprint?.land.length ? footprint.anchors(32, 48, 28) : null;
    const mountainCount = mountainAnchors?.length ?? 44;
    const mountains = owner.batch(group, 'snow-mountains', cone, rock, mountainCount);
    const caps = owner.batch(group, 'snow-mountain-caps', cone, snow, mountainCount);
    for (let i = 0; i < mountainCount; i++) {
      const angle = (i / 22) * Math.PI * 2 + random() * 0.13;
      const width = 10 + random() * 14,
        height = (i >= 22 ? 28 : 13) + random() * 25;
      const distance = radius + (i >= 22 ? 75 : 33) + width;
      const x = mountainAnchors?.[i].x ?? cx + Math.cos(angle) * distance,
        z = mountainAnchors?.[i].z ?? cz + Math.sin(angle) * distance,
        yaw = random() * Math.PI;
      owner.put(mountains, i, x, height / 2 - 2, z, width, height, width, yaw);
      owner.put(caps, i, x, height * 0.8 - 1.8, z, width * 0.42, height * 0.4, width * 0.42, yaw);
    }
    const forest = footprint?.land.length ? footprint.anchors(8, 8, 4) : null;
    const treeCount = forest?.length ?? 240;
    const trees = owner.batch(group, 'snow-forest', cone, pine, treeCount * 3);
    const treeSnow = owner.batch(group, 'snow-forest-caps', cone, snow, treeCount * 3);
    const trunkShape = owner.geometry(new THREE.CylinderGeometry(0.17, 0.23, 1, 6));
    const trunks = owner.batch(
      group,
      'snow-tree-trunks',
      trunkShape,
      owner.surface(0x594330),
      treeCount,
    );
    for (let i = 0; i < treeCount; i++) {
      const angle = random() * Math.PI * 2,
        distance = radius + 12 + random() * 65;
      const x = forest?.[i].x ?? cx + Math.cos(angle) * distance,
        z = forest?.[i].z ?? cz + Math.sin(angle) * distance;
      const originalSize = 0.8 + random() * 1.5,
        size = reserved(x, z, originalSize * 1.5) ? 0 : originalSize;
      const groundY = groundHeight(x - cx, z - cz);
      const trunkHeight = size * 1.25;
      // Match the terrain height, bury the trunk slightly, and overlap its tip with the lowest crown.
      // A zero-size tree near a reserved rink also gets a zero-size trunk.
      owner.put(trunks, i, x, groundY + trunkHeight / 2 - 0.08, z, size, trunkHeight, size);
      for (let tier = 0; tier < 3; tier++) {
        const width = size * (1.5 - tier * 0.3),
          y = groundY + size * (1.8 + tier * 0.85);
        owner.put(trees, i * 3 + tier, x, y, z, width, size * 2, width);
        owner.put(
          treeSnow,
          i * 3 + tier,
          x,
          y + size * 0.35,
          z,
          width * 0.85,
          size * 1.4,
          width * 0.85,
        );
      }
    }
    const crystal = owner.geometry(new THREE.CylinderGeometry(0, 1, 1, 5));
    const iceAnchors = footprint?.land.length ? footprint.anchors(5, 12, 1) : null;
    const lampAnchors = footprint?.land.length ? footprint.anchors(3, 20, 0.6) : null;
    const crystals = owner.batch(
      group,
      'snow-ice-crystals',
      crystal,
      owner.surface(0x71c8e0),
      iceAnchors?.length ?? 48,
    );
    const posts = owner.batch(
      group,
      'snow-lantern-posts',
      box,
      owner.surface(0x59483f),
      lampAnchors?.length ?? 24,
    );
    const lamps = owner.batch(
      group,
      'snow-lantern-glow',
      box,
      owner.material(new THREE.MeshBasicMaterial({ color: 0xffc878 })),
      lampAnchors?.length ?? 24,
    );
    for (let i = 0; i < (iceAnchors?.length ?? 48); i++) {
      const angle = random() * Math.PI * 2,
        distance = radius + 7 + random() * 12;
      const x = iceAnchors?.[i].x ?? cx + Math.cos(angle) * distance,
        z = iceAnchors?.[i].z ?? cz + Math.sin(angle) * distance;
      const visible = reserved(x, z, 1) ? 0 : 1;
      owner.put(
        crystals,
        i,
        x,
        0,
        z,
        (0.4 + random() * 0.5) * visible,
        (1.5 + random() * 2) * visible,
        0.6 * visible,
        angle,
      );
    }
    for (let i = 0; i < (lampAnchors?.length ?? 24); i++) {
      const angle = (i / 24) * Math.PI * 2,
        x = lampAnchors?.[i].x ?? cx + Math.cos(angle) * (radius + 5),
        z = lampAnchors?.[i].z ?? cz + Math.sin(angle) * (radius + 5);
      const v = reserved(x, z, 0.6) ? 0 : 1;
      owner.put(posts, i, x, 0.6, z, 0.14 * v, 2.8 * v, 0.14 * v);
      owner.put(lamps, i, x, 2, z, 0.4 * v, 0.55 * v, 0.4 * v);
    }
    const skyMaterial = owner.material(
      new THREE.ShaderMaterial({
        side: THREE.BackSide,
        depthWrite: false,
        fog: false,
        vertexShader: `varying vec3 vDirection;
        void main(){vDirection=position;vec4 p=projectionMatrix*mat4(mat3(viewMatrix))*vec4(position,1.0);gl_Position=p.xyww;}`,
        fragmentShader: `varying vec3 vDirection;
        void main(){
          vec3 d=normalize(vDirection);
          vec3 c=mix(vec3(.31,.41,.57),vec3(.025,.055,.14),smoothstep(0.,.8,d.y));
          vec2 cell=floor(d.xz/max(.1,d.y+.3)*500.);
          float star=step(.998,fract(sin(dot(cell,vec2(127.1,311.7)))*43758.5453));
          c+=star*smoothstep(.12,.4,d.y)*.55;
          float moon=smoothstep(.9991,.9995,dot(d,normalize(vec3(-.5,.65,-.7))));
          c+=vec3(.65,.75,.85)*moon;gl_FragColor=vec4(c,1.);
          #include <tonemapping_fragment>
          #include <colorspace_fragment>
        }`,
      }),
    );
    const sky = new THREE.Mesh(owner.geometry(new THREE.SphereGeometry(1, 32, 16)), skyMaterial);
    sky.name = 'snow-night-sky';
    sky.frustumCulled = false;
    sky.renderOrder = -10;
    sky.raycast = (): void => undefined;
    group.add(sky);
    const auroraMaterial = owner.material(
      new THREE.ShaderMaterial({
        transparent: true,
        depthWrite: false,
        side: THREE.DoubleSide,
        blending: THREE.AdditiveBlending,
        uniforms: { uTime: { value: 0 } },
        vertexShader: `varying vec2 vUv;uniform float uTime;
        void main(){vUv=uv;vec3 p=position;p.z+=sin(uv.x*12.+uTime*.08)*5.;p.y+=sin(uv.x*9.+uTime*.12)*3.;gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);}`,
        fragmentShader: `varying vec2 vUv;uniform float uTime;
        void main(){float curtain=.55+.45*sin(vUv.x*130.+sin(vUv.x*28.+uTime*.1)*3.);
          float edge=sin(vUv.x*3.14159)*pow(sin(vUv.y*3.14159),1.8);
          vec3 c=mix(vec3(.08,.85,.55),vec3(.22,.28,.8),vUv.y);
          gl_FragColor=vec4(c,edge*curtain*.4);
          #include <tonemapping_fragment>
          #include <colorspace_fragment>
        }`,
      }),
    );
    const aurora = new THREE.Mesh(
      owner.geometry(new THREE.PlaneGeometry(180, 30, 100, 8)),
      auroraMaterial,
    );
    aurora.name = 'snow-aurora';
    aurora.position.set(cx, 59, cz - radius - 70);
    aurora.raycast = (): void => undefined;
    group.add(aurora);
    // Cover the complete ice footprint. A center sample lets uphill snow cut through its edge.
    const wildlife = buildSnowWildlife(owner, ponds, (x, z, rx, rz) =>
      maximumSnowTerrainHeight(
        floor,
        new THREE.Box2(
          new THREE.Vector2(x - cx - rx, z - cz - rz),
          new THREE.Vector2(x - cx + rx, z - cz + rz),
        ),
      ),
    );
    group.add(wildlife.group);
    owner.upload();
    return {
      group,
      // Cover the farthest terrain corner when viewed from the outer playable area.
      cameraFar: Math.max(300, Math.hypot(span / 2, span / 2) + radius + 60),
      dispose,
      update(dt, reducedMotion): void {
        if (disposed) return;
        if (!reducedMotion)
          auroraMaterial.uniforms['uTime'].value += Math.min(Math.max(dt, 0), 0.1);
        wildlife.update(dt, reducedMotion);
      },
    };
  } catch (error) {
    // A failed decorative build must not leak resources or prevent the playable board from loading.
    dispose();
    throw error;
  }
}
