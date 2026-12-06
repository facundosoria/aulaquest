import {
  CatmullRomCurve3,
  Group,
  Mesh,
  MeshStandardMaterial,
  SphereGeometry,
  TorusGeometry,
  TubeGeometry,
  Vector3,
  type BufferGeometry,
  type Material,
  type Object3D,
} from 'three';

/**
 * Second of the Belgrano clip when the patch goes on: the hand is on its way up to cover the eye
 * (`create-belgrano-pirata.mjs` reaches it at 1 s), so the patch is already there, under the
 * hand, and shows when the hand comes down. It stays until the clip ends.
 */
const REVEAL_SECONDS = 0.7;
/** How long the patch takes to settle on the eye once the hand is gone. */
const SETTLE_SECONDS = 0.18;

const LEATHER = 0x0b0b0f;
const RIM = 0x2b2a33;
const BONE = 0xf1ead8;

/** Temporary emote prop owned by this playback, never saved as avatar equipment. */
export class AvatarPiratePatch {
  private group: Group | null = null;

  constructor(private readonly root: Object3D) {}

  update(active: boolean, seconds: number): void {
    if (active && !this.group) this.create();
    if (!this.group) return;
    this.group.visible = active && seconds >= REVEAL_SECONDS;
    // A small pop so the patch lands on the eye instead of blinking into place.
    const k = Math.min(1, Math.max(0, (seconds - REVEAL_SECONDS) / SETTLE_SECONDS));
    this.group.scale.setScalar(0.7 + 0.3 * (1 - (1 - k) ** 3));
  }

  dispose(): void {
    this.group?.removeFromParent();
    this.group?.traverse(node => {
      if (node instanceof Mesh) {
        const mesh = node as Mesh<BufferGeometry, Material | Material[]>;
        mesh.geometry.dispose();
        if (Array.isArray(mesh.material)) {
          mesh.material.forEach(material => {
            material.dispose();
          });
        } else mesh.material.dispose();
      }
    });
    this.group = null;
  }

  private create(): void {
    const head = this.root.getObjectByName('head');
    if (!head) return;
    const group = new Group();
    group.name = 'emote-pirate-patch';
    const matte = (color: number, roughness = 0.6): MeshStandardMaterial =>
      new MeshStandardMaterial({ color, roughness });

    // The patch on the left eye, the one the hand covered: a black leather oval, a little tilted,
    // with a stitched rim and a small skull, as a cartoon pirate wears it.
    const pivot = new Vector3(0.2, 0.335, 0.455);
    const patch = new Group();
    patch.position.copy(pivot);
    patch.rotation.set(0, 0.32, -0.28);
    const leather = new Mesh(new SphereGeometry(1, 28, 18), matte(LEATHER, 0.55));
    leather.scale.set(0.17, 0.145, 0.034);
    const rim = new Mesh(new TorusGeometry(1, 0.035, 8, 40), matte(RIM, 0.5));
    rim.scale.set(0.168, 0.143, 0.8);
    rim.position.z = 0.016;
    const skull = new Group();
    skull.position.z = 0.04;
    const cranium = new Mesh(new SphereGeometry(1, 16, 12), matte(BONE, 0.5));
    cranium.scale.set(0.05, 0.047, 0.012);
    cranium.position.y = 0.012;
    const jaw = new Mesh(new SphereGeometry(1, 12, 8), matte(BONE, 0.5));
    jaw.scale.set(0.028, 0.02, 0.01);
    jaw.position.y = -0.03;
    const socket = (x: number): Mesh => {
      const eye = new Mesh(new SphereGeometry(1, 8, 6), matte(LEATHER, 0.9));
      eye.scale.set(0.012, 0.014, 0.008);
      eye.position.set(x, 0.016, 0.009);
      return eye;
    };
    skull.add(cranium, jaw, socket(-0.02), socket(0.02));
    patch.add(leather, rim, skull);

    // The strap crosses the forehead on a diagonal, from the patch up over the right brow and
    // above the ear, and back round the head, hugging it as it narrows towards the top.
    const points = Array.from({ length: 40 }, (_, i) => {
      const angle = (i / 40) * Math.PI * 2;
      const x = Math.sin(angle) * 0.532;
      const y = 0.45 - 0.2 * (x / 0.532);
      const narrow = 1 - (0.28 * Math.max(0, y - 0.46)) / 0.2;
      return new Vector3(x * narrow, y, (Math.cos(angle) * 0.47 - 0.012) * narrow);
    });
    const strap = new Mesh(
      new TubeGeometry(new CatmullRomCurve3(points, true), 80, 0.017, 6, true),
      matte(LEATHER, 0.7),
    );

    // The group sits on the eye, so the pop scales round it and not round the head origin.
    group.position.copy(pivot);
    patch.position.sub(pivot);
    strap.position.sub(pivot);
    group.add(patch, strap);
    head.add(group);
    this.group = group;
  }
}
