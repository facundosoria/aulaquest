import * as THREE from 'three';
import type { Biome } from '../domain/world-gen/world-gen';
import {
  ARCH_OPENING,
  BASE_TOP,
  OPENING_HALF_WIDTH as A,
  SPRING as S,
  blockAngle,
  openingShape,
  placement,
  type ArchDims,
  type ArchMeasures,
  type PieceBucket,
  type PieceOptions,
  type PortalKit,
  type PortalOpening,
} from './zone-portal-kit';

/**
 * The look of a zone's portal in each biome (HU-58): the stone of its structure, its slab and what
 * decorates it. Every piece is procedural, so no biome needs an extra 3D asset.
 */

/** What a style's builders get besides the kit. */
export interface StyleContext {
  /** The portal's group, for the few pieces that move on their own. */
  readonly group: THREE.Group;
  readonly dims: ArchDims;
  /** Per-frame animations of the style. */
  readonly anims: ((time: number, dt: number) => void)[];
}

/** A biome's portal. */
export interface PortalStyle {
  /** Two stone tones the blocks pick from. */
  readonly stone: readonly [number, number];
  /** Color of the slab. */
  readonly base: number;
  readonly arch?: Partial<ArchMeasures>;
  /** Bigger, bulging blocks at the foot of the arch. */
  readonly chunky?: boolean;
  /** Blocks of the curve that are missing (a ruined arch). */
  readonly missing?: readonly number[];
  /** Material of the arch's blocks (ice is see-through). */
  readonly archBucket?: PieceBucket;
  /** An opening other than the arch (the torii is square). */
  readonly opening?: PortalOpening;
  /** Where the state gem goes, when not on the keystone. */
  readonly gem?: readonly [number, number, number];
  /** How the glowing pieces move: a slow pulse or a flame's flicker. */
  readonly glow?: 'pulse' | 'flicker';
  /** Builds a structure of its own instead of the stone arch. */
  readonly structure?: (kit: PortalKit, ctx: StyleContext) => void;
  readonly deco: (kit: PortalKit, ctx: StyleContext) => void;
}

/** A tuft of thin leaves fanning out of a point. */
function leafTuft(
  kit: PortalKit,
  at: readonly [number, number, number],
  count: number,
  length: number,
  colors: readonly number[],
  tilt: readonly [number, number] = [0.5, 1.1],
): void {
  for (let i = 0; i < count; i++) {
    const len = length * (0.8 + kit.rand() * 0.4);
    const g = new THREE.ConeGeometry(0.045, len, 3);
    g.translate(0, len / 2, 0);
    kit.add('lit', g, colors[i % colors.length], {
      p: at,
      r: [
        tilt[0] + kit.rand() * (tilt[1] - tilt[0]),
        (i / count) * Math.PI * 2 + kit.rand() * 0.5,
        0,
      ],
      order: 'YXZ',
      s: [1, 1, 0.3],
    });
  }
}

/** A rough stone (or bush, or snow heap). */
function rock(
  kit: PortalKit,
  at: readonly [number, number, number],
  size: number,
  color: number,
  squash = 1,
  bucket: PieceBucket = 'lit',
): void {
  kit.add(bucket, new THREE.DodecahedronGeometry(size, 0), color, {
    p: at,
    s: [1, squash, 1],
    jit: size * 0.4,
  });
}

/** Placement along the arch: at `radius` from its center, turned like the `i`-th block. */
function onArch(i: number, count: number, radius: number, z = 0): PieceOptions {
  const angle = blockAngle(i, count);
  return {
    p: [Math.cos(angle) * radius, S + Math.sin(angle) * radius, z],
    r: [0, 0, angle - Math.PI / 2],
  };
}

/** A fluid that runs along the geometry's length (its uv.x): the lava fall. */
function flowMaterial(from: number, to: number): THREE.ShaderMaterial {
  return new THREE.ShaderMaterial({
    uniforms: {
      uTime: { value: 0 },
      uA: { value: new THREE.Color(from) },
      uB: { value: new THREE.Color(to) },
    },
    vertexShader: `varying vec2 vUv;
      void main() { vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`,
    fragmentShader: `uniform float uTime; uniform vec3 uA; uniform vec3 uB; varying vec2 vUv;
      void main() {
        float k = 0.5 + 0.5 * sin(vUv.x * 38.0 - uTime * 7.0 + sin(vUv.y * 6.283) * 1.5);
        gl_FragColor = vec4(mix(uA, uB, k * k), 1.0);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }`,
  });
}

const meadow: PortalStyle = {
  stone: [0xe3936b, 0xcf7a55],
  base: 0xd08463,
  arch: { thick: 0.38, depth: 0.5, count: 5, jit: 0.07 },
  chunky: true,
  deco(kit, { dims }) {
    const { depth, radius, thick, count } = dims;
    // A light frame around the opening, which sinks the portal into the stone
    const reveal = openingShape(ARCH_OPENING);
    reveal.holes.push(openingShape(ARCH_OPENING, 0.07, 0.0001));
    kit.add(
      'lit',
      new THREE.ExtrudeGeometry(reveal, {
        depth: depth * 0.8,
        bevelEnabled: false,
        curveSegments: 14,
      }),
      0xf2c7a6,
      { p: [0, 0, -depth * 0.4], vary: 0 },
    );
    kit.add('lit', new THREE.BoxGeometry(1.25, 0.08, 0.5), 0xe6a283, {
      p: [0, 0.15, 0.3],
      jit: 0.04,
    });
    // Moss over the top blocks, and round bushes with flowers by the foot
    for (const i of [1, 2, 3]) {
      kit.add('lit', new THREE.DodecahedronGeometry(0.15, 0), 0x7dbb4f, {
        ...onArch(i, count, radius + thick / 2 + 0.03, 0.06 - i * 0.03),
        s: [1.3, 0.35, 1.1],
        jit: 0.05,
      });
    }
    rock(kit, [-radius - thick / 2 - 0.02, BASE_TOP + 0.85, 0.12], 0.09, 0x7dbb4f, 0.6);
    const bush = (x: number, z: number, size: number): void => {
      const lobes = [
        [0, 0.7, 0, 1],
        [-0.7, 0.45, 0.3, 0.75],
        [0.65, 0.4, -0.2, 0.7],
        [0.1, 0.4, 0.7, 0.65],
      ] as const;
      for (const [dx, dy, dz, k] of lobes) {
        const green = kit.rand() < 0.5 ? 0x5f9e3c : 0x77b347;
        rock(kit, [x + dx * size, BASE_TOP + dy * size, z + dz * size], size * k, green, 0.9);
      }
      for (let f = 0; f < 4; f++) {
        const a = kit.rand() * Math.PI * 2;
        kit.add('lit', new THREE.SphereGeometry(0.022, 5, 4), f % 2 ? 0xfff3b0 : 0xf7a6c4, {
          p: [
            x + Math.cos(a) * size * 0.8,
            BASE_TOP + size * (0.7 + kit.rand() * 0.5),
            z + Math.sin(a) * size * 0.8 + size * 0.3,
          ],
          vary: 0,
        });
      }
    };
    bush(-0.78, 0.26, 0.17);
    bush(0.8, 0.12, 0.15);
    rock(kit, [-0.55, 0.15, -0.33], 0.08, 0xb8a39a, 0.6);
  },
};

const desert: PortalStyle = {
  stone: [0xe6c98c, 0xd4b273],
  base: 0xd9b77a,
  glow: 'pulse',
  deco(kit, { dims }) {
    const cactus = 0x5f9b4c;
    const arm = (p: readonly [number, number, number], h: number, lying = false): void =>
      kit.add('lit', new THREE.CylinderGeometry(0.033, 0.033, h, 6), cactus, {
        p,
        r: [0, 0, lying ? Math.PI / 2 : 0],
      });
    kit.add('lit', new THREE.CylinderGeometry(0.06, 0.075, 0.46, 6), cactus, {
      p: [-0.8, 0.35, 0.3],
    });
    arm([-0.72, 0.36, 0.3], 0.12, true);
    arm([-0.66, 0.43, 0.3], 0.16);
    arm([-0.88, 0.29, 0.3], 0.1, true);
    arm([-0.93, 0.35, 0.3], 0.12);
    const urn = [
      [0, 0],
      [0.07, 0],
      [0.11, 0.08],
      [0.1, 0.17],
      [0.05, 0.21],
      [0.06, 0.25],
      [0, 0.25],
    ].map(([x, y]) => new THREE.Vector2(x, y));
    kit.add('lit', new THREE.LatheGeometry(urn, 7), 0xb5653a, { p: [0.8, 0.12, 0.3] });
    rock(kit, [0.62, 0.12, -0.3], 0.16, 0xe9cf96, 0.35);
    rock(kit, [-0.55, 0.12, -0.32], 0.12, 0xe9cf96, 0.35);
    // A sun carved on the keystone
    kit.add('glow', new THREE.CircleGeometry(0.06, 8), 0xffd27a, {
      p: [0, S + dims.radius + 0.03, dims.depth / 2 + 0.035],
    });
  },
};

const snow: PortalStyle = {
  stone: [0xc4ecff, 0x9fd8f5],
  base: 0x9aa9b8,
  archBucket: 'ice',
  arch: { jit: 0.06 },
  deco(kit, { dims }) {
    const white = 0xf4f8fb;
    const { radius, thick, depth, count } = dims;
    for (let i = 1; i < count - 1; i++) {
      kit.add(
        'lit',
        new THREE.BoxGeometry(((radius * Math.PI) / count) * 1.05, 0.06, depth + 0.06),
        white,
        {
          ...onArch(i, count, radius + thick / 2 + 0.02),
          jit: 0.02,
        },
      );
    }
    rock(kit, [-0.68, 0.13, 0.36], 0.2, white, 0.3);
    rock(kit, [0.7, 0.13, -0.3], 0.18, white, 0.3);
    rock(kit, [0.75, 0.14, 0.38], 0.09, 0xc4ecff, 1.4, 'ice');
    rock(kit, [-0.8, 0.14, -0.3], 0.07, 0xc4ecff, 1.6, 'ice');
    // Icicles hanging from the inner edge of the arch
    for (const k of [0.32, 0.42, 0.5, 0.58, 0.68]) {
      const angle = k * Math.PI;
      const len = 0.1 + kit.rand() * 0.1;
      const g = new THREE.ConeGeometry(0.024, len, 4);
      g.rotateX(Math.PI);
      g.translate(0, -len / 2, 0);
      kit.add('ice', g, 0xdff6ff, { p: [Math.cos(angle) * A, S + Math.sin(angle) * A, 0.12] });
    }
  },
};

const lava: PortalStyle = {
  stone: [0x4a3a3e, 0x3a2d31],
  base: 0x3b2f33,
  glow: 'pulse',
  deco(kit, { dims, group, anims }) {
    const magma = 0xff6a1a;
    const { radius, thick, depth, count } = dims;
    const row = (S - BASE_TOP) / 3;
    // Magma in the joints of the pillars and cracks across the slab
    for (const side of [-1, 1]) {
      for (const y of [BASE_TOP + row, BASE_TOP + 2 * row]) {
        kit.add('glow', new THREE.BoxGeometry(thick + 0.02, 0.022, depth + 0.02), magma, {
          p: [side * radius, y, 0],
        });
      }
    }
    for (let i = 0; i < 4; i++) {
      kit.add('glow', new THREE.BoxGeometry(0.28, 0.012, 0.025), magma, {
        p: [(kit.rand() - 0.5) * 1.4, 0.122, 0.1 + kit.rand() * 0.35],
        r: [0, kit.rand() * Math.PI, 0],
      });
    }
    for (const [x, z, tilt] of [
      [-0.82, 0.32, 0.25],
      [0.7, -0.3, 0.1],
    ] as const) {
      kit.add('lit', new THREE.OctahedronGeometry(0.09, 0), 0x1d1720, {
        p: [x, 0.22, z],
        s: [0.6, 2, 0.6],
        r: [0, 0, tilt],
      });
    }
    // A cracked block that lava pours out of, down to a pool on the slab
    kit.add('glow', new THREE.BoxGeometry(0.03, thick * 0.9, 0.02), 0xffb347, {
      ...onArch(1, count, radius, depth / 2 + 0.012),
    });
    const angle = blockAngle(1, count);
    const outer = radius + thick / 2;
    const [sx, sy] = [Math.cos(angle) * outer - 0.02, S + Math.sin(angle) * outer - 0.04];
    const curve = new THREE.CatmullRomCurve3([
      new THREE.Vector3(sx, sy, 0.12),
      new THREE.Vector3(sx + 0.14, sy - 0.08, 0.18),
      new THREE.Vector3(outer + 0.06, 0.95, 0.22),
      new THREE.Vector3(outer + 0.07, 0.45, 0.24),
      new THREE.Vector3(outer + 0.05, 0.14, 0.27),
    ]);
    const flow = flowMaterial(0xff4d00, 0xffd23f);
    const fall = new THREE.Mesh(new THREE.TubeGeometry(curve, 24, 0.038, 6), flow);
    fall.name = 'zone-portal-lavafall';
    group.add(fall);
    kit.add('glow', new THREE.CylinderGeometry(0.16, 0.18, 0.015, 9), 0xff7a1a, {
      p: [outer + 0.02, 0.125, 0.28],
      s: [1, 1, 0.7],
      jit: 0.03,
    });
    anims.push(time => {
      flow.uniforms['uTime'].value = time;
    });
  },
};

const space: PortalStyle = {
  stone: [0x6b7393, 0x565d7c],
  base: 0x4a5076,
  glow: 'pulse',
  deco(kit, { dims, group, anims }) {
    for (const side of [-1, 1]) {
      kit.add('glow', new THREE.BoxGeometry(0.03, 0.6, 0.02), 0x5eead4, {
        p: [side * dims.radius, BASE_TOP + 0.45, dims.depth / 2 + 0.012],
      });
    }
    kit.add('lit', new THREE.CylinderGeometry(0.012, 0.012, 0.3, 5), 0xc0c6dd, {
      p: [0.3, 1.95, 0],
    });
    kit.add('glow', new THREE.SphereGeometry(0.03, 6, 4), 0xff5c8a, { p: [0.3, 2.11, 0] });
    // Three asteroids orbiting the arch
    const material = new THREE.MeshStandardMaterial({
      color: 0x8a8fa8,
      flatShading: true,
      roughness: 0.9,
    });
    for (let i = 0; i < 3; i++) {
      const asteroid = new THREE.Mesh(
        new THREE.DodecahedronGeometry(0.06 + i * 0.015, 0),
        material,
      );
      asteroid.name = 'zone-portal-asteroid';
      group.add(asteroid);
      const phase = i * 2.1;
      const orbit = (time: number, dt: number): void => {
        const a = phase + time * 0.35;
        asteroid.position.set(Math.cos(a) * 1.02, 1 + Math.sin(a) * 0.9, 0.32);
        asteroid.rotation.x += dt * 0.8;
        asteroid.rotation.y += dt * 0.5;
      };
      orbit(0, 0);
      anims.push(orbit);
    }
  },
};

const japan: PortalStyle = {
  stone: [0xc8473d, 0xb23b33],
  base: 0x8f8a83,
  opening: { halfWidth: 0.55, top: 1.36, arched: false },
  gem: [0, 1.56, 0.1],
  glow: 'flicker',
  /** A torii of its own: round pillars on black feet, a curved top beam and a sacred rope. */
  structure(kit) {
    const red = 0xc8473d;
    const ink = 0x221e1e;
    const gold = 0xe8b84a;
    for (const side of [-1, 1]) {
      kit.add('lit', new THREE.CylinderGeometry(0.07, 0.08, 1.62, 8), red, {
        p: [side * 0.63, BASE_TOP + 0.81, 0],
        r: [0, 0, side * 0.025],
      });
      kit.add('lit', new THREE.CylinderGeometry(0.095, 0.1, 0.16, 8), ink, {
        p: [side * 0.63, BASE_TOP + 0.08, 0],
      });
      kit.add('lit', new THREE.CylinderGeometry(0.085, 0.085, 0.03, 8), gold, {
        p: [side * 0.62, 1.2, 0],
      });
    }
    kit.add('lit', new THREE.BoxGeometry(1.62, 0.08, 0.1), red, { p: [0, 1.42, 0] });
    kit.add('lit', new THREE.BoxGeometry(1.76, 0.08, 0.13), red, { p: [0, 1.72, 0] });
    kit.add('lit', new THREE.BoxGeometry(0.17, 0.24, 0.05), ink, { p: [0, 1.56, 0.04] });
    kit.add('glow', new THREE.BoxGeometry(0.19, 0.26, 0.04), gold, { p: [0, 1.56, 0.02] });
    // Top beam in three lengths that lift its ends, capped in gold
    kit.add('lit', new THREE.BoxGeometry(1.2, 0.1, 0.2), ink, { p: [0, 1.81, 0] });
    for (const side of [-1, 1]) {
      kit.add('lit', new THREE.BoxGeometry(0.5, 0.1, 0.2), ink, {
        p: [side * 0.82, 1.84, 0],
        r: [0, 0, side * 0.14],
      });
      kit.add('lit', new THREE.BoxGeometry(0.06, 0.12, 0.22), gold, {
        p: [side * 1.07, 1.88, 0],
        r: [0, 0, side * 0.14],
      });
    }
    // Shimenawa: a rope hanging under the tie beam, with zigzag paper streamers
    const rope = new THREE.CatmullRomCurve3([
      new THREE.Vector3(-0.56, 1.36, 0.08),
      new THREE.Vector3(0, 1.27, 0.1),
      new THREE.Vector3(0.56, 1.36, 0.08),
    ]);
    kit.add('lit', new THREE.TubeGeometry(rope, 14, 0.032, 6), 0xd9c08a);
    for (const x of [-0.34, -0.11, 0.11, 0.34]) {
      const y = 1.29 + Math.abs(x) * 0.12;
      for (let k = 0; k < 3; k++) {
        kit.add('lit', new THREE.BoxGeometry(0.06, 0.06, 0.008), 0xffffff, {
          p: [x + (k % 2 ? 0.025 : 0), y - 0.04 - k * 0.055, 0.11],
          vary: 0,
        });
      }
    }
  },
  deco(kit) {
    const grey = 0x9a9a94;
    for (const x of [-0.8, 0.8]) {
      kit.add('lit', new THREE.BoxGeometry(0.16, 0.05, 0.16), grey, { p: [x, 0.145, 0.38] });
      kit.add('lit', new THREE.CylinderGeometry(0.035, 0.04, 0.22, 6), grey, {
        p: [x, 0.28, 0.38],
      });
      kit.add('glow', new THREE.BoxGeometry(0.1, 0.09, 0.1), 0xffcf7a, { p: [x, 0.43, 0.38] });
      kit.add('lit', new THREE.ConeGeometry(0.13, 0.1, 4), grey, {
        p: [x, 0.525, 0.38],
        r: [0, Math.PI / 4, 0],
      });
    }
    for (let i = 0; i < 6; i++) {
      kit.add('lit', new THREE.DodecahedronGeometry(0.03, 0), 0xf7b5c8, {
        p: [(kit.rand() - 0.5) * 1.5, 0.125, (kit.rand() - 0.2) * 0.6],
        s: [1, 0.3, 1],
      });
    }
  },
};

const zombie: PortalStyle = {
  stone: [0x7b8a69, 0x65735a],
  base: 0x5d6656,
  missing: [5],
  glow: 'pulse',
  deco(kit, { dims }) {
    const { radius, thick, depth, count } = dims;
    // The missing block lies fallen on the slab
    kit.add('lit', new THREE.BoxGeometry(0.28, 0.24, 0.36), 0x65735a, {
      p: [0.74, 0.22, 0.35],
      r: [0.3, 0.5, 0.4],
      jit: 0.04,
    });
    for (const [x, z, size] of [
      [-0.45, 0.42, 0.12],
      [0.2, -0.3, 0.1],
      [-0.75, -0.25, 0.08],
    ] as const) {
      kit.add('glow', new THREE.CylinderGeometry(size, size, 0.012, 8), 0x9bff4a, {
        p: [x, 0.125, z],
        jit: 0.02,
      });
    }
    for (const k of [1, 2, 4]) {
      const angle = blockAngle(k, count);
      const len = 0.25 + kit.rand() * 0.2;
      const out = radius + thick / 2;
      kit.add('lit', new THREE.BoxGeometry(0.03, len, 0.03), 0x3f5d2a, {
        p: [Math.cos(angle) * out, S + Math.sin(angle) * out - len / 2, depth / 2 + 0.02],
      });
    }
    rock(kit, [0, 1.86, 0.05], 0.1, 0x5d7f3a, 0.45);
    rock(kit, [-0.7, 0.92, 0.1], 0.09, 0x5d7f3a, 0.45);
  },
};

const cemetery: PortalStyle = {
  stone: [0x7d828c, 0x686d77],
  base: 0x5e636c,
  glow: 'flicker',
  deco(kit, { dims }) {
    const grave = 0xa3a6ad;
    const iron = 0x23252b;
    const { radius, thick, depth, count } = dims;
    for (const [x, z, ry, rz, s] of [
      [-0.78, 0.36, 0.3, 0.08, 1],
      [0.8, 0.32, -0.4, -0.1, 0.8],
    ] as const) {
      const m = placement([x, 0.12, z], [-0.1, ry, rz], s);
      kit.add('lit', new THREE.BoxGeometry(0.2, 0.22, 0.06), grave, {
        p: [0, 0.11, 0],
        m,
        jit: 0.015,
      });
      kit.add('lit', new THREE.CylinderGeometry(0.1, 0.1, 0.06, 8), grave, {
        p: [0, 0.22, 0],
        r: [Math.PI / 2, 0, 0],
        m,
      });
    }
    // Iron fence with spear tips behind, on both sides
    for (const side of [-1, 1]) {
      for (let k = 0; k < 4; k++) {
        const x = side * (0.58 + k * 0.1);
        kit.add('lit', new THREE.BoxGeometry(0.018, 0.3, 0.018), iron, { p: [x, 0.27, -0.36] });
        kit.add('lit', new THREE.ConeGeometry(0.02, 0.06, 4), iron, { p: [x, 0.45, -0.36] });
      }
      for (const y of [0.2, 0.36]) {
        kit.add('lit', new THREE.BoxGeometry(0.34, 0.015, 0.015), iron, {
          p: [side * 0.73, y, -0.36],
        });
      }
    }
    // A skull with glowing eyes over the keystone
    const skullY = S + radius + thick / 2 + 0.16;
    kit.add('lit', new THREE.SphereGeometry(0.085, 7, 5), 0xe8e4d8, {
      p: [-0.1, skullY, 0.04],
      s: [1, 0.9, 0.85],
    });
    kit.add('lit', new THREE.BoxGeometry(0.08, 0.05, 0.08), 0xd9d4c6, {
      p: [-0.1, skullY - 0.08, 0.06],
    });
    for (const x of [-0.13, -0.07]) {
      kit.add('glow', new THREE.SphereGeometry(0.02, 5, 4), 0x7dffb0, {
        p: [x, skullY + 0.01, 0.11],
      });
    }
    // A lantern with a green flame, hanging from the arch
    const angle = blockAngle(count - 2, count);
    const hx = Math.cos(angle) * (radius + thick / 2) - 0.1;
    const hy = S + Math.sin(angle) * (radius + thick / 2);
    const z = depth / 2 + 0.06;
    kit.add('lit', new THREE.CylinderGeometry(0.006, 0.006, 0.16, 4), iron, {
      p: [hx, hy - 0.12, z],
    });
    kit.add('lit', new THREE.ConeGeometry(0.06, 0.05, 4), iron, {
      p: [hx, hy - 0.2, z],
      r: [0, Math.PI / 4, 0],
    });
    kit.add('glow', new THREE.BoxGeometry(0.06, 0.08, 0.06), 0x7dffb0, { p: [hx, hy - 0.265, z] });
    kit.add('lit', new THREE.BoxGeometry(0.075, 0.015, 0.075), iron, { p: [hx, hy - 0.31, z] });
    // Dry branches on top and candles on the slab
    const wood = 0x4a3b30;
    kit.add('lit', new THREE.CylinderGeometry(0.012, 0.022, 0.4, 5), wood, {
      p: [0.12, 2, -0.05],
      r: [0, 0, -0.3],
    });
    kit.add('lit', new THREE.CylinderGeometry(0.008, 0.012, 0.18, 5), wood, {
      p: [0.24, 2.08, -0.05],
      r: [0, 0, -1],
    });
    kit.add('lit', new THREE.CylinderGeometry(0.008, 0.012, 0.16, 5), wood, {
      p: [0.04, 2.1, -0.05],
      r: [0, 0, 0.6],
    });
    for (const [x, cz, h] of [
      [-0.42, 0.5, 0.1],
      [0.4, 0.48, 0.07],
      [0.5, 0.52, 0.12],
    ] as const) {
      kit.add('lit', new THREE.CylinderGeometry(0.022, 0.022, h, 6), 0xefe9da, {
        p: [x, 0.17 + h / 2, cz],
      });
      kit.add('glow', new THREE.ConeGeometry(0.016, 0.05, 5), 0xffb347, {
        p: [x, 0.17 + h + 0.03, cz],
      });
    }
  },
};

const cyberpunk: PortalStyle = {
  stone: [0x2f3548, 0x262b3b],
  base: 0x232838,
  glow: 'flicker',
  deco(kit, { dims }) {
    const { radius, thick, depth, count } = dims;
    const row = (S - BASE_TOP) / 3;
    for (const side of [-1, 1]) {
      for (let i = 0; i < 3; i++) {
        kit.add('glow', new THREE.BoxGeometry(0.025, row * 0.75, 0.015), 0x22e4ff, {
          p: [side * radius, BASE_TOP + row * (i + 0.5), depth / 2 + 0.03],
        });
      }
    }
    for (let i = 0; i < count; i++) {
      kit.add(
        'glow',
        new THREE.BoxGeometry(((radius * Math.PI) / count) * 0.7, 0.025, 0.015),
        0xff3fd0,
        onArch(i, count, A + 0.05, depth / 2 + 0.03),
      );
    }
    for (const side of [-1, 1]) {
      const cable = new THREE.CatmullRomCurve3([
        new THREE.Vector3(side * (A + thick), S - 0.1, -0.12),
        new THREE.Vector3(side * 0.98, 0.5, -0.05),
        new THREE.Vector3(side * 0.85, 0.13, 0.25),
      ]);
      kit.add('lit', new THREE.TubeGeometry(cable, 12, 0.018, 5), 0x15171f);
    }
    kit.add('lit', new THREE.BoxGeometry(0.03, 0.4, 0.03), 0x3a3f52, { p: [0.8, 0.32, 0.4] });
    kit.add('glow', new THREE.BoxGeometry(0.22, 0.12, 0.015), 0x22e4ff, {
      p: [0.8, 0.56, 0.4],
      r: [0, -0.4, 0],
    });
  },
};

const pirate: PortalStyle = {
  stone: [0xcfae7e, 0xb8976a],
  base: 0xc4a06f,
  deco(kit, { dims }) {
    // Rope wound round the pillars, a palm on top, a chest with gold and a barrel
    for (const side of [-1, 1]) {
      for (const y of [0.42, 0.82]) {
        kit.add('lit', new THREE.TorusGeometry(0.2, 0.022, 4, 10), 0x8b6a43, {
          p: [side * dims.radius, y, 0],
          r: [Math.PI / 2, 0, 0],
          s: [0.85, 1.15, 1],
        });
      }
    }
    leafTuft(kit, [0, 1.86, 0], 7, 0.5, [0x4f9a3a, 0x6dbb45], [1.1, 1.4]);
    kit.add('lit', new THREE.BoxGeometry(0.26, 0.14, 0.18), 0x7a4a26, { p: [-0.78, 0.19, 0.34] });
    kit.add('lit', new THREE.BoxGeometry(0.27, 0.06, 0.19), 0x5e381c, { p: [-0.78, 0.29, 0.34] });
    kit.add('glow', new THREE.BoxGeometry(0.03, 0.2, 0.195), 0xf5c542, { p: [-0.78, 0.23, 0.34] });
    kit.add('lit', new THREE.CylinderGeometry(0.1, 0.1, 0.24, 8), 0x8a5a33, {
      p: [0.8, 0.24, 0.3],
    });
    for (const y of [0.17, 0.31]) {
      kit.add('lit', new THREE.CylinderGeometry(0.105, 0.105, 0.025, 8), 0x3b2a1c, {
        p: [0.8, y, 0.3],
      });
    }
  },
};

/** The portal of each biome. */
export const PORTAL_STYLES: Record<Biome, PortalStyle> = {
  meadow,
  desert,
  snow,
  lava,
  space,
  japan,
  zombie,
  cemetery,
  cyberpunk,
  pirate,
};
