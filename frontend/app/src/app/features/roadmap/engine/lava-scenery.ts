import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { seededRand } from './zombie-props';

/** World materials, independent of the application's UI palette. */
export const LAVA_ATMOSPHERE = { sky: 0x331e27, haze: 0x64352e };

interface GroundPoint {
  x: number;
  z: number;
}

interface LavaLandscapeOptions {
  cx: number;
  cz: number;
  radius: number;
  tileSize: number;
  /** All existing terrain, including water: new cliffs must stay outside it. */
  footprint: readonly GroundPoint[];
  /** Existing land and high lava pools: basalt shelves join them to the lower caldera. */
  land: readonly GroundPoint[];
  /** Outer lips of existing lava tiles: cascades join their high pools to the lower basin. */
  spills?: readonly (GroundPoint & { angle: number; top: number; width: number })[];
}

export interface LavaScenery {
  group: THREE.Group;
  /** Scene-level light: FX toggles intensity without changing the renderer's light count. */
  glow: THREE.PointLight;
  sky: THREE.Color;
  surface: THREE.ShaderMaterial;
  /** Far plane needed to see the sky even from the outermost playable tile. */
  cameraFar: number;
  update(dt: number, reducedMotion: boolean): void;
  dispose(): void;
}

/** No GLBs or shared cache resources: this landscape owns everything it creates. */
export function buildLavaScenery(options: LavaLandscapeOptions): LavaScenery {
  const { cx, cz, footprint, land, tileSize } = options;
  const radius = Math.max(14, options.radius);
  const random = seededRand(73021);
  const group = new THREE.Group();
  group.name = 'lava-scenery';
  group.position.set(cx, 0, cz);
  const glow = new THREE.PointLight(0xff6d21, 0, radius * 3, 1.6);
  glow.position.set(cx, -3, cz);
  const geometries = new Set<THREE.BufferGeometry>();
  const materials = new Set<THREE.Material>();
  let disposed = false;
  // Construction and teardown share the same owner: an exception must not strand GPU resources.
  const dispose = (): void => {
    if (disposed) return;
    disposed = true;
    group.removeFromParent();
    glow.removeFromParent();
    glow.dispose();
    group.traverse(object => {
      if (object instanceof THREE.InstancedMesh) object.dispose();
    });
    geometries.forEach(value => value.dispose());
    materials.forEach(value => value.dispose());
    group.clear();
  };
  const ownGeometry = <T extends THREE.BufferGeometry>(value: T): T => {
    geometries.add(value);
    return value;
  };
  const ownMaterial = <T extends THREE.Material>(value: T): T => {
    materials.add(value);
    return value;
  };
  try {
    const subgroup = (name: string): THREE.Group => {
      const child = new THREE.Group();
      child.name = name;
      group.add(child);
      return child;
    };
    const terraces = subgroup('lava-terraces');
    const falls = subgroup('lava-falls');
    const volcanoes = subgroup('lava-volcanoes');
    const details = subgroup('lava-details');
    const actors = subgroup('lava-creatures');
    const rock = ownMaterial(
      new THREE.MeshStandardMaterial({ color: 0x343038, roughness: 0.96, flatShading: true }),
    );
    const strata = ownMaterial(
      new THREE.MeshStandardMaterial({ color: 0x211f27, roughness: 1, flatShading: true }),
    );
    const crystal = ownMaterial(
      new THREE.MeshStandardMaterial({
        color: 0xffae28,
        emissive: 0xff6505,
        emissiveIntensity: 1.1,
        roughness: 0.35,
        flatShading: true,
      }),
    );
    const hot = ownMaterial(new THREE.MeshBasicMaterial({ color: 0xffbd37, toneMapped: false }));
    const surface = ownMaterial(
      new THREE.ShaderMaterial({
        uniforms: THREE.UniformsUtils.merge([THREE.UniformsLib.fog, { uTime: { value: 0 } }]),
        fog: true,
        side: THREE.DoubleSide,
        vertexShader: `
        varying vec3 vWorld;
        #include <fog_pars_vertex>
        void main() {
          vec4 world = modelMatrix * vec4(position, 1.0);
          vWorld = world.xyz;
          vec4 mvPosition = viewMatrix * world;
          gl_Position = projectionMatrix * mvPosition;
          #include <fog_vertex>
        }
      `,
        fragmentShader: `
        uniform float uTime;
        varying vec3 vWorld;
        #include <fog_pars_fragment>
        float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1,311.7))) * 43758.5453); }
        float noise(vec2 p) {
          vec2 i = floor(p), f = fract(p);
          f = f*f*(3.0-2.0*f);
          return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),
                     mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);
        }
        void main() {
          vec2 p = vWorld.xz * 0.42 + vec2(vWorld.y*0.14, vWorld.y*0.31);
          vec2 drift = vec2(uTime * 0.042, -uTime * 0.031);
          vec2 warp = vec2(noise(p*0.63+drift),noise(p*0.71-drift));
          float n = noise(p + warp*2.1 + drift);
          float fine = noise(p*3.7 + warp - drift*1.8);
          float channel = 1.0-smoothstep(0.008,0.045,abs(n-0.51));
          float crust = smoothstep(0.59,0.79,n + fine*0.1);
          vec3 color = mix(vec3(0.55,0.025,0.001),vec3(0.95,0.13,0.004),fine*0.62+0.25);
          color = mix(color,vec3(1.0,0.43,0.025),channel*0.8);
          color = mix(color,vec3(0.035,0.012,0.012),crust*0.92);
          gl_FragColor = vec4(color,1.0);
          #include <tonemapping_fragment>
          #include <colorspace_fragment>
          #include <fog_fragment>
        }
      `,
      }),
    );
    const mesh = (
      parent: THREE.Object3D,
      geometry: THREE.BufferGeometry,
      material: THREE.Material,
      x: number,
      y: number,
      z: number,
      sx = 1,
      sy = 1,
      sz = 1,
    ): THREE.Mesh => {
      const object = new THREE.Mesh(geometry, material);
      object.position.set(x, y, z);
      object.scale.set(sx, sy, sz);
      object.receiveShadow = true;
      object.raycast = (): void => undefined;
      parent.add(object);
      return object;
    };
    const skyMaterial = ownMaterial(
      new THREE.ShaderMaterial({
        side: THREE.BackSide,
        depthWrite: false,
        uniforms: { uTime: surface.uniforms['uTime'] },
        vertexShader: `varying vec3 vDirection;
      void main(){vDirection=normalize(position);gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.0);}`,
        fragmentShader: `
      varying vec3 vDirection;
      uniform float uTime;
      void main(){
        float h=max(0.0,vDirection.y);
        float haze=exp(-h*6.0);
        vec3 color=mix(vec3(0.065,0.042,0.085),vec3(0.42,0.12,0.055),haze);
        float cloud=sin(vDirection.x*19.0+sin(vDirection.z*24.0)+uTime*0.012)
          *sin(vDirection.z*29.0+vDirection.y*23.0);
        color*=0.88+smoothstep(-0.4,0.8,cloud)*0.16;
        gl_FragColor=vec4(color,1.0);
        #include <colorspace_fragment>
      }`,
      }),
    );
    const skyRadius = Math.max(195, radius * 3 + 105);
    const sky = mesh(
      group,
      ownGeometry(new THREE.SphereGeometry(skyRadius, 48, 24)),
      skyMaterial,
      0,
      0,
      0,
    );
    sky.name = 'lava-sky';
    sky.renderOrder = -10;
    const sphere = ownGeometry(new THREE.IcosahedronGeometry(1, 1));
    const shard = ownGeometry(new THREE.ConeGeometry(0.38, 2, 5));
    const column = ownGeometry(new THREE.CylinderGeometry(1, 1.05, 1, 6));
    const cube = ownGeometry(new THREE.BoxGeometry(1, 1, 1));
    const lakeY = -7.4;
    const span = Math.max(420, radius * 7 + 180);
    const basin = mesh(
      group,
      ownGeometry(new THREE.PlaneGeometry(span, span, 1, 1)),
      surface,
      0,
      lakeY,
      0,
    );
    basin.rotation.x = -Math.PI / 2;
    basin.name = 'lava-caldera';

    // Solid foundations below existing land, without changing walkability or tile heights.
    const foundations = new THREE.InstancedMesh(column, strata, land.length);
    foundations.name = 'lava-foundations';
    const dummy = new THREE.Object3D();
    land.forEach((point, i) => {
      const height = -lakeY - 0.55;
      dummy.position.set(point.x - cx, lakeY + height / 2, point.z - cz);
      dummy.rotation.y = Math.PI / 6;
      dummy.scale.set(tileSize * 0.56, height, tileSize * 0.56);
      dummy.updateMatrix();
      foundations.setMatrixAt(i, dummy.matrix);
      foundations.setColorAt(i, new THREE.Color().setHSL(0.03, 0.08, 0.68 + random() * 0.15));
    });
    foundations.raycast = (): void => undefined;
    if (land.length) foundations.computeBoundingSphere();
    group.add(foundations);

    const distanceToMap = (x: number, z: number): number => {
      let distance = Math.hypot(x, z) - radius;
      if (footprint.length) {
        distance = Infinity;
        for (const p of footprint)
          distance = Math.min(distance, Math.hypot(x + cx - p.x, z + cz - p.z));
      }
      return distance;
    };

    /** Irregular concentric ledges: actual vertical cliff faces, not a painted height illusion. */
    const cliff = (
      width: number,
      height: number,
      segments: number,
      crater = false,
    ): THREE.BufferGeometry => {
      const vertices: number[] = [];
      const colors: number[] = [];
      const jitter = Array.from({ length: segments }, () => 0.84 + random() * 0.26);
      // Interpolate from the submerged base, not zero: negative summits must still rise.
      const base = lakeY - 2;
      const ledge = (fraction: number): number => THREE.MathUtils.lerp(base, height, fraction);
      const rings = crater
        ? [
            [1.2, lakeY - 2],
            [0.96, height * 0.18],
            [0.7, height * 0.43],
            [0.43, height * 0.7],
            [0.21, height],
            [0.13, height - 1.2],
          ]
        : [
            [1.1, lakeY - 2],
            [1.06, ledge(0.35)],
            [0.99, ledge(0.35)],
            [0.98, ledge(0.7)],
            [0.91, ledge(0.7)],
            [0.9, height],
            [0, height],
          ];
      const point = (ring: number, i: number): number[] => {
        const angle = ((i % segments) / segments) * Math.PI * 2;
        const [scale, y] = rings[ring];
        const r = width * scale * jitter[i % segments];
        return [
          Math.cos(angle) * r,
          // The terrace cap is planar, with one shared center instead of a vertical fan.
          y + (ring === 0 || (!crater && ring >= 5) ? 0 : Math.sin(angle * 5) * 0.28),
          Math.sin(angle) * r,
        ];
      };
      for (let r = 0; r < rings.length - 1; r++) {
        for (let i = 0; i < segments; i++) {
          const a = point(r, i),
            b = point(r, i + 1),
            c = point(r + 1, i + 1),
            d = point(r + 1, i);
          vertices.push(...a, ...b, ...d, ...b, ...c, ...d);
          const tint = new THREE.Color(r % 2 ? 0x484047 : 0x2d2930).multiplyScalar(
            0.78 + random() * 0.4,
          );
          for (let v = 0; v < 6; v++) colors.push(tint.r, tint.g, tint.b);
        }
      }
      const geometry = ownGeometry(new THREE.BufferGeometry());
      geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
      geometry.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3));
      geometry.computeVertexNormals();
      return geometry;
    };
    const cliffMaterial = ownMaterial(
      new THREE.MeshStandardMaterial({
        vertexColors: true,
        roughness: 1,
        flatShading: true,
        side: THREE.DoubleSide,
      }),
    );
    const mistEmitters: { x: number; y: number; z: number; size: number }[] = [];
    const impacts: { object: THREE.Mesh; phase: number; scale: number }[] = [];
    const ringGeometry = ownGeometry(new THREE.RingGeometry(0.76, 1, 32));

    const waterfall = (x: number, z: number, top: number, width: number, angle: number): void => {
      const root = new THREE.Group();
      root.position.set(x, 0, z);
      root.rotation.y = angle;
      falls.add(root);
      const height = top - lakeY;
      const geometry = ownGeometry(new THREE.PlaneGeometry(width, height, 10, 28));
      const positions = geometry.getAttribute('position');
      for (let i = 0; i < positions.count; i++) {
        positions.setZ(i, Math.sin(positions.getY(i) * 0.9) * 0.17 + random() * 0.1);
      }
      geometry.computeVertexNormals();
      mesh(root, geometry, surface, 0, (top + lakeY) / 2, 0);
      const feeder = mesh(
        root,
        cube,
        surface,
        0,
        top - 0.06,
        -width * 0.9,
        width,
        0.12,
        width * 1.8,
      );
      feeder.name = 'lava-fall-feeder';
      for (let i = 0; i < 3; i++) {
        const ring = mesh(root, ringGeometry, hot, 0, lakeY + 0.04 + i * 0.01, 0);
        ring.rotation.x = -Math.PI / 2;
        impacts.push({ object: ring, phase: i / 3, scale: width * 1.6 });
      }
      mistEmitters.push({ x, y: lakeY + 0.4, z, size: width * 1.7 });
    };
    for (const spill of options.spills ?? []) {
      waterfall(spill.x - cx, spill.z - cz, spill.top, spill.width, spill.angle);
    }

    const crystalCluster = (parent: THREE.Object3D, x: number, y: number, z: number): void => {
      for (let i = 0; i < 5; i++) {
        const size = 0.45 + random() * 0.65;
        const object = mesh(
          parent,
          shard,
          crystal,
          x + (random() - 0.5) * 1.8,
          y + size * 0.8,
          z + (random() - 0.5) * 1.8,
          size,
          size,
          size,
        );
        object.rotation.z = (random() - 0.5) * 0.65;
        object.rotation.x = (random() - 0.5) * 0.35;
      }
    };
    const treeMaterial = ownMaterial(
      new THREE.MeshStandardMaterial({ color: 0x211b22, roughness: 1 }),
    );
    const branch = ownGeometry(new THREE.CylinderGeometry(0.07, 0.15, 1, 5));
    const deadTree = (x: number, y: number, z: number): void => {
      const root = new THREE.Group();
      root.position.set(x, y, z);
      root.rotation.y = random() * Math.PI * 2;
      details.add(root);
      mesh(root, branch, treeMaterial, 0, 1.15, 0, 1.7, 2.8, 1.7).rotation.z = 0.12;
      for (let b = 0; b < 4; b++) {
        const direction = b % 2 ? 1 : -1;
        mesh(
          root,
          branch,
          treeMaterial,
          direction * 0.45,
          1.3 + b * 0.33,
          0,
          0.7,
          1.35,
          0.7,
        ).rotation.z = direction * -0.85;
        mesh(
          root,
          branch,
          treeMaterial,
          direction * 0.92,
          1.8 + b * 0.33,
          0,
          0.45,
          0.75,
          0.45,
        ).rotation.z = direction * -0.15;
      }
    };

    const terraceSpots: { x: number; z: number; width: number; height: number }[] = [];
    // Close shelves follow the actual footprint of long or branching maps, rather than a huge empty ring.
    for (let attempt = 0; attempt < 650 && terraceSpots.length < 38; attempt++) {
      const angle = random() * Math.PI * 2;
      const anchor = footprint.length
        ? footprint[Math.floor(random() * footprint.length)]
        : { x: cx, z: cz };
      const reach = 14 + random() * 48;
      const x = anchor.x - cx + Math.cos(angle) * reach;
      const z = anchor.z - cz + Math.sin(angle) * reach;
      const width = 7 + random() * 7;
      if (distanceToMap(x, z) < width * 1.5 + tileSize * 1.5) continue;
      if (terraceSpots.some(p => Math.hypot(x - p.x, z - p.z) < (width + p.width) * 1.45)) continue;
      const height = -2 + random() * 6;
      terraceSpots.push({ x, z, width, height });
      const object = mesh(terraces, cliff(width, height, 32), cliffMaterial, x, 0, z);
      object.name = 'basalt-terrace';
      if (terraceSpots.length % 3 === 0) {
        const fallAngle = Math.atan2(-x, -z);
        waterfall(
          x + Math.sin(fallAngle) * width * 0.9,
          z + Math.cos(fallAngle) * width * 0.9,
          height,
          1 + random() * 1.4,
          fallAngle,
        );
      }
      crystalCluster(details, x + width * 0.3, height, z);
      if (random() > 0.25) deadTree(x - width * 0.35, height, z - width * 0.2);
      // Angular spires provide a second silhouette above the broad, terraced cliffs.
      for (let i = 0; i < 2; i++) {
        const spire = mesh(
          details,
          shard,
          rock,
          x + (random() - 0.5) * width,
          height + 1.6,
          z + (random() - 0.5) * width,
          3.5,
          2 + random() * 2,
          3.5,
        );
        spire.rotation.z = (random() - 0.5) * 0.2;
      }
    }

    // Distant volcanic chain wraps all camera headings, with a taller hero summit to the east.
    for (let i = 0; i < 11; i++) {
      const angle = (i / 11) * Math.PI * 2 + 0.16;
      const reach = radius + 86 + (i % 3) * 12;
      const x = Math.cos(angle) * reach,
        z = Math.sin(angle) * reach;
      const height = i === 0 ? 48 : 20 + random() * 22;
      const width = 22 + random() * 13;
      const volcano = new THREE.Group();
      volcano.position.set(x, 0, z);
      volcanoes.add(volcano);
      const summit = cliff(width, height, 64, true);
      mesh(volcano, summit, cliffMaterial, 0, 0, 0);
      // Sample the actual faceted cone, so the glowing veins hug its faces instead of floating.
      const probe = new THREE.Mesh(summit, cliffMaterial);
      const ray = new THREE.Raycaster();
      const crater = mesh(
        volcano,
        ownGeometry(new THREE.CircleGeometry(width * 0.14, 40)),
        surface,
        0,
        height - 0.6,
        0,
      );
      crater.rotation.x = -Math.PI / 2;
      const rim = mesh(
        volcano,
        ownGeometry(new THREE.TorusGeometry(width * 0.17, 0.35, 6, 48)),
        hot,
        0,
        height - 0.3,
        0,
      );
      rim.rotation.x = Math.PI / 2;
      // Narrow molten streams run down the cone; terrain remains the dominant silhouette.
      for (let stream = 0; stream < 5; stream++) {
        const a = (stream / 5) * Math.PI * 2 + random() * 0.4;
        const path: THREE.Vector3[] = [];
        for (let p = 0; p <= 18; p++) {
          const t = p / 18;
          const radial = width * (0.16 + t * 0.9);
          const bend = a + Math.sin(t * 15 + stream) * 0.025;
          const px = Math.cos(bend) * radial,
            pz = Math.sin(bend) * radial;
          ray.set(new THREE.Vector3(px, height + 10, pz), new THREE.Vector3(0, -1, 0));
          const hit = ray.intersectObject(probe, false)[0];
          path.push(new THREE.Vector3(px, (hit?.point.y ?? lakeY) + 0.2, pz));
        }
        mesh(
          volcano,
          ownGeometry(
            new THREE.TubeGeometry(
              new THREE.CatmullRomCurve3(path),
              48,
              0.18 + random() * 0.16,
              5,
              false,
            ),
          ),
          surface,
          0,
          0,
          0,
        );
      }
      mistEmitters.push({ x, y: height, z, size: 7 + random() * 5 });
    }

    // Instanced rubble: rich close-range silhouettes without hundreds of extra draw calls.
    const rubble = new THREE.InstancedMesh(sphere, rock, 420);
    rubble.name = 'lava-rubble';
    let rubbleCount = 0;
    for (let i = 0; i < 1000 && rubbleCount < 420; i++) {
      const x = (random() - 0.5) * (radius * 2 + 130);
      const z = (random() - 0.5) * (radius * 2 + 130);
      if (distanceToMap(x, z) < tileSize * 1.5) continue;
      const size = 0.25 + random() * 1.1;
      dummy.position.set(x, lakeY + size * 0.18, z);
      dummy.rotation.set(random(), random() * 6, random());
      dummy.scale.set(size * 1.4, size * 0.5, size);
      dummy.updateMatrix();
      rubble.setMatrixAt(rubbleCount++, dummy.matrix);
    }
    rubble.count = rubbleCount;
    rubble.computeBoundingSphere();
    rubble.raycast = (): void => undefined;
    group.add(rubble);

    const creatures: { root: THREE.Group; y: number; phase: number }[] = [];
    for (let i = 0; i < Math.min(5, terraceSpots.length); i++) {
      const spot = terraceSpots[i * 2];
      if (!spot) break;
      const root = new THREE.Group();
      root.position.set(spot.x, spot.height + 0.7, spot.z + spot.width * 0.45);
      root.rotation.y = Math.atan2(-spot.x, -spot.z);
      actors.add(root);
      mesh(root, sphere, crystal, 0, 0, 0, 0.7, 0.65, 0.6);
      for (let p = 0; p < 8; p++) {
        const a = (p / 8) * Math.PI * 2;
        mesh(root, sphere, rock, Math.cos(a) * 0.5, Math.sin(a) * 0.4, 0, 0.35, 0.33, 0.6);
      }
      mesh(root, sphere, hot, -0.22, 0.12, 0.56, 0.09, 0.12, 0.07);
      mesh(root, sphere, hot, 0.22, 0.12, 0.56, 0.09, 0.12, 0.07);
      for (const side of [-1, 1])
        mesh(root, sphere, rock, side * 0.62, -0.45, 0.05, 0.34, 0.28, 0.4);
      creatures.push({ root, y: root.position.y, phase: i * 1.9 });
    }

    // Low-opacity instanced smoke shares one material and never writes to the depth buffer.
    const smokeMaterial = ownMaterial(
      new THREE.MeshStandardMaterial({
        color: 0x71616a,
        roughness: 1,
        transparent: true,
        opacity: 0.16,
        depthWrite: false,
        flatShading: true,
      }),
    );
    const smoke = new THREE.InstancedMesh(sphere, smokeMaterial, mistEmitters.length * 9);
    smoke.name = 'lava-fumaroles';
    smoke.frustumCulled = false;
    smoke.raycast = (): void => undefined;
    const emitterData: number[] = [];
    const puffData: number[] = [];
    // Identity transforms and emitter attributes are uploaded once; uTime drives the GPU motion.
    const identity = new THREE.Matrix4();
    mistEmitters.forEach((emitter, i) => {
      for (let p = 0; p < 9; p++) {
        smoke.setMatrixAt(i * 9 + p, identity);
        emitterData.push(emitter.x, emitter.y, emitter.z, emitter.size);
        puffData.push(p, i);
      }
    });
    const smokeGeometry = ownGeometry(sphere.clone());
    smoke.geometry = smokeGeometry;
    smokeGeometry.setAttribute(
      'aEmitter',
      new THREE.InstancedBufferAttribute(new Float32Array(emitterData), 4),
    );
    smokeGeometry.setAttribute(
      'aPuff',
      new THREE.InstancedBufferAttribute(new Float32Array(puffData), 2),
    );
    smokeMaterial.onBeforeCompile = (shader): void => {
      shader.uniforms['uTime'] = surface.uniforms['uTime'];
      shader.vertexShader =
        'uniform float uTime; attribute vec4 aEmitter; attribute vec2 aPuff;\n' +
        shader.vertexShader;
      shader.vertexShader = shader.vertexShader.replace(
        '#include <begin_vertex>',
        `
        float progress = fract(aPuff.x / 9.0 + uTime * 0.035);
        vec3 offset = aEmitter.xyz + vec3(
          progress * aEmitter.w * 0.8 + sin(aPuff.x * 7.0 + aPuff.y) * aEmitter.w * 0.2,
          progress * aEmitter.w * 3.0,
          cos(aPuff.x * 3.0 + aPuff.y) * aEmitter.w * progress * 0.45);
        vec3 transformed = position * aEmitter.w * (0.12 + progress * 0.5) + offset;
      `,
      );
    };
    smokeMaterial.customProgramCacheKey = (): string => 'lava-smoke-gpu-v1';
    group.add(smoke);
    const emberOrigins = new Float32Array(850 * 3);
    for (let i = 0; i < 850; i++) {
      emberOrigins[i * 3] = (random() - 0.5) * (radius * 2 + 115);
      emberOrigins[i * 3 + 1] = random() * 30;
      emberOrigins[i * 3 + 2] = (random() - 0.5) * (radius * 2 + 115);
    }
    const emberGeometry = ownGeometry(new THREE.BufferGeometry());
    emberGeometry.setAttribute('position', new THREE.BufferAttribute(emberOrigins, 3));
    emberGeometry.setAttribute(
      'aEmber',
      new THREE.Float32BufferAttribute(
        Array.from({ length: 850 }, (_, i) => i),
        1,
      ),
    );
    const emberMaterial = ownMaterial(
      new THREE.PointsMaterial({
        color: 0xffb359,
        size: 0.09,
        transparent: true,
        opacity: 0.72,
        depthWrite: false,
        blending: THREE.AdditiveBlending,
      }),
    );
    emberMaterial.onBeforeCompile = (shader): void => {
      shader.uniforms['uTime'] = surface.uniforms['uTime'];
      shader.vertexShader = 'uniform float uTime; attribute float aEmber;\n' + shader.vertexShader;
      shader.vertexShader = shader.vertexShader.replace(
        '#include <begin_vertex>',
        `
        vec3 transformed = vec3(
          position.x + sin(uTime * 0.12 + aEmber) * 1.4,
          mod(position.y + uTime * (0.4 + mod(aEmber, 9.0) * 0.08), 30.0) - 5.0,
          position.z + cos(uTime * 0.09 + aEmber) * 0.7);
      `,
      );
    };
    emberMaterial.customProgramCacheKey = (): string => 'lava-embers-gpu-v1';
    const embers = new THREE.Points(emberGeometry, emberMaterial);
    embers.name = 'lava-ash-and-embers';
    embers.raycast = (): void => undefined;
    embers.frustumCulled = false;
    group.add(embers);

    // Rock floor below the lava prevents the caldera from looking like a thin board edge.
    mesh(group, cube, strata, 0, lakeY - 3, 0, span, 4, span);

    // Hundreds of crystal shards and tree branches retain their polygons in three static batches.
    details.updateWorldMatrix(true, true);
    const inverse = details.matrixWorld.clone().invert();
    const batches = new Map<THREE.Material, THREE.BufferGeometry[]>();
    details.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      const material = object.material as THREE.Material;
      const transformed = (object.geometry as THREE.BufferGeometry)
        .clone()
        .applyMatrix4(new THREE.Matrix4().multiplyMatrices(inverse, object.matrixWorld));
      const batch = batches.get(material) ?? [];
      batch.push(transformed);
      batches.set(material, batch);
    });
    details.clear();
    batches.forEach((pieces, material) => {
      // Primitives differ in indexing; normalize before combining them.
      const normalized = pieces.map(piece => (piece.index ? piece.toNonIndexed() : piece));
      const combined = mergeGeometries(normalized, false);
      if (combined) mesh(details, ownGeometry(combined), material, 0, 0, 0);
      pieces.forEach(piece => piece.dispose());
      normalized.forEach((piece, i) => {
        if (piece !== pieces[i]) piece.dispose();
      });
    });

    let time = 0;
    let initialized = false;
    const update = (dt: number, reducedMotion: boolean): void => {
      if (disposed) return;
      const nextTime = time + (!reducedMotion && Number.isFinite(dt) ? Math.max(0, dt) : 0);
      // Reduced motion freezes both the visual state and the CPU/GPU particle uploads.
      if (initialized && nextTime === time) return;
      initialized = true;
      time = nextTime;
      surface.uniforms['uTime'].value = time;
      for (const impact of impacts) {
        const phase = (time * 0.24 + impact.phase) % 1;
        impact.object.scale.setScalar(impact.scale * (0.35 + phase * 0.9));
      }
      creatures.forEach(({ root, y, phase }) => {
        root.position.y = y + Math.sin(time * 1.5 + phase) * 0.1;
        root.rotation.z = Math.sin(time * 0.7 + phase) * 0.05;
      });
    };
    update(0, true);
    return {
      group,
      glow,
      sky: new THREE.Color(LAVA_ATMOSPHERE.sky),
      surface,
      cameraFar: Math.max(300, skyRadius + radius + 60),
      update,
      dispose,
    };
  } catch (error) {
    dispose();
    throw error;
  }
}
