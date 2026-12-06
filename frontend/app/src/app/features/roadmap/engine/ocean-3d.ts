import * as THREE from 'three';
import type { OceanShore } from './ocean-shore';

/**
 * Independent low-poly ocean that replaces the store table under the map.
 * Pure geometry + math (no renderer access), so it stays unit-testable like
 * the rest of the procedural scenery. It sits above the hex water tiles and
 * acts as the single visible water surface.
 */

/** Height of the ocean surface, between the sand and water hex levels. */
export const OCEAN_Y = -0.2;

/** Edge length of the square plane; the fog hides the rim. */
export const OCEAN_SPAN = 160;

/** Grid resolution; coarse on purpose to keep the low-poly look. */
export const OCEAN_SEGMENTS = 48;

/** Radial color bands, as fractions of the half-span. */
const SHORE_BAND_END = 0.45;
const MID_BAND_END = 0.75;

/** Per-vertex palette of the pirate sea. */
export interface OceanPalette {
  shore: number;
  mid: number;
  deep: number;
}

export const PIRATE_OCEAN_PALETTE: OceanPalette = {
  shore: 0x7fd4f2,
  mid: 0x1fb6c9,
  deep: 0x0a6b7d,
};

export const MEADOW_LAKE_PALETTE: OceanPalette = {
  shore: 0x4dd8e6,
  mid: 0x1a98c7,
  deep: 0x0c5478,
};

/** Live ocean instance owned by the 3D service. */
export interface Ocean {
  mesh: THREE.Mesh;
  update: (t: number) => void;
  dispose(): void;
}

/**
 * Gentle idle swell: two crossing trains plus a slow diagonal drift.
 * Bounded by construction well under the hex water level.
 */
export function oceanWaveHeight(x: number, z: number, t: number): number {
  return (
    0.07 * Math.sin(x * 0.25 + t * 1.1) +
    0.05 * Math.sin(z * 0.31 - t * 0.8) +
    0.03 * Math.sin((x + z) * 0.12 + t * 0.5)
  );
}

/** Flat band color by radial distance from the island center. */
export function oceanColorAt(dist: number, span: number, palette: OceanPalette): THREE.Color {
  const r = dist / (span / 2);
  const color = new THREE.Color();
  if (r < SHORE_BAND_END) color.setHex(palette.shore);
  else if (r < MID_BAND_END) color.setHex(palette.mid);
  else color.setHex(palette.deep);
  return color;
}

/** Builds the ocean mesh; call `update(t)` every frame to animate it. */
export function buildOcean(
  span: number = OCEAN_SPAN,
  palette: OceanPalette = PIRATE_OCEAN_PALETTE,
  shore: OceanShore | null = null,
): Ocean {
  const geo = new THREE.PlaneGeometry(span, span, OCEAN_SEGMENTS, OCEAN_SEGMENTS);
  geo.rotateX(-Math.PI / 2);
  const pos = geo.getAttribute('position') as THREE.BufferAttribute;
  const colors = new Float32Array(pos.count * 3);
  for (let i = 0; i < pos.count; i++) {
    const col = oceanColorAt(Math.hypot(pos.getX(i), pos.getZ(i)), span, palette);
    colors[i * 3] = col.r;
    colors[i * 3 + 1] = col.g;
    colors[i * 3 + 2] = col.b;
  }
  geo.setAttribute('color', new THREE.BufferAttribute(colors, 3));
  const mat = new THREE.MeshStandardMaterial({
    vertexColors: true,
    flatShading: true,
    roughness: 0.42,
    metalness: 0.04,
  });
  const fallback = shore ? null : new THREE.DataTexture(new Uint8Array([255, 255, 0, 255]), 1, 1);
  if (fallback) fallback.needsUpdate = true;
  const uniforms = {
    uOceanTime: { value: 0 },
    uOceanShore: { value: shore?.texture ?? fallback },
    uOceanShoreOrigin: { value: shore?.origin ?? new THREE.Vector2() },
    uOceanShoreSize: { value: shore?.size ?? new THREE.Vector2(1, 1) },
    uOceanShoreScale: { value: shore?.distanceScale ?? 20 },
    uOceanHasShore: { value: shore ? 1 : 0 },
    uOceanNear: { value: new THREE.Color(palette.shore) },
    uOceanMid: { value: new THREE.Color(palette.mid) },
    uOceanDeep: { value: new THREE.Color(palette.deep) },
    uOceanFoam: { value: new THREE.Color(0xdff4ed) },
  };
  mat.onBeforeCompile = (shader): void => {
    Object.assign(shader.uniforms, uniforms);
    shader.vertexShader = `varying vec2 vOceanXZ;\n${shader.vertexShader}`.replace(
      '#include <begin_vertex>',
      '#include <begin_vertex>\nvOceanXZ = (modelMatrix * vec4(transformed, 1.0)).xz;',
    );
    shader.fragmentShader = `
      varying vec2 vOceanXZ;
      uniform float uOceanTime;
      uniform sampler2D uOceanShore;
      uniform vec2 uOceanShoreOrigin;
      uniform vec2 uOceanShoreSize;
      uniform float uOceanShoreScale;
      uniform float uOceanHasShore;
      uniform vec3 uOceanNear;
      uniform vec3 uOceanMid;
      uniform vec3 uOceanDeep;
      uniform vec3 uOceanFoam;
      float oceanHash(vec2 p) {
        return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
      }
      float oceanNoise(vec2 p) {
        vec2 cell = floor(p);
        vec2 f = fract(p);
        vec2 u = f * f * (3.0 - 2.0 * f);
        return mix(mix(oceanHash(cell), oceanHash(cell + vec2(1.0, 0.0)), u.x),
          mix(oceanHash(cell + vec2(0.0, 1.0)), oceanHash(cell + vec2(1.0, 1.0)), u.x), u.y);
      }
      ${shader.fragmentShader}
    `
      .replace(
        '#include <color_fragment>',
        `
      #include <color_fragment>
      vec2 waterP = vOceanXZ;
      float waterT = uOceanTime;
      vec2 shoreInfo = texture2D(uOceanShore, (waterP - uOceanShoreOrigin) / uOceanShoreSize).rg;
      float shoreDistance = shoreInfo.r * uOceanShoreScale;
      if (uOceanHasShore > 0.5) {
        vec3 coastalColor = mix(uOceanNear, uOceanMid, smoothstep(0.5, 6.0, shoreDistance));
        diffuseColor.rgb = mix(coastalColor, uOceanDeep, smoothstep(5.0, 18.0, shoreDistance));
      }
      float waterNoiseA = oceanNoise(waterP * 0.35 + vec2(waterT * 0.05, -waterT * 0.03));
      float waterNoiseB = oceanNoise(waterP * 0.57 + vec2(-waterT * 0.04, waterT * 0.06) + 17.0);
      float waterDetail = 1.0 - smoothstep(0.5, 2.0, length(fwidth(waterP)));
      float waterPhaseA = dot(waterP, vec2(1.45, 0.62)) - waterT * 0.9 + waterNoiseA * 5.0;
      float waterPhaseB = dot(waterP, vec2(-0.8, 2.15)) + waterT * 1.1 + waterNoiseB * 3.0;
      float waterA = sin(waterPhaseA);
      float waterB = sin(waterPhaseB);
      diffuseColor.rgb *= 0.94 + (waterA * 0.07 + waterB * 0.03) * waterDetail + (waterNoiseA - 0.5) * 0.06;
      float coastWave = sin(shoreDistance * 4.2 - waterT * 1.6
        + waterNoiseB * 2.4);
      float coastFoam = smoothstep(0.72, 0.98, coastWave)
        * (1.0 - smoothstep(0.4, 2.6, shoreDistance)) * shoreInfo.g * uOceanHasShore
        * (0.35 + 0.65 * waterNoiseA);
      float crestFoam = smoothstep(0.96, 1.0, waterA) * smoothstep(0.6, 0.84, waterNoiseB) * 0.12 * waterDetail;
      diffuseColor.rgb = mix(diffuseColor.rgb, uOceanFoam, max(coastFoam * 0.6, crestFoam));
    `,
      )
      .replace(
        '#include <normal_fragment_begin>',
        `
      #include <normal_fragment_begin>
      vec2 waterSlope = vec2(1.45, 0.62) * cos(waterPhaseA) * 0.055
        + vec2(-0.8, 2.15) * cos(waterPhaseB) * 0.028;
      normal = normalize(normal + mat3(viewMatrix) * vec3(-waterSlope.x, 0.0, -waterSlope.y) * waterDetail);
      float waterFresnel = pow(1.0 - clamp(dot(normal, normalize(vViewPosition)), 0.0, 1.0), 3.0);
      diffuseColor.rgb = mix(diffuseColor.rgb, uOceanFoam, waterFresnel * 0.12);
    `,
      );
  };
  mat.customProgramCacheKey = (): string => 'living-ocean-v1';
  const mesh = new THREE.Mesh(geo, mat);
  mesh.position.y = OCEAN_Y;
  mesh.receiveShadow = true;
  const update = (t: number): void => {
    uniforms.uOceanTime.value = t;
    for (let i = 0; i < pos.count; i++) {
      pos.setY(i, oceanWaveHeight(pos.getX(i) + mesh.position.x, pos.getZ(i) + mesh.position.z, t));
    }
    pos.needsUpdate = true;
    geo.computeVertexNormals();
  };
  let disposed = false;
  return {
    mesh,
    update,
    dispose: (): void => {
      if (disposed) return;
      disposed = true;
      mesh.removeFromParent();
      geo.dispose();
      mat.dispose();
      shore?.texture.dispose();
      fallback?.dispose();
    },
  };
}

/** Arrival distance: reaching the waypoint picks a new one. */
export const WANDER_ARRIVE_DIST = 1.5;

/** Max turn rate of the wandering ship, radians per second. */
export const WANDER_TURN_RATE = 1.2;

/** Step result of the ship steering. */
export interface ShipStep {
  x: number;
  z: number;
  heading: number;
  arrived: boolean;
}

/**
 * Random waypoint on the ring around the island, away from playable water.
 * `rand` is injectable so tests stay deterministic.
 */
export function pickWanderTarget(
  cx: number,
  cz: number,
  minR: number,
  maxR: number,
  rand: () => number = Math.random,
): [number, number] {
  const angle = rand() * Math.PI * 2;
  const radius = minR + rand() * Math.max(0, maxR - minR);
  return [cx + Math.cos(angle) * radius, cz + Math.sin(angle) * radius];
}

/** Max angular step between consecutive waypoints, so paths hug the ring. */
export const WANDER_ARC_SWING = 1.1;

/**
 * Next waypoint near the current bearing: same ring, at most `maxSwing`
 * radians away, in the `atan2(dx, dz)` bearing convention the ship steers
 * with. Keeps consecutive legs on the ring instead of crossing the middle.
 */
export function pickWanderTargetArc(
  cx: number,
  cz: number,
  minR: number,
  maxR: number,
  fromBearing: number,
  maxSwing: number = WANDER_ARC_SWING,
  rand: () => number = Math.random,
): [number, number] {
  const bearing = fromBearing + (rand() * 2 - 1) * maxSwing;
  const radius = minR + rand() * Math.max(0, maxR - minR);
  return [cx + Math.sin(bearing) * radius, cz + Math.cos(bearing) * radius];
}

/**
 * Steers toward the waypoint bow-first: turns toward it (clamped) and advances
 * along the new heading. Forward is (sin h, cos h), matching the boat code.
 */
export function stepShipToward(
  x: number,
  z: number,
  heading: number,
  tx: number,
  tz: number,
  speed: number,
  dt: number,
  turnRate: number = WANDER_TURN_RATE,
): ShipStep {
  const dx = tx - x;
  const dz = tz - z;
  const dist = Math.hypot(dx, dz);
  if (dist < WANDER_ARRIVE_DIST) return { x, z, heading, arrived: true };
  const want = Math.atan2(dx, dz);
  let diff = want - heading;
  while (diff > Math.PI) diff -= Math.PI * 2;
  while (diff < -Math.PI) diff += Math.PI * 2;
  const turn = Math.max(-turnRate * dt, Math.min(turnRate * dt, diff));
  const next = heading + turn;
  const step = Math.min(speed * dt, dist);
  return {
    x: x + Math.sin(next) * step,
    z: z + Math.cos(next) * step,
    heading: next,
    arrived: false,
  };
}
