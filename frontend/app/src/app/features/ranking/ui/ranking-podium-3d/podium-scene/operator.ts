import * as THREE from 'three';

/** The abstract figure of a podium step: a helmeted operator with no face, only a medal color. */
export interface Operator {
  /** Holds the figure and the mount; scaled and raised by the step. */
  group: THREE.Group;
  /** The abstract figure; hidden when the real avatar of the student takes its place. */
  figure: THREE.Group;
  /** Where the real avatar of the student stands, in the same units as the figure. */
  mount: THREE.Group;
  armLeft: THREE.Group;
  armRight: THREE.Group;
  /** Height of the top of the head, before scaling. */
  height: number;
}

const HEAD_Y = 1.83;

/** Height of an operator, top of the head included, in its own units. */
export const OPERATOR_HEIGHT = HEAD_Y + 0.14;

/**
 * Builds one operator. It is deliberately anonymous: the same body for every row, so the only
 * thing that tells two steps apart is the medal color (RF-RNK-03). Geometries are created per
 * operator and freed with the scene.
 */
export function buildOperator(medalColor: number): Operator {
  const suit = new THREE.MeshStandardMaterial({ color: 0x3b2414, roughness: 0.7, metalness: 0.1 });
  const armor = new THREE.MeshStandardMaterial({ color: 0x5e3c20, roughness: 0.4, metalness: 0.5 });
  const dark = new THREE.MeshStandardMaterial({ color: 0x101018, roughness: 0.5, metalness: 0.6 });
  const trim = new THREE.MeshBasicMaterial({ color: medalColor, toneMapped: false });
  const group = new THREE.Group();
  const figure = new THREE.Group();
  const mount = new THREE.Group();
  group.add(figure, mount);

  const part = (
    geometry: THREE.BufferGeometry,
    material: THREE.Material,
    x: number,
    y: number,
    z: number,
    parent: THREE.Object3D = figure,
  ): THREE.Mesh => {
    const mesh = new THREE.Mesh(geometry, material);
    mesh.position.set(x, y, z);
    mesh.castShadow = true;
    parent.add(mesh);
    return mesh;
  };

  const leg = new THREE.CapsuleGeometry(0.075, 0.5, 4, 10);
  const boot = new THREE.BoxGeometry(0.13, 0.12, 0.28);
  for (const side of [-1, 1]) {
    part(boot, dark, side * 0.1, 0.06, 0.05);
    part(leg, suit, side * 0.1, 0.45, 0);
  }
  part(new THREE.CapsuleGeometry(0.2, 0.3, 4, 14), suit, 0, 1.0, 0).scale.z = 0.75;
  part(new THREE.CapsuleGeometry(0.22, 0.2, 4, 14), armor, 0, 1.38, 0).scale.z = 0.8;
  part(new THREE.BoxGeometry(0.26, 0.018, 0.01), trim, 0, 1.5, 0.19);
  part(new THREE.BoxGeometry(0.018, 0.22, 0.01), trim, -0.1, 1.38, 0.19);
  part(new THREE.BoxGeometry(0.018, 0.22, 0.01), trim, 0.1, 1.38, 0.19);

  const arm = (side: number): THREE.Group => {
    const pivot = new THREE.Group();
    pivot.position.set(side * 0.3, 1.55, 0);
    pivot.rotation.z = side * 0.12;
    figure.add(pivot);
    part(new THREE.SphereGeometry(0.095, 14, 10), armor, 0, 0, 0, pivot);
    part(new THREE.CapsuleGeometry(0.06, 0.4, 4, 10), suit, 0, -0.28, 0, pivot);
    part(new THREE.BoxGeometry(0.1, 0.1, 0.09), dark, 0, -0.56, 0, pivot);
    return pivot;
  };
  const armLeft = arm(-1);
  const armRight = arm(1);

  const head = new THREE.Group();
  head.position.y = HEAD_Y;
  figure.add(head);
  const helmet = part(new THREE.SphereGeometry(1, 24, 18), dark, 0, 0, 0, head);
  helmet.scale.set(0.125, 0.14, 0.145);
  const visor = part(
    new THREE.CylinderGeometry(1, 1, 1, 24, 1, true, -1.0, 2.0),
    new THREE.MeshStandardMaterial({
      color: 0x030307,
      roughness: 0.1,
      metalness: 1,
      side: THREE.DoubleSide,
    }),
    0,
    0.02,
    0,
    head,
  );
  visor.scale.set(0.13, 0.055, 0.15);
  const slit = part(
    new THREE.CylinderGeometry(1, 1, 1, 24, 1, true, -0.9, 1.8),
    new THREE.MeshBasicMaterial({ color: medalColor, side: THREE.DoubleSide, toneMapped: false }),
    0,
    0.032,
    0,
    head,
  );
  slit.scale.set(0.1325, 0.011, 0.1525);
  slit.castShadow = false;

  return { group, figure, mount, armLeft, armRight, height: OPERATOR_HEIGHT };
}
