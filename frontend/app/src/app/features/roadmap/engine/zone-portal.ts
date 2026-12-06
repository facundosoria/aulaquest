import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import type { Biome } from '../domain/world-gen/world-gen';
import {
  ARCH_OPENING,
  BASE_TOP,
  OVERLAP,
  PortalKit,
  SPRING,
  archDims,
  blockAngle,
  openingShape,
  seededRandom,
  shade,
  type PortalOpening,
} from './zone-portal-kit';
import { PORTAL_STYLES, type PortalStyle, type StyleContext } from './zone-portal-styles';

/**
 * The portal to a zone (subsection, HU-58): a structure in the style of its biome (a stone arch, a
 * torii, an ice arch...) around a see-through surface whose edge beats, with sparks drawn into it.
 * The same one stands on a zone's island in the archipelago and inside its unit's island, so the
 * student recognizes it in both places. Procedural: no extra 3D asset.
 */

/** What a zone's portal shows: open, locked (its rules are not met) or complete. */
export type PortalState = 'open' | 'locked' | 'complete';

/** Colors by state: the surface, its edge and gem, and how see-through the surface is. */
const PORTAL_COLORS: Record<PortalState, { core: number; ring: number; opacity: number }> = {
  open: { core: 0x7c3aed, ring: 0xa78bfa, opacity: 0.8 },
  locked: { core: 0x374151, ring: 0xdc2626, opacity: 0.55 },
  complete: { core: 0x16a34a, ring: 0x4ade80, opacity: 0.8 },
};

const PORTAL_LABEL_COLORS: Record<PortalState, { line: string; highlight: string; glow: string }> =
  {
    open: { line: '#a78bfa', highlight: '#f0c8ff', glow: 'rgba(167, 139, 250, 0.95)' },
    locked: { line: '#dc2626', highlight: '#fecaca', glow: 'rgba(220, 38, 38, 0.95)' },
    complete: { line: '#4ade80', highlight: '#dcfce7', glow: 'rgba(74, 222, 128, 0.95)' },
  };

/** A portal built: what is added to the scene, its surface, and what moves it every frame. */
export interface ZonePortal {
  readonly group: THREE.Group;
  readonly core: THREE.Mesh;
  /**
   * Moves the portal: its beating edge, the sparks and the biome's own animations. Not called
   * while the student asks for reduced motion, so the portal then stays still.
   * @param time seconds since the world started
   * @param dt seconds since the last frame
   */
  readonly update: (time: number, dt: number) => void;
  /**
   * Takes the portal out of the scene and releases what it owns on the GPU: its geometries,
   * materials and their textures, including the name tag hung on it. Call it before replacing or
   * removing the portal.
   */
  readonly dispose: () => void;
}

/**
 * Releases everything a portal's group owns. Sprites share one geometry across three.js, so only
 * their material and texture are released.
 */
function disposePortalGroup(group: THREE.Group): void {
  group.removeFromParent();
  group.traverse(object => {
    const drawable = object as THREE.Mesh | THREE.Points | THREE.Sprite;
    if (!drawable.geometry) return;
    if (!(drawable as THREE.Sprite).isSprite) drawable.geometry.dispose();
    const materials = Array.isArray(drawable.material) ? drawable.material : [drawable.material];
    for (const material of materials) {
      (material as THREE.Material & { map?: THREE.Texture | null }).map?.dispose();
      material.dispose();
    }
  });
}

/** The stone arch: three blocks on each pillar and the curve on top, all slightly irregular. */
function buildArch(kit: PortalKit, style: PortalStyle): void {
  const [c1, c2] = style.stone;
  const { thick, depth, count, radius, jit } = archDims(style.arch);
  const bucket = style.archBucket ?? 'lit';
  const row = (SPRING - BASE_TOP) / 3;
  const pick = (): number => (kit.rand() < 0.5 ? c1 : c2);
  for (const side of [-1, 1]) {
    for (let i = 0; i < 3; i++) {
      const bulge = (i === 1 ? 0.06 : 0) + (style.chunky && i === 0 ? 0.04 : 0);
      const width = thick + bulge + (kit.rand() - 0.5) * 0.04;
      const blockDepth = depth + (kit.rand() - 0.5) * 0.05;
      kit.add(bucket, new THREE.BoxGeometry(width, row * 0.97, blockDepth), pick(), {
        p: [side * (radius + bulge / 2), BASE_TOP + row * (i + 0.5), 0],
        jit,
      });
    }
  }
  const keystone = Math.floor(count / 2);
  for (let i = 0; i < count; i++) {
    if (style.missing?.includes(i)) continue;
    const angle = blockAngle(i, count);
    const grow = i === keystone ? 1 : 0;
    const width = ((radius * Math.PI) / count) * 0.96 + grow * 0.05;
    kit.add(
      bucket,
      new THREE.BoxGeometry(width, thick + grow * 0.08, depth + grow * 0.05),
      pick(),
      {
        p: [Math.cos(angle) * radius, SPRING + Math.sin(angle) * radius + grow * 0.03, 0],
        r: [0, 0, angle - Math.PI / 2],
        jit,
      },
    );
  }
}

/** The slab with a step in front, a couple of loose stones and a broken slab leaning on it. */
function buildBase(kit: PortalKit, color: number): void {
  kit.add('lit', new THREE.BoxGeometry(1.8, 0.12, 0.95), color, { p: [0, 0.06, 0.05], jit: 0.05 });
  kit.add('lit', new THREE.BoxGeometry(1, 0.06, 0.4), shade(color, 0.06), {
    p: [0, 0.14, 0.36],
    jit: 0.03,
  });
  kit.add('lit', new THREE.BoxGeometry(0.2, 0.05, 0.13), shade(color, -0.05), {
    p: [0.6, 0.145, 0.42],
    r: [0, 0.5, 0],
    jit: 0.02,
  });
  kit.add('lit', new THREE.BoxGeometry(0.15, 0.04, 0.11), shade(color, 0.04), {
    p: [-0.62, 0.14, 0.4],
    r: [0, -0.3, 0.1],
    jit: 0.02,
  });
  kit.add('lit', new THREE.BoxGeometry(0.4, 0.07, 0.13), shade(color, -0.03), {
    p: [0.86, 0.1, 0.5],
    r: [0, -0.6, -0.35],
    jit: 0.02,
  });
}

/**
 * The portal's surface: the state's color, see-through, with an edge that lights up and dims like
 * a heartbeat while the middle breathes with it. Larger than the opening, so its border hides in
 * the structure and no gap shows between them.
 */
function buildSurface(state: PortalState, opening: PortalOpening): THREE.Mesh {
  const colors = PORTAL_COLORS[state];
  const locked = state === 'locked';
  const tint = locked ? colors.ring : colors.core;
  const material = new THREE.ShaderMaterial({
    uniforms: {
      uTime: { value: 0 },
      uMain: { value: new THREE.Color(colors.core) },
      uDark: { value: new THREE.Color(tint).offsetHSL(0, 0.05, locked ? -0.1 : -0.16) },
      uBright: { value: new THREE.Color(tint).offsetHSL(0, 0.05, locked ? 0 : 0.16) },
      uOpacity: { value: colors.opacity },
      uMix: { value: locked ? 0.3 : 0.85 },
      uSpeed: { value: locked ? 0.35 : 1 },
      uCenter: { value: new THREE.Vector2(0, (BASE_TOP + opening.top) / 2) },
      uSize: { value: new THREE.Vector2(opening.halfWidth, (opening.top - BASE_TOP) / 2) },
    },
    vertexShader: `varying vec2 vP;
      void main() {
        vP = position.xy;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: `uniform float uTime; uniform vec3 uMain; uniform vec3 uDark; uniform vec3 uBright;
      uniform float uOpacity; uniform float uMix; uniform float uSpeed;
      uniform vec2 uCenter; uniform vec2 uSize;
      varying vec2 vP;
      void main() {
        float r = length((vP - uCenter) / uSize);
        float beat = 0.5 + 0.5 * sin(uTime * uSpeed * 2.4);
        float edge = smoothstep(0.45, 1.0, r);
        vec3 col = mix(uMain, uBright, edge * (0.35 + 0.65 * beat) * uMix);
        col = mix(col, uDark, (1.0 - edge) * (1.0 - beat) * 0.35 * uMix);
        gl_FragColor = vec4(col, uOpacity + edge * beat * 0.12);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }`,
    transparent: true,
    side: THREE.DoubleSide,
    depthWrite: false,
  });
  const shape = openingShape(opening, -OVERLAP);
  const core = new THREE.Mesh(new THREE.ShapeGeometry(shape, 20), material);
  core.name = 'zone-portal-core';
  return core;
}

/** The glowing edge around the surface. */
function buildRim(state: PortalState, opening: PortalOpening): THREE.Mesh {
  const shape = openingShape(opening, -OVERLAP);
  shape.holes.push(openingShape(opening, 0.045, 0.04));
  const locked = state === 'locked';
  const rim = new THREE.Mesh(
    new THREE.ShapeGeometry(shape, 20),
    new THREE.MeshBasicMaterial({
      color: PORTAL_COLORS[state].ring,
      side: THREE.DoubleSide,
      transparent: locked,
      opacity: locked ? 0.6 : 1,
    }),
  );
  rim.name = 'zone-portal-rim';
  rim.position.z = 0.003;
  return rim;
}

/** A locked zone: bars across the opening and a padlock, like a closed gate. */
function buildBars(opening: PortalOpening): THREE.Mesh {
  const w = opening.halfWidth;
  const parts: THREE.BufferGeometry[] = [];
  for (const x of [-0.3, 0, 0.3]) {
    const top = (opening.arched ? SPRING + Math.sqrt(w * w - x * x) : opening.top) - 0.02;
    const bar = new THREE.CylinderGeometry(0.025, 0.025, top - BASE_TOP, 6);
    parts.push(bar.translate(x, (top + BASE_TOP) / 2, 0.12));
  }
  for (const y of [0.45, 0.95]) {
    parts.push(new THREE.BoxGeometry(2 * w, 0.05, 0.05).translate(0, y, 0.12));
  }
  parts.push(new THREE.BoxGeometry(0.16, 0.14, 0.07).translate(0, 0.72, 0.18));
  parts.push(new THREE.TorusGeometry(0.055, 0.016, 4, 10, Math.PI).translate(0, 0.79, 0.18));
  const flat = parts.map(g => {
    const n = g.toNonIndexed();
    g.dispose();
    n.deleteAttribute('uv');
    return n;
  });
  const gate = new THREE.Mesh(
    mergeGeometries(flat),
    new THREE.MeshStandardMaterial({
      color: 0x3f4652,
      metalness: 0.4,
      roughness: 0.6,
      flatShading: true,
    }),
  );
  for (const g of flat) g.dispose();
  gate.name = 'zone-portal-bar';
  return gate;
}

/** The state gem: on the keystone, or where the style puts it. */
function buildGem(state: PortalState, style: PortalStyle): THREE.Mesh {
  const color = PORTAL_COLORS[state].ring;
  const gem = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.09, 0),
    new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: state === 'locked' ? 0.35 : 0.9,
      flatShading: true,
    }),
  );
  gem.name = 'zone-portal-gem';
  if (style.gem) {
    gem.position.set(...style.gem);
    gem.scale.setScalar(0.7);
  } else {
    const { radius, depth } = archDims(style.arch);
    gem.position.set(0, SPRING + radius + 0.03 + (style.chunky ? 0.05 : 0), depth / 2 + 0.08);
  }
  return gem;
}

/**
 * Sparks that come from around the portal and spiral into it, shrinking and fading as they go
 * in. One `THREE.Points`; their size follows the portal's scale in the world.
 */
function buildInflow(
  state: PortalState,
  rand: () => number,
  opening: PortalOpening,
): { points: THREE.Points; update: (time: number) => void } {
  const count = 24;
  const center = (BASE_TOP + opening.top) / 2;
  const spanY = (opening.top - BASE_TOP) / 2;
  const seeds = Array.from({ length: count }, () => ({
    angle: rand() * Math.PI * 2,
    reach: 1.15 + rand() * 0.45,
    phase: rand(),
    speed: 0.22 + rand() * 0.18,
    size: 0.7 + rand() * 0.6,
  }));
  const positions = new Float32Array(count * 3);
  const life = new Float32Array(count);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
  geometry.setAttribute('aLife', new THREE.BufferAttribute(life, 1));
  const sizes = Float32Array.from(seeds, s => s.size);
  geometry.setAttribute('aSize', new THREE.BufferAttribute(sizes, 1));
  const pixelRatio = Math.min(globalThis.devicePixelRatio ?? 1, 2);
  const material = new THREE.ShaderMaterial({
    uniforms: {
      uColor: { value: new THREE.Color(PORTAL_COLORS[state].ring) },
      uScale: { value: 70 * pixelRatio },
    },
    vertexShader: `attribute float aLife; attribute float aSize; uniform float uScale;
      varying float vLife;
      void main() {
        vLife = aLife;
        vec4 mv = modelViewMatrix * vec4(position, 1.0);
        float worldScale = length(modelMatrix[0].xyz);
        gl_PointSize = uScale * worldScale * aSize * (0.35 + 0.65 * aLife) / -mv.z;
        gl_Position = projectionMatrix * mv;
      }`,
    fragmentShader: `uniform vec3 uColor; varying float vLife;
      void main() {
        float d = length(gl_PointCoord - 0.5);
        if (d > 0.5) discard;
        gl_FragColor = vec4(uColor, vLife * (1.0 - smoothstep(0.2, 0.5, d)));
        #include <colorspace_fragment>
      }`,
    transparent: true,
    depthWrite: false,
  });
  const points = new THREE.Points(geometry, material);
  points.name = 'zone-portal-inflow';
  points.frustumCulled = false;
  const update = (time: number): void => {
    seeds.forEach((s, i) => {
      const k = (time * s.speed + s.phase) % 1; // 0: just appeared outside, 1: going in
      const pull = Math.pow(1 - k, 1.4); // faster as it nears the middle
      const angle = s.angle + k * 2.2; // spirals while it goes in
      positions[i * 3] = Math.cos(angle) * s.reach * pull * opening.halfWidth;
      positions[i * 3 + 1] = center + Math.sin(angle) * s.reach * pull * spanY;
      positions[i * 3 + 2] = 0.04 + 0.45 * pull; // comes from the front toward the surface
      life[i] = Math.min(1, k / 0.15) * (1 - Math.max(0, (k - 0.8) / 0.2));
    });
    geometry.attributes['position'].needsUpdate = true;
    geometry.attributes['aLife'].needsUpdate = true;
  };
  update(0);
  return { points, update };
}

/**
 * Builds a portal standing on y = 0 of its group, its face toward local +z.
 * @param state open, locked (bars across it, no sparks) or complete
 * @param biome biome of its unit, which sets the structure and its decoration
 */
export function buildPortal(state: PortalState, biome: Biome = 'meadow'): ZonePortal {
  const style = PORTAL_STYLES[biome] ?? PORTAL_STYLES.meadow;
  const group = new THREE.Group();
  group.name = 'zone-portal';
  const kit = new PortalKit(seededRandom(biome));
  const ctx: StyleContext = { group, dims: archDims(style.arch), anims: [] };
  buildBase(kit, style.base);
  if (style.structure) style.structure(kit, ctx);
  else buildArch(kit, style);
  style.deco(kit, ctx);
  const glow = kit.build(group).glow;
  const glowColor = glow ? (glow.material as THREE.MeshBasicMaterial).color : null;

  const opening = style.opening ?? ARCH_OPENING;
  const core = buildSurface(state, opening);
  const gem = buildGem(state, style);
  group.add(core, buildRim(state, opening), gem);
  if (state === 'locked') group.add(buildBars(opening));
  const inflow = state === 'locked' ? null : buildInflow(state, kit.rand, opening);
  if (inflow) group.add(inflow.points);
  group.traverse(object => {
    object.castShadow = object !== glow && object !== core;
    object.receiveShadow = true;
  });

  const surface = core.material as THREE.ShaderMaterial;
  const update = (time: number, dt: number): void => {
    surface.uniforms['uTime'].value = time;
    inflow?.update(time);
    gem.rotation.y += dt * 0.8;
    for (const anim of ctx.anims) anim(time, dt);
    if (glowColor && style.glow === 'pulse') glowColor.setScalar(0.8 + 0.2 * Math.sin(time * 2.2));
    if (glowColor && style.glow === 'flicker') {
      glowColor.setScalar(0.85 + 0.1 * Math.sin(time * 9) + 0.05 * Math.sin(time * 23));
    }
  };
  return { group, core, update, dispose: () => disposePortalGroup(group) };
}

/** Canvas text lines and the font size selected to fit their measured widths. */
export interface PortalLabelTextLayout {
  readonly lines: readonly string[];
  readonly fontSize: number;
}

const PORTAL_LABEL_MAX_TEXT_WIDTH = 460;
const PORTAL_LABEL_MIN_FONT_SIZE = 22;

/** Wrap a portal name at measured canvas width, splitting a long word only when needed. */
function wrapPortalLabelText(
  text: string,
  fontSize: number,
  measureText: (text: string, fontSize: number) => number,
): string[] {
  const lines: string[] = [];
  let line = '';

  for (const word of text.trim().split(/\s+/).filter(Boolean)) {
    const candidate = line ? `${line} ${word}` : word;
    if (measureText(candidate, fontSize) <= PORTAL_LABEL_MAX_TEXT_WIDTH) {
      line = candidate;
      continue;
    }

    if (line) lines.push(line);
    let fragment = '';
    for (const character of Array.from(word)) {
      const next = `${fragment}${character}`;
      if (fragment && measureText(next, fontSize) > PORTAL_LABEL_MAX_TEXT_WIDTH) {
        lines.push(fragment);
        fragment = character;
      } else {
        fragment = next;
      }
    }
    line = fragment;
  }

  if (line) lines.push(line);
  return lines.length ? lines : [''];
}

/** Choose the largest readable font that keeps ordinary names to two lines when possible. */
export function fitPortalLabelText(
  text: string,
  measureText: (text: string, fontSize: number) => number,
): PortalLabelTextLayout {
  const normalized = text.trim().replace(/\s+/g, ' ');
  let fontSize = 48;
  let lines = wrapPortalLabelText(normalized, fontSize, measureText);

  while (lines.length > 2 && fontSize > PORTAL_LABEL_MIN_FONT_SIZE) {
    fontSize -= 2;
    lines = wrapPortalLabelText(normalized, fontSize, measureText);
  }

  return { lines, fontSize };
}

/**
 * A name tag floating over a portal, always facing the camera.
 * @param text the zone's name
 */
export function portalLabel(text: string, state: PortalState = 'open'): THREE.Sprite {
  const canvas = document.createElement('canvas');
  canvas.width = 512;
  canvas.height = 192;
  const ctx = canvas.getContext('2d');
  if (ctx) {
    const colors = PORTAL_LABEL_COLORS[state];
    const isBackPortal = /^↩\s*/.test(text);
    const name = text.replace(/^↩\s*/, '').trim().replace(/\s+/g, ' ');
    const fullLabel = isBackPortal ? `↩ ${name}` : name;
    const layout = fitPortalLabelText(fullLabel, (value, fontSize) => {
      ctx.font = `bold ${fontSize}px sans-serif`;
      return ctx.measureText(value).width;
    });
    const lineHeight = Math.ceil(layout.fontSize * 1.2);
    const textBlockHeight = layout.lines.length * lineHeight;
    const decorationY = Math.max(158, Math.ceil(16 + textBlockHeight + 30));
    canvas.height = Math.max(192, decorationY + 34);

    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillStyle = '#fff';
    ctx.shadowColor = 'rgba(5, 7, 18, 0.95)';
    ctx.shadowBlur = 12;
    ctx.shadowOffsetY = 2;
    const textAreaBottom = decorationY - 24;
    const firstLineY = (textAreaBottom - textBlockHeight) / 2 + lineHeight / 2;
    layout.lines.forEach((line, index) => {
      ctx.font = `${index === 0 ? 'bold' : '500'} ${layout.fontSize}px sans-serif`;
      ctx.fillStyle = index === 0 ? '#fff' : '#eee4fa';
      ctx.fillText(line, 256, firstLineY + index * lineHeight, PORTAL_LABEL_MAX_TEXT_WIDTH);
    });

    ctx.shadowOffsetY = 0;
    ctx.shadowBlur = 9;
    ctx.shadowColor = colors.glow;
    const line = ctx.createLinearGradient(70, 0, 442, 0);
    line.addColorStop(0, 'rgba(0, 0, 0, 0)');
    line.addColorStop(0.2, colors.line);
    line.addColorStop(0.5, colors.highlight);
    line.addColorStop(0.8, colors.line);
    line.addColorStop(1, 'rgba(0, 0, 0, 0)');
    ctx.strokeStyle = line;
    ctx.lineWidth = 3;
    ctx.beginPath();
    ctx.moveTo(70, decorationY);
    ctx.lineTo(442, decorationY);
    ctx.stroke();

    ctx.save();
    ctx.translate(256, decorationY);
    ctx.rotate(Math.PI / 4);
    ctx.fillStyle = colors.highlight;
    ctx.shadowBlur = 14;
    ctx.fillRect(-7, -7, 14, 14);
    ctx.restore();
  }
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: texture,
      transparent: true,
      depthTest: false,
      depthWrite: false,
    }),
  );
  sprite.name = 'zone-portal-label';
  sprite.scale.set(2.4, (2.4 * canvas.height) / canvas.width, 1);
  sprite.userData['labelVisibleBottomInsetRatio'] =
    (canvas.height - 16 - canvas.height / 2) / canvas.height;
  return sprite;
}
