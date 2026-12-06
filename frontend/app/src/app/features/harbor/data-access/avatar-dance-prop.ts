import {
  BoxGeometry,
  CylinderGeometry,
  DoubleSide,
  Group,
  IcosahedronGeometry,
  Mesh,
  MeshStandardMaterial,
  SphereGeometry,
  TorusGeometry,
  type BufferGeometry,
  type Material,
  type Object3D,
} from 'three';

import type { DancePropKind } from './avatar-dance-props';

const WOOD = 0xb5713a;
const WOOD_DARK = 0x5a3216;
const STRING = 0xe8e2d0;
const BALL_WHITE = 0xf4f4f0;
const BALL_BLACK = 0x1c1c22;
const MARACA_RED = 0xd8432f;
const MARACA_GOLD = 0xf2b632;
const FLAG_BLUE = 0x74acdf;
const FLAG_WHITE = 0xffffff;
const FLAG_SUN = 0xf6b40e;
const POLE = 0x8a8f99;
const ROD = 0x2f3a2c;
const BOBBER = 0xe23b3b;

type Side = 'r' | 'l';

/**
 * Where an object rests in the hand. The KayKit rig carries a `handslot` empty in each hand with
 * the grip at its origin and the length of a held weapon along +Y; the objects follow that.
 */
const SLOT_NAMES: Record<Side, readonly string[]> = {
  r: ['handslotr', 'handslot.r', 'handslot_r', 'handr', 'hand.r'],
  l: ['handslotl', 'handslot.l', 'handslot_l', 'handl', 'hand.l'],
};

/** Which hands each object takes: maracas go one in each hand. */
const HANDS: Record<DancePropKind, readonly Side[]> = {
  guitar: ['l'],
  ball: ['r'],
  maracas: ['r', 'l'],
  flag: ['r'],
  'fishing-rod': ['r'],
};

export function findHandSlot(root: Object3D, side: Side): Object3D | null {
  for (const name of SLOT_NAMES[side]) {
    const slot = root.getObjectByName(name);
    if (slot) return slot;
  }
  return null;
}

/**
 * A temporary object in the character's hands for the length of one dance. The weapons or tools
 * the avatar carries in those hands hide meanwhile and come back when it is disposed.
 */
export class AvatarDanceProp {
  private readonly groups: Group[] = [];
  private readonly hidden: Object3D[] = [];

  constructor(root: Object3D, kind: DancePropKind) {
    for (const side of HANDS[kind]) {
      const slot = findHandSlot(root, side);
      if (!slot) continue;
      for (const held of slot.children) {
        if (!held.visible) continue;
        held.visible = false;
        this.hidden.push(held);
      }
      const group = build(kind, side);
      group.name = `emote-prop-${kind}`;
      slot.add(group);
      this.groups.push(group);
    }
  }

  /** Whether any hand of the rig took the object. */
  get attached(): boolean {
    return this.groups.length > 0;
  }

  dispose(): void {
    for (const group of this.groups) {
      group.removeFromParent();
      group.traverse(node => {
        if (!(node instanceof Mesh)) return;
        const mesh = node as Mesh<BufferGeometry, Material | Material[]>;
        mesh.geometry.dispose();
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        materials.forEach(material => material.dispose());
      });
    }
    this.groups.length = 0;
    for (const held of this.hidden) held.visible = true;
    this.hidden.length = 0;
  }
}

function matte(color: number, roughness = 0.6): MeshStandardMaterial {
  return new MeshStandardMaterial({ color, roughness });
}

function mesh(geometry: BufferGeometry, material: Material, x = 0, y = 0, z = 0): Mesh {
  const part = new Mesh(geometry, material);
  part.position.set(x, y, z);
  part.castShadow = true;
  return part;
}

function build(kind: DancePropKind, side: Side): Group {
  switch (kind) {
    case 'guitar':
      return guitar();
    case 'ball':
      return ball();
    case 'maracas':
      return maraca(side);
    case 'flag':
      return flag();
    case 'fishing-rod':
      return fishingRod();
  }
}

/** Held by the neck in the fretting hand, the body hanging in front of the hips. */
function guitar(): Group {
  const group = new Group();
  const neck = mesh(new BoxGeometry(0.06, 0.5, 0.035), matte(WOOD_DARK), 0, 0.05, 0);
  const head = mesh(new BoxGeometry(0.08, 0.1, 0.04), matte(WOOD_DARK), 0, 0.34, 0);
  const lower = mesh(new SphereGeometry(0.17, 20, 14), matte(WOOD, 0.45), 0, -0.36, 0);
  lower.scale.z = 0.38;
  const upper = mesh(new SphereGeometry(0.13, 20, 14), matte(WOOD, 0.45), 0, -0.18, 0);
  upper.scale.z = 0.38;
  const hole = mesh(new CylinderGeometry(0.045, 0.045, 0.02, 18), matte(WOOD_DARK, 0.9));
  hole.rotation.x = Math.PI / 2;
  hole.position.set(0, -0.27, 0.06);
  const strings = mesh(new BoxGeometry(0.03, 0.62, 0.004), matte(STRING, 0.3), 0, -0.04, 0.03);
  group.add(neck, head, lower, upper, hole, strings);
  // Tilted across the body, as it is played.
  group.rotation.set(0.2, 0, -0.9);
  group.position.set(0.04, 0, 0.06);
  return group;
}

/** A football on the palm: white with a few dark patches. */
function ball(): Group {
  const group = new Group();
  const radius = 0.16;
  const leather = new IcosahedronGeometry(radius, 2);
  group.add(mesh(leather, matte(BALL_WHITE, 0.5)));
  const patches: [number, number, number][] = [
    [0, 1, 0],
    [0, -1, 0],
    [1, 0, 0],
    [-1, 0, 0],
    [0, 0, 1],
    [0, 0, -1],
  ];
  for (const [x, y, z] of patches) {
    const patch = mesh(
      new SphereGeometry(radius * 0.32, 10, 6),
      matte(BALL_BLACK, 0.6),
      x * radius * 0.93,
      y * radius * 0.93,
      z * radius * 0.93,
    );
    patch.lookAt(0, 0, 0);
    patch.scale.z = 0.25;
    group.add(patch);
  }
  // On the palm, not through the fingers.
  group.position.set(0, 0.12, 0.08);
  return group;
}

/** A maraca by its handle; the left one is gold so the pair reads as two. */
function maraca(side: Side): Group {
  const group = new Group();
  const shell = side === 'r' ? MARACA_RED : MARACA_GOLD;
  const band = side === 'r' ? MARACA_GOLD : MARACA_RED;
  const handle = mesh(new CylinderGeometry(0.022, 0.03, 0.2, 10), matte(WOOD), 0, 0.06, 0);
  const head = mesh(new SphereGeometry(0.085, 16, 12), matte(shell, 0.4), 0, 0.23, 0);
  head.scale.y = 1.2;
  const stripe = mesh(new TorusGeometry(0.084, 0.012, 6, 24), matte(band, 0.4), 0, 0.23, 0);
  stripe.rotation.x = Math.PI / 2;
  group.add(handle, head, stripe);
  return group;
}

/** The Argentine flag on a short pole: light blue, white and light blue, with the sun. */
function flag(): Group {
  const group = new Group();
  group.add(mesh(new CylinderGeometry(0.018, 0.018, 1, 8), matte(POLE, 0.4), 0, 0.35, 0));
  group.add(mesh(new SphereGeometry(0.03, 10, 8), matte(FLAG_SUN, 0.4), 0, 0.87, 0));
  const cloth = (color: number, y: number): Mesh => {
    const material = new MeshStandardMaterial({ color, roughness: 0.8, side: DoubleSide });
    return mesh(new BoxGeometry(0.5, 0.1, 0.008), material, 0.26, y, 0);
  };
  group.add(cloth(FLAG_BLUE, 0.78), cloth(FLAG_WHITE, 0.68), cloth(FLAG_BLUE, 0.58));
  const sun = mesh(new CylinderGeometry(0.03, 0.03, 0.012, 14), matte(FLAG_SUN, 0.4));
  sun.rotation.x = Math.PI / 2;
  sun.position.set(0.26, 0.68, 0);
  group.add(sun);
  return group;
}

/** A rod raised in front, with its reel by the hand and a bobber hanging from the tip. */
function fishingRod(): Group {
  const group = new Group();
  group.add(mesh(new CylinderGeometry(0.008, 0.02, 1.1, 8), matte(ROD, 0.5), 0, 0.45, 0));
  const reel = mesh(new CylinderGeometry(0.045, 0.045, 0.04, 14), matte(POLE, 0.35), 0.05, 0.08, 0);
  reel.rotation.z = Math.PI / 2;
  group.add(reel);
  group.add(mesh(new CylinderGeometry(0.003, 0.003, 0.35, 4), matte(STRING, 0.3), 0, 0.83, 0.02));
  group.add(mesh(new SphereGeometry(0.035, 10, 8), matte(BOBBER, 0.4), 0, 0.64, 0.02));
  group.rotation.x = 0.5;
  return group;
}
