import * as THREE from 'three';
import { seededRand } from './zombie-props';
import { WorldTextures } from './world-3d.textures';
import { buildRailTimeCar, RAIL_TIME_CAR_LENGTH } from './rail-time-car';
import type { WorldFootprint } from './world-footprint';

/** Art palette belongs to the 3D biome, independently of the application UI theme. */
export const DESERT_DAY = {
  sky: 0x91b4c5,
  haze: 0xd9d9ca,
  ground: 0xd6bd88,
  strata: [0x9a7058, 0xb78b67, 0xc49a73, 0xa87d60, 0xd2ad81],
};

export interface DesertScenery {
  group: THREE.Group;
  sky: THREE.Texture;
  update(dt: number, reducedMotion: boolean): void;
  setTimeCar(model: THREE.Group): void;
  dispose(): void;
}

/** Entirely owned geometry: no asset-cache resources are disposed by this scenery. */
export function buildDesertScenery(
  textures: WorldTextures,
  cx: number,
  cz: number,
  islandRadius: number,
  timeCarModel: THREE.Group | null,
  footprint?: WorldFootprint,
): DesertScenery {
  const radius = Math.max(12, islandRadius);
  const halfTrack = Math.max(52, radius * 1.25);
  const tunnelDepth = 36;
  const trackZ = footprint?.land.length ? footprint.minZ - 39 : cz - radius - 39;
  const trackY = 6;
  const random = seededRand(8417);
  const group = new THREE.Group();
  group.name = 'desert-scenery';
  const geometries = new Set<THREE.BufferGeometry>();
  const materials = new Set<THREE.Material>();
  const ownedTextures = new Set<THREE.Texture>();
  const geometry = <T extends THREE.BufferGeometry>(value: T): T => {
    geometries.add(value);
    return value;
  };
  const material = <T extends THREE.Material>(value: T): T => {
    materials.add(value);
    return value;
  };
  let disposed = false;
  let disposeTimeCar = (): void => undefined;
  const dispose = (): void => {
    if (disposed) return;
    disposed = true;
    group.removeFromParent();
    disposeTimeCar();
    group.traverse(object => {
      if ((object as THREE.InstancedMesh).isInstancedMesh)
        (object as THREE.InstancedMesh).dispose();
    });
    geometries.forEach(value => value.dispose());
    materials.forEach(value => value.dispose());
    ownedTextures.forEach(value => value.dispose());
  };
  try {
    const box = geometry(new THREE.BoxGeometry(1, 1, 1));
    const rock = geometry(new THREE.CylinderGeometry(0.82, 1, 1, 7, 1));
    const stoneMaterials = DESERT_DAY.strata.map(color =>
      material(new THREE.MeshLambertMaterial({ color, flatShading: true })),
    );
    const addMesh = (
      parent: THREE.Object3D,
      shape: THREE.BufferGeometry,
      surface: THREE.Material,
      x: number,
      y: number,
      z: number,
      sx: number,
      sy: number,
      sz: number,
    ): THREE.Mesh => {
      const mesh = new THREE.Mesh(shape, surface);
      mesh.position.set(x, y, z);
      mesh.scale.set(sx, sy, sz);
      mesh.receiveShadow = true;
      // Decorative meshes never intercept pointer selection, even with a scene-wide raycast.
      mesh.raycast = (): void => undefined;
      parent.add(mesh);
      return mesh;
    };

    const sky = textures.desertSky();
    ownedTextures.add(sky);
    const sand = textures.desertSand();
    ownedTextures.add(sand);
    const span = Math.max(460, radius * 9);
    sand.repeat.set(span / 28, span / 28);
    const groundGeometry = geometry(new THREE.PlaneGeometry(span, span, 112, 112));
    groundGeometry.rotateX(-Math.PI / 2);
    const positions = groundGeometry.getAttribute('position');
    const colors: number[] = [];
    const lightSand = new THREE.Color(0xe5d5af);
    const darkSand = new THREE.Color(0xae9874);
    for (let i = 0; i < positions.count; i++) {
      const x = positions.getX(i);
      const z = positions.getZ(i);
      const distance = Math.hypot(x, z);
      const relief = THREE.MathUtils.smoothstep(distance, radius + 5, radius + 28);
      const wave = Math.sin(x * 0.055 + Math.sin(z * 0.033) * 2);
      positions.setY(i, relief * (wave * 0.65 + Math.cos(z * 0.043) * 0.45));
      const color = lightSand.clone().lerp(darkSand, 0.3 + wave * 0.18 + Math.sin(z * 0.09) * 0.1);
      colors.push(color.r, color.g, color.b);
    }
    groundGeometry.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3));
    groundGeometry.computeVertexNormals();
    const ground = addMesh(
      group,
      groundGeometry,
      material(new THREE.MeshLambertMaterial({ map: sand, vertexColors: true })),
      cx,
      -0.24,
      cz,
      1,
      1,
      1,
    );
    ground.name = 'desert-ground';

    const cliffs = new THREE.Group();
    cliffs.name = 'desert-cliffs';
    group.add(cliffs);
    // Continuous eroded slopes rather than separate cylinders stacked like steps.
    const mountain = (variant: number, distant: boolean): THREE.BufferGeometry => {
      const vertices: number[] = [];
      const colors: number[] = [];
      const indices: number[] = [];
      const sides = 11;
      const levels = 9;
      for (let level = 0; level <= levels; level++) {
        const t = level / levels;
        for (let side = 0; side < sides; side++) {
          const angle = (side / sides) * Math.PI * 2;
          const erosion =
            1 +
            0.13 * Math.sin(angle * 3 + variant * 1.7) +
            0.07 * Math.sin(angle * 5 + t * 4 + variant);
          const width = (0.035 + Math.pow(1 - t, 0.72)) * erosion;
          const y = t * (1 + 0.035 * Math.sin(angle * 2 + variant) * (1 - t));
          vertices.push(
            Math.cos(angle) * width + t * t * (0.1 + variant * 0.045),
            y,
            Math.sin(angle) * width + Math.sin(t * 3 + variant) * t * 0.12,
          );
          const band = THREE.MathUtils.clamp(y * 4 + Math.sin(angle * 2 + t * 3) * 0.18, 0, 3.99);
          const layer = Math.floor(band);
          const color = new THREE.Color(DESERT_DAY.strata[layer]).lerp(
            new THREE.Color(DESERT_DAY.strata[layer + 1]),
            band - layer,
          );
          if (distant) color.lerp(new THREE.Color(DESERT_DAY.haze), 0.48);
          colors.push(color.r, color.g, color.b);
        }
      }
      for (let level = 0; level < levels; level++) {
        for (let side = 0; side < sides; side++) {
          const a = level * sides + side;
          const b = level * sides + ((side + 1) % sides);
          indices.push(a, a + sides, b, b, a + sides, b + sides);
        }
      }
      // The small, irregular summit is capped; its lateral drift makes each variant asymmetric.
      for (let side = 1; side < sides - 1; side++)
        indices.push(levels * sides, levels * sides + side + 1, levels * sides + side);
      const mesh = geometry(new THREE.BufferGeometry());
      mesh.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
      mesh.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3));
      mesh.setIndex(indices);
      mesh.computeVertexNormals();
      return mesh;
    };
    const mountainVariants = [0, 1, 2].map(variant => mountain(variant, false));
    const distantVariants = [0, 1, 2].map(variant => mountain(variant, true));
    const mountainSurface = material(
      new THREE.MeshLambertMaterial({ vertexColors: true, flatShading: true }),
    );
    const mesa = (x: number, z: number, width: number, height: number, distant = false): void => {
      // Keep random rock formations out of the full railway corridor, including the tunnel approaches.
      if (
        Math.abs(z - trackZ) < width * 2 + 3 &&
        Math.abs(x - cx) < halfTrack + tunnelDepth + width * 2
      )
        return;
      const cluster = new THREE.Group();
      const localX = x - cx;
      const localZ = z - cz;
      const relief = THREE.MathUtils.smoothstep(
        Math.hypot(localX, localZ),
        radius + 5,
        radius + 28,
      );
      const wave = Math.sin(localX * 0.055 + Math.sin(localZ * 0.033) * 2);
      const baseY = -0.24 + relief * (wave * 0.65 + Math.cos(localZ * 0.043) * 0.45) - 0.15;
      cluster.position.set(x, baseY, z);
      cluster.rotation.y = random() * Math.PI;
      cliffs.add(cluster);
      for (let tower = 0; tower < 3; tower++) {
        const offset = (tower - 1) * width * 0.5;
        const h = height * (tower === 1 ? 1 : 0.48 + random() * 0.25);
        const variant = Math.floor(random() * mountainVariants.length);
        addMesh(
          cluster,
          (distant ? distantVariants : mountainVariants)[variant],
          mountainSurface,
          offset,
          0,
          0,
          width,
          h,
          width * 0.65,
        );
      }
    };
    // Low foreground outcrops leave the board readable; tall formations live beyond the railway.
    const foreground = footprint?.land.length ? footprint.anchors(18, 40, 18) : null;
    for (let i = 0; i < (foreground?.length ?? 18); i++) {
      const angle = (i / 18) * Math.PI * 2;
      const rear = Math.sin(angle) < -0.2;
      const distance = radius + (rear ? 65 : 48) + random() * 13;
      mesa(
        foreground?.[i].x ?? cx + Math.cos(angle) * distance,
        foreground?.[i].z ?? cz + Math.sin(angle) * distance,
        5 + random() * 4,
        rear ? 17 + random() * 15 : 2 + random() * 3,
      );
    }
    for (let i = 0; i < 10; i++) {
      const angle = Math.PI + (i / 9) * Math.PI;
      const distance = radius + 120;
      mesa(
        cx + Math.cos(angle) * distance,
        cz + Math.sin(angle) * distance,
        12 + random() * 9,
        24 + random() * 19,
        true,
      );
    }
    // Sparse, grounded scree outside the route, without a second ring of tile-like shapes.
    const scree = geometry(new THREE.IcosahedronGeometry(1, 0));
    const gravel = new THREE.Group();
    group.add(gravel);
    const screeAnchors = footprint?.land.length ? footprint.anchors(6, 7, 1) : null;
    for (let i = 0; i < (screeAnchors?.length ?? 90); i++) {
      const angle = random() * Math.PI * 2;
      const distance = radius + 9 + random() * 45;
      const size = 0.12 + random() * 0.55;
      addMesh(
        gravel,
        scree,
        stoneMaterials[i % 5],
        screeAnchors?.[i].x ?? cx + Math.cos(angle) * distance,
        -0.12,
        screeAnchors?.[i].z ?? cz + Math.sin(angle) * distance,
        size,
        size * 0.6,
        size,
      );
    }

    const timber = material(new THREE.MeshLambertMaterial({ color: 0x655342 }));
    const iron = material(new THREE.MeshLambertMaterial({ color: 0x424b4d }));
    const brass = material(new THREE.MeshLambertMaterial({ color: 0xbba16c }));
    const red = material(new THREE.MeshLambertMaterial({ color: 0x784a42 }));
    const locomotive = material(new THREE.MeshLambertMaterial({ color: 0x354e50 }));
    const railway = new THREE.Group();
    railway.name = 'desert-railway';
    group.add(railway);
    const railEnd = halfTrack + tunnelDepth;
    for (const side of [-1, 1]) {
      addMesh(railway, box, iron, cx, trackY, trackZ + side * 0.55, railEnd * 2, 0.13, 0.12);
      addMesh(railway, box, timber, cx, trackY - 0.65, trackZ + side * 0.7, railEnd * 2, 0.4, 0.25);
    }
    for (let x = -railEnd; x <= railEnd; x += 2) {
      addMesh(railway, box, timber, cx + x, trackY - 0.15, trackZ, 0.3, 0.16, 1.7);
    }
    for (let x = -halfTrack + 2; x < halfTrack; x += 9) {
      for (const side of [-1, 1]) {
        addMesh(
          railway,
          box,
          timber,
          cx + x,
          trackY / 2 - 0.3,
          trackZ + side * 0.65,
          0.35,
          trackY,
          0.35,
        );
      }
      const brace = addMesh(
        railway,
        box,
        timber,
        cx + x + 3.2,
        trackY / 2 - 0.3,
        trackZ,
        0.22,
        8,
        0.22,
      );
      brace.rotation.z = -0.82;
    }

    // Extruded rock with a real arched void: the train and rails never intersect solid mountain.
    const springY = trackY + 2.7;
    const opening = (): THREE.Path => {
      const hole = new THREE.Path();
      hole.moveTo(-2, trackY - 0.28);
      hole.lineTo(-2, springY);
      hole.absarc(0, springY, 2, Math.PI, 0, true);
      hole.lineTo(2, trackY - 0.28);
      hole.closePath();
      return hole;
    };
    const profile = new THREE.Shape();
    profile.moveTo(-16, -1.5);
    profile.lineTo(17, -1.5);
    profile.lineTo(15, 3.8);
    profile.lineTo(12.4, 7.2);
    profile.lineTo(10.5, 10.8);
    profile.lineTo(7.5, 13.2);
    profile.lineTo(5.7, 18.5);
    profile.lineTo(2.8, 20.1);
    profile.lineTo(0.7, 23.5);
    profile.lineTo(-2.6, 20.8);
    profile.lineTo(-4.3, 17.2);
    profile.lineTo(-7.8, 14.6);
    profile.lineTo(-9.4, 9.9);
    profile.lineTo(-12.8, 6.3);
    profile.lineTo(-14.2, 2.5);
    profile.closePath();
    profile.holes.push(opening());
    const tunnelGeometry = geometry(
      new THREE.ExtrudeGeometry(profile, {
        depth: tunnelDepth,
        steps: 12,
        bevelEnabled: false,
        curveSegments: 10,
      }),
    );
    tunnelGeometry.rotateY(Math.PI / 2);
    const rockColors: number[] = [];
    const tunnelVertices = tunnelGeometry.getAttribute('position');
    for (let i = 0; i < tunnelVertices.count; i++) {
      const x = tunnelVertices.getX(i);
      const y = tunnelVertices.getY(i);
      const z = tunnelVertices.getZ(i);
      // The bore and portal stay exact; only the surrounding rock is weathered and rounded.
      const bore = Math.abs(z) <= 2.75 && y >= trackY - 0.6 && y <= springY + 2.9;
      if (!bore) {
        const bulge = Math.sin((x / tunnelDepth) * Math.PI);
        const end = x < tunnelDepth / 2 ? 1 : -1;
        const inset = (1 - bulge) * (3.8 + Math.sin(z * 0.35 + y * 0.27) * 1.4);
        const newY =
          y < 0
            ? y
            : y * (0.83 + bulge * 0.17) +
              Math.sin(x * 0.31 + z * 0.7) * THREE.MathUtils.smoothstep(y, 10, 18) * 0.7;
        tunnelVertices.setXYZ(
          i,
          x + end * inset,
          newY,
          z * (0.91 + bulge * 0.13 + Math.sin(x * 0.4 + y * 0.45) * 0.045),
        );
      }
      const band = THREE.MathUtils.clamp(tunnelVertices.getY(i) / 6, 0, 3.99);
      const layer = Math.floor(band);
      const color = new THREE.Color(DESERT_DAY.strata[layer]).lerp(
        new THREE.Color(DESERT_DAY.strata[layer + 1]),
        band - layer,
      );
      rockColors.push(color.r, color.g, color.b);
    }
    tunnelVertices.needsUpdate = true;
    tunnelGeometry.computeVertexNormals();
    tunnelGeometry.setAttribute('color', new THREE.Float32BufferAttribute(rockColors, 3));
    const tunnelMaterial = material(
      new THREE.MeshLambertMaterial({ vertexColors: true, flatShading: true }),
    );
    const rimShape = new THREE.Shape();
    rimShape.moveTo(-2.65, trackY - 0.45);
    rimShape.lineTo(2.65, trackY - 0.45);
    rimShape.lineTo(2.65, springY);
    rimShape.absarc(0, springY, 2.65, 0, Math.PI, false);
    rimShape.closePath();
    rimShape.holes.push(opening());
    const rimGeometry = geometry(
      new THREE.ExtrudeGeometry(rimShape, {
        depth: 0.7,
        bevelEnabled: false,
        curveSegments: 10,
      }),
    );
    rimGeometry.rotateY(Math.PI / 2);
    const rimMaterial = material(
      new THREE.MeshLambertMaterial({ color: 0xbba486, flatShading: true }),
    );
    const darkness = material(new THREE.MeshBasicMaterial({ color: 0x171715 }));
    const tunnels = new THREE.Group();
    tunnels.name = 'desert-tunnels';
    group.add(tunnels);
    for (const side of [-1, 1]) {
      const tunnel = new THREE.Group();
      tunnel.name = side < 0 ? 'desert-tunnel-west' : 'desert-tunnel-east';
      tunnels.add(tunnel);
      const startX = cx + (side < 0 ? -halfTrack - tunnelDepth : halfTrack);
      const body = addMesh(tunnel, tunnelGeometry, tunnelMaterial, startX, 0, trackZ, 1, 1, 1);
      body.name = 'desert-tunnel-rock';
      addMesh(tunnel, rimGeometry, rimMaterial, cx + side * halfTrack - 0.35, 0, trackZ, 1, 1, 1);
      // Recessed darkness closes the far end; the full train remains in front of this wall.
      addMesh(
        tunnel,
        box,
        darkness,
        cx + side * (railEnd - 0.5),
        trackY + 2,
        trackZ,
        0.4,
        5.3,
        4.1,
      );
    }
    const train = new THREE.Group();
    train.name = 'desert-train';
    group.add(train);
    const wheelGeo = geometry(new THREE.CylinderGeometry(0.4, 0.4, 0.15, 10));
    const boilerGeo = geometry(new THREE.CylinderGeometry(0.62, 0.62, 2.3, 10));
    const boiler = addMesh(train, boilerGeo, locomotive, 0.65, 1.15, 0, 1, 1, 1);
    boiler.rotation.z = Math.PI / 2;
    addMesh(train, box, locomotive, -0.95, 1.55, 0, 1.2, 1.6, 1.35);
    addMesh(train, box, iron, -0.95, 2.42, 0, 1.6, 0.18, 1.65);
    addMesh(train, box, brass, -0.8, 1.75, 0.69, 0.7, 0.55, 0.03);
    addMesh(train, box, brass, -0.8, 1.75, -0.69, 0.7, 0.55, 0.03);
    addMesh(train, rock, iron, 1.35, 2.1, 0, 0.28, 1, 0.28);
    addMesh(train, box, iron, 0, 0.55, 0, 3.5, 0.25, 1.35);
    const wheels: THREE.Mesh[] = [];
    for (let car = 0; car < 4; car++) {
      const x = -car * 3.7;
      if (car > 0) {
        addMesh(train, box, car === 2 ? timber : red, x, 1.15, 0, 3.05, 1.25, 1.35);
        addMesh(train, box, iron, x, 1.85, 0, 3.3, 0.18, 1.55);
        addMesh(train, box, iron, x + 1.75, 0.5, 0, 0.65, 0.12, 0.15);
      }
      for (const axle of [-1, 1]) {
        for (const side of [-1, 1]) {
          const wheel = addMesh(train, wheelGeo, iron, x + axle, 0.4, side * 0.73, 1, 1, 1);
          wheel.rotation.x = Math.PI / 2;
          wheels.push(wheel);
        }
      }
    }
    let timeCar = timeCarModel
      ? buildRailTimeCar(timeCarModel)
      : {
          group: new THREE.Group(),
          wheels: [],
          updateEffects: (_time: number, _strength: number): void => undefined,
          dispose: (): void => undefined,
        };
    disposeTimeCar = (): void => timeCar.dispose();
    timeCar.group.position.set(4.1, -0.055, 0);
    timeCar.group.visible = false;
    train.add(timeCar.group);
    wheels.push(...timeCar.wheels);
    const steam = new THREE.Group();
    steam.name = 'desert-steam';
    train.add(steam);
    const puffGeo = geometry(new THREE.IcosahedronGeometry(1, 1));
    const puffMaterial = material(
      new THREE.MeshBasicMaterial({
        color: 0xe7e5d9,
        transparent: true,
        opacity: 0.32,
        depthWrite: false,
      }),
    );
    for (let i = 0; i < 7; i++) addMesh(steam, puffGeo, puffMaterial, 0, 0, 0, 1, 1, 1);

    // Only the rolling stock fades in the deep tunnel; shared track materials stay opaque.
    const trainMaterials = new Map<THREE.Material, THREE.Material>();
    let carMaterials = new Map<THREE.Material, THREE.Material>();
    const fadingMaterials = new Set<THREE.Material>();
    const fadeMaterial = (
      source: THREE.Material,
      owner: Map<THREE.Material, THREE.Material>,
    ): THREE.Material => {
      if (source === puffMaterial) return source;
      let owned = owner.get(source);
      if (!owned) {
        owned = material(source.clone());
        owned.transparent = true;
        owned.alphaTest = 0.01;
        owner.set(source, owned);
        fadingMaterials.add(owned);
      }
      return owned;
    };
    const prepareFade = (root: THREE.Object3D, owner: Map<THREE.Material, THREE.Material>): void =>
      root.traverse(object => {
        const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
        if (!mesh.isMesh) return;
        mesh.material = Array.isArray(mesh.material)
          ? mesh.material.map(source => fadeMaterial(source, owner))
          : fadeMaterial(mesh.material, owner);
      });
    timeCar.group.removeFromParent();
    prepareFade(train, trainMaterials);
    prepareFade(timeCar.group, carMaterials);
    train.add(timeCar.group);

    // Shared meshes become a handful of draw calls rather than hundreds of individual rocks/sleepers.
    const batch = (parent: THREE.Group): void => {
      parent.updateMatrixWorld(true);
      const batches = new Map<THREE.Material, Map<THREE.BufferGeometry, THREE.Mesh[]>>();
      parent.traverse(object => {
        const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
        if (!mesh.isMesh) return;
        let shapes = batches.get(mesh.material);
        if (!shapes) {
          shapes = new Map();
          batches.set(mesh.material, shapes);
        }
        const meshes = shapes.get(mesh.geometry) ?? [];
        meshes.push(mesh);
        shapes.set(mesh.geometry, meshes);
      });
      const inverse = parent.matrixWorld.clone().invert();
      parent.clear();
      for (const [surface, shapes] of batches) {
        for (const [shape, meshes] of shapes) {
          const instances = new THREE.InstancedMesh(shape, surface, meshes.length);
          meshes.forEach((mesh, i) =>
            instances.setMatrixAt(i, inverse.clone().multiply(mesh.matrixWorld)),
          );
          instances.instanceMatrix.needsUpdate = true;
          instances.receiveShadow = true;
          instances.raycast = (): void => undefined;
          parent.add(instances);
        }
      }
    };
    batch(cliffs);
    batch(railway);
    batch(gravel);

    let elapsed = 0;
    let lastReducedMotion = false;
    const update = (dt: number, reducedMotion: boolean): void => {
      lastReducedMotion = reducedMotion;
      if (reducedMotion) {
        timeCar.group.visible = false;
        timeCar.updateEffects(0, 0);
        train.visible = true;
        steam.visible = false;
        puffMaterial.opacity = 0;
        train.position.set(cx + 8, trackY + 0.12, trackZ);
        fadingMaterials.forEach(value => {
          value.opacity = 1;
        });
        return;
      }
      elapsed += Math.max(0, dt);
      const phase = (elapsed - 15) % 45;
      const pass = Math.floor((elapsed - 15) / 45) + 1;
      timeCar.group.visible = elapsed >= 15 && pass % 3 === 0;
      // Leave space for the coupe to be completely inside the destination tunnel before hiding.
      const endOffset = timeCar.group.visible ? 26 : 32;
      train.visible = elapsed >= 15 && phase < 24;
      steam.visible = train.visible;
      train.position.set(
        cx - halfTrack - 20 + (phase / 24) * (halfTrack * 2 + 20 + endOffset),
        trackY + 0.12,
        trackZ,
      );
      if (!train.visible) {
        timeCar.updateEffects(0, 0);
        return;
      }
      const x = train.position.x - cx;
      const fade =
        THREE.MathUtils.smoothstep(x, -halfTrack - 20, -halfTrack - 15) *
        (1 - THREE.MathUtils.smoothstep(x, halfTrack + endOffset - 5, halfTrack + endOffset));
      fadingMaterials.forEach(value => {
        value.opacity = fade;
      });
      const carRear = x + timeCar.group.position.x - RAIL_TIME_CAR_LENGTH / 2;
      const fullyInsideTunnel = carRear >= halfTrack + 0.35;
      const travelStrength =
        timeCar.group.visible && !fullyInsideTunnel
          ? THREE.MathUtils.smoothstep(phase, 12, 14.5) * fade
          : 0;
      timeCar.updateEffects(phase, travelStrength);
      puffMaterial.opacity =
        0.32 *
        THREE.MathUtils.smoothstep(x, -halfTrack + 2, -halfTrack + 6) *
        (1 - THREE.MathUtils.smoothstep(x, halfTrack - 6, halfTrack - 2));
      steam.visible = puffMaterial.opacity > 0;
      for (const wheel of wheels) wheel.rotation.y = -phase * 5;
      steam.children.forEach((puff, i) => {
        const age = (phase * 0.65 + i / 7) % 1;
        puff.position.set(1.35 - age * 4, 2.65 + age * 3.5, Math.sin(i * 2) * age * 0.4);
        puff.scale.setScalar((0.22 + age * 0.9) * Math.sin(Math.PI * age));
      });
    };
    update(0, false);
    return {
      group,
      sky,
      update,
      setTimeCar: (model: THREE.Group): void => {
        if (disposed) return;
        const replacement = buildRailTimeCar(model);
        replacement.group.position.set(4.1, -0.055, 0);
        replacement.group.visible = timeCar.group.visible;
        const replacementMaterials = new Map<THREE.Material, THREE.Material>();
        try {
          prepareFade(replacement.group, replacementMaterials);
        } catch (error) {
          replacement.dispose();
          replacementMaterials.forEach(value => {
            fadingMaterials.delete(value);
            materials.delete(value);
            value.dispose();
          });
          throw error;
        }
        timeCar.group.removeFromParent();
        timeCar.dispose();
        carMaterials.forEach(value => {
          fadingMaterials.delete(value);
          materials.delete(value);
          value.dispose();
        });
        carMaterials = replacementMaterials;
        timeCar = replacement;
        train.add(timeCar.group);
        update(0, lastReducedMotion);
      },
      dispose,
    };
  } catch (error) {
    dispose();
    throw error;
  }
}
